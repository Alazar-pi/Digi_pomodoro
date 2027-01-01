package com.francorolhaiser.digi.phone.brain

import com.francorolhaiser.digi.phone.storage.StorageContract

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

/** Bounded private memory, kept separately from v0.55 identity and avoidance. */
internal class BrainStore(context:Context,scope:String=StorageContract.COGNITION){
    private val p=context.getSharedPreferences(scope,Context.MODE_PRIVATE)
    fun styleCommit(v:Int,prev:Int,batch:Long)=p.edit().putInt("style_v",v).putInt("style_prev",prev).putLong("style_done",batch).commit()
    fun qCommit(v:Int,prev:Int)=p.edit().putInt("q_revision",v).putInt("q_prev",prev).commit()
    fun flag(k:String,d:Boolean=false)=k!="style" && p.getBoolean(k,d)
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
    fun saveOrientation(text:String)=p.edit().putString("orientation_v1",text).commit()
    @Synchronized fun preference(q:String,a:String,original:String){
        val list=rows("preferences",100).filterNot{it.optString("q")==q}.takeLast(99)
        val item=JSONObject().put("q",q).put("a",a).put("original",original)
            .put("source",if(a==original)"approved" else "corrected").put("time",System.currentTimeMillis())
        put("preferences",JSONArray(list+item).toString())
    }
    fun saveCommitments(data:JSONArray)=p.edit().putString("commitments",data.toString()).commit()
    @Synchronized fun visiblePair(question:String,name:String,answer:String){
        val visible=JSONArray(rows("chat",22))
        visible.put(JSONObject().put("role","Tú").put("text",question))
        visible.put(JSONObject().put("role",name).put("text",answer))
        p.edit().putString("active_chat",JSONArray(working()).toString()).putString("chat",visible.toString()).apply()
    }
    fun working()=rows(if(p.contains("active_chat"))"active_chat" else "chat",64)
    fun lines()=working().map{it.optString("role")+": "+it.optString("text")}
    @Synchronized fun chat(role:String,text:String){
        val row=JSONObject().put("role",role).put("text",text.take(1200))
        val active=JSONArray()
        working().takeLast(63).forEach{active.put(it)}
        active.put(row)
        val visible=JSONArray()
        rows("chat",23).forEach{visible.put(it)}
        visible.put(row)
        p.edit().putString("chat",visible.toString()).putString("active_chat",active.toString()).apply()
    }
    fun excerpt(lines:List<String>):String{
        return lines.map{ContextWindow.clip(it,92)}.joinToString(" · ").take(800)
    }
    fun turns():List<Turn> = working().zipWithNext().mapNotNull{(q,a)->
        if(q.optString("role")=="Tú"&&a.optString("role")!="Tú"&&!Dialogue.reject(q.optString("text"),a.optString("text")))
            Turn(q.optString("text"),a.optString("text")) else null
    }
    fun loadPercent()=ConversationPlan.percent(number("chat_tokens"))
    fun meter(tokens:Int){
        p.edit().putBoolean("chat_estimated",tokens<=0).putInt("chat_tokens",if(tokens>0)tokens else ConversationPlan.estimate(lines())).apply()
    }
    @Synchronized fun shorten(summary:String){
        val active=JSONArray()
        for(t in ConversationPlan.keep(turns())){
            active.put(JSONObject().put("role","Tú").put("text",t.question))
            active.put(JSONObject().put("role","Digi").put("text",t.answer))
        }
        val chunks=JSONArray()
        notes().takeLast(11).forEach{chunks.put(it)}
        chunks.put(JSONObject().put("time",System.currentTimeMillis()).put("kind","Conversación").put("text",summary.take(850)))
        check(p.edit().putString("chat_notes",chunks.toString()).putString("active_chat",active.toString())
            .putLong("chat_compacted",System.currentTimeMillis()).commit())
        meter(0)
    }
    fun notes()=rows("chat_notes",12)
    fun carry()=notes().lastOrNull()?.optString("text").orEmpty()
    /** Retain the original evidence, not an invented summary. Only explicit personal information is selected. */
    private fun idOf(value:String)=java.security.MessageDigest.getInstance("SHA-256").digest(Guide.norm(value).toByteArray()).take(12).joinToString(""){"%02x".format(it)}
    private fun signals()=JSONObject(text("reinforcement","{}"))
    fun stats(value:String)=signals().optJSONObject(idOf(value))?:JSONObject()
    fun inspection()=Recall.current(facts()).asReversed()
    @Synchronized fun observeUser(message:String,now:Long=System.currentTimeMillis()){
        if(!Evidence.accepts(message))return
        val stats=signals()
        val day=java.text.SimpleDateFormat("yyyyMMdd",java.util.Locale.US).format(Date(now))
        val key=idOf(message)
        val item=stats.optJSONObject(key)?:JSONObject().put("first",now).put("source","Chat")
        if(day!=item.optString("day"))item.put("days",item.optInt("days")+1)
        item.put("day",day).put("last",now).put("mentions",item.optInt("mentions")+1)
        stats.put(key,item)
        if(stats.length()>384)stats.keys().asSequence().filterNot{stats.getJSONObject(it).optBoolean("pin")}.minByOrNull{stats.getJSONObject(it).optLong("last")}?.let{stats.remove(it)}
        put("reinforcement",stats.toString())
        append("memory_pending",JSONObject().put("time",now).put("kind","Usuario").put("text",message),128)
    }
    @Synchronized fun revise(old:String,next:String?,pin:Boolean=false){
        check(old in inspection()){"This memory changed. Refresh the list."}
        val meta=signals()
        val entry=meta.optJSONObject(idOf(old))?:JSONObject()
        if(next==old){
            entry.put("pin",pin);meta.put(idOf(old),entry)
            put("reinforcement",meta.toString());return
        }
        require(next==null||Evidence.accepts(next)){"Use one short personal statement such as “I like painting.”"}
        val retained=inspection().filterNot{it==old}.toSet()
        val editor=p.edit()
        for(bucket in listOf("autobiography","memory_pending")){
            val rows=rows(bucket,256).filter{when(it.optString("kind")){
                "Usuario"->it.optString("text") in retained
                "Resumen de descanso"->false
                else->true
            }}
            editor.putString(bucket,JSONArray(rows).toString())
        }
        meta.remove(idOf(old))
        check(editor.putString("reinforcement",meta.toString()).putString("sleep_focus",JSONArray(focus().filter{it in retained}).toString())
            .putString("last_sleep","").putString("chat_notes","[]").putString("active_chat","[]").putInt("chat_tokens",0).commit())
        if(next!=null){
            observeUser(next)
            val updated=signals()
            updated.getJSONObject(idOf(next)).put("source","Edited").put("pin",pin)
            put("reinforcement",updated.toString())
        }
    }
    fun important(now:Long=System.currentTimeMillis()):List<String>{
        val meta=signals()
        return Recall.current(facts()).asReversed().sortedByDescending{f->
            val info=meta.optJSONObject(idOf(f))?:JSONObject()
            val age=((now-info.optLong("last",now))/86400000L).coerceAtLeast(0)
            (if(info.optBoolean("pin"))10000.0 else 0.0)+
                kotlin.math.ln(1.0+info.optInt("days"))+kotlin.math.ln(1.0+info.optInt("uses"))+
                1.0/(1+age)+if(Recall.correction(f))1.5 else 0.0
        }
    }
    @Synchronized fun consolidateMemory(summary:String="",now:Long=System.currentTimeMillis(),chosen:List<String> = emptyList()){
        val previous=rows("autobiography",256)
        val candidates=rows("memory_pending",128)+rows("diary",64).filter{it.optString("kind")=="Habilidad desbloqueada"||it.optString("kind")=="Actividad compartida"}
        val reviewed=if(summary.isBlank())emptyList()else listOf(JSONObject().put("time",now).put("kind","Resumen de descanso").put("text",summary.take(850)))
        val priority=important(now).take(200).toSet()
        val valid=Recall.current(facts()).toSet()
        val pool=(previous+reviewed+candidates).asReversed().distinctBy{it.optString("kind")+":"+it.optString("text")}
            .filter{it.optString("kind")!="Usuario"||it.optString("text") in valid}
        val keep=pool.sortedByDescending{it.optString("text") in priority}.take(256).toSet()
        val merged=pool.filter{it in keep}.asReversed()
        val a=JSONArray();merged.forEach{a.put(it)}
        // Atomic transition: if the commit fails, the pending queue remains intact.
        check(p.edit().putString("autobiography",a.toString()).putString("memory_pending","[]")
            .putString("last_sleep",summary).putBoolean("sleep_generated",chosen.isNotEmpty())
            .putString("sleep_focus",JSONArray((chosen+focus()).distinct().take(12)).toString()).putString("active_chat","[]").putString("chat_notes","[]")
            .putInt("chat_tokens",0).putBoolean("chat_estimated",false).putInt("rest_count",number("rest_count")+1).putLong("rested_at",now).putInt("wake_turns",0).commit()){"No se pudo confirmar la consolidación"}
    }
    fun facts()=(rows("autobiography",256)+rows("memory_pending",128))
        .filter{it.optString("kind")=="Usuario"}.map{it.optString("text")}.filter{Evidence.accepts(it)}
    fun focus():List<String>{
        val list=array("sleep_focus")
        return (0 until list.length()).map{list.optString(it)}.filter{it.isNotBlank()}
    }
    @Synchronized fun recall(message:String,track:Boolean=false):String{
        val facts=facts()
        val selected=(important().take(5)+focus()).distinct()
        val matches=Recall.rank(message,facts,selected)
        val use=if(Guide.norm(message) in listOf("what do you remember about me","what do you know about me","que sabes de mi","que recuerdas de mi","que recordas de mi"))important().take(3) else matches
        val result=Evidence.fit(use.map{"«"+it+"»"},530)
        if(track&&result.isNotBlank()){
            val meta=signals()
            for(f in use)if("«$f»" in result){
                val entry=meta.optJSONObject(idOf(f))?:JSONObject()
                entry.put("uses",entry.optInt("uses")+1).put("recalled",System.currentTimeMillis())
                meta.put(idOf(f),entry)
            }
            put("reinforcement",meta.toString())
        }
        return result
    }
    fun extract():String{
        val pending=rows("memory_pending",128).map{it.optString("text")}
        val messages=working().filter{it.optString("role")=="Tú"}.map{it.optString("text")}.filter{Evidence.accepts(it)}
        return Evidence.fit((pending+messages).distinct().map{"«"+it+"»"},840)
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
