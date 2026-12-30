package com.francorolhaiser.digi.phone.brain

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.*
import com.francorolhaiser.digi.phone.PhoneActivity
import com.francorolhaiser.digi.phone.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal object Lab {
    @Volatile var mode="classic"
    @Volatile var total=LabPlan.total
    val running=AtomicBoolean(false)
    @Volatile var cancel=false
    @Volatile var label=""
    @Volatile var count=0
    fun file(c:Context)=File(c.filesDir,"digi-lab.json")
    fun restore(c:Context){
        if(!running.get()&&label.isEmpty()&&file(c).exists())runCatching{
            val saved=JSONObject(file(c).readText())
            total=saved.optInt("total",57)
            count=saved.getJSONArray("turns").length()
            label=if(saved.optString("status")=="running")"Interrumpido · resultados parciales" else saved.getString("summary")
        }
    }
    fun evaluate(c:Context,modelBytes:Long,gpu:Boolean,alive:()->Boolean,notify:()->Unit,generate:(Request)->Pair<String,Int>){
        val rows=JSONArray()
        val result=JSONObject().put("version","0.7.5").put("modelBytes",modelBytes).put("backend",if(gpu)"GPU" else "CPU")
            .put("started",System.currentTimeMillis()).put("temperature",0.55).put("topK",16).put("topP",0.8)
            .put("maxOutput",ConversationPlan.output).put("window",2048).put("total",LabPlan.total).put("turns",rows)
            .put("protocol","A mínimo sin historial · B identidad e historial · C prompt 0.7.3 con datos simulados. Sin reglas de respuesta. Latencia incluye creación de conversación. Coincidencias heurísticas.")
        val summaries=mutableListOf<String>()
        var state="running"
        fun save(){
            result.put("status",state).put("summary",label)
            val temp=File(c.filesDir,"lab.tmp")
            temp.writeText(result.toString(2))
            check(temp.renameTo(file(c))){"Error al guardar la evaluación"}
        }
        try{
            for(s in listOf("A","B","C")){
                var errors=0;var duplicates=0;var ms=0L;var ok=0;var graded=0;var success=0
                val seen=mutableSetOf<String>()
                for((b,block) in LabPlan.blocks.withIndex()){
                    val h=mutableListOf<Turn>()
                    for((i,q) in block.second.withIndex()){
                        if(cancel||!alive()){state="cancelled";return}
                        label="Escenario $s · "+block.first+" · bloque "+(b+1)+"/5"
                        notify()
                        val req=LabPlan.plan(s,q,h)
                        val log=JSONObject().put("scenario",s).put("block",block.first).put("index",i+1).put("question",q)
                            .put("system",req.system).put("input",req.input).put("history",JSONArray(req.history.map{listOf(it.question,it.answer)}))
                        val start=SystemClock.elapsedRealtime()
                        try{
                            val (answer,tokens)=generate(req)
                            val elapsed=SystemClock.elapsedRealtime()-start
                            val grade=LabPlan.grade(s,b,i,answer)
                            val duplicate=!seen.add(answer.lowercase().replace(Regex("[^\\p{L}0-9]+")," ").trim())
                            log.put("answer",answer).put("characters",answer.length).put("tokensAfter",if(tokens>0)tokens else JSONObject.NULL)
                                .put("ms",elapsed).put("repeat",duplicate).put("grade",grade)
                            if(grade=="coincide")ok++
                            if(grade=="coincide"||grade=="sin_coincidencia")graded++
                            if(duplicate)duplicates++
                            ms+=elapsed;success++
                            h.add(Turn(q,answer))
                        }catch(e:Exception){
                            if(cancel||!alive()){state="cancelled";return}
                            log.put("error",e.javaClass.simpleName).put("ms",SystemClock.elapsedRealtime()-start);errors++
                        }
                        rows.put(log);count=rows.length();save()
                    }
                }
                val avg=if(success==0)"—" else "${ms/success} ms"
                val summary="$s · $avg · $duplicates rep. · $errors errores · $ok/$graded coincid."
                summaries.add(summary);result.put(s,summary)
            }
            state="complete"
        }finally{
            if(state=="running")state="interrupted"
            label=when(state){"complete"->"Evaluación terminada";"cancelled"->"Cancelada";else->"Interrumpida"}+
                summaries.joinToString("\n",prefix="\n")
            save()
        }
    }
}

class LabService:Service(){
    private var lock:PowerManager.WakeLock?=null
    private var owner=false
    override fun onBind(intent:Intent?)=null
    private fun note():Notification{
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open=PendingIntent.getActivity(this,741,Intent(this,PhoneActivity::class.java),flags)
        val stop=PendingIntent.getService(this,742,Intent(this,LabService::class.java).setAction("cancel"),flags)
        return Notification.Builder(this,"lab").setSmallIcon(R.drawable.ic_digi_notification)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).setContentTitle("Laboratorio · ${Lab.count}/${Lab.total}")
            .setContentText(Lab.label).setProgress(Lab.total,Lab.count,false).addAction(0,"Cancelar",stop).build()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="cancel"){Lab.cancel=true;if(owner)LocalBrain.cancel();if(!owner)stopSelf();return START_NOT_STICKY}
        if(!Lab.running.compareAndSet(false,true))return START_NOT_STICKY
        Lab.mode=intent?.getStringExtra("mode")?:"classic"
        Lab.total=if(Lab.mode=="classic")LabPlan.total else Trials.total(Lab.mode)
        owner=true;Lab.cancel=false;Lab.count=0;Lab.label="Preparando el modelo"
        val nm=getSystemService(NotificationManager::class.java)
        try{
            nm.createNotificationChannel(NotificationChannel("lab","Laboratorio cognitivo",NotificationManager.IMPORTANCE_LOW))
            startForeground(742,note())
            lock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Digi:Lab").apply{acquire(3600000L)}
            if(!LocalBrain.lab(applicationContext,{runCatching{nm.notify(742,note())}},{err->
                    if(err!=null)Lab.label="Evaluación detenida · "+err
                    stopSelf()
                })){Lab.label="Modelo ausente u ocupado";stopSelf()}
        }catch(e:Exception){Lab.label="No se pudo iniciar · "+e.javaClass.simpleName;stopSelf()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){
        if(owner){
            Lab.cancel=true
            lock?.takeIf{it.isHeld}?.release()
            Lab.running.set(false)
        }
        super.onDestroy()
    }
}
