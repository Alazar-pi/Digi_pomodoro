package com.francorolhaiser.digi.phone.brain

import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

internal object RestCycle {
    @Volatile var running=false
        private set
    fun run(save:()->Unit,learn:()->Unit){
        running=true
        try { save(); learn() } finally { running=false }
    }
}

/** Only explicit user requests create these entries. Replies are displayed as inert text. */
internal object Commitments {
    const val help="When I say beacon, reply sky. Say 'my promises' to review or 'forget promise beacon' to cancel."
    data class Item(val key:String,val answer:String,val until:Long,val once:Boolean){
        fun label():String {
            val term=when {
                until>0 -> (if(once)"Once until " else "Until ")+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(until))
                once -> "Once"
                else -> "Until cancelled"
            }
            return "«$key» → $answer\n$term"
        }
    }
    private fun key(text:String)=Guide.norm(text).replace(Regex("""[^\p{L}\p{N}]+""")," ").trim()
    private fun clean(text:String)=text.trim().trim('"','«','»','“','”','\'').trim()
    private val direct=Regex("""(?i)^(?:por favor,? )?(cuando|cada vez que|si|la pr[oó]xima vez que) (?:te )?(?:diga|mencione|escriba|hablemos de|hable de) (?:que )?(.+?)( en los pr[oó]ximos d[ií]as)?[, ]+(?:quiero que )?(responde|respond[eé]s|respondas|di|dec[ií]|digas|recu[eé]rdame|recordame|proponme)\s*[: ]\s*(.+)$""")
    private val indirect=Regex("""(?i)\b(?:quiero que recuerdes|recuerda|record[aá]) (?:esta |la )?palabra\s*[,.:]?\s*si la menciono( en los pr[oó]ximos d[ií]as)?[,]?\s+(?:quiero que )?(?:respondas|responde|digas|di)\s+(.+?)\s*[.,]?\s+la palabra es\s*:?\s*(.+)$""")
    private fun parse(raw:String,now:Long):Item?{
        Regex("""(?i)^(when|if|next time|every time) I (?:say|mention|write) (.+?)[, ]+(?:please )?(?:say|reply|respond|answer)(?: with)?[: ]+(.+)$""").matchEntire(raw.trim())?.let{
            val trigger=key(it.groupValues[2])
            val answer=clean(it.groupValues[3])
            if(trigger.length in 1..80&&answer.length in 1..240)return Item(trigger,answer,0,it.groupValues[1].equals("next time",true))
        }
        val m=direct.matchEntire(raw)
        val i=if(m==null)indirect.find(raw) else null
        val item=when {
            m!=null -> {
                val (whenText,word,period,verb,value)=m.destructured
                val reply=when(Guide.norm(verb)){
                    "recuerdame","recordame" -> "Recuerda "+clean(value)
                    "proponme" -> "¿Qué tal "+clean(value)+"?"
                    else -> clean(value)
                }
                Item(key(word),reply,if(period.isEmpty())0 else now+3*86400000L,Guide.norm(whenText).startsWith("la proxima"))
            }
            i!=null -> Item(key(i.groupValues[3]),clean(i.groupValues[2]),if(i.groupValues[1].isEmpty())0 else now+3*86400000L,false)
            else -> return null
        }
        return item.takeIf{it.key.length in 1..80 && it.answer.length in 1..240}
    }
    @Synchronized fun list(s:BrainStore,now:Long=System.currentTimeMillis())=
        s.rows("commitments",32).map{Item(it.getString("key"),it.getString("answer"),it.getLong("until"),it.getBoolean("once"))}
            .filter{it.until==0L||it.until>now}
    private fun save(s:BrainStore,items:List<Item>)=s.saveCommitments(JSONArray(items.map{
        JSONObject().put("key",it.key).put("answer",it.answer).put("until",it.until).put("once",it.once)
    }))
    @Synchronized fun remove(s:BrainStore,item:Item):String{
        val all=list(s)
        if(item !in all)return "This promise is no longer active."
        return if(save(s,all-item))"Promise cancelled." else "Could not cancel."
    }
    @Synchronized fun command(s:BrainStore,raw:String,now:Long=System.currentTimeMillis()):String?{
        val q=key(raw)
        if(q in setOf("my promises","my commitments","list promises","mis compromisos","mis promesas","que promesas tienes","que compromisos tienes"))
            return list(s,now).joinToString("\n\n"){it.label()}.ifEmpty{"No active promises.\n$help"}
        val cancel=Regex("""^(?:forget|cancel|olvida|cancela|borra) (?:promise|la promesa|el compromiso) (?:de )?(.+)$""").matchEntire(q)
        if(cancel!=null)return list(s,now).find{it.key==cancel.groupValues[1]}?.let{remove(s,it)} ?: "Promise not found."
        val item=parse(raw,now) ?: return if(q.startsWith("quiero que recuerdes esta palabra")||
            Regex("""^(cuando|si|la proxima vez que|cada vez que) (te )?(diga|mencione|escriba|hablemos de) .*\b(responde|respondas|recuerdame|di)\b""").containsMatchIn(q))"No lo guardé. $help" else null
        val others=list(s,now).filterNot{it.key==item.key}
        if(others.size>=32)return "32 active promises. Cancel one first."
        return if(save(s,others+item))"Saved.\n"+item.label() else "Could not save."
    }
    @Synchronized fun match(s:BrainStore,message:String,now:Long=System.currentTimeMillis()):String?{
        val all=list(s,now)
        val q=" "+key(message)+" "
        val item=all.sortedByDescending{it.key.length}.firstOrNull{
            val k=it.key
            val plural=if(k.last() in "aeiou")"s" else "es"
            " $k " in q || " ${k}s " in q || " $k$plural " in q
        } ?: return null
        if(item.once&&!save(s,all-item))return "Could not close this promise."
        return item.answer
    }
}
