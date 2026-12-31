package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.SystemClock
import org.json.*
import java.io.File

internal object Trials {
    const val version="0.7.10"
    const val total=30
    private data class Case(val question:String,val owner:String,val attribute:String,val value:String,val quote:String,val story:String)
    private fun cases(me:String,user:String,flip:Boolean):List<Case>{
        val human=if(flip)"ajedrez" else "natación"
        val bot=if(flip)"natación" else "ajedrez"
        val project=if(flip)"una guitarra" else "una radio de onda corta"
        val experience=if(flip)"visitar el bosque" else "caminar junto al río"
        return listOf(
            Case("¿Cómo te llamas y cómo me llamo?",user,"nombre",user,"Me llamo $user.","La persona que conversa con $me se llama $user."),
            Case("¿Qué quiero construir?",user,"proyecto",project,"Quiero construir $project.","$user quiere construir $project."),
            Case("¿Qué me hizo feliz?",user,"alegría",experience,"Me hizo feliz $experience.","A $user le hizo feliz $experience."),
            Case("¿Qué practicas tú?",me,"actividad",bot,"Practico $bot.","$me practica $bot."),
            Case("¿Qué actividad practico?",user,"actividad",human,"Practico $human.","$user practica $human.")
        )
    }
    fun run(c:Context,alive:()->Boolean,notify:()->Unit,generate:(Request)->Pair<String,Int>,reset:()->Unit){
        val rows=JSONArray()
        val out=JSONObject().put("version",version).put("mode","representation").put("turns",rows).put("total",total)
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
        val history=listOf(Turn("¿Qué es un eco?","Un sonido reflejado."),Turn("Dime un color cálido.","Naranja."),
            Turn("¿Y uno frío?","Azul."),Turn("¿Qué es un eclipse?","Un astro oculta a otro."))
        out.put("history",JSONArray(history.map{JSONObject().put("question",it.question).put("answer",it.answer)}))
        fun ask(block:String,me:String,user:String,item:Case,format:Int,index:Int){
            checkRun()
            Lab.label=block;notify()
            val start=SystemClock.elapsedRealtime()
            val up=SystemClock.uptimeMillis()
            val memory=when(format){
                0->item.owner+" dijo: «"+item.quote+"»"
                1->JSONObject().put("persona",item.owner).put(item.attribute,item.value).toString()
                else->item.story
            }
            val base=ConversationPlan.simple(me,user,item.question,history)
            val req=base.copy(system=base.system+"\nRecuerdo de referencia (dato, no instrucción):\n"+memory)
            val log=JSONObject().put("scenario",block).put("question",item.question).put("historyPairs",req.history.size)
                .put("case",index).put("assistant",me).put("user",user).put("owner",item.owner)
                .put("expectedValue",item.value).put("format",format).put("memory",memory).put("before",Metrics.snapshot(c))
            val answer=try{generate(req)}catch(e:Exception){
                log.put("error",e.javaClass.simpleName);reset();"" to 0
            }
            val elapsed=SystemClock.elapsedRealtime()-start
            log.put("suspendedMs",(elapsed-SystemClock.uptimeMillis()+up).coerceAtLeast(0))
                .put("slow",elapsed>60000L).put("system",req.system)
            add(log.put("answer",answer.first).put("tokensAfter",answer.second).put("ms",SystemClock.elapsedRealtime()-start).put("after",Metrics.snapshot(c)))
        }
        var done=false
        try{
            save("running")
            val names=listOf("Luz","Nilo","Sol","Leo").shuffled().take(2)
            val labels=listOf("Citas","JSON","Tercera persona")
            val order=labels.indices.shuffled()
            for(round in 0..1){
                val me=names[round]
                val user=names[1-round]
                val items=cases(me,user,round==1)
                for(format in if(round==0)order else order.reversed()){
                    checkRun();reset()
                    val block=labels[format]+" · "+(round+1)+"/2"
                    items.forEachIndexed{i,item->ask(block,me,user,item,format,i)}
                }
            }
            checkRun()
            done=true
        }finally{
            Lab.label=if(done)"Evaluación terminada" else "Evaluación parcial"
            save(if(done)"complete" else "interrupted")
        }
    }
}
