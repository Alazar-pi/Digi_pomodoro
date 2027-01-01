package com.francorolhaiser.digi.phone.brain

import com.francorolhaiser.digi.phone.storage.StorageContract

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import com.google.ai.edge.litertlm.*
import com.francorolhaiser.digi.phone.memory.DigiMemory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The only owner of inference and genome/recipe writes. Never blocks Android's UI thread. */
internal object LocalBrain {
    private val worker=Executors.newSingleThreadScheduledExecutor()
    private val main=Handler(Looper.getMainLooper())
    private val busy=AtomicBoolean(false)
    private val generation=AtomicLong(0)
    private var engine:Engine?=null
    @Volatile private var cachedStore:BrainStore?=null
    @Volatile private var loadedPath=""
    private var lastUse=0L
    @Volatile var status="No model";private set
    @Volatile var instinct="Idle";private set
    @Volatile var phase="";private set
    @Volatile var progress=""
    @Volatile private var stopped=false
    private const val MAX_MODEL=6_000_000_000L
    const val MODEL_URL="https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/7fa1d78473894f7e736a21d920c3aa80f950c0db/gemma-4-E2B-it.litertlm"
    const val MODEL_SIZE=2583085056L

    private fun dir(c:Context)=File(c.filesDir,StorageContract.MODEL_DIRECTORY).apply{mkdirs()}
    private fun internalModel(c:Context)=File(dir(c),"model.litertlm")
    private fun model(c:Context):File = if(ModelDownload.selected(c))ModelDownload.externalModel(c)?.takeIf{it.length()==MODEL_SIZE}?:internalModel(c) else internalModel(c)
    @Volatile var downloadStatus="";private set
    fun storage(c:Context):String{
        val file=model(c)
        if(!hasModel(c))return "No model installed. App directory · "+dir(c).absolutePath
        return "Local model · "+file.absolutePath+"\nTamaño · "+file.length()/1000000+" MB · libres "+file.parentFile?.usableSpace?.div(1000000)+" MB"
    }
    fun modelLabel(c:Context)=if(!hasModel(c))"No model installed." else if(model(c)==internalModel(c))"Imported model · "+model(c).name else "Gemma 4 E2B · "+model(c).name
    @Volatile private var sessionNow:Conversation?=null
    @Volatile var partial=""
    @Volatile var pendingQuestion=""
    @Volatile var readyAt=0L
    @Volatile var since=0L;private set
    fun cancel(){
        if(!busy.get())return
        generation.incrementAndGet()
        if(Lab.running.get())Lab.cancel=true
        runCatching{sessionNow?.cancelProcess()}
        status="Cancelling…"
    }
    private val timer=java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    private fun send(runtime:Engine,cfg:ConversationConfig,prompt:String,token:Long):Pair<String,Int>{
        return runtime.createConversation(cfg).use{session->
            sessionNow=session
            val expired=java.util.concurrent.atomic.AtomicBoolean(false)
            val alarm=timer.schedule({
                synchronized(expired){
                    if(sessionNow===session){
                        expired.set(true)
                        runCatching{session.cancelProcess()}
                    }
                }
                Unit
            },90L,java.util.concurrent.TimeUnit.SECONDS)
            try{
                check(active(token)){"Cancelled"}
                val answer=session.sendMessage(prompt).contents.contents.filterIsInstance<Content.Text>().joinToString(""){it.text}.trim()
                check(active(token)&&answer.isNotBlank()){"Empty response or cancelled"}
                val count=runCatching{session.javaClass.getMethod("getTokenCount").invoke(session) as Int}.getOrDefault(0)
                answer.take(4000) to count
            }finally{
                alarm.cancel(false)
                synchronized(expired){sessionNow=null}
                if(expired.get())throw java.util.concurrent.TimeoutException("Timeout after 90 seconds")
            }
        }
    }
    fun loaded(c:Context)=loadedPath.isNotEmpty()&&loadedPath==model(c).absolutePath
    fun downloading(c:Context)=ModelDownload.id(c)>0||with(LibraryModels){ModelDownload.running(c)}
    fun hasModel(c:Context)=model(c).isFile&&model(c).length()>1024
    fun modelSize(c:Context)=model(c).takeIf{it.isFile}?.length()?:0L
    fun isBusy()=busy.get()
    @Synchronized fun store(c:Context):BrainStore = cachedStore?:BrainStore(c.applicationContext).also{it.flag("learning",false,true);it.flag("gpu",it.flag("gpu",android.os.Build.MODEL.uppercase().contains("X6853")),true);cachedStore=it}
    private fun started(s:BrainStore):Long{
        val time=s.long("needs_since")
        if(time>0)return time
        return System.currentTimeMillis().also{s.putLong("needs_since",it)}
    }
    fun needs(c:Context,low:Boolean=false):Needs{
        val s=store(c);val start=started(s)
        val now=System.currentTimeMillis()
        val night=hour() in 0..5
        val asleep=RestCycle.running
        val levels=Needs.levels(now,s.long("last_contact").takeIf{it>0}?:start,
            s.long("last_experiment").takeIf{it>0}?:start-4*Needs.MINUTE,
            s.long("rested_at").takeIf{it>0}?:start,s.number("wake_turns"),
            (low||night)&&s.text("sleep_day")!=today(),asleep)
        return if(!asleep&&s.loadPercent()>=90)levels.copy(rest=maxOf(levels.rest,90)) else levels
    }
    private fun contact(s:BrainStore){
        s.putLong("last_contact",System.currentTimeMillis())
        s.number("wake_turns",s.number("wake_turns")+1,true)
        s.number("social_wait",0,true)
    }
    private fun settleMemory(ctx:Context,s:BrainStore,token:Long){
        val fresh=s.rows("memory_pending",128).isNotEmpty()
        val selected=s.important().take(5)
        val summary=Recall.summary(selected)
        check(active(token)){"Rest cancelled"}
        s.consolidateMemory(summary,chosen=selected)
        if(fresh&&summary.isNotBlank())s.diary("Sleep extract",summary)
        s.compact();s.put("sleep_day",today());s.put("invite","")
        unload()
    }
    fun enable(c:Context,v:Boolean){store(c).flag("enabled",v,true);if(v){stopped=false}else stop()}
    fun social(c:Context,v:Boolean){store(c).flag("social",v,true);if(!v)store(c).put("invite","")}
    fun stop(){stopped=true;generation.incrementAndGet();worker.execute{unload();status="Paused";instinct="Idle";phase=""}}
    fun start(){stopped=false}
    fun releaseIdle(){worker.execute{if(!busy.get()&&System.currentTimeMillis()-lastUse>60_000)unload()}}
    @Volatile var lastWorker=""
        private set
    private var link:EngineLink?=null
    private fun remote(ctx:Context,q:JSONObject,token:Long,limit:Long,lab:Boolean=false):JSONObject{
        if(engine!=null)unload()
        val client=link?:EngineLink(ctx.applicationContext).also{link=it}
        val path=model(ctx).absolutePath
        val lock=if(lab)null else runCatching{ctx.getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"Digi:reply").apply{acquire(limit+5000)}}.getOrNull()
        try{
            return client.call(q.put("path",path),limit){active(token)&&(!lab|| !Lab.cancel)}.also{
                if(it.has("workerMiB"))lastWorker="Gemma · last call · "+it.optLong("workerMiB")+" MiB · CPU "+it.optLong("workerCpuMs")+" ms"
                loadedPath=if(q.optBoolean("reset"))"" else path
            }
        }catch(e:Exception){link=null;loadedPath="";throw e}finally{if(lock?.isHeld==true)runCatching{lock.release()}}
    }
    private fun personal(ctx:Context,token:Long,q:JSONObject):JSONObject{
        val s=store(ctx)
        val gpu=s.flag("gpu")
        val limit=if(q.optInt("think")>0)150000L else 60000L
        return try{remote(ctx,q.put("gpu",gpu),token,limit)}
        catch(e:Exception){
            if(!active(token)||e.message=="context")throw e
            partial="";q.put("stream",false)
            status="Retrying with CPU"
            remote(ctx,q.put("gpu",false),token,limit).also{s.flag("gpu",false,true)}
        }
    }
    private fun unload(){
        link?.close();link=null
        runCatching{engine?.close()};engine=null;loadedPath=""
    }
    private fun submit(block:(Long)->Unit,done:((String?)->Unit)?=null):Boolean{
        if(!busy.compareAndSet(false,true))return false
        since=SystemClock.elapsedRealtime()
        val token=generation.get()
        worker.execute{
            var failure:String?=null
            try{block(token)}catch(e:Exception){
                failure=(e.message?:e.javaClass.simpleName).take(200)
                status="Error: $failure";unload()
            }catch(e:OutOfMemoryError){
                failure="Low memory. Try CPU or a smaller model.";status=failure;unload()
            }catch(e:LinkageError){
                failure="Unsupported engine · "+(e.message?:e.javaClass.simpleName).take(150)
                status=failure;unload()
            }finally{
                lastUse=System.currentTimeMillis();busy.set(false)
                val completed=failure
                if(done!=null)main.post{done(completed)}
                worker.schedule({if(!busy.get()&&System.currentTimeMillis()-lastUse>=60_000)unload()},65,TimeUnit.SECONDS)
            }
        }
        return true
    }
    private fun active(token:Long)=generation.get()==token
    @Volatile var qStatus="";private set
    private val qChecking=AtomicBoolean(false)
    private val downloader=Executors.newSingleThreadExecutor()
    fun fetchQwen(c:Context){
        val ctx=c.applicationContext
        downloader.execute{qStatus=runCatching{if(!Qwen.ready(ctx))Qwen.start(ctx);Qwen.message(ctx)}.getOrElse{it.message?:"Download failed"}}
    }
    private fun refreshQwen(c:Context){
        if(Qwen.id(c)<=0||!qChecking.compareAndSet(false,true))return
        downloader.execute{
            try{
                val snap=Qwen.snapshot(c)?:return@execute
                qStatus=Qwen.describe(snap)
                when(snap.state){
                    android.app.DownloadManager.STATUS_SUCCESSFUL->try{
                        if(Qwen.finish(c,snap){true})qStatus=Qwen.message(c)
                    }catch(e:Exception){Qwen.fail(c,snap,e.message?:"Integrity check failed");qStatus=Qwen.message(c)}
                    android.app.DownloadManager.STATUS_FAILED,-1->Qwen.fail(c,snap,qStatus)
                }
            }catch(e:Exception){qStatus=e.message?:"Download error"}finally{qChecking.set(false)}
        }
    }
    fun cancelQwen(c:Context){Qwen.cancel(c);qStatus=Qwen.message(c)}
    @Volatile var trainStatus="";private set
    private val trainChecking=AtomicBoolean(false)
    fun fetchTrainWeights(c:Context){
        val ctx=c.applicationContext
        downloader.execute{trainStatus=runCatching{if(!TrainWeights.ready(ctx))TrainWeights.start(ctx);TrainWeights.message(ctx)}.getOrElse{it.message?:"Download failed"}}
    }
    private fun refreshTrainWeights(c:Context){
        if(TrainWeights.id(c)<=0||!trainChecking.compareAndSet(false,true))return
        downloader.execute{
            try{
                val snap=TrainWeights.snapshot(c)?:return@execute
                trainStatus=TrainWeights.describe(snap)
                when(snap.state){
                    android.app.DownloadManager.STATUS_SUCCESSFUL->try{
                        if(TrainWeights.finish(c,snap){true})trainStatus=TrainWeights.message(c)
                    }catch(e:Exception){TrainWeights.fail(c,snap,e.message?:"Integrity check failed");trainStatus=TrainWeights.message(c)}
                    android.app.DownloadManager.STATUS_FAILED,-1->TrainWeights.fail(c,snap,trainStatus)
                }
            }catch(e:Exception){trainStatus=e.message?:"Download error"}finally{trainChecking.set(false)}
        }
    }
    fun cancelTrainWeights(c:Context){TrainWeights.cancel(c);trainStatus=TrainWeights.message(c)}
    fun practice(c:Context,qwen:Boolean,done:(String?)->Unit):Boolean{
        val ctx=c.applicationContext
        return submit({token->runPractice(ctx,store(ctx),token,qwen)},done)
    }
    private fun runPractice(ctx:Context,s:BrainStore,token:Long,qwen:Boolean){
        require(if(qwen)Qwen.ready(ctx) else hasModel(ctx)){"Install a model first"}
        instinct=Instinct.EXPLORACION.name;phase="Testing tools"
        val who=if(qwen)"Qwen3" else "Main"
        val index=s.number("practice_"+who)%ToolPractice.tasks.size
        val (goal,expected)=ToolPractice.tasks[index]
        val task=ToolPractice(expected)
        val tools=AgentTools(ctx,s)
        val history=mutableListOf<String>()
        var native=!qwen
        fun publish(state:String){
            s.put("work","$who · $state\nObjetivo: $goal\nPlan: ${task.step}/${expected.size} pasos · ${task.attempts}/${task.limit} intentos\n"+history.joinToString("\n"))
        }
        publish("Running")
        try{
            while(task.running){
                check(active(token)){"Cancelled"}
                val request="Choose one tool"+history.takeLast(3).joinToString("\n")
                var source=who;var id=""
                var args=JSONObject()
                var valid=false
                val observation=try{
                    if(native){
                        try{
                            val runtime=runtime(ctx,model(ctx))
                            val cfg=ConversationConfig(systemInstruction=Contents.of("Select one tool"),
                                tools=tools.nativeTools(),automaticToolCalling=false,
                                thinkingConfig=ThinkingConfig(enableThinking=true,thinkingTokenBudget=256),maxOutputToken=512)
                            val call=runtime.createConversation(cfg).use{it.sendMessage(request).toolCalls.singleOrNull()}
                                ?:error("Expected a call")
                            id=call.name
                            args=JSONObject(com.google.gson.Gson().toJson(call.arguments))
                        }catch(e:Exception){native=false;throw IllegalStateException("Native call failed"+e.message?.take(100))}
                    }else{
                        val raw=infer(ctx,request+"\n"+tools.catalog()+"\nDevuelve solo JSON con herramienta y argumentos, por ejemplo {\"herramienta\":\"estado\",\"argumentos\":{}}. /no_think",token,256,qwen,Mode.AGENT)
                        val call=json(raw.substringAfterLast("</think>").trim())
                        id=call.getString("herramienta");args=call.getJSONObject("argumentos")
                    }
                    check(active(token)){"Cancelled"}
                    val value=tools.execute(id,args)
                    valid=id!="recuerdos"||args.optString("consulta").lowercase().contains("explora")
                    "Result · $value"
                }catch(e:Exception){"Error: "+(e.message?:"acción inválida").take(180)}
                check(active(token)){"Cancelled"}
                val accepted=task.accept(id,valid)
                history.add("${task.attempts}. $source $id · "+(if(accepted)"confirmado" else "corrige el paso pendiente")+" · $observation")
                publish("Running")
            }
            val outcome=if(task.complete)"Passed" else "Incomplete"
            s.number("practice_"+who,s.number("practice_"+who)+1,true)
            s.diary("Tools","$who · $goal · $outcome · ${task.attempts} intentos")
            publish(outcome);phase="Record";status=outcome
        }catch(e:Exception){publish("Interrupted");throw e}
    }
    private enum class Mode(val instruction:String){
        CHAT("Talk to the user in natural English."),
        AGENT("Choose authorized actions only."),
        REFLECT("Distinguish facts from interpretations."),
        REST("Consolidate real events only.")
    }
    private fun runtime(c:Context,file:File,gpu:Boolean=store(c).flag("gpu"),window:Int=2048):Engine{
        if(engine==null||loadedPath!=file.absolutePath){
            unload();status="Loading local model…"
            val backend=if(gpu)Backend.GPU() else Backend.CPU()
            val newEngine=Engine(EngineConfig(modelPath=file.absolutePath,backend=backend,maxNumTokens=window,cacheDir=c.cacheDir.path))
            val start=SystemClock.elapsedRealtime();val up=SystemClock.uptimeMillis()
            try{newEngine.initialize()}catch(e:Throwable){runCatching{newEngine.close()};throw e}
            Metrics.record(c,"load",start,up)
            engine=newEngine;loadedPath=file.absolutePath
        }
        return requireNotNull(engine)
    }
    private fun infer(c:Context,prompt:String,token:Long,cap:Int=256,qwen:Boolean=false,mode:Mode=Mode.AGENT):String{
        check(active(token)){"Cancelled"}
        val file=if(qwen)requireNotNull(Qwen.externalModel(c)) else model(c)
        check(file.isFile){"Model unavailable"}
        if(!qwen){
            val start=SystemClock.elapsedRealtime();val up=SystemClock.uptimeMillis()
            return try{personal(c,token,JSONObject().put("prompt",prompt).put("system",DigiPrompts.BASE+" "+mode.instruction)
                .put("cap",cap).put("chat",mode==Mode.CHAT)).getString("text").take(4000)}
                finally{Metrics.record(c,mode.name,start,up)}
        }
        runtime(c,file)
        check(active(token)){"Cancelled"}
        status="Local inference"
        val config=ConversationConfig(systemInstruction=Contents.of(if(mode==Mode.CHAT)
            "You are an English-speaking digital companion. Reply directly and do not simulate actions."
            else DigiPrompts.BASE+" "+mode.instruction),
            samplerConfig=SamplerConfig(topK=16,topP=0.8,temperature=if(mode==Mode.CHAT)0.55 else 0.2),
            thinkingConfig=ThinkingConfig(enableThinking=false,thinkingTokenBudget=0),
            maxOutputToken=cap)
        val start=SystemClock.elapsedRealtime();val up=SystemClock.uptimeMillis()
        val result=try{send(requireNotNull(engine),config,prompt,token).first}finally{Metrics.record(c,mode.name,start,up)}
        check(active(token)){"Cancelled"}
        check(result.isNotBlank()){"Empty model response"}
        status="Ready"
        return result.take(4000)
    }
    private fun json(raw:String):JSONObject{
        val s=raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        require(s.startsWith("{")&&s.endsWith("}")){"Invalid reply"}
        return JSONObject(s)
    }
    private fun today()=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date())
    private fun hour()=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    private fun exportSkills(s:BrainStore)=s.recipes().joinToString("; "){it.id}.ifBlank{"ninguna"}
    private fun memory(s:BrainStore)=s.rows("diary",5).joinToString("\n"){it.optString("kind")+": "+it.optString("text")}.take(1800)
    fun import(c:Context,uri:Uri,done:(String?)->Unit):Boolean{
        val ctx=c.applicationContext
        if(downloading(ctx))return false
        return submit({token ->
            unload();status="Importing file…"
            val size=ctx.contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length}?:-1L
            val stream=ctx.contentResolver.openInputStream(uri)?:error("Could not open file")
            stream.use{copyModel(ctx,it,size,token)}
            ModelDownload.selectInternal(ctx);store(ctx).put("model_name","Model imported");status="Imported · pending verification"
        },done)
    }
    fun download(c:Context,done:(String?)->Unit):Boolean{
        val ctx=c.applicationContext
        return submit({_->ModelDownload.start(ctx);downloadStatus=ModelDownload.message(ctx)},done)
    }
    fun cancelDownload(c:Context):Boolean{
        val ctx=c.applicationContext
        val result=ModelDownload.cancel(ctx)
        downloadStatus=ModelDownload.message(ctx)
        return result
    }
    fun refreshDownload(c:Context){
        val ctx=c.applicationContext
        refreshQwen(ctx)
        refreshTrainWeights(ctx)
        if(ModelDownload.id(ctx)<=0){
            downloadStatus=with(LibraryModels){if(ModelDownload.running(ctx))ModelDownload.state(ctx) else ModelDownload.message(ctx)}
            return
        }
        if(busy.get())return
        submit({token->
            val snapshot=ModelDownload.snapshot(ctx)?:return@submit
            downloadStatus=ModelDownload.describe(snapshot)
            when(snapshot.state){
                android.app.DownloadManager.STATUS_SUCCESSFUL->{
                    unload()
                    try{
                        if(ModelDownload.finish(ctx,snapshot){active(token)}){
                            store(ctx).put("model_name","Gemma 4 E2B IT")
                            status="Gemma verified"
                        }
                    }catch(e:Exception){
                        ModelDownload.fail(ctx,snapshot,"Model verification failed"+(e.message?:"desconocido"))
                    }
                    downloadStatus=ModelDownload.message(ctx)
                }
                android.app.DownloadManager.STATUS_FAILED,-1->{
                    ModelDownload.fail(ctx,snapshot,downloadStatus);downloadStatus=ModelDownload.message(ctx)
                }
            }
        })
    }
    private fun copyModel(ctx:Context,input:InputStream,expected:Long,token:Long){
        require(expected<=MAX_MODEL){"Model too large"}
        if(expected>0)require(dir(ctx).usableSpace>expected+100_000_000L){"Not enough space"}
        val part=File(dir(ctx),"model.partial");var count=0L
        try{
            part.outputStream().buffered().use{out->
                val buf=ByteArray(256*1024);var last=0L
                while(true){
                    check(active(token)){"Transfer cancelled"}
                    val n=input.read(buf);if(n<0)break
                    count+=n;require(count<=MAX_MODEL){"File too large"}
                    out.write(buf,0,n)
                    if(count-last>8_000_000L){progress="${count/1_000_000} MB"+if(expected>0)" / ${expected/1_000_000} MB" else "";last=count}
                }
            }
            require(count>1024&&(expected<=0||count==expected)){"File truncated or size mismatch"}
            check(active(token)){"Transfer cancelled"}
            // Atomic same-directory rename retains the old model on failed transfer.
            android.system.Os.rename(part.absolutePath,internalModel(ctx).absolutePath)
        }finally{part.delete();progress=""}
    }
    fun changeBackend(c:Context,gpu:Boolean):Boolean{
        if(busy.get())return false
        store(c).flag("gpu",gpu,true);worker.execute{unload()};return true
    }
    fun sleeping(c:Context)=RestCycle.running
    fun presence(c:Context):com.francorolhaiser.digi.phone.Signal{
        val normal=com.francorolhaiser.digi.phone.signal(sleeping(c),isBusy(),instinct,phase,store(c).text("invite").isNotBlank(),hasModel(c))
        if(normal!=com.francorolhaiser.digi.phone.Signal.READY)return normal
        return when(store(c).loadPercent()){
            in 90..100->com.francorolhaiser.digi.phone.Signal.FULL
            in 75..89->com.francorolhaiser.digi.phone.Signal.TIRED
            else->normal
        }
    }
    private fun conversation(ctx:Context,token:Long,req:Request):Pair<String,Int>{
        check(active(token))
        val deep=store(ctx).flag("deep")||Recall.deep(req.input)
        partial=""
        val history=JSONArray()
        for(turn in (if(deep)req.history.takeLast(1) else req.history))history.put(JSONArray(listOf(turn.question,turn.answer)))
        val q=JSONObject().put("history",history).put("prompt",req.input).put("system",req.system)
            .put("chat",true).put("cap",ConversationPlan.output).put("think",if(deep)512 else 0).put("stream",!deep&&!Lab.running.get())
        val start=SystemClock.elapsedRealtime();val up=SystemClock.uptimeMillis()
        var count=0
        return try{
            val result=personal(ctx,token,q)
            count=result.optInt("tokens")
            result.getString("text") to count
        }finally{if(!Lab.running.get())Metrics.record(ctx,"chat",start,up,count)}
    }
    fun ready85(c:Context)=ModelDownload.selected(c)&&model(c).length()==MODEL_SIZE&&!downloading(c)
    fun study(c:Context,resume:Boolean,notify:()->Unit,done:(String?)->Unit):Boolean{
        val ctx=c.applicationContext
        if(!ready85(ctx))return false
        return submit({token->
            instinct="Lab";phase="Experiments"
            try{
                var gpu=false
                var window=2048
                Run85.run(ctx,resume,{active(token)&& !Lab.cancel},notify,{
                    if(link!=null&&active(token)&& !Lab.cancel)runCatching{remote(ctx,JSONObject().put("reset",true),token,15000L,true)}
                    Unit
                },{useGpu,size->
                    gpu=useGpu;window=size
                    remote(ctx,JSONObject().put("gpu",gpu).put("window",window),token,90000L,true)
                    Unit
                }){prompt,native,think,trace->
                    val q=JSONObject().put("prompt",prompt).put("system",trace.optString("system","Follow this synthetic test in English. Give only the requested answer.")).put("chat",trace.optBoolean("chat")).put("history",trace.optJSONArray("history")?:JSONArray()).put("cap",trace.optInt("cap",112)).put("think",think).put("gpu",gpu).put("window",window)
                    val time=SystemClock.elapsedRealtime()
                    try{
                        val result=remote(ctx,q,token,if(think>0||prompt.length>4000)150000L else if(trace.optBoolean("soak"))30000L else 60000L,true)
                        result.keys().forEach{id->trace.put(id,result.get(id))}
                        if(native)result.optString("selected") else result.getString("text")
                    }catch(e:ProbeCancelled){
                        trace.put("interrupted",true)
                        SystemClock.sleep(750L)
                        ""
                    }catch(e:MotorError){trace.put("error",e.kind);throw e}
                    finally{trace.put("ms",SystemClock.elapsedRealtime()-time)}
                }
                status=Lab.label
            }finally{unload();instinct="Idle";phase=""}
        },done)
    }
    fun lab(ctx:Context,notify:()->Unit,done:(String?)->Unit):Boolean{
        if(!hasModel(ctx))return false
        return submit({token->
            instinct="Lab";phase="Evaluate";status="Local evaluation"
            try{
                Trials.run(ctx,{active(token)},notify,{conversation(ctx,token,it)},
                    {unload()})
            }finally{unload();instinct="Idle";phase="";status="Evaluación finalizada"}
        },done)
    }
    private fun compactChat(s:BrainStore,token:Long){
        check(active(token))
        status="Organizing memories"
        s.shorten(s.extract())
    }
    fun chat(c:Context,text:String,done:(String)->Unit):Boolean{
        val ctx=c.applicationContext;val s=store(ctx);val message=text.trim().take(500)
        if(message.isEmpty())return false
        Usage.hit(ctx,"Chat started")
        var reply=""
        return submit({token ->
            pendingQuestion=message;partial="";readyAt=0L;status="Checking actions";instinct="SOCIABILIDAD";phase="Chatting"
            val greeting=s.text("invite").takeIf{it in Needs.greetings}
            val name=DigiMemory.identity(ctx).name
            val user=s.text("user_name")
            var count=0
            val hub=AgentHub(ctx,s)
            var slept=false
            val requestText=message.removePrefix("$name,").trim()
            val command=Commitments.command(s,requestText)
            val action=if(command!=null)null else hub.run(message,name,{active(token)},{status=it;phase=it},{
                val menu=JSONObject().put("none","No applicable query")
                Guide.readOnly.forEach{id->menu.put(id,Guide.descriptions.getValue(id))}
                personal(ctx,token,JSONObject().put("prompt",it).put("tools",menu).put("cap",64)
                    .put("system","Select a single read-only function without arguments or none.")).optString("selected")
            },{
                rest(ctx,s,token);slept=true
            })
            val handled=command ?: action ?: Commitments.match(s,message)
            if(handled!=null){
                check(active(token))
                if(!slept){contact(s)}
                Social.event(s,"action")
                if(slept||action==null)s.visiblePair(message,name,handled)
                else {s.chat("Tú",message);s.chat(name,handled);s.meter(0)}
                s.put("invite","");reply=handled
                status=if(slept)"Awake" else "Ready";phase=""
                return@submit
            }
            if(hasModel(ctx)&&(s.loadPercent()>=95||s.working().size>=60))compactChat(s,token)
            if(!hasModel(ctx)&&!Dialogue.identity(message)){
                reply="Install Gemma in System to chat. I can still handle local commands such as “Move left”."
                s.chat("Tú",message);s.chat(name,reply);status="No model";phase="";return@submit
            }
            if(!hasModel(ctx)){
                reply="My name is $name. I am your digital companion."
            }else{
                status="Retrieving memories"
                val recalled=s.recall(message,true)
                fun request(history:List<Turn> = s.turns())=ConversationPlan.simple(name,user,message,history,
                    recalled,listOfNotNull(hub.feel()+" "+hub.life()+" I can change widget settings, read and write my notes, remember facts and sleep. Last action: "+s.text("action_result","none"),greeting?.let{"Recent invitation: "+it}).joinToString("\n"),pairs=if(s.flag("deep")||Recall.deep(message))1 else 4)
                var req=request()
                status=if(s.flag("deep")||Recall.deep(message))"Thinking deeply" else "Thinking"
                val result=try{conversation(ctx,token,req)}catch(e:Exception){
                    if(!active(token)||!Regex("context|token|length|sequence|too long",RegexOption.IGNORE_CASE).containsMatchIn(e.message.orEmpty()))throw e
                    unload()
                    if(s.working().isNotEmpty())compactChat(s,token)
                    req=request(emptyList())
                    conversation(ctx,token,req)
                }
                reply=result.first;count=result.second
                if(Dialogue.reject(message,reply)){
                    val retry=request(emptyList())
                    reply=conversation(ctx,token,retry.copy(system=retry.system+" Answer the question directly without a greeting.")).first
                    count=0
                    if(Dialogue.reject(message,reply))reply=Dialogue.fallback(message)
                }
            }
            check(active(token))
            Social.event(s,"chat")
            s.observeUser(message)
            if(greeting!=null)s.chat(name,greeting)
            s.chat("Tú",message);s.chat(name,reply);contact(s);s.meter(count)
            if(s.loadPercent()>=95||s.working().size>=60)compactChat(s,token)
            status="Ready"
            if(s.text("invite").isNotBlank()){s.put("invite","");s.number("social_completed",s.number("social_completed")+1,true);s.diary("Actividad compartida","Conversación iniciada por el usuario tras una invitación.")}
            s.number("social_wait",0,true)
        },{err->
            partial="";pendingQuestion=""
            if(err==null){
                readyAt=System.currentTimeMillis()
                run{
                    val now=System.currentTimeMillis()
                    if(now-s.long("conversation_at")>=15*Needs.MINUTE)s.number("conversations",s.number("conversations")+1,true)
                    s.putLong("conversation_at",now)
                }
            }
            Usage.hit(ctx,when{err==null->"Chat completed";err.contains("ancel")->"Chat cancelled";else->"Chat error"});done(if(err!=null)"Could not reply · $err" else reply)})
    }
    fun resolveInvitation(c:Context,accepted:Boolean):Boolean{
        val ctx=c.applicationContext;val s=store(ctx);val invite=s.text("invite")
        if(invite.isBlank()||busy.get()||(accepted&&!hasModel(ctx)))return false
        if(accepted)Social.event(s,"accept") else Social.outcome(s,false)
        s.put("invite","");s.diary("Sociabilidad",if(accepted)"El usuario aceptó una iniciativa." else "El usuario pospuso o rechazó una iniciativa.")
        s.number("social_wait",0,true)
        if(accepted){
            contact(s)
            if(invite in Needs.greetings){
                s.chat(DigiMemory.identity(ctx).name,invite)
                s.meter(0);return true
            }
            s.chat("Tú","Accepted · $invite")
            return submit({token->
                instinct=Instinct.SOCIABILIDAD.name;phase="Chatting"
                val response=infer(ctx,DigiPrompts.SOCIAL_EVALUATE+" El usuario aceptó. Participa con una respuesta breve al siguiente tema: "+invite,token,180)
                s.chat(DigiMemory.identity(ctx).name,response);s.diary("Actividad compartida",response);s.number("social_completed",s.number("social_completed")+1,true)
            })
        }
        return true
    }
    fun tick(c:Context,screen:Boolean,battery:Int?,charging:Boolean?,force:Boolean=false):Boolean{
        val ctx=c.applicationContext;val s=store(ctx)
        if(!s.flag("enabled")||stopped||busy.get())return false
        val now=System.currentTimeMillis()
        Social.expire(s)
        if(s.text("invite").isNotBlank()&&now-s.long("invite_at")>15*Needs.MINUTE){
            s.put("invite","");s.diary("Sociabilidad","Invitación vencida sin respuesta.")
        }
        if(RestCycle.running)return false
        if(!force&&now-s.long("last_tick")<180_000)return false
        val pm=ctx.getSystemService(android.os.PowerManager::class.java)
        val bg=s.flag("background",true)&&com.francorolhaiser.digi.phone.FloatingDigiService.running&&!pm.isPowerSaveMode&&((battery?:0)>15||charging==true)
        val bgSafe=bg&&(android.os.Build.VERSION.SDK_INT<29||pm.currentThermalStatus<android.os.PowerManager.THERMAL_STATUS_SEVERE)
        val low=battery!=null&&battery<=15&&charging!=true
        val quiet=hour() in 0..5||low
        val levels=needs(ctx,low)
        val allowChat=now>=s.long("quiet_until")&&screen&&!quiet&&s.flag("social")&&hasModel(ctx)&&s.text("invite").isBlank()&&
            Social.allowed(s,now)
        val allowExplore=false
        val d=levels.choose(allowChat,allowExplore,screen||bgSafe||quiet,force)?:return false
        val accepted=submit({token->
            s.putLong("last_tick",now);instinct=d.name;phase="Observing"
            when(d){
                Instinct.EXPLORACION -> return@submit
                Instinct.SOCIABILIDAD -> {
                    phase="Inviting"
                    val ix=s.number("greeting_index")
                    val invite=Needs.greeting(ix)
                    check(active(token)&&s.flag("social")&&s.flag("enabled")){"Cancelled"}
                    s.number("greeting_index",ix+1,true)
                    s.putLong("invite_at",now);s.put("invite",invite)
                    s.diary("Sociabilidad","Pending invitation · "+invite.take(160));s.number("social_wait",0,true);phase="Waiting"
                }
                Instinct.CONSERVACION -> {Usage.hit(ctx,if(force)"Manual cycle" else "Automatic rest");rest(ctx,s,token)}
            }
        })
        return accepted
    }

    fun rollbackLearning(c:Context):Boolean{
        if(busy.get())return false
        return AndroidLearning.rollback(store(c))
    }
    fun manualSleep(c:Context,done:(String?)->Unit):Boolean{
        val ctx=c.applicationContext;val s=store(ctx)
        if(busy.get())return false
        return submit({token->rest(ctx,s,token)},done)
    }
    private fun rest(ctx:Context,s:BrainStore,token:Long){
        instinct=Instinct.CONSERVACION.name;phase="Saving";status="Saving memories…"
        try{
            RestCycle.run({
                settleMemory(ctx,s,token);Usage.hit(ctx,"Rest complete")
                s.diary("Conservación","Saved memories and cleared active context.")
            },{
                check(active(token)){"Rest cancelled"}
            })
            status="Awake · memories saved"
        }finally{instinct="Idle";phase=""}
    }
    private fun explore(ctx:Context,s:BrainStore,token:Long){
        // One bounded experiment per activation. Persist selection/failure to resume across activations.
        val catalog=RecipeLab.challenges.joinToString("\n"){it.id+": "+it.description}
        val previous=s.text("goal")
        phase="Inviting"
        val goal=if(previous in RecipeLab.challenges.map{it.id})previous else {
            val data=json(infer(ctx,DigiPrompts.EXPLORE+" "+DigiPrompts.OBSERVE+" "+DigiPrompts.PROPOSE+"\nRetos:\n$catalog\nCapacidades: ${RecipeLab.operations}\nAdquiridas: ${exportSkills(s)}\nDevuelve JSON {\"reto\":\"id\"}.",token,128))
            data.optString("reto").also{require(RecipeLab.challenges.any{ch->ch.id==it}){"Reto no permitido"};s.put("goal",it)}
        }
        val challenge=RecipeLab.challenges.first{it.id==goal}
        phase="Experimentar"
        val feedback=s.text("feedback").take(700)
        val old=s.recipes().firstOrNull{it.challenge==goal}
        val recipe=run{
        val raw=infer(ctx,DigiPrompts.EXPERIMENT+"\n"+DigiPrompts.EVALUATE+"\nReto: ${challenge.description}\nOperaciones, en orden de aplicación sobre una lista: trim, lower, nonempty, distinct, sort, reverse. Ejemplo entrada ${challenge.trials.first().input}, salida ${challenge.trials.first().expected}.\nHabilidad previa: ${old?.steps?:emptyList<String>()}. Resultado previo: $feedback. Si existe habilidad intenta usar menos operaciones. Devuelve JSON exacto {\"pasos\":[\"trim\",\"distinct\"]}, 1 a 6 operaciones.",token,180)
        val array=json(raw).optJSONArray("pasos")?:error("Faltan pasos")
        Recipe(goal,(0 until array.length()).map{array.optString(it)})
        }
        phase="Evaluate"
        val evidence=RecipeLab.verify(recipe);check(active(token)){"Experimento cancelado"}
        s.put("feedback",evidence.detail);s.number("attempts",s.number("attempts")+1,true)
        s.diary("Exploración verificada","Gemma"+" · $goal: ${recipe.steps}; ${evidence.passed}/${evidence.total} casos. ${evidence.detail}")
        if(evidence.accepted){
            phase="Saving"
            if(s.saveRecipe(recipe)){
                s.diary("Habilidad desbloqueada","${recipe.id} · ${evidence.passed}/${evidence.total} pruebas externas aprobadas.")
                s.number("unlocks",s.number("unlocks")+1,true)
            }else s.diary("Exploración","La receta funciona, pero no mejora la habilidad guardada.")
            s.put("goal","");s.put("feedback","");s.number("attempts",0,true)
        }else if(s.number("attempts")>=3){s.put("goal","");s.put("feedback","");s.number("attempts",0,true)}
        phase="Record"
        if(evidence.accepted&&active(token)&&hasModel(ctx)){
            val reflection=infer(ctx,DigiPrompts.CONSOLIDATE+" "+DigiPrompts.REFLECT+" Resultado verificado: "+evidence.detail+"; habilidad: "+recipe.id,token,96,mode=Mode.REFLECT)
            s.diary("Monólogo",reflection)
        }
    }
}
