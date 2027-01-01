package com.francorolhaiser.digi.phone.brain

import android.content.Context
import java.util.*
import java.text.SimpleDateFormat
import org.json.JSONObject

/** Only stable UI identifiers and aggregate counts. No raw touch coordinates or event stream. */
internal object Usage{
    val pages=listOf("System","Chat","Mind","Home","Lab")
    val controls=("Update|Theme|Size|Enable|Animations|Translucent widget|Snap to edge|Haptic feedback|Pet sound|State symbols|Measure app time|Usage permission|View today|Hide in apps|Clear app time|Your name|Companion name|Save memories|Restore memories|Sprite credits|Copy chat|Set up model|Send|Cancel|Deep thinking|Rate reply|Wi-Fi only|Download|Discard|Save installed model|Download Gemma LoRA|Import model|Choose engine|Stop initiative|Autonomous initiative|Screen-off rest|Start background service|Stop service|Social invitations|Run one cycle|Sleep now|Accept|Later|Undo|History|Promises|Guide|Memory inspector|Search|Edit|Delete|Pin|Preferences|Clear preferences|Export preferences|Start Inference|Start Conversation|Start Memory|Publish to GitHub|Save JSON|Review usage|Publish usage|Clear counters|Record locally|Chat shortcut|Toggle widget|Sleep|Greetings|Context|Status|Open memory|Usage|Widget settings|Model library|Performance|Instincts|Social|Local model|Device|Chat preferences|Notes and actions|Profile|Open Chat|Open Home|Open System|Open Lab|Open Mind|Chat started|Chat completed|Chat cancelled|Chat error|Widget · pat|Widget · move|Widget · shake|Widget · pose|Widget · open|Widget · Send|Widget · History|Widget · Mind|Widget · ×|Widget · Accept|Widget · Later|Widget · Cancel|Widget · burst|Rest complete|Automatic rest|Manual cycle|Automatic greeting|Lab started|Lab cancelled|Lab complete|Lab partial|Lab error|Contact and greetings|Usage report|Local usage|Context ring|Permissions|App activity|Identity|Storage|Last sleep|Edit memory|Delete memory|Pin memory|Widget · Settings|Reset|Close").split("|").toSet()
    private fun db(c:Context)=c.getSharedPreferences("digi_controls_85",0)
    fun enabled(c:Context)=db(c).getBoolean("active",true)
    @Synchronized fun enable(c:Context,v:Boolean)=db(c).edit().putBoolean("active",v).apply()
    @Synchronized fun clear(c:Context)=db(c).edit().clear().putBoolean("active",enabled(c)).apply()
    private fun day(t:Long)=(t+TimeZone.getDefault().getOffset(t))/86400000L
    private fun read(c:Context,now:Long):JSONObject{
        val p=db(c)
        val data=runCatching{JSONObject(p.getString("month","{}")!!)}.getOrDefault(JSONObject())
        for(key in data.keys().asSequence().toList())if(day(now)-key.toLong() !in 0L..29L)data.remove(key)
        return data
    }
    @Synchronized private fun add(c:Context,keys:List<String>,value:Long,now:Long){
        if(!enabled(c)||keys.isEmpty())return
        val data=read(c,now)
        val k=day(now).toString()
        val d=data.optJSONObject(k)?:JSONObject()
        for(key in keys)d.put(key,d.optLong(key)+value)
        db(c).edit().putString("month",data.put(k,d).toString()).apply()
    }
    fun hit(c:Context,k:String,ms:Long=0L,now:Long=System.currentTimeMillis()){
        if(k in controls||k in pages)add(c,listOf((if(ms>0)"time/" else "hit/")+k),ms.coerceAtLeast(1),now)
    }
    fun visible(c:Context,page:Int,ids:Set<String>){
        if(page in pages.indices)add(c,ids.filter{it in controls}.map{"seen/$page/$it"},1,System.currentTimeMillis())
    }
    fun tap(c:Context,page:Int,cell:Int){
        if(page in pages.indices&&cell in 0..11)add(c,listOf("zone/$page/$cell"),1,System.currentTimeMillis())
    }
    @Synchronized fun report(c:Context,now:Long=System.currentTimeMillis()):PublicLab{
        val data=read(c,now)
        db(c).edit().putString("month",data.toString()).apply()
        val days=data.keys().asSequence().sorted().map{data.getJSONObject(it)}.toList()
        fun count(id:String)=days.sumOf{it.optLong(id)}
        fun active(id:String)=days.count{it.optLong(id)>0}
        fun views(k:String)=pages.indices.sumOf{count("seen/$it/$k")}
        val body=buildString{
            append("Last 30 calendar days through "+SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date(now))+" · "+days.size+" days with activity\n")
            append("Visits · foreground seconds · taps by zone (4 rows, left to right)\n")
            for((i,k) in pages.withIndex()){
                append("$k · "+count("hit/$k")+" · "+count("time/$k")/1000+" s · ")
                append((0..11).chunked(3).joinToString(" / "){it.joinToString(" "){j->count("zone/$i/$j").toString()}}+"\n")
            }
            append("\nControl or event · uses · active days · visible visits by screen\n")
            append("Visible means at least half shown and enabled during a sample. No sample does not imply disuse. Widget gestures and events have no visibility sample.\n")
            for(k in controls.sortedByDescending{count("hit/$it")}){
                val n=count("hit/$k")
                val seen=pages.mapIndexedNotNull{i,page->count("seen/$i/$k").takeIf{it>0}?.let{"$page $it"}}
                if(n>0||views(k)>0)append("$k · $n · "+active("hit/$k")+" · "+seen.joinToString().ifBlank{"—"}+"\n")
            }
            append("\nNo recorded use or exposure\n"+controls.filter{count("hit/$it")==0L&&views(it)==0L}.joinToString(", "))
        }
        return PublicLab("Digi 0.8.8 · Interface usage",body)
    }
}
