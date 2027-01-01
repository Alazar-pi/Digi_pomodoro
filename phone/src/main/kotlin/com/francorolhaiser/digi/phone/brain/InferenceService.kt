package com.francorolhaiser.digi.phone.brain

import android.app.Application
import android.app.Service
import android.content.*
import android.os.*
import android.os.Message as ParcelMessage
import com.google.ai.edge.litertlm.*
import com.google.ai.edge.litertlm.Message as TurnMessage
import org.json.*
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Unexported, bound only. The activity process never waits on a native inference call. */
class InferenceService:Service(){
    private val jobs=Executors.newSingleThreadExecutor()
    private var engine:Engine?=null
    private var key=""
    private val main=Handler(Looper.getMainLooper())
    private fun endWorker(){
        // Never affect the activity or other apps, even if the manifest is misconfigured.
        if(Application.getProcessName()==packageName+":gemma")android.os.Process.killProcess(android.os.Process.myPid())
    }
    private val inbox=Messenger(Handler(Looper.getMainLooper()){m->
        if(m.what==2){endWorker();return@Handler true}
        val target=m.replyTo
        val payload=m.data
        val deadline=Runnable{endWorker()}
        main.postDelayed(deadline,payload.getLong("limit")+5000)
        jobs.execute{
            val result=try{execute(JSONObject(payload.getString("request")!!)){part->target.send(ParcelMessage.obtain().apply{what=3;data=Bundle().apply{putString("partial",part)}})}}
            catch(t:Throwable){JSONObject().put("error",if(Regex("context|too long|sequence length",RegexOption.IGNORE_CASE).containsMatchIn(t.message.orEmpty()))"context" else t.javaClass.simpleName)}
            main.removeCallbacks(deadline)
            runCatching{target.send(ParcelMessage.obtain().apply{data=Bundle().apply{putString("result",result.toString())}})}
        }
        true
    })
    override fun onBind(intent:Intent)=inbox.binder
    override fun onDestroy(){
        jobs.execute{runCatching{engine?.close()};engine=null}
        jobs.shutdown()
        super.onDestroy()
    }
    private fun execute(q:JSONObject,progress:(String)->Unit):JSONObject{
        val out=JSONObject()
        val start=SystemClock.elapsedRealtime()
        val cpu=android.os.Process.getElapsedCpuTime()
        if(q.optBoolean("reset")){engine?.close();engine=null;return out}
        val path=q.getString("path")
        val size=q.optInt("window",2048)
        val gpu=q.getBoolean("gpu")
        val next="$path/$size/$gpu"
        if(engine==null||next!=key){
            engine?.close();engine=null
            val fresh=Engine(EngineConfig(modelPath=path,backend=if(gpu)Backend.GPU() else Backend.CPU(),
                maxNumTokens=size,cacheDir=cacheDir.path))
            fresh.initialize()
            engine=fresh;key=next
            out.put("loadMs",SystemClock.elapsedRealtime()-start)
        }
        if(q.has("prompt")){
            val catalog=q.optJSONObject("tools")?:JSONObject()
            val tools=catalog.keys().asSequence().map{id->tool(object:OpenApiTool{
                override fun getToolDescriptionJsonString()=JSONObject().put("name",id).put("description",catalog.getString(id))
                    .put("parameters",JSONObject("""{"type":"object","properties":{}}""")).toString()
                override fun execute(paramsJsonString:String):String=error("Solo selección")
            })}.toList()
            val history=q.optJSONArray("history")?:JSONArray()
            val messages=(0 until history.length()).flatMap{i->
                val pair=history.getJSONArray(i)
                listOf(TurnMessage.user(pair.getString(0)),TurnMessage.model(pair.getString(1)))
            }
            val think=q.optInt("think")
            val chat=q.optBoolean("chat")||q.optBoolean("sample")
            val cfg=ConversationConfig(systemInstruction=Contents.of(q.getString("system")),initialMessages=messages,
                tools=tools,automaticToolCalling=false,
                samplerConfig=if(chat)SamplerConfig(topK=16,topP=0.8,temperature=0.55) else SamplerConfig(topK=1,topP=1.0,temperature=0.1),
                thinkingConfig=ThinkingConfig(enableThinking=think>0,thinkingTokenBudget=think),
                maxOutputToken=think+q.optInt("cap",112))
            requireNotNull(engine).createConversation(cfg).use{session->
                val streaming=q.optBoolean("stream")&&think==0&&tools.isEmpty()
                fun text(m:TurnMessage)=m.contents.contents.filterIsInstance<Content.Text>().joinToString(""){it.text}
                val answer=if(streaming)null else session.sendMessage(q.getString("prompt"))
                val raw=if(answer!=null)text(answer) else{
                    val ready=java.util.concurrent.CountDownLatch(1)
                    val buffer=StringBuilder()
                    var error:Throwable?=null
                    var at=0L
                    session.sendMessageAsync(q.getString("prompt"),object:MessageCallback{
                        override fun onMessage(message:TurnMessage){
                            buffer.append(text(message))
                            if(SystemClock.uptimeMillis()-at>100){
                                at=SystemClock.uptimeMillis()
                                runCatching{progress(buffer.toString().take(1800))}
                            }
                        }
                        override fun onDone(){ready.countDown()}
                        override fun onError(throwable:Throwable){error=throwable;ready.countDown()}
                    })
                    ready.await()
                    error?.let{throw it}
                    buffer.toString()
                }
                val plain=raw.substringAfterLast("</think>").trim()
                if(tools.isEmpty()&&plain.isEmpty())error("Sin texto")
                out.put("text",plain).put("tokens",runCatching{session.javaClass.getMethod("getTokenCount").invoke(session) as Int}.getOrDefault(0))
                if(tools.isNotEmpty()&&answer!=null){
                    val call=answer.toolCalls.singleOrNull()
                    val gson=com.google.gson.Gson()
                    out.put("calls",gson.toJson(answer.toolCalls))
                    if(call!=null&&catalog.has(call.name)&&gson.toJson(call.arguments)=="{}")out.put("selected",call.name)
                }
                runCatching{
                    val b=session.javaClass.getMethod("getBenchmarkInfo").invoke(session)
                    for((field,getter) in mapOf("ttftSec" to "getTimeToFirstTokenInSecond","tokensPerSec" to "getLastDecodeTokensPerSecond","inputTokens" to "getLastPrefillTokenCount","outputTokens" to "getLastDecodeTokenCount")){
                        val v=b.javaClass.getMethod(getter).invoke(b) as Number
                        if(v.toDouble().isFinite()&&v.toDouble()>0)out.put(field,v)
                    }
                }
            }
        }
        return out.put("workerCpuMs",android.os.Process.getElapsedCpuTime()-cpu)
            .put("workerMiB",Debug.getPss()/1024).put("workerMs",SystemClock.elapsedRealtime()-start)
    }
}

