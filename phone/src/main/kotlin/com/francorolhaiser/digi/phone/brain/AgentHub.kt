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
        else->error("Unknown setting")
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
            else->error("Unknown setting")
        }
        check(current(id)==v){"Could not verify change"}
    }
    fun history()=Desk(state()).history().joinToString("\n"){DateFormat.getDateTimeInstance(3,3).format(Date(it.getLong("time")))+" · "+it.getString("title")}
    fun change(cmd:Action):String=synchronized(lock){
        val store=state()
        val desk=Desk(store)
        val id=cmd.id
        val result=when(id){
            "undo"->desk.undo{key,old,new->
                require(key=="move"||current(key)==new){"Setting changed outside chat"}
                set(key,old)
            }
            "size","move","quiet","sound","haptic","signals","animation"->{
                val old=current(id)
                val value=when(id){
                    "size"->when(cmd.arg){"+"->(old.toInt()+16).coerceAtMost(88).toString();"-"->(old.toInt()-16).coerceAtLeast(56).toString();else->cmd.arg}
                    "move"->when(cmd.arg){"left","izquierda"->"0.0";"right","derecha"->"1.0";else->"0.5"}
                    "quiet"->{
                        val m=cmd.arg.toLong()
                        require(m in 0..525600){"Invalid duration"}
                        if(m==0L)"0" else (System.currentTimeMillis()+m*60000).toString()
                    }
                    else->cmd.arg
                }
                val title=when(id){
                    "size"->"Widget size · $value dp"
                    "move"->"Position · "+cmd.arg
                    "quiet"->if(value=="0")"Greetings resumed" else "Greetings paused for "+cmd.arg+" min"
                    else->mapOf("animation" to "Animations","signals" to "Signals","sound" to "Sound","haptic" to "Vibration")[id]+if(value=="true")" · sí" else " · no"
                }
                if(old==value&&id!="move")return@synchronized "Already set. $title"
                set(id,value)
                desk.record(id,old,value,title)
                title
            }
            else->desk.document(cmd)
        }
        check(own.edit().putString("store",store.toString()).commit()){"Could not save history"}
        result
    }
    fun life():String{
        val born=DigiMemory.identity(c).born
        val age=((System.currentTimeMillis()-born)/86400000L).coerceAtLeast(0)
        return "Born "+DateFormat.getDateInstance(DateFormat.MEDIUM,java.util.Locale.ENGLISH).format(Date(born))+" · $age days old\n"+s.number("conversations")+" conversations · "+s.number("rest_count")+" rests since v0.8.8"
    }
    fun feel():String{
        val n=LocalBrain.needs(c)
        return Recall.priority(n.social,n.rest)+" Cuerpo · "+FloatingDigiService.bodyState
    }
    private fun query(a:Action):String{
        val tools=AgentTools(c,s)
        fun read(key:String)=tools.execute(key,JSONObject())
        return when(a.id){
            "state"->feel()
            "dimensions"->"My widget measures "+current("size")+" dp."
            "body"->read("estado")
            "device"->read("entorno")
            "storage"->LocalBrain.storage(c)+"\n"+read("archivos")
            "model"->LocalBrain.modelLabel(c)
            "help"->"Try: Move left, What do you need?, Save note ideas: buy cable, Read note ideas, Undo, Go to sleep."
            "tools"->"I can change my size, position, sounds and symbols, sleep, manage notes and undo changes. I can check my "+Guide.descriptions.keys.joinToString()
            "memory"->if(a.arg=="mi")s.recall("qué recuerdas de mí").ifBlank{s.extract().ifBlank{"No matching memories."}} else if(a.arg.length>=2)tools.execute("recuerdos",JSONObject().put("consulta",a.arg.take(80))) else
                s.important().take(3).joinToString("\n").take(900).ifBlank{"No saved memories yet."}
            "diary"->s.rows("diary",5).joinToString("\n"){it.optString("kind")+" · "+it.optString("text").take(155)}.ifBlank{"No recent events."}
            "skills"->read("habilidades")
            "sprites"->"I use built-in sprites. You can change my size and symbols."
            else->error("Unknown query")
        }
    }
    fun run(raw:String,name:String,alive:()->Boolean,progress:(String)->Unit,choose:(String)->String?,sleep:()->Unit):String?{
        val text=raw.trim().let{if(it.startsWith("$name,",true)||it.startsWith("$name ",true))it.drop(name.length+1).trim() else it}
        if(Guide.norm(text) in setOf("how old are you","when were you born","how many conversations have we had","how many times have you slept","your age","show your age"))return life()
        val literal=Regex("(?i)^(?:please |)(?:create|save|write|append|guarda|crea|añade|edita|escribe|agrega)").containsMatchIn(text)&&':' in text
        val parts=if(literal)listOf(text) else Guide.steps(text)
        val actions=parts.map{Guide.parse(it)}
        val plan=mutableListOf<Action>()
        for((i,known) in actions.withIndex()){
            if(known!=null){plan.add(known);continue}
            val q=Guide.norm(parts[i])
            val related=Regex("""\b(your widget|your settings|your memory|your abilities|your battery|your storage|your posture|your model|your tools|your needs|your notes|tu widget|tu configuracion|tus funciones|tu tamano|tu version|tu almacenamiento|tu memoria|tu bateria|tus herramientas|tu modelo|tu estado|tus archivos|tu carpeta|tus habilidades|tu aspecto|tu energia|tus instintos|tu postura|tus recuerdos|tu actividad)\b""").containsMatchIn(q)
            if(!related)return if(parts.size==1)null else if(actions.any{it!=null}||plan.isNotEmpty())"I could not verify every step. Please ask separately." else null
            if(!LocalBrain.hasModel(c))return "Install Gemma to interpret this request."
            check(alive());progress("Choosing tool "+(i+1))
            val id=choose(parts[i])
            if(id==null||id !in Guide.readOnly)return "I could not verify the request. Try one step at a time."
            plan.add(Action(id))
        }
        if(plan.dropLast(1).any{it.id=="sleep"})return "Put sleep at the end of your request."
        val results=mutableListOf<String>()
        for(a in plan){
            check(alive()){"Cancelled"}
            val path=Guide.routes.getValue(a.id)
            check(Guide.pages.containsKey(path+"/GUIA.md"))
            progress("Using "+(Guide.descriptions[a.id]?:a.id))
            try{
                results.add(when(a.id){
                    "remember"->{
                        val row=s.rows("chat",1).lastOrNull()
                        val value=row?.optString("text").orEmpty()
                        require(value.isNotBlank()){"There is no previous reply to save."}
                        change(Action("write","nota-"+System.currentTimeMillis(),value))
                    }
                    "sleep"->{sleep();"I saved my memories and woke up."}
                    "wake"->{"I am awake."}
                    in Guide.readOnly->query(a)
                    else->change(a)
                })
                s.put("action_result",a.id+" completed")
            }catch(e:Exception){s.put("action_result",a.id+" failed");results.add("Step stopped · "+(e.message?:"acción no disponible").take(120));break}
        }
        return results.joinToString("\n").take(1150)
    }
    companion object { private val lock=Any() }
}
