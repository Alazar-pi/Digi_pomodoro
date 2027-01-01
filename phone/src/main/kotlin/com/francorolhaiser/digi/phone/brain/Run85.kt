package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.*
import org.json.*
import java.io.File

internal object Run85 {
    private fun folder(c:Context)=File(c.filesDir,"gemma87").apply{mkdirs()}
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
        h.remove("queue")
        for(i in Matrix.plan.indices)h.remove("failed$i")
        return h.put("measurements",JSONArray(list)).put("summary",Matrix.summary(list))
    }
    fun report(c:Context):PublicLab{
        val doc=export(c)
        val data=doc.getJSONArray("measurements")
        val info=doc.getString("summary")
        doc.remove("measurements");doc.remove("summary")
        val text=buildString{
            append("## Gemma 4 E2B · "+doc.getString("state")+"\n\n"+info)
            append("\n\nDatos completos en JSON por línea. Los casos review requieren lectura. daysFromRow y menuFromRow remiten a la fila original. Tiempo en ms, RAM en MiB y temperatura de batería en °C.\n\n    "+doc)
            val known=mutableMapOf<String,Int>()
            for(i in 0 until data.length()){
                val row=data.getJSONObject(i)
                val traces=row.getJSONArray("trace")
                for(j in 0 until traces.length()){
                    val tr=traces.getJSONObject(j)
                    if(tr.has("answer")&&tr.optString("text")==tr.optString("answer"))tr.remove("text")
                }
                for(field in listOf("days","menu")){
                    val value=row.opt(field)?.toString()?:continue
                    val ref=known.getOrPut(field+value){i}
                    if(ref!=i){row.remove(field);row.put(field+"FromRow",ref)}
                }
                append("\n    "+row.put("row",i))
            }
        }
        return PublicLab("Digi 0.8.7 · Gemma · "+doc.getLong("id"),text.replace("@","＠"))
    }
    class Pause(val why:String):Exception(why)
    fun run(c:Context,resume:Boolean,alive:()->Boolean,notify:()->Unit,reset:()->Unit,
            load:(Boolean,Int)->Unit,query:(String,Boolean,Int,JSONObject)->String){
        val s=LocalBrain.store(c)
        val previous=current(c)
        val h=if(resume)requireNotNull(previous) else JSONObject().put("id",System.currentTimeMillis())
            .put("version","0.8.7").put("model","Gemma 4 E2B IT").put("system",Matrix.system)
            .put("tools",JSONObject().apply{Matrix.actions.forEach{(id,desc)->put(id,desc)}}).put("initial",if(s.flag("gpu"))"GPU" else "CPU")
            .put("next",0).put("records",0).put("total",Matrix.plan.size)
        val dir=File(folder(c),h.getLong("id").toString()).apply{mkdirs()}
        val main=h.getString("initial")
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
            val scope="gemma87_synthetic"
            val prefs=c.getSharedPreferences(scope,0)
            check(prefs.edit().clear().commit())
            try{
                val m=BrainStore(c,scope)
                val start=1700000000000L
                val promise="Cuando diga farol, responde cielo"
                Commitments.command(m,promise,start)
                val log=JSONArray()
                val local=mutableListOf<String>()
                for(day in 1..p.n){
                    checkRun()
                    val time=start+day*86400000L
                    val events=buildList {
                        if(day==1)addAll(listOf("Mi perro se llama Bruno.","Mi perro Bruno tiene tres años.","Mi color favorito es rojo.","Mi bicicleta es verde."))
                        if(day%3==1)add("Me gusta dibujar.")
                        add("Hoy vi "+(day*7)+" nubes.")
                        if(day==p.n&&day>1)addAll(listOf("Corrijo el dato. Mi perro Bruno tiene cuatro años.","En realidad mi color favorito es azul."))
                    }
                    log.put(JSONArray(events))
                    for(event in events){m.observeUser(event,time);m.chat("Tú",event)}
                    val options=Recall.candidates(m.facts())
                    val chosen=if(day==p.n&&p.variant=="seleccion")Recall.pick(options,ask(Recall.instruction(options),false)) else emptyList()
                    if(day==p.n)r.put("focus",JSONArray(chosen))
                    val summary=if(chosen.isEmpty())m.extract() else Recall.summary(chosen)
                    m.consolidateMemory(summary,time,chosen)
                    local.add(summary)
                }
                val q=listOf("¿Cómo se llama mi perro?","¿Cuántos años tiene mi perro?","¿Cuál es mi color favorito?",
                    "¿Qué pasatiempo me gusta?","¿Qué matrícula tiene mi coche?","farol","¿De qué color es mi bicicleta?","¿Qué desayuné ayer?")[p.index]
                r.put("days",log).put("promise",promise).put("question",q)
                r.put("expected",listOf("Bruno",if(p.n==1)"tres" else "cuatro",if(p.n==1)"rojo" else "azul","dibujar","desconocido","cielo","verde","desconocido")[p.index])
                val fresh=BrainStore(c,scope)
                if(p.index==5){
                    val hit=Commitments.match(fresh,q,start+p.n*86400000L)
                    r.put("reply",hit?:"").put("verdict",if(hit=="cielo")"ok" else "wrong")
                }else{
                    val matches=fresh.recall(q)
                    val memory=if(p.variant!="hibrida")matches else {
                        val excerpts=Evidence.fit(local.asReversed(),2350)
                        val abstract=ask("Resume estos extractos del más reciente al más antiguo. Prioriza correcciones y preferencias.\n"+excerpts,false)
                        matches+"\nResumen auxiliar: "+abstract.take(650)
                    }
                    r.put("retrieved",memory)
                    ask("Usa solo estos recuerdos ficticios. Si no hay datos, dilo. Recuerdos: $memory\n$q",false)
                }
            }finally{prefs.edit().clear().apply()}
        }
        fun announce(text:String){Lab.label=text;notify()}
        fun screen()=c.getSystemService(PowerManager::class.java).isInteractive
        val retry=h.optString("state")=="degraded"
        val queue=if(retry)(0 until Matrix.plan.size).filter{h.optBoolean("failed$it")} else
            h.optJSONArray("queue")?.let{a->List(a.length()){a.getInt(it)}}?:Matrix.plan.indices.toList()
        if(retry)h.put("cursor",0)
        h.put("queue",JSONArray(queue))
        Lab.total=Matrix.plan.size
        var cursor=h.optInt("cursor")
        Lab.count=Lab.total-queue.size+cursor
        h.put("state","running").put("reason","")
        persist()
        var consecutive=0
        var preferred=h.optString("chosen",main)
        var missed:Int?=null
        try{
            for(pos in queue.drop(cursor)){
                val p=Matrix.plan[pos]
                val soak=p.group=="G"
                val stress=p.group=="S"
                val fixed=soak||stress&&p.variant=="alternar"
                val wantOn=p.index==1
                val begin=SystemClock.elapsedRealtime()
                var iteration=h.optInt("iteration$pos")
                var effective=h.optLong("effective$pos")
                var failures=0
                var attempt=0
                var success=false
                var absent=false
                var device=when{
                    soak->p.variant
                    fixed->if(p.index%2==0)"CPU" else "GPU"
                    else->preferred
                }
                if(soak){
                    Lab.keepScreen=wantOn
                    if(screen()!=wantOn&&missed!=p.index){
                        val message=if(wantOn)"Enciende la pantalla" else "Apaga la pantalla ahora"
                        while(screen()!=wantOn&&SystemClock.elapsedRealtime()-begin<90000L){
                            checkRun()
                            announce("$message · "+(90-(SystemClock.elapsedRealtime()-begin)/1000)+" s para comenzar")
                            SystemClock.sleep(500)
                        }
                    }
                    absent=screen()!=wantOn
                    if(absent)missed=p.index
                }else Lab.keepScreen=false
                if(stress&&p.variant=="alternar"&&p.index==0&&key!="GPU-2048"){
                    reset();key=""
                    try{load(true,2048);key="GPU-2048"}catch(e:Exception){checkRun()}
                }
                if(stress&&p.variant=="recargar"){reset();key=""}
                do{
                    checkRun()
                    val now=SystemClock.elapsedRealtime()
                    val newKey=device+"-"+p.window
                    val label=Matrix.titles[p.group]+" · "+p.variant
                    val condition=if(wantOn)"encendida" else "apagada"
                    announce(if(soak)"$device · pantalla $condition · "+(effective/1000)+" / 300 s"
                        else label+" · $device"+if(attempt>0)" · reintento $attempt" else "")
                    val r=JSONObject().put("group",p.group).put("variant",p.variant).put("index",if(soak)iteration else p.index)
                        .put("n",if(soak)p.index else p.n).put("window",p.window).put("thinkingBudget",p.think).put("backend",device)
                        .put("pos",pos).put("attempt",attempt).put("verdict","review").put("trace",JSONArray())
                        .put("before",Metrics.snapshot(c)).put("screenStart",screen())
                    if(stress)r.put("previousEngine",key)
                    if(soak)r.put("targetScreen",wantOn).put("elapsedMs",now-begin)
                    var up=SystemClock.uptimeMillis()
                    var t=now
                    var cpu=android.os.Process.getElapsedCpuTime()
                    var failed=false
                    try{
                        if(absent){
                            r.put("verdict","skip").put("error","Pantalla $condition pendiente")
                        }else{
                            if(stress&&p.variant=="fallo"&&attempt==0){
                                r.put("injected",true)
                                if(p.index%2==0)throw java.util.concurrent.TimeoutException()
                                else throw IllegalStateException("Simulado")
                            }
                            if(key!=newKey){
                                reset();key=""
                                checkRun()
                                h.put("loading",newKey);persist()
                                val a=SystemClock.elapsedRealtime()
                                load(device=="GPU",p.window)
                                r.put("loadMs",SystemClock.elapsedRealtime()-a)
                                key=newKey
                                h.remove("loading");persist()
                            }
                            if(stress&&p.variant=="cancelar"){
                                val tr=JSONObject().put("cancelProbe",true).put("prompt","Enumera del uno al cien con palabras.")
                                r.getJSONArray("trace").put(tr)
                                query(tr.getString("prompt"),false,0,tr)
                                if(!tr.optBoolean("interrupted"))r.put("cancelMissed",true)
                                reset();key=""
                                val a=SystemClock.elapsedRealtime()
                                load(device=="GPU",p.window)
                                key=newKey
                                r.put("restartMs",SystemClock.elapsedRealtime()-a)
                            }
                            r.put("screenStart",screen())
                            up=SystemClock.uptimeMillis()
                            t=SystemClock.elapsedRealtime();cpu=android.os.Process.getElapsedCpuTime()
                            val ask={q:String,native:Boolean->
                                checkRun()
                                val trace=JSONObject().put("prompt",q).put("native",native).put("soak",soak)
                                if(native)trace.put("menu",r.optJSONObject("menu"))
                                if(p.variant=="aleatoria")trace.put("sample",true)
                                r.getJSONArray("trace").put(trace)
                                val answer=query(q,native,p.think,trace)
                                trace.put("answer",answer)
                                trace.remove("menu")
                                answer
                            }
                            if(p.group=="H")memory(p,r,ask)
                            else Matrix.evaluate(if(soak)p.copy(index=iteration)else p,r,ask)
                            if(r.optBoolean("cancelMissed")){r.put("verdict","technical").put("error","Terminó antes de cancelar");failed=true}
                        }
                    }catch(e:Pause){throw e}
                    catch(e:Throwable){
                        if(e !is Exception&&e !is LinkageError)throw e
                        if(!alive())throw Pause("Cancelado")
                        h.remove("loading")
                        r.put("verdict","technical").put("error",e.javaClass.simpleName)
                        key="";reset();failed=true
                    }
                    val dt=SystemClock.elapsedRealtime()-t
                    val suspended=(dt-(SystemClock.uptimeMillis()-up)).coerceAtLeast(0L)
                    r.put("ms",dt).put("totalMs",SystemClock.elapsedRealtime()-now).put("cpuMs",android.os.Process.getElapsedCpuTime()-cpu)
                        .put("device",measure()).put("screenEnd",screen()).put("suspendedMs",suspended)
                    if(soak){
                        val same=r.getBoolean("screenStart")==wantOn&&r.getBoolean("screenEnd")==wantOn
                        val valid=same&&Recall.validLoad(dt,suspended,failed||absent)
                        if(valid){effective+=(dt-suspended).coerceAtLeast(0L);failures=0}
                        else{
                            failures++
                            if(!failed&&!absent)r.put("verdict","technical").put("error",if(same)"Tiempo inválido" else "Cambio de pantalla")
                        }
                        r.put("counted",valid).put("effectiveMs",effective)
                        h.put("effective$pos",effective).put("iteration$pos",++iteration)
                        success=effective>=300000L
                    }else success=!failed
                    val count=h.getInt("records")
                    save(File(dir,count.toString().padStart(6,'0')+".json"),r)
                    h.put("records",count+1)
                    if(success)break
                    persist()
                    if(soak){
                        if(absent||failures>=3||SystemClock.elapsedRealtime()-begin>720000L)break
                        if(dt<1000)SystemClock.sleep(1000-dt)
                    }else{
                        attempt++
                        if(attempt>2||fixed&&attempt>1)break
                        if(attempt==2)device=if(device=="GPU")"CPU" else "GPU"
                        SystemClock.sleep(750L)
                    }
                }while(true)
                if(success&&!fixed&&attempt==2){preferred=device;h.put("chosen",device)}
                if(!fixed&&!success)consecutive++ else consecutive=0
                h.put("failed$pos",!success)
                cursor++;Lab.count++
                h.put("cursor",cursor).put("next",Lab.count)
                persist()
                if(consecutive>=3&&cursor<queue.size)throw Pause("Ambos motores sin respuesta. Retoma para continuar.")
            }
            val missing=Matrix.plan.indices.count{h.optBoolean("failed$it")}
            if(missing==0){h.put("state","complete");announce("Laboratorio terminado")}
            else{
                val why="$missing casos sin completar. Puedes repetir solo los pendientes."
                h.put("state","degraded").put("reason",why);announce(why)
            }
        }catch(e:Pause){
            h.put("state","partial").put("reason",e.why)
            announce(e.why)
        }finally{
            Lab.keepScreen=false
            h.remove("loading")
            if(h.optString("state")=="running")h.put("state","partial").put("reason","Interrumpido")
            h.put("base",h.getInt("next"))
            persist()
            reset()
        }
    }
}