/** Called serially by LocalBrain's executor. The main looper only receives small IPC messages. */
internal class EngineLink(private val ctx:Context):ServiceConnection{
    private val events=LinkedBlockingQueue<String>()
    @Volatile private var remote:Messenger?=null
    private var bound=false
    override fun onServiceConnected(name:ComponentName,binder:IBinder){remote=Messenger(binder);events.offer("connected")}
    override fun onServiceDisconnected(name:ComponentName){remote=null;events.offer("lost")}
    override fun onBindingDied(name:ComponentName){onServiceDisconnected(name)}
    override fun onNullBinding(name:ComponentName){onServiceDisconnected(name)}
    private val replies=Messenger(Handler(Looper.getMainLooper()){m->if(m.what==3)events.offer("part:"+m.data.getString("partial").orEmpty()) else events.offer(m.data.getString("result")?:"lost");true})
    fun close(){
        if(bound){
            bound=false
            runCatching{ctx.unbindService(this)}
        }
        remote=null
    }
    fun call(q:JSONObject,limit:Long,alive:()->Boolean):JSONObject{
        val start=SystemClock.elapsedRealtime()
        var sentAt=0L
        fun receive():String{
            while(true){
                check(alive()){"Cancelado"}
                if(SystemClock.elapsedRealtime()-start>=limit)throw TimeoutException("Motor sin respuesta")
                if(sentAt>0L&&SystemClock.elapsedRealtime()-sentAt>=150L)throw ProbeCancelled()
                val event=events.poll(if(sentAt>0L)25L else 200L,TimeUnit.MILLISECONDS)?:continue
                if(event.startsWith("part:")){LocalBrain.partial=event.drop(5);continue}
                check(event!="lost"){"El motor se cerró"}
                return event
            }
        }
        try{
            if(!bound){
                bound=ctx.bindService(Intent(ctx,InferenceService::class.java),this,Context.BIND_AUTO_CREATE)
                check(bound&&receive()=="connected"){"No se pudo iniciar el motor"}
            }
            check(alive()){"Cancelado"}
            requireNotNull(remote).send(ParcelMessage.obtain().apply{
                what=1;replyTo=replies;data=Bundle().apply{putString("request",q.toString());putLong("limit",limit)}
            })
            if(q.optBoolean("cancelProbe"))sentAt=SystemClock.elapsedRealtime()
            val answer=JSONObject(receive())
            if(SystemClock.elapsedRealtime()-start>=limit)throw TimeoutException("Respuesta fuera de tiempo")
            if(answer.has("error"))throw MotorError(answer.getString("error"))
            return answer
        }catch(e:Exception){
            runCatching{remote?.send(ParcelMessage.obtain().apply{what=2})}
            close()
            throw e
        }
    }
}
internal class ProbeCancelled:Exception()
internal class MotorError(val kind:String):Exception(kind)
