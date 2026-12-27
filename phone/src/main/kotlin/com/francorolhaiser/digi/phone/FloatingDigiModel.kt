package com.francorolhaiser.digi.phone

import kotlin.math.*
import kotlin.random.Random

/** Time in seconds, position in the available (safe) overlay travel rectangle. */
internal class FloatingDigiModel(seed:Int=Random.nextInt()){
    enum class Mood { IDLE,WALK,SLEEP,ATTENTION,MISCHIEF,DRAG,JOY,CURIOUS }
    var x=.83f; private set
    var y=.83f; private set
    var facingRight=true; private set
    var mood=Mood.IDLE; private set
    var patsLeft=0; private set
    private val rng=Random(seed)
    private var time=0f
    private var until=3f
    private var attentionAt=25f+rng.nextFloat()*25f
    private var prankAt=85f+rng.nextFloat()*55f
    private var tx=x;private var ty=y
    private var destination=Mood.IDLE
    private val touched=IntArray(9)
    private var prankExpires=0f
    private var noticedAt=-100f
    val walking get()=mood==Mood.WALK
    val wantsPats get()=mood==Mood.ATTENTION||mood==Mood.MISCHIEF
    fun moveTo(nx:Float,ny:Float){
        val next=nx.coerceIn(0f,1f)
        if(abs(next-x)>.005f)facingRight=next>x
        x=next;y=ny.coerceIn(0f,1f)
    }
    private fun go(nx:Float,ny:Float,after:Mood){
        tx=nx.coerceIn(.03f,.97f);ty=ny.coerceIn(.04f,.96f)
        destination=after;mood=Mood.WALK;until=time+20f
    }
    private fun settle(m:Mood){
        mood=m
        until=time+when(m){
            Mood.SLEEP->14f+rng.nextFloat()*15f
            Mood.ATTENTION->8f
            Mood.MISCHIEF->5f
            Mood.JOY->1.6f
            Mood.CURIOUS->1.2f
            else->3f+rng.nextFloat()*6f
        }
        if(m==Mood.MISCHIEF){patsLeft=2;prankExpires=time+5f}
    }
    /** A prank can never permanently obstruct the user; it expires even if ignored. */
    fun step(dt:Float,pranks:Boolean,allowedAttention:Boolean=true){
        time+=dt.coerceIn(0f,.5f)
        if(!pranks&&(mood==Mood.MISCHIEF||mood==Mood.WALK&&destination==Mood.MISCHIEF)){patsLeft=0;settle(Mood.IDLE)}
        if(!allowedAttention&&(wantsPats||mood==Mood.WALK&&destination==Mood.MISCHIEF)){patsLeft=0;settle(Mood.IDLE)}
        if(mood==Mood.DRAG)return
        if(mood==Mood.WALK){
            val dx=tx-x;val dy=ty-y;val d=hypot(dx,dy)
            val speed=.079f*dt
            if(d<=speed+.002f||time>=until){moveTo(tx,ty);settle(destination)}
            else moveTo(x+dx/d*speed,y+dy/d*speed)
            return
        }
        if(mood==Mood.MISCHIEF&&time>=prankExpires){
            patsLeft=0;go(if(x>.5f).96f else .04f,.82f,Mood.IDLE);return
        }
        if(time<until)return
        if(allowedAttention&&pranks&&time>=prankAt){
            prankAt=time+85f+rng.nextFloat()*65f
            val best=touched.indices.maxByOrNull{touched[it]}?:4
            // Only remember taps on Digi itself. No observation of other apps' touches.
            val nx=if(touched[best]==0).5f else ((best%3)+.5f)/3f
            val ny=if(touched[best]==0).48f else ((best/3)+.5f)/3f
            go(nx.coerceIn(.15f,.85f),ny.coerceIn(.20f,.72f),Mood.MISCHIEF)
        }else if(allowedAttention&&time>=attentionAt){
            attentionAt=time+40f+rng.nextFloat()*40f
            settle(Mood.ATTENTION)
        }else if(rng.nextFloat()<.32f){
            go(if(rng.nextBoolean()).04f else .96f,.88f,Mood.SLEEP)
        }else go(.08f+rng.nextFloat()*.84f,.1f+rng.nextFloat()*.80f,Mood.IDLE)
    }
    /** Only the foreground app changed; never inspect its contents. */
    fun noticeApp(){
        if(time-noticedAt<12f||mood !in listOf(Mood.IDLE,Mood.SLEEP))return
        noticedAt=time;facingRight=x<.5f;settle(Mood.CURIOUS)
    }
    fun pat(){
        val index=(y*3).toInt().coerceIn(0,2)*3+(x*3).toInt().coerceIn(0,2)
        touched[index]=(touched[index]+1).coerceAtMost(1000)
        if(mood==Mood.MISCHIEF&&patsLeft>0){
            patsLeft--;if(patsLeft==0)settle(Mood.JOY)
        }else{patsLeft=0;settle(Mood.JOY)}
    }
    /** A deliberate drag of >=700ms always overrides the joke. */
    fun grab(heldSeconds:Float):Boolean{
        if(mood==Mood.MISCHIEF&&patsLeft>0&&heldSeconds<.7f)return false
        patsLeft=0;mood=Mood.DRAG;return true
    }
    fun release(){if(mood==Mood.DRAG)settle(Mood.JOY)}
}
