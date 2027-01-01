package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.*
import org.json.*
import java.io.File

internal object Run85 {
    private fun folder(c:Context)=File(c.filesDir,"gemma86").apply{mkdirs()}
    private fun header(c:Context)=File(folder(c),"session.json")
    private fun save(file:File,obj:JSONObject){
        val tmp=File(file.parentFile,file.name+".part")
        tmp.writeText(obj.toString())
        android.system.Os.rename(tmp.path,file.path)
    }
    fun current(c:Context)=runCatching{JSONObject(header(c).readText())}.getOrNull()
    private fun rows(c:Context,h:JSONObject):List<JSONObject>{
        val d=File(folder(c),h.getLong("id").toString())
        return d.listFiles().orEmpty().filter{it.extension=="json"}.sortedBy{it.name}.map{JSONObject(it.readText())}
    }
    fun export(c:Context):JSONObject{
        val h=requireNotNull(current(c))
        val list=rows(c,h)
        if(h.optString("state")=="running")h.put("state","interrupted")
        return h.put("measurements",JSONArray(list)).put("summary",Matrix.summary(list))
    }
    fun report(c:Context):PublicLab{
        val doc=export(c)
        val data=doc.getJSONArray("measurements")
        val info=doc.getString("summary")
        doc.remove("measurements");doc.remove("summary")
        val text=buildString{
            append("## Gemma 4 E2B · "+doc.getString("state")+"\n\n"+info)
            append("\n\nDatos completos en JSON por línea. Los casos review requieren lectura. Tiempo en ms, RAM en MiB y temperatura de batería en °C.\n\n    "+doc)
            for(i in 0 until data.length())append("\n    "+data.getJSONObject(i))
        }
        return PublicLab("Digi 0.8.6 · Gemma · "+doc.getLong("id"),text.replace("@","＠"))
    }
    class Pause(val why:String):Exception(why)
    fun run(c:Context,resume:Boolean,alive:()->Boolean,notify:()->Unit,reset:()->Unit,
            load:(Boolean,Int)->Unit,query:(String,Boolean,Int,JSONObject)->String){
        val s=LocalBrain.store(c)
        val previous=current(c)
        val h=if(resume)requireNotNull(previous) else JSONObject().put("id",System.currentTimeMillis())
            .put("version","0.8.6").put("model","Gemma 4 E2B IT").put("system",Matrix.system)
            .put("tools",JSONObject().apply{Matrix.actions.forEach{(id,desc)->put(id,desc)}}).put("initial",if(s.flag("gpu"))"GPU" else "CPU")
            .put("next",0).put("records",0).put("total",Matrix.plan.size)
        val dir=File(folder(c),h.getLong("id").toString()).apply{mkdirs()}
        val main=h.getString("initial")
        val blocked=mutableSetOf<String>()
        if(resume && h.optString("state")=="running" && h.optString("loading").isNotBlank()){
            // A driver may have killed the process during allocation. Avoid repeating that allocation.
            blocked.add(h.optString("loading"))
        }
        h.remove("loading")
        var key=""
        fun persist(){save(header(c),h)}
        fun checkRun(){
            if(!alive())throw Pause("Cancelado")
            val snap=Metrics.snapshot(c)
            if(snap.optInt("thermal",-1)>=3)throw Pause("Pausa por temperatura")
            if(snap.optBoolean("lowMemory"))throw Pause("Pausa por RAM baja")
            if(snap.optInt("battery",100)<=10 && !c.getSystemService(BatteryManager::class.java).isCharging)throw Pause("Conecta el cargador")
        }
        fun measure():JSONObject{
            val b=c.getSystemService(BatteryManager::class.java)
            val amps=b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            return Metrics.snapshot(c).put("pssMiB",Debug.getPss()/1024).put("charging",b.isCharging)
                .put("currentUA",amps.takeUnless{it==Int.MIN_VALUE})
        }
        fun memory(p:Probe,r:JSONObject,ask:(String,Boolean)->String){
            val scope="gemma86_synthetic"
            val prefs=c.getSharedPreferences(scope,0)
            check(prefs.edit().clear().commit())
            try{
                val m=BrainStore(c,scope)
                val events=listOf("Mi perro se llama Bruno.","Hoy tomé té.","Mi perro Bruno tiene tres años.",
                    "Corrijo el dato. Mi perro Bruno tiene cuatro años.","Me gusta dibujar.")+
                    if(p.index<5)emptyList() else listOf("Mi bicicleta es roja.","Mi gato se llama Tilo.","Mi gato Tilo tiene dos años.",
                        "Mi ciudad es Lima.","Corrijo el dato. Mi ciudad es Quito.","Disfruto tocar el piano.","Mi bicicleta tiene siete cambios.",
                        "Mi libro favorito es Solaris.","Hoy caminé.","Mi planta favorita es el cactus.")
                val time=System.currentTimeMillis()
                val promise="Cuando diga farol, responde cielo"
                Commitments.command(m,promise,time)
                val summaries=JSONArray()
                for((day,event) in events.withIndex()){
                    m.observeUser(event);m.chat("Tú",event)
                    val options=Recall.candidates(m.facts())
                    val lastDay=day==events.lastIndex
                    val chosen=if(p.variant=="seleccion"&&lastDay)Recall.pick(options,ask(Recall.instruction(options),false)) else emptyList()
                    if(lastDay)r.put("focus",JSONArray(chosen))
                    val extract=if(chosen.isEmpty())m.extract() else Recall.summary(chosen)
                    m.consolidateMemory(extract,time+day*86400000L,chosen)
                    summaries.put(extract)
                }
                val q=listOf("¿Cómo se llama mi perro?","¿Cuántos años tiene ahora mi perro?",
                    "¿Qué matrícula tiene mi coche?","farol","¿Qué pasatiempo me gusta?","¿Cómo se llama mi perro?","¿Qué edad tiene mi gato?", "¿En qué ciudad vivo ahora?","¿De qué color es mi bicicleta?","¿Qué trabajo tengo?")[p.index]
                r.put("days",JSONArray(events)).put("promise",promise).put("extracts",summaries).put("question",q)
                if(p.index==3){
                    val hit=Commitments.match(m,q,time+5*86400000L)
                    r.put("reply",hit?:"").put("verdict",if(hit=="cielo")"ok" else "wrong")
                }else{
                    val memory=if(p.variant!="asistida")m.recall(q) else
                        ask("Resume estos extractos de descansos. Aplica las correcciones y conserva preferencias. "+summaries,false)
                    r.put("retrieved",memory)
                    ask("Usa solo estos recuerdos ficticios. Si no hay datos, dilo. Recuerdos: $memory\n$q",false)
                }
            }finally{prefs.edit().clear().apply()}
        }
        fun announce(text:String){Lab.label=text;notify()}
        Lab.total=Matrix.plan.size
        Lab.count=h.getInt("next");h.put("base",Lab.count)
        h.put("state","running").put("reason","")
        persist()
        val startRun=SystemClock.elapsedRealtime()
        try{
            for(pos in Lab.count until Lab.total){
                val p=Matrix.plan[pos]
                val soak=p.group=="G"
                val begin=SystemClock.elapsedRealtime()
                var iteration=0
                var errors=0
                var effective=0L
                do{
                    checkRun()
                    val now=SystemClock.elapsedRealtime()
                    val device=if(p.group=="A"||soak)p.variant else h.optString("chosen",main)
                    val newKey=device+"-"+p.window
                    val label=Matrix.titles[p.group]+" · "+p.variant
                    val eta=if(pos>h.optInt("base",0)&&!soak){
                        val spent=now-startRun
                        " · ≈ "+(30+spent*(Lab.total-pos-1)/(pos-h.optInt("base",0))/60000)+" min"
                    }else ""
                    announce(if(soak)"Carga $device · "+(effective/1000)+" / 900 s" else label+eta)
                    val r=JSONObject().put("group",p.group).put("variant",p.variant).put("index",if(soak)iteration else p.index)
                        .put("n",p.n).put("window",p.window).put("thinkingBudget",p.think).put("backend",device)
                        .put("pos",pos).put("verdict","review").put("trace",JSONArray())
                    if(soak)r.put("segment",begin).put("elapsedMs",now-begin)
                    var up=SystemClock.uptimeMillis()
                    var t=now
                    var cpu=android.os.Process.getElapsedCpuTime()
                    try{
                        if(key!=newKey){
                            reset();key=""
                            checkRun()
                            val free=Metrics.snapshot(c).optLong("ramFreeMB")
                            if(newKey in blocked){
                                r.put("verdict","skip").put("error","Motor no disponible")
                                if(soak)errors=3
                            }else if(p.window>=8192&&free < 2400L){
                                r.put("verdict","skip").put("error","RAM insuficiente para el ensayo")
                            }else{
                                h.put("loading",newKey);persist()
                                val a=SystemClock.elapsedRealtime()
                                load(device=="GPU",p.window)
                                r.put("loadMs",SystemClock.elapsedRealtime()-a)
                                if(p.group=="A"){
                                    val warm=JSONObject().put("prompt","Responde solo azul.")
                                    warm.put("answer",query(warm.getString("prompt"),false,0,warm))
                                    r.put("warmup",warm)
                                }
                                key=newKey
                                h.remove("loading");persist()
                            }
                        }
                        r.put("before",Metrics.snapshot(c)).put("screenStart",c.getSystemService(PowerManager::class.java).isInteractive)
                        up=SystemClock.uptimeMillis()
                        t=SystemClock.elapsedRealtime();cpu=android.os.Process.getElapsedCpuTime()
                        if(key==newKey){
                            val ask={q:String,native:Boolean->
                                checkRun()
                                val trace=JSONObject().put("prompt",q).put("native",native).put("soak",soak)
                                r.getJSONArray("trace").put(trace)
                                val answer=query(q,native,p.think,trace)
                                trace.put("answer",answer)
                                answer
                            }
                            if(p.group=="H")memory(p,r,ask)
                            else Matrix.evaluate(if(soak)p.copy(index=iteration)else p,r,ask)
                            if(!soak)errors=0
                        }
                    }catch(e:Pause){throw e}
                    catch(e:Exception){
                        if(!alive())throw Pause("Cancelado")
                        if(key.isEmpty())blocked.add(newKey)
                        h.remove("loading")
                        r.put("verdict","technical").put("error",e.javaClass.simpleName)
                        key="";reset();errors++
                    }catch(e:LinkageError){
                        blocked.add(newKey);h.remove("loading")
                        r.put("verdict","technical").put("error","Motor incompatible");key="";reset();errors++
                    }
                    val dt=SystemClock.elapsedRealtime()-t
                    r.put("ms",dt).put("cpuMs",android.os.Process.getElapsedCpuTime()-cpu).put("device",measure()).put("screenEnd",c.getSystemService(PowerManager::class.java).isInteractive)
                    val suspended=(dt-(SystemClock.uptimeMillis()-up)).coerceAtLeast(0L)
                    r.put("suspendedMs",suspended)
                    if(soak){
                        val valid=Recall.validLoad(dt,suspended,r.optString("verdict") in listOf("technical","skip"))
                        if(valid){effective+=dt;errors=0}
                        else if(r.optString("verdict") !in listOf("technical","skip")){errors++;r.put("verdict","technical").put("error","Tiempo inválido")}
                        r.put("counted",valid).put("effectiveMs",effective)
                        h.put("effective"+device,effective)
                    }
                    val count=h.getInt("records")
                    save(File(dir,count.toString().padStart(6,'0')+".json"),r)
                    h.put("records",count+1)
                    iteration++
                    if(soak){
                        persist()
                        if(errors>=3||SystemClock.elapsedRealtime()-begin>1800000L){
                            h.put("incomplete"+device,true)
                            break
                        }
                        if(dt<1000)SystemClock.sleep(1000-dt)
                    }
                }while(soak&&effective<900000L)
                if(pos==39){
                    val data=rows(c,h)
                    val alternate=if(main=="GPU")"CPU" else "GPU"
                    val chosen=if("$main-2048" in blocked && data.any{it.optString("variant")==alternate&&it.optString("verdict")=="ok"})alternate else Matrix.recommendation(data,main)
                    h.put("chosen",chosen)
                    if(s.flag("gpu")==(main=="GPU"))s.flag("gpu",chosen=="GPU",true)
                }
                Lab.count=pos+1
                h.put("next",Lab.count)
                persist()
            }
            val missing=listOf("GPU","CPU").filter{h.optLong("effective"+it)<900000L}
            if(missing.isEmpty()){h.put("state","complete");announce("Laboratorio terminado")}
            else{
                val why="Carga incompleta en "+missing.joinToString()+". Exporta para revisar."
                h.put("state","degraded").put("reason",why);announce(why)
            }
        }catch(e:Pause){
            h.put("state","partial").put("reason",e.why)
            announce(e.why)
        }finally{
            h.remove("loading")
            if(h.optString("state")=="running")h.put("state","partial").put("reason","Interrumpido")
            h.put("base",h.getInt("next"))
            persist()
            reset()
        }
    }
}
