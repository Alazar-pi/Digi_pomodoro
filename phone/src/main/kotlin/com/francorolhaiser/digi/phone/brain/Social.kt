package com.francorolhaiser.digi.phone.brain

import java.util.Calendar
import kotlin.math.*
import org.json.JSONObject

/** Local scheduling only, no model updates. */
internal object Social {
    const val minute=60000L
    const val window=30*24*60*minute
    fun grow(s:Double,ms:Long,half:Double)=1-(1-s)*2.0.pow(-ms.coerceAtLeast(0)/half)
    fun satisfy(s:Double,n:Double)=s*2.0.pow(-1/n)
    private fun median(values:List<Double>,initial:Double):Double{
        if(values.size<3)return initial
        val list=values.sorted()
        return (list[(list.size-1)/2]+list[list.size/2])/2
    }
    private fun hour(t:Long)=Calendar.getInstance().apply{timeInMillis=t}.get(Calendar.HOUR_OF_DAY)
    private fun events(s:BrainStore,t:Long)=s.rows("social_trace",1500).filter{t-it.optLong("time") in 0..window}
    private fun forecast(s:BrainStore,t:Long,at:Int):JSONObject{
        val events=events(s,t)
        val sessions=events.filter{it.optString("type")=="session"&&it.optBoolean("spontaneous")}
        val half=median(sessions.map{it.optLong("gap").toDouble()}.filter{it in (15*minute).toDouble()..window.toDouble()},120.0*minute)
            .coerceIn(30.0*minute,1440.0*minute)
        val n=median(sessions.map{it.optInt("count").toDouble()},6.0).coerceIn(1.0,40.0)
        val outcomes=events.filter{it.optString("type")=="outcome"&&it.optInt("hour")==at}
        val q=(1.0+outcomes.count{it.optBoolean("accepted")})/(outcomes.size+2)
        val last=s.long("shadow_at").takeIf{it>0}?:s.long("needs_since").takeIf{it>0}?:t
        val need=grow(s.number("shadow_ppm",200000)/1e6,t-last,half)
        return JSONObject().put("Tminutes",half/minute).put("N",n).put("Q",q).put("S",need).put("P",need*q)
            .put("hour",at).put("samples",outcomes.size).put("sessions",sessions.size)
    }
    private fun log(s:BrainStore,t:Long,kind:String,row:JSONObject){
        s.append("social_trace",row.put("type",kind).put("time",t),1500)
    }
    fun allowed(s:BrainStore,t:Long):Boolean{
        val since=t-s.long("invite_at")
        if(since<90*minute)return false
        val outcomes=events(s,t).filter{it.optString("type")=="outcome"}
        val slot=outcomes.filter{it.optInt("hour")/4==hour(t)/4}
        val declines=outcomes.asReversed().takeWhile{!it.optBoolean("accepted")}.size
        val probability=(1.0+slot.count{it.optBoolean("accepted")})/(2+slot.size)
        val pause=when{declines>=3->720;declines>=2->360;else->90}
        return since>=pause*minute&&(slot.size<3||probability>=0.35||since>=24*60*minute)
    }
    private fun finish(s:BrainStore,t:Long){
        val last=s.long("shadow_last")
        if(last==0L||t-last<15*minute)return
        log(s,last,"session",JSONObject().put("count",s.number("shadow_count")).put("spontaneous",s.flag("shadow_free")).put("gap",s.long("shadow_gap")))
        s.putLong("shadow_last",0)
    }
    @Synchronized fun shown(s:BrainStore,t:Long=System.currentTimeMillis()){
        expire(s,t)
        s.putLong("shadow_offer",t)
        log(s,t,"shown",forecast(s,t,hour(t)))
    }
    @Synchronized fun outcome(s:BrainStore,yes:Boolean,t:Long=System.currentTimeMillis()){
        val start=s.long("shadow_offer")
        if(start==0L)return
        val accepted=yes&&t-start<=15*minute
        val row=forecast(s,t,hour(start))
        val q=row.getDouble("Q")
        log(s,t,"outcome",row.put("accepted",accepted).put("delayMs",t-start).put("bits",-log2(if(accepted)q else 1-q))
            .put("error",(if(accepted)1.0 else 0.0)-q))
        s.putLong("shadow_offer",0)
    }
    @Synchronized fun expire(s:BrainStore,t:Long=System.currentTimeMillis()){
        finish(s,t)
        if(t-s.long("shadow_offer")>15*minute)outcome(s,false,t)
    }
    @Synchronized fun event(s:BrainStore,kind:String,t:Long=System.currentTimeMillis()){
        expire(s,t)
        if(kind=="pat"){
            val old=s.long("shadow_pat")
            s.putLong("shadow_pat",t)
            if(t-old in 0..9999L)return
        }
        val invited=s.long("shadow_offer")!=0L
        if(invited)outcome(s,true,t)
        if(s.long("shadow_last")==0L){
            val prev=s.long("shadow_start_free")
            s.flag("shadow_free",!invited,true)
            s.putLong("shadow_gap",if(prev==0L)0 else t-prev)
            if(!invited)s.putLong("shadow_start_free",t)
            s.number("shadow_count",0,true)
        }
        s.number("shadow_count",s.number("shadow_count")+1,true)
        s.putLong("shadow_last",t)
        val row=forecast(s,t,hour(t))
        val after=satisfy(row.getDouble("S"),row.getDouble("N"))
        s.number("shadow_ppm",(after*1e6).roundToInt(),true)
        s.putLong("shadow_at",t)
        log(s,t,kind,row.put("after",after).put("invited",invited))
    }
    @Synchronized fun snapshot(s:BrainStore,actual:Int,full:Boolean=false):JSONObject{
        val t=System.currentTimeMillis()
        expire(s,t)
        val j=forecast(s,t,hour(t)).put("actualPercent",actual)
        if(full)j.put("social",org.json.JSONArray(events(s,t))).put("metrics",org.json.JSONArray(s.rows("metrics",160)))
            .put("memorySignals",s.text("reinforcement","{}").let{JSONObject(it)})
        return j
    }
}
