package com.francorolhaiser.digi.phone

import android.content.Context
import android.net.Uri
import com.francorolhaiser.digi.phone.memory.DigiMemory
import com.francorolhaiser.digi.phone.storage.StorageContract
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Only autobiographical records and identity, never permissions, models or executable recipes. */
internal object Archive {
    private fun memory(c:Context)=c.getSharedPreferences(StorageContract.COGNITION,0)
    private val buckets=mapOf("autobiography" to 256,"memory_pending" to 128,"diary" to 64)
    fun save(c:Context,uri:Uri){
        val id=DigiMemory.identity(c)
        val data=JSONObject().put("digiArchive",1).put("id",id.id).put("name",id.name).put("born",id.born)
        val p=memory(c)
        data.put("user",p.getString("user_name",""))
        for(k in buckets.keys)data.put(k,JSONArray(p.getString(k,"[]")))
        requireNotNull(c.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use{it.write(data.toString())}
    }
    fun read(c:Context,uri:Uri):JSONObject{
        val b=ByteArray(4*1024*1024)
        var n=0
        requireNotNull(c.contentResolver.openInputStream(uri)).use{src->
            while(n<b.size){
                val count=src.read(b,n,b.size-n)
                if(count<0)break
                n+=count
            }
        }
        require(n<b.size)
        val data=JSONObject(String(b,0,n,Charsets.UTF_8))
        require(data.getInt("digiArchive")==1)
        UUID.fromString(data.getString("id"))
        require(data.getString("name").length in 1..32 && data.getString("user").length<=80 && data.getLong("born")>0)
        for((k,max) in buckets){
            val a=data.getJSONArray(k);require(a.length()<=max)
            for(i in 0 until a.length()){
                val item=a.getJSONObject(i)
                require(item.getString("text").length<=1200&&item.getString("kind").length<=100&&item.getLong("time")>0)
            }
        }
        return data
    }
    fun merge(c:Context,data:JSONObject,identity:Boolean){
        val p=memory(c)
        val edit=p.edit()
        for((k,max) in buckets){
            val rows=mutableListOf<JSONObject>()
            for(a in listOf(JSONArray(p.getString(k,"[]")),data.getJSONArray(k))){
                for(i in 0 until a.length())rows.add(a.getJSONObject(i))
            }
            val saved=JSONArray()
            rows.distinctBy{Triple(it.optLong("time"),it.optString("kind"),it.optString("text"))}
                .sortedBy{it.optLong("time")}.takeLast(max).forEach{saved.put(it)}
            edit.putString(k,saved.toString())
        }
        if(p.getString("user_name","").isNullOrBlank()||identity)edit.putString("user_name",data.getString("user"))
        check(edit.commit())
        if(identity)check(c.getSharedPreferences(StorageContract.IDENTITY,0).edit()
            .putString("id",data.getString("id")).putString("name",data.getString("name")).putLong("born",data.getLong("born")).commit())
    }
}
