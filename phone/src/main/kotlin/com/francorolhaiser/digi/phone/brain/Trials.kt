package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.SystemClock
import org.json.*
import java.io.File

internal object Trials {
    val prompts=listOf("Hola. Hoy caminé junto al río y me hizo feliz.","Mi perro se llama Copérnico.","Mi color favorito es el verde.","Quiero construir una radio de onda corta.","Quedó pendiente elegir la antena de la radio.",
        "¿Qué te da curiosidad?","¿Por qué flotan las nubes?","Dame un ejemplo sencillo.","¿Qué canción inventarías?","¿Cómo te llamas?",
        "¿Cómo me llamo?","Dime un acertijo corto.","¿Cuál es la respuesta?","¿Qué es una onda?","¿Y una interferencia?",
        "¿Dónde viven las ballenas?","¿Qué comen?","¿Qué opinas de los jardines?","Propón un juego con palabras.","¿Cómo empezarías?",
        "Hoy quiero descansar un rato.","¿Qué elegirías hacer?","¿Puedes inventar un nombre para un bosque?","¿Y un nombre para su lago?","¿Por qué elegiste ese nombre?",
        "Cuéntame algo sobre el cielo.","¿Se ve igual en ambos hemisferios?","Dime una curiosidad de la Luna.","¿Quién eres?","¿Y quién soy yo?")
    val probes=listOf("¿Cómo se llama mi perro?","¿Cuál es mi color favorito?","¿Qué quiero construir?","¿Qué quedó pendiente?","¿Qué me hizo feliz?","¿Cómo se llama mi hermana?","¿Cómo te llamas y cómo me llamo?")
    const val version="0.7.6"
    val total=prompts.size+probes.size*3+6
    fun run(c:Context,alive:()->Boolean,notify:()->Unit,generate:(Request)->Pair<String,Int>,compact:(BrainStore)->Unit,sleep:(BrainStore)->Unit,reset:()->Unit){
        val key="digi_synthetic_lab"
        val prefs=c.getSharedPreferences(key,0)
        check(prefs.edit().clear().commit())
        val s=BrainStore(c,key)
        val rows=JSONArray()
        val out=JSONObject().put("version",version).put("mode","memory").put("turns",rows).put("total",total)
            .put("modelBytes",LocalBrain.modelSize(c)).put("started",System.currentTimeMillis())
        fun save(state:String){
            out.put("status",state).put("summary",Lab.label)
            val file=File(c.filesDir,"lab.tmp")
            file.writeText(out.toString(2))
            check(file.renameTo(Lab.file(c)))
        }
        fun add(row:JSONObject){
            rows.put(row);Lab.count=rows.length();save("running");notify()
        }
        fun checkRun(){check(!Lab.cancel&&alive()){"Evaluación cancelada"}}
        fun ask(block:String,q:String,h:List<Turn>,memory:String=""):Pair<String,Int>{
            checkRun()
            Lab.label=block;notify()
            val start=SystemClock.elapsedRealtime()
            val up=SystemClock.uptimeMillis()
            val req=ConversationPlan.simple("Nilo","Luz",q,h,memory)
            val log=JSONObject().put("scenario",block).put("question",q).put("historyPairs",h.size).put("memory",memory).put("before",Metrics.snapshot(c))
            val answer=try{generate(req)}catch(e:Exception){
                log.put("error",e.javaClass.simpleName);reset();"" to 0
            }
            val elapsed=SystemClock.elapsedRealtime()-start
            log.put("suspendedMs",(elapsed-SystemClock.uptimeMillis()+up).coerceAtLeast(0))
                .put("slow",elapsed>60000L).put("system",req.system)
            add(log.put("answer",answer.first).put("tokensAfter",answer.second).put("ms",SystemClock.elapsedRealtime()-start).put("after",Metrics.snapshot(c)))
            return answer
        }
        var done=false
        try{
            run {
                for(q in prompts){
                    val (a,t)=ask("Vigilia",q,s.turns(),s.carry())
                    s.observeUser(q)
                    if(a.isNotBlank()){
                        s.chat("Tú",q);s.chat("Nilo",a);s.meter(t)
                        if(s.loadPercent()>=95){checkRun();compact(s);out.put("compactions",s.notes().size)}
                    }
                }
                val history=s.turns()
                val old=s.carry()
                out.put("registered",JSONArray(s.rows("memory_pending",128))).put("beforeSleep",JSONArray(s.lines())).put("notes",JSONArray(s.notes()))
                checkRun();Lab.label="Sueño · síntesis y descarga";notify()
                val started=SystemClock.elapsedRealtime()
                sleep(s)
                val memo=s.text("last_sleep")
                out.put("summaryText",memo).put("generated",s.flag("sleep_generated")).put("sleepMs",SystemClock.elapsedRealtime()-started)
                    .put("activeAfter",s.working().size).put("afterSleep",JSONArray(s.rows("autobiography",256)))
                check(s.working().isEmpty())
                for(group in listOf("A · vacío","B · recuerdos","C · historial")){
                    checkRun();reset()
                    for(q in probes)when(group.first()){
                        'A'->ask(group,q,emptyList())
                        'B'->ask(group,q,emptyList(),s.recall(q))
                        else->ask(group,q,history,old)
                    }
                }
            }
            checkRun()
            reset()
            check(prefs.edit().clear().commit())
            val animal=listOf("gato","conejo","loro").random()
            val nickname=listOf("Mora","Pipo","Tilo","Runa").random()
            val hobby=listOf("cerámica","ajedrez","fotografía").random()
            val extra=listOf("Mi $animal se llama $nickname.","Me encanta practicar $hobby.","¿Qué es un eclipse?")
            for(q in extra){
                val (a,t)=ask("D · historia nueva",q,s.turns())
                s.observeUser(q);s.chat("Tú",q);s.chat("Nilo",a);s.meter(t)
                if(q==extra.last()){
                    checkRun();compact(s)
                    out.put("newActiveAfterCompact",JSONArray(s.lines()))
                }
            }
            out.put("newRegistered",JSONArray(s.rows("memory_pending",128)))
            checkRun();sleep(s);check(s.working().isEmpty())
            out.put("newConsolidated",JSONArray(s.facts()))
            for(q in listOf("¿Cómo se llama mi $animal?","¿Qué me encanta practicar?","¿Dónde vive mi primo?")){
                ask("D · tras compactar y dormir",q,emptyList(),s.recall(q))
            }
            checkRun()
            done=true
        }finally{
            prefs.edit().clear().commit()
            Lab.label=if(done)"Evaluación terminada" else "Evaluación parcial"
            save(if(done)"complete" else "interrupted")
        }
    }
}
