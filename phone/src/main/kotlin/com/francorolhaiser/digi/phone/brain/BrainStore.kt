package com.francorolhaiser.digi.phone.brain

import com.francorolhaiser.digi.phone.storage.StorageContract

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Bounded private memory, kept separately from v0.55 identity and avoidance. */
internal class BrainStore(context:Context){
    private val p=context.getSharedPreferences(StorageContract.COGNITION,Context.MODE_PRIVATE)
    fun styleCommit(v:Int,prev:Int,batch:Long)=p.edit().putInt("style_v",v).putInt("style_prev",prev).putLong("style_done",batch).commit()
    fun qCommit(v:Int,prev:Int)=p.edit().putInt("q_revision",v).putInt("q_prev",prev).commit()
    fun flag(k:String,d:Boolean=false)=p.getBoolean(k,d)
    fun flag(k:String,v:Boolean,write:Boolean){if(write)p.edit().putBoolean(k,v).apply()}
    fun text(k:String,d:String="")=p.getString(k,d)?:d
    fun put(k:String,v:String){p.edit().putString(k,v).apply()}
    fun number(k:String,d:Int=0)=p.getInt(k,d)
    fun number(k:String,v:Int,write:Boolean){if(write)p.edit().putInt(k,v).apply()}
    fun long(k:String,d:Long=0)=p.getLong(k,d)
    fun putLong(k:String,v:Long){p.edit().putLong(k,v).apply()}
    private fun array(k:String)=runCatching{JSONArray(text(k,"[]"))}.getOrDefault(JSONArray())
    @Synchronized fun append(k:String,value:JSONObject,limit:Int=64){
        val a=array(k);val b=JSONArray()
        for(i in (a.length()-limit+1).coerceAtLeast(0) until a.length())b.put(a.optJSONObject(i))
        b.put(value);put(k,b.toString())
    }
    @Synchronized fun rows(k:String,limit:Int=64):List<JSONObject>{
        val a=array(k)
        return ((a.length()-limit).coerceAtLeast(0) until a.length()).mapNotNull{a.optJSONObject(it)}
    }
    fun diary(kind:String,message:String){
        val cleaned=message.trim().take(850);if(cleaned.isBlank())return
        if(rows("diary",1).lastOrNull()?.optString("text")==cleaned)return
        append("diary",JSONObject().put("time",System.currentTimeMillis()).put("kind",kind).put("text",cleaned))
    }
    fun chat(role:String,text:String)=append("chat",JSONObject().put("role",role).put("text",text.take(1200)),24)
    /** Retain the original evidence, not an invented summary. Only explicit personal information is selected. */
    @Synchronized fun observeUser(message:String){
        val explicit=Regex("(?i)^(?:me llamo|mi nombre es|llámame|llamame) +([\\p{L}][\\p{L} .'-]{0,48})[.!]?$").matchEntire(message.trim())
        val shortName=if(text("user_name").isBlank()&&flag("awaiting_name")&&message.matches(Regex("[\\p{L}][\\p{L}'-]{1,24}(?: [\\p{L}'-]{2,24})?"))&&message.lowercase() !in listOf("no","hola","no sé","no quiero","gracias"))message else null
        val name=explicit?.groupValues?.get(1)?.trim()?.trimEnd('.')?:shortName
        if(name!=null){put("user_name",name);flag("awaiting_name",false,true)}
        else if(flag("awaiting_name"))flag("awaiting_name",false,true)
        if(name!=null||Regex("(?i)^(recuerda|recordá|acuérdate|me gusta|no me gusta|prefiero|mi cumpleaños|vivo en|estudio|soy)\\b").containsMatchIn(message.trim())){
            append("memory_pending",JSONObject().put("time",System.currentTimeMillis()).put("kind","Usuario").put("text",message.take(500)),128)
        }
    }
    @Synchronized fun consolidateMemory(){
        val previous=rows("autobiography",256)
        val candidates=rows("memory_pending",128)+rows("diary",64).filter{it.optString("kind")=="Habilidad desbloqueada"||it.optString("kind")=="Actividad compartida"}
        val merged=(previous+candidates).distinctBy{it.optString("kind")+":"+it.optString("text")}.takeLast(256)
        val a=JSONArray();merged.forEach{a.put(it)}
        // Atomic transition: if the commit fails, the pending queue remains intact.
        p.edit().putString("autobiography",a.toString()).putString("memory_pending","[]").commit()
    }
    fun recall(message:String):String{
        val query=message.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter{it.length>=4}.toSet()
        return (rows("autobiography",256)+rows("memory_pending",128)).distinctBy{it.optString("text")}
            .map{row->row to query.count{it in row.optString("text").lowercase()}}
            .filter{it.second>0}.sortedByDescending{it.second}.take(5).joinToString("\n"){it.first.optString("text")}.take(1400)
    }
    fun recipes():List<Recipe> = rows("recipes",20).mapNotNull{j->
        val a=j.optJSONArray("steps")?:return@mapNotNull null
        Recipe(j.optString("challenge"),(0 until a.length()).map{a.optString(it)}).takeIf{RecipeLab.verify(it).accepted}
    }
    @Synchronized fun saveRecipe(recipe:Recipe):Boolean{
        val old=recipes()
        if(!RecipeLab.isImprovement(recipe,old.firstOrNull{it.challenge==recipe.challenge}))return false
        val updated=old.filterNot{it.challenge==recipe.challenge}+recipe
        put("recipes",JSONArray().apply{updated.forEach{put(JSONObject().put("challenge",it.challenge).put("steps",JSONArray(it.steps)))}}.toString())
        append("skill_history",JSONObject().put("time",System.currentTimeMillis()).put("id",recipe.id).put("steps",recipe.steps.size),20)
        return true
    }
    /** Commit active and previous together; either both are persisted or neither. */
    @Synchronized fun commitLearning(next:String,previous:String)=p.edit()
        .putString("learn_checkpoint",next).putString("learn_previous",previous).commit()
    @Synchronized fun compact(){
        val seen=mutableSetOf<String>();val a=JSONArray()
        rows("diary").asReversed().forEach{if(seen.add(it.optString("kind")+":"+it.optString("text")))a.put(it)}
        val ordered=JSONArray();for(i in a.length()-1 downTo 0)ordered.put(a.optJSONObject(i))
        put("diary",ordered.toString())
    }
}
