package com.francorolhaiser.digi.phone.memory

import com.francorolhaiser.digi.phone.storage.StorageContract
import android.content.Context
import com.francorolhaiser.digi.phone.agent.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal object DigiMemory {
    // Retain prior settings and learned avoidance; do not touch timer/history files.
    fun prefs(c:Context)=c.getSharedPreferences(StorageContract.BODY_AND_SETTINGS,Context.MODE_PRIVATE)
    private fun data(c:Context)=c.getSharedPreferences(StorageContract.IDENTITY,Context.MODE_PRIVATE)
    data class Identity(val id:String,val name:String,val born:Long)
    @Synchronized fun identity(c:Context):Identity {
        val p=data(c)
        var id=p.getString("id",null); var born=p.getLong("born",0)
        if(id.isNullOrBlank()||born<=0){
            id=UUID.randomUUID().toString();born=System.currentTimeMillis()
            check(p.edit().putString("id",id).putLong("born",born).putInt("schema",1).commit())
        }
        return Identity(id!!,p.getString("name","Digi")?:"Digi",born)
    }
    data class BodyState(val x:Float,val y:Float,val pose:String)
    fun body(c:Context):BodyState {val p=data(c);return BodyState(p.getFloat("body_x",.83f).takeIf{it.isFinite()}?.coerceIn(0f,1f)?:.83f,p.getFloat("body_y",.83f).takeIf{it.isFinite()}?.coerceIn(0f,1f)?:.83f,p.getString("body_pose","AUTO")?:"AUTO")}
    fun saveBody(c:Context,body:BodyState){data(c).edit().putFloat("body_x",body.x).putFloat("body_y",body.y).putString("body_pose",body.pose).apply()}
    fun storeSkillCatalog(c:Context,ids:List<String>){data(c).edit().putInt("skills_schema",1).putString("skill_ids",ids.joinToString(",")).apply()}
    fun skillIds(c:Context)=data(c).getString("skill_ids","").orEmpty().split(',').filter{it.isNotBlank()}
    fun rename(c:Context,name:String){data(c).edit().putString("name",name.trim().take(32).ifBlank{"Digi"}).apply()}
    fun avoidance(c:Context)=prefs(c).getString("floating_avoidance","").orEmpty().split(',').mapNotNull{it.toFloatOrNull()?.takeIf{v->v.isFinite()}}.toFloatArray()
    fun saveAvoidance(c:Context,values:FloatArray){prefs(c).edit().putString("floating_avoidance",values.joinToString(",")).apply()}
    private fun log(c:Context)=c.getSharedPreferences(StorageContract.DIAGNOSTICS,Context.MODE_PRIVATE)
    @Synchronized fun record(c:Context,t:Trace){
        val p=log(c);val old=runCatching{JSONArray(p.getString("events","[]"))}.getOrDefault(JSONArray())
        val arr=JSONArray();for(i in (old.length()-79).coerceAtLeast(0) until old.length())arr.put(old.optJSONObject(i))
        arr.put(JSONObject().put("time",t.atMillis).put("event",t.event.name).put("goal",t.goal.take(100)).put("action",t.action.take(60)).put("outcome",t.result.outcome.name).put("detail",t.result.detail.take(120)))
        p.edit().putString("events",arr.toString()).apply()
    }
    @Synchronized fun history(c:Context):List<String>{
        val arr=runCatching{JSONArray(log(c).getString("events","[]"))}.getOrDefault(JSONArray())
        return (arr.length()-1 downTo 0).mapNotNull{arr.optJSONObject(it)?.let{j->
            val ts=java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(j.optLong("time")))
            "$ts · ${j.optString("event")} · ${j.optString("goal")} · ${j.optString("outcome")}: ${j.optString("detail")}"
        }}
    }
    @Synchronized fun clearHistory(c:Context){log(c).edit().clear().apply()}
}
