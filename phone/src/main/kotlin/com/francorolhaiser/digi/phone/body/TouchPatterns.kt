package com.francorolhaiser.digi.phone.body

import kotlin.math.hypot

/** Classify a burst only after it ends. Event times are monotonic milliseconds. */
internal class TapSeries {
    enum class Action { NONE, PAT, CHAT, ESCAPE }
    private val recent=java.util.ArrayDeque<Long>()
    private var burst=0
    private var last=0L
    val delay get()=if(burst==1)350L else 280L
    fun expired(now:Long)=burst>0 && now-last>delay
    fun reset(){recent.clear();burst=0;last=0}
    fun tap(now:Long):Action {
        while(recent.isNotEmpty()&&now-recent.first>3200L)recent.removeFirst()
        recent.addLast(now);last=now;burst++
        if(recent.size>=6){reset();return Action.ESCAPE}
        return Action.NONE
    }
    fun finish():Action {
        val count=burst;burst=0
        if(count==2){reset();return Action.CHAT}
        return if(count>0)Action.PAT else Action.NONE
    }
}

/** Raw screen path in dp. Each reversal needs a full return stroke, not just a velocity sign change. */
internal class ShakePath {
    private var ax=0f;private var ay=0f
    private var ux=0f;private var uy=0f
    private var last=0L;private var begin=0L
    private var turns=0
    val warning get()=turns>=2
    fun reset(x:Float,y:Float,ms:Long){
        ax=x;ay=y;ux=0f;uy=0f;last=ms;begin=ms;turns=0
    }
    fun sample(x:Float,y:Float,ms:Long):Boolean{
        if(ms<last||ms-last>270L||ms-begin>1450L){reset(x,y,ms);return false}
        val dx=x-ax;val dy=y-ay
        val len=hypot(dx,dy)
        if(ux==0f&&uy==0f){
            if(len>=28f){ux=dx/len;uy=dy/len;ax=x;ay=y;last=ms}
            return false
        }
        val along=dx*ux+dy*uy
        if(along>=1f){ax=x;ay=y;return false}
        if(along<=-28f&&along<=-.72f*len){
            ux=dx/len;uy=dy/len;ax=x;ay=y;last=ms
            turns++
            return turns>=4
        }
        if(len>=60f&&along>-.72f*len)reset(x,y,ms)
        return false
    }
}

internal object GestureChecks {
    @JvmStatic fun main(args:Array<String>){
        val taps=TapSeries()
        fun burst(n:Int):TapSeries.Action{
            taps.reset()
            repeat(n){if(taps.tap(it*130L)==TapSeries.Action.ESCAPE)return TapSeries.Action.ESCAPE}
            return taps.finish()
        }
        check(burst(1)==TapSeries.Action.PAT)
        check(burst(2)==TapSeries.Action.CHAT)
        check(burst(3)==TapSeries.Action.PAT)
        check(burst(6)==TapSeries.Action.ESCAPE)
        taps.reset()
        repeat(6){check((taps.tap(it*500L)==TapSeries.Action.ESCAPE)==(it==5));taps.finish()}
        repeat(10){check(taps.tap(it*1000L)==TapSeries.Action.NONE);check(taps.finish()==TapSeries.Action.PAT)}
        taps.reset();taps.tap(0);check(!taps.expired(340)&&taps.expired(351));taps.reset()
        check(taps.finish()==TapSeries.Action.NONE)
        fun path(dx:Float,dy:Float,dt:Long,zigzag:Boolean=true):Boolean{
            val s=ShakePath();s.reset(0f,0f,0)
            for(i in 1..12){
                val sign=if(zigzag)i%2 else i
                if(s.sample(dx*sign,dy*sign,dt*i))return true
            }
            return false
        }
        check(path(44f,0f,110)&&path(0f,45f,110)&&path(24f,-24f,110))
        check(!path(9f,7f,20)&& !path(80f,0f,480)&& !path(50f,0f,50,false))
        val path=ShakePath();path.reset(0f,0f,0)
        for(i in 1..5){
            for(j in 1..8){
                val pos=if(i%2==1)j*5f else 40f-j*5f
                val fired=path.sample(pos,0f,((i-1)*8+j)*13L)
                if(fired){check(i==5);break}
            }
            if(i==3)check(path.warning)
        }
        check(path.warning)
        repeat(40){seed->
            val m=FloatingDigiModel(seed,FloatArray(25){if(it%5==0)19f else 0f})
            m.moveTo(if(seed%2==0).8f else .2f,.5f)
            check(m.grab(.8f));m.escape();m.release()
            check(m.mood==FloatingDigiModel.Mood.ANNOYED&&!m.grab(2f))
            m.pat();m.reflectSleep(true)
            check(m.upset)
            repeat(14){m.step(.08f,false)}
            check(m.fleeing)
            repeat(50){m.step(.08f,false)}
            check(m.hiding&& (m.x<.05f||m.x>.95f))
            repeat(260){m.step(.08f,false)}
            check(!m.upset&&!m.hiding&&m.grab(.1f))
            m.release();check(m.mood==FloatingDigiModel.Mood.JOY)
        }
        println("GestureChecks: taps, double tap, bursts, shake directions, jitter, drag and 40 escape/recovery cycles passed")
    }
}
