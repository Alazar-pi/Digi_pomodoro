package com.francorolhaiser.digi.phone

import org.json.JSONObject
import java.net.URL

internal data class Release(val version:String,val bytes:Long,val hash:String){
    val url get()="https://github.com/Alazar-pi/Digi_pomodoro/releases/download/v$version/Digi.apk"
    companion object{
        const val endpoint="https://api.github.com/repos/Alazar-pi/Digi_pomodoro/releases/latest"
        fun trusted(u:URL)=u.protocol=="https" && u.port in listOf(-1,443) && u.userInfo==null &&
            u.host in setOf("api.github.com","github.com","release-assets.githubusercontent.com","objects.githubusercontent.com")
        private fun parts(v:String):List<Int>{
            require(Regex("""\d{1,6}\.\d{1,6}\.\d{1,6}""").matches(v))
            return v.split('.').map{it.toInt()}
        }
        fun parse(data:JSONObject,current:String):Release?{
            require(!data.getBoolean("draft") && !data.getBoolean("prerelease"))
            val tag=data.getString("tag_name")
            require(tag.startsWith("v"))
            val v=tag.drop(1)
            val cmp=parts(v).zip(parts(current)).firstOrNull{it.first!=it.second}?:return null
            if(cmp.first<cmp.second)return null
            val a=data.getJSONArray("assets")
            val apk=(0 until a.length()).map{a.getJSONObject(it)}.single{it.optString("name")=="Digi.apk"}
            val digest=apk.getString("digest")
            require(digest.matches(Regex("sha256:[0-9a-f]{64}")))
            val result=Release(v,apk.getLong("size"),digest.substringAfter(':'))
            require(result.bytes in 1L..300_000_000L && result.url==apk.getString("browser_download_url"))
            return result
        }
    }
}
