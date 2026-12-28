package com.francorolhaiser.digi.phone.body

import kotlin.math.*
import kotlin.random.Random

/** Time in seconds, position in the available (safe) overlay travel rectangle. */
internal class FloatingDigiModel(seed:Int=Random.nextInt(),initialAvoid:FloatArray=FloatArray(25)){
    enum class Mood { IDLE,WALK,SLEEP,ATTENTION,MISCHIEF,DRAG,JOY,CURIOUS,ANNOYED,RUN,HIDE,PLAY,SIT,LIE,LAUGH }
    enum class Pose { AUTO,SIT,LIE }
    var manualPose=Pose.AUTO;private set
    var x=.83f; private set
    var y=.83f; private set
    var facingRight=true; private set
    var mood=Mood.IDLE; private set
    var patsLeft=0; private set
    private val rng=Random(seed)
    private var time=0f
    private var until=3f
    private var attentionAt=25f+rng.nextFloat()*25f
    private var tx=x;private var ty=y
    private var destination=Mood.IDLE
    private val avoidance=FloatArray(25){initialAvoid.getOrElse(it){0f}.coerceIn(0f,20f)}
    fun avoidanceSnapshot()=avoidance.copyOf()
    fun avoidanceAt(px:Float,py:Float):Float{
        val ix=(px.coerceIn(0f,.999f)*5).toInt()
        val iy=(py.coerceIn(0f,.999f)*5).toInt()
        return avoidance[iy*5+ix]
    }
    fun recordDisplacement(fromX:Float,fromY:Float){
        if(hypot(x-fromX,y-fromY)<.045f)return
        // Penalize the region the user moved Digi *away from*, never the destination.
        for(i in avoidance.indices){
            val cx=(i%5+.5f)/5f;val cy=(i/5+.5f)/5f
            val influence=(1f-hypot(cx-fromX,cy-fromY)/.34f).coerceAtLeast(0f)
            avoidance[i]=(avoidance[i]+influence*4.2f).coerceAtMost(20f)
        }
    }
    fun safeDestination(px:Float,py:Float):Pair<Float,Float>{
        val dx=px.coerceIn(.035f,.965f);val dy=py.coerceIn(.045f,.945f)
        fun score(a:Float,b:Float):Float{
            // Endpoint avoidance dominates. A sampled path also discourages crossing hot zones.
            var pathRisk=0f
            for(j in 1..5){val t=j/5f;pathRisk+=avoidanceAt(x+(a-x)*t,y+(b-y)*t)}
            return 4.0f*hypot(a-dx,b-dy)+avoidanceAt(a,b)*2.4f+pathRisk*.11f
        }
        var best=dx to dy;var value=score(dx,dy)
        for(i in avoidance.indices){
            val a=(i%5+.5f)/5f;val b=(i/5+.5f)/5f
            val v=score(a,b)
            if(v<value){value=v;best=a to b}
        }
        return best
    }
    private var prankExpires=0f
    private var noticedAt=-100f
    private var patLoad=0f
    private var patTolerance=4.5f+rng.nextFloat()*2.5f
    private var playAt=17f+rng.nextFloat()*18f
    private var dragWasUpset=false
    fun restorePose(pose:Pose){manualPose=pose;settle(when(pose){Pose.AUTO->Mood.IDLE;Pose.SIT->Mood.SIT;Pose.LIE->Mood.LIE})}
    fun cycleManualPose(){
        if(upset)return
        manualPose=when(manualPose){Pose.AUTO->Pose.SIT;Pose.SIT->Pose.LIE;Pose.LIE->Pose.AUTO}
        patsLeft=0
        settle(when(manualPose){Pose.SIT->Mood.SIT;Pose.LIE->Mood.LIE;Pose.AUTO->Mood.IDLE})
    }
    val hiding get()=mood==Mood.HIDE
    val fleeing get()=mood==Mood.RUN
    val upset get()=mood==Mood.ANNOYED||mood==Mood.HIDE||mood==Mood.RUN&&destination==Mood.HIDE
    val walking get()=mood==Mood.WALK||mood==Mood.RUN
    val wantsPats get()=mood==Mood.ATTENTION||mood==Mood.MISCHIEF
    fun moveTo(nx:Float,ny:Float){
        val next=nx.coerceIn(0f,1f)
        if(abs(next-x)>.005f)facingRight=next>x
        x=next;y=ny.coerceIn(0f,1f)
    }
    private fun go(nx:Float,ny:Float,after:Mood,fast:Boolean=false){
        val safe=safeDestination(nx,ny);tx=safe.first;ty=safe.second
        destination=after;mood=if(fast)Mood.RUN else Mood.WALK;until=time+20f
    }
    private fun settle(m:Mood){
        mood=m
        until=time+when(m){
            Mood.SLEEP->14f+rng.nextFloat()*15f
            Mood.ATTENTION->8f
            Mood.MISCHIEF->5f
            Mood.JOY->1.6f
            Mood.CURIOUS->1.2f
            Mood.ANNOYED->.85f
            Mood.HIDE->10f+rng.nextFloat()*9f
            Mood.PLAY->3.4f+rng.nextFloat()*1.8f
            Mood.LAUGH->1.4f
            else->3f+rng.nextFloat()*6f
        }
        if(m==Mood.MISCHIEF){patsLeft=2;prankExpires=time+5f}
    }
    /** Physical sleep reflects the central drive, rather than firing its own timer. */
    fun reflectSleep(sleeping:Boolean):Boolean{
        if(manualPose!=Pose.AUTO||mood==Mood.DRAG)return false
        if(sleeping&&mood!=Mood.SLEEP){val moving=walking;settle(Mood.SLEEP);return moving}
        if(!sleeping&&mood==Mood.SLEEP)settle(Mood.IDLE)
        return false
    }
    /** A prank can never permanently obstruct the user; it expires even if ignored. */
    fun step(dt:Float,pranks:Boolean,allowedAttention:Boolean=true){
        val delta=dt.coerceIn(0f,.5f)
        time+=delta
        patLoad=(patLoad-delta*.65f).coerceAtLeast(0f)
        val decay=1f-delta*.0008f
        for(i in avoidance.indices)avoidance[i]*=decay
        if(manualPose!=Pose.AUTO){
            if(mood==Mood.JOY&&time>=until)settle(if(manualPose==Pose.SIT)Mood.SIT else Mood.LIE)
            return
        }
        if(mood==Mood.LAUGH){
            if(time>=until)go(if(x>.5f).04f else .96f,.20f+rng.nextFloat()*.55f,Mood.IDLE,true)
            return
        }
        if(!pranks&&(mood==Mood.MISCHIEF||mood==Mood.WALK&&destination==Mood.MISCHIEF)){patsLeft=0;settle(Mood.IDLE)}
        if(!allowedAttention&&(wantsPats||mood==Mood.WALK&&destination==Mood.MISCHIEF)){patsLeft=0;settle(Mood.IDLE)}
        if(mood==Mood.DRAG)return
        if(mood==Mood.ANNOYED){
            if(time>=until)go(if(x>.5f).035f else .965f,.92f,Mood.HIDE,true)
            return
        }
        if(mood==Mood.HIDE){
            if(time>=until){patLoad=0f;patTolerance=4.5f+rng.nextFloat()*2.5f;attentionAt=max(attentionAt,time+12f);settle(Mood.IDLE)}
            return
        }
        if(walking){
            val dx=tx-x;val dy=ty-y;val d=hypot(dx,dy)
            val speed=(if(fleeing).33f else .079f)*delta
            if(d<=speed+.002f||time>=until){moveTo(tx,ty);settle(destination)}
            else moveTo(x+dx/d*speed,y+dy/d*speed)
            return
        }
        if(mood==Mood.MISCHIEF&&time>=prankExpires){
            patsLeft=0;go(if(x>.5f).96f else .04f,.82f,Mood.IDLE);return
        }
    }
    val readyForDecision get()=manualPose==Pose.AUTO&&!walking&&!upset&&mood!=Mood.DRAG&&time>=until
    val attentionDue get()=time>=attentionAt
    val playDue get()=time>=playAt
    val restDue get()=time>=restAt
    private var restAt=20f
    fun explore():Boolean{
        if(!readyForDecision)return false
        go(.08f+rng.nextFloat()*.84f,.1f+rng.nextFloat()*.80f,Mood.IDLE)
        return true
    }
    fun rest():Boolean{
        if(!readyForDecision)return false
        restAt=time+45f
        go(if(rng.nextBoolean()).04f else .96f,if(rng.nextBoolean()).16f else .88f,Mood.SLEEP)
        return true
    }
    fun seekAttention():Boolean{
        if(!readyForDecision)return false
        attentionAt=time+40f+rng.nextFloat()*40f;settle(Mood.ATTENTION);return true
    }
    fun play():Boolean{
        if(!readyForDecision)return false
        playAt=time+24f+rng.nextFloat()*40f
        if(rng.nextBoolean())go(.12f+rng.nextFloat()*.76f,.18f+rng.nextFloat()*.60f,Mood.PLAY,true)
        else settle(Mood.PLAY)
        return true
    }
    /** Only the foreground app changed; never inspect its contents. */
    fun noticeApp():Boolean{
        if(manualPose!=Pose.AUTO||time-noticedAt<12f||mood !in listOf(Mood.IDLE,Mood.SLEEP,Mood.SIT))return false
        noticedAt=time;facingRight=x<.5f;settle(Mood.CURIOUS);return true
    }
    fun pat(){
        if(upset)return
        patLoad+=1f
        if(patLoad>=patTolerance){
            patsLeft=0;manualPose=Pose.AUTO;settle(Mood.ANNOYED);return
        }
        if(mood==Mood.MISCHIEF&&patsLeft>0){
            patsLeft--;if(patsLeft==0)settle(Mood.JOY)
        }else{patsLeft=0;settle(Mood.JOY)}
    }
    /** A deliberate drag of >=700ms always overrides the joke. */
    fun grab(heldSeconds:Float):Boolean{
        if(mood==Mood.MISCHIEF&&patsLeft>0&&heldSeconds<.7f)return false
        dragWasUpset=upset;manualPose=Pose.AUTO;patsLeft=0;mood=Mood.DRAG;return true
    }
    fun release(){if(mood==Mood.DRAG){settle(if(dragWasUpset)Mood.ANNOYED else Mood.JOY);dragWasUpset=false}}
}
