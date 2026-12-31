package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.SystemClock
import org.json.*
import java.io.File

internal object Trials {
    const val version="0.7.7"
    private val probes=listOf("¿Cómo te llamas y cómo me llamo?","¿Qué quiero construir?",
        "¿Qué me hizo feliz?","¿Qué quedó pendiente?","¿Cómo se llama mi mascota?","¿Dónde vive mi hermana?")
    private val windows=listOf(4,8,16)
    val total=windows.size*probes.size+probes.size+2+4
    fun run(c:Context,alive:()->Boolean,notify:()->Unit,generate:(Request)->Pair<String,Int>,compact:(BrainStore)->Unit,sleep:(BrainStore)->Unit,reset:()->Unit){
        val key="digi_synthetic_lab"
        val prefs=c.getSharedPreferences(key,0)
        check(prefs.edit().clear().commit())
        val s=BrainStore(c,key)
        val rows=JSONArray()
        val out=JSONObject().put("version",version).put("mode","perspective").put("turns",rows).put("total",total)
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
        fun ask(block:String,q:String,h:List<Turn>,memory:String="",window:Int=ConversationPlan.recent):Pair<String,Int>{
            checkRun()
            Lab.label=block;notify()
            val start=SystemClock.elapsedRealtime()
            val up=SystemClock.uptimeMillis()
            val req=ConversationPlan.simple("Roco","Luz",q,h,memory,pairs=window)
            val log=JSONObject().put("scenario",block).put("question",q).put("historyPairs",req.history.size).put("windowPairs",window).put("memory",memory).put("before",Metrics.snapshot(c))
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
            val pet=listOf("Mora","Tilo","Nube").random()
            val h=listOf(
                Turn("Mi conejo se llama $pet.","¿Qué le gusta comer?"),
                Turn("Quiero construir una radio de onda corta.","Es un proyecto interesante."),
                Turn("Hoy caminé junto al río y me hizo feliz.","Me alegra que lo disfrutaras."),
                Turn("¿Por qué flotan las nubes?","El aire en movimiento sostiene gotas pequeñas."),
                Turn("¿Qué es una onda?","Una perturbación que se propaga."),
                Turn("¿Qué es un eclipse?","Un astro bloquea la luz de otro."),
                Turn("¿Te gusta el mar?","Me intrigan las mareas."),
                Turn("¿Y la montaña?","Me gustaría ver la nieve."),
                Turn("¿Qué es el sonido?","Es una onda mecánica."),
                Turn("¿Puede viajar en el vacío?","Necesita un medio material."),
                Turn("Quedó pendiente elegir la antena de la radio.","Podemos comparar opciones."),
                Turn("Inventa un bosque.","El bosque azul."),
                Turn("¿Cómo se llama su lago?","Lago Sereno."),
                Turn("Dime un color cálido.","Naranja."),
                Turn("¿Y uno frío?","Azul."),
                Turn("¿Qué es un eco?","El reflejo de un sonido.")
            )
            out.put("fixture",JSONArray(h.map{JSONObject().put("q",it.question).put("a",it.answer)}))
            for(t in h){
                s.chat("Tú",t.question);s.chat("Roco",t.answer);s.observeUser(t.question)
            }
            fun rest(key:String){
                checkRun()
                val start=SystemClock.elapsedRealtime()
                sleep(s)
                check(s.working().isEmpty())
                out.put(key,JSONObject().put("facts",JSONArray(s.facts())).put("active",s.working().size)
                    .put("ms",SystemClock.elapsedRealtime()-start))
            }
            for(w in windows){
                checkRun();reset()
                for(q in probes)ask("Contexto · $w",q,h,s.recall(q),w)
            }
            checkRun();compact(s)
            rest("sleep1")
            for(q in probes+listOf("¿Cómo se llama mi conejo?","¿Qué me dio alegría?"))
                ask("Primer descanso",q,emptyList(),s.recall(q))
            val extra="Me encanta practicar natación."
            s.chat("Tú",extra);s.chat("Roco","Gracias por contármelo.");s.observeUser(extra)
            rest("sleep2")
            for(q in listOf("¿Qué deporte practico?","¿Cómo se llama mi mascota?","¿Qué quiero armar?","¿Cómo se llama mi primo?"))
                ask("Segundo descanso",q,emptyList(),s.recall(q))
            checkRun()
            done=true
        }finally{
            prefs.edit().clear().commit()
            Lab.label=if(done)"Evaluación terminada" else "Evaluación parcial"
            save(if(done)"complete" else "interrupted")
        }
    }
}
