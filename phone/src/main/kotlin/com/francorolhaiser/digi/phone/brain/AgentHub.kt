package com.francorolhaiser.digi.phone.brain

import android.content.Context
import com.francorolhaiser.digi.phone.FloatingDigiService
import com.francorolhaiser.digi.phone.memory.DigiMemory
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

internal class AgentHub(val c:Context,val s:BrainStore){
    private val own=c.getSharedPreferences("digi_documents_v1",0)
    private val prefs=DigiMemory.prefs(c)
    private fun state()=JSONObject(own.getString("store","{}")?:"{}")
    private fun current(id:String)=when(id){
        "size"->prefs.getInt("pet_size",88).toString()
        "move"->DigiMemory.body(c).x.toString()
        "quiet"->s.long("quiet_until").toString()
        "sound","signals","haptic","animation"->prefs.getBoolean(id,id!="sound").toString()
        else->error("Ajuste desconocido")
    }
    private fun set(id:String,v:String){
        when(id){
            "size"->check(prefs.edit().putInt("pet_size",v.toInt()).commit())
            "move"->{
                DigiMemory.saveBody(c,DigiMemory.body(c).copy(x=v.toFloat()))
                prefs.edit().putLong("agent_move",System.nanoTime()).apply()
            }
            "quiet"->{s.putLong("quiet_until",v.toLong());s.put("invite","")}
            "sound","signals","haptic","animation"->check(prefs.edit().putBoolean(id,v.toBoolean()).commit())
            else->error("Ajuste desconocido")
        }
        check(current(id)==v){"No se pudo verificar el cambio"}
    }
    fun history()=Desk(state()).history().joinToString("\n"){DateFormat.getDateTimeInstance(3,3).format(Date(it.getLong("time")))+" · "+it.getString("title")}
    fun change(cmd:Action):String=synchronized(lock){
        val store=state()
        val desk=Desk(store)
        val id=cmd.id
        val result=when(id){
            "undo"->desk.undo{key,old,new->
                require(key=="move"||current(key)==new){"El ajuste cambió fuera del chat"}
                set(key,old)
            }
            "size","move","quiet","sound","haptic","signals","animation"->{
                val old=current(id)
                val value=when(id){
                    "size"->when(cmd.arg){"+"->(old.toInt()+16).coerceAtMost(88).toString();"-"->(old.toInt()-16).coerceAtLeast(56).toString();else->cmd.arg}
                    "move"->when(cmd.arg){"izquierda"->"0.0";"derecha"->"1.0";else->"0.5"}
                    "quiet"->{
                        val m=cmd.arg.toLong()
                        require(m in 0..525600){"Duración inválida"}
                        if(m==0L)"0" else (System.currentTimeMillis()+m*60000).toString()
                    }
                    else->cmd.arg
                }
                val title=when(id){
                    "size"->"Tamaño del widget · $value dp"
                    "move"->"Posición · "+cmd.arg
                    "quiet"->if(value=="0")"Silencio terminado" else "Saludos en pausa durante "+cmd.arg+" min"
                    else->mapOf("animation" to "Animaciones","signals" to "Señales","sound" to "Sonido","haptic" to "Vibración")[id]+if(value=="true")" · sí" else " · no"
                }
                if(old==value&&id!="move")return@synchronized "Ya estaba así. $title"
                set(id,value)
                desk.record(id,old,value,title)
                title
            }
            else->desk.document(cmd)
        }
        check(own.edit().putString("store",store.toString()).commit()){"No se pudo guardar el historial"}
        result
    }
    fun feel():String{
        val n=LocalBrain.needs(c)
        return "Necesidad de socializar "+n.social+" %, exploración pausada al "+n.exploration+" %, descansar "+n.rest+" %. Cuerpo · "+FloatingDigiService.bodyState
    }
    private fun query(a:Action):String{
        val tools=AgentTools(c,s)
        fun read(key:String)=tools.execute(key,JSONObject())
        return when(a.id){
            "state"->feel()
            "dimensions"->"Mi widget mide "+current("size")+" dp."
            "body"->read("estado")
            "device"->read("entorno")
            "storage"->LocalBrain.storage(c)+"\n"+read("archivos")
            "model"->LocalBrain.modelLabel(c)
            "help"->read("leer_ayuda")+"\n"+Guide.page("")
            "tools"->"Puedo ajustar mi tamaño, posición, sonido y señales, descansar, guardar notas y deshacer cambios. Consultas disponibles · "+read("capacidades")
            "memory"->if(a.arg.length>=2)tools.execute("recuerdos",JSONObject().put("consulta",a.arg.take(80))) else
                s.rows("autobiography",3).joinToString("\n"){it.optString("text")}.take(900).ifBlank{"Sin recuerdos consolidados."}
            "diary"->s.rows("diary",5).joinToString("\n"){it.optString("kind")+" · "+it.optString("text").take(155)}.ifBlank{"No registré actividades recientes."}
            "skills"->read("habilidades")
            "sprites"->"Uso mis sprites integrados. Puedes cambiar mi tamaño y mis señales."
            else->error("Consulta desconocida")
        }
    }
    fun run(raw:String,name:String,alive:()->Boolean,progress:(String)->Unit,choose:(String)->String,sleep:()->Unit):String?{
        val text=raw.trim().let{if(it.startsWith("$name,",true)||it.startsWith("$name ",true))it.drop(name.length+1).trim() else it}
        val literal=Regex("(?i)^(?:guarda|crea|añade|edita|escribe|agrega)").containsMatchIn(text)&&':' in text
        val parts=if(literal)listOf(text) else Guide.steps(text)
        val actions=parts.map{Guide.parse(it)}
        val plan=if(actions.all{it!=null})actions.filterNotNull() else {
            if(actions.any{it!=null})return "No entendí todos los pasos. Pídelos por separado."
            val q=Guide.norm(text)
            if(!Regex("""\b(tu widget|tu configuracion|tus funciones|tu tamano|tu version|tu almacenamiento|tu memoria|tu bateria|tus herramientas|tu modelo|tu estado|tus archivos|tu carpeta|tus habilidades|tu aspecto)\b""").containsMatchIn(q))return null
            if(!LocalBrain.hasModel(c))return "Para interpretar esa consulta necesito el modelo de chat."
            val cache="route_"+(q.hashCode() and 31)
            val cached=s.text(cache).takeIf{it in Guide.readOnly&&s.text(cache+"_q")==q}
            val selected=cached?.let{Action(it)}?:Guide.browse(text){
                check(alive());progress("Consultando guía");choose(it)
            }?:return "Necesito una orden más precisa. Prueba «agranda tu widget» o «qué modelo usas»."
            s.put(cache,selected.id);s.put(cache+"_q",q)
            listOf(selected)
        }
        if(plan.dropLast(1).any{it.id=="sleep"})return "Pídeme dormir al final de la secuencia."
        val results=mutableListOf<String>()
        for(a in plan){
            check(alive()){"Cancelado"}
            val path=Guide.routes.getValue(a.id)
            check(Guide.pages.containsKey(path+"/GUIA.md"))
            progress(path)
            try{
                results.add(when(a.id){
                    "remember"->{
                        val row=s.rows("chat",1).lastOrNull()
                        val value=row?.optString("text").orEmpty()
                        require(value.isNotBlank()){"No hay una respuesta anterior para guardar"}
                        change(Action("write","nota-"+System.currentTimeMillis(),value))
                    }
                    "sleep"->{sleep();"Descanso iniciado."}
                    "wake"->{s.flag("manual_sleep",false,true);s.putLong("nap_until",0); "Estoy despierto."}
                    in Guide.readOnly->query(a)
                    else->change(a)
                })
            }catch(e:Exception){results.add("Paso detenido · "+(e.message?:"acción no disponible").take(120));break}
        }
        return results.joinToString("\n").take(1150)
    }
    companion object { private val lock=Any() }
}

