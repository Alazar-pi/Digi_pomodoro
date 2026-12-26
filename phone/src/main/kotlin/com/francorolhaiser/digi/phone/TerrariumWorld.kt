package com.francorolhaiser.digi.phone

import kotlin.math.hypot
import kotlin.random.Random

/** Independent, visible-only little world. Seconds are simulation time, never Pomodoro time. */
internal class TerrariumWorld(seed:Int=Random.nextInt()) {
    data class Point(val u:Float,val v:Float)
    enum class Intent { EXPLORE, IDLE, FOOD, EAT, RELIC, RETURN, SLEEP }
    private val rng=Random(seed)
    val home=Point(.18f,.29f)
    val shore=Point(.76f,.28f)
    private val sites=listOf(Point(.22f,.68f),Point(.65f,.7f),Point(.68f,.48f),Point(.47f,.79f),Point(.37f,.49f))
    var position=Point(.42f,.47f); private set
    var target=sites[1]; private set
    var food:Point?=null; private set
    var relic:Point?=null; private set
    var hunger=.46f; private set
    var energy=.85f; private set
    var intent=Intent.EXPLORE; private set
    var facingRight=true; private set
    var moving=false; private set
    var carried=false; private set
    var collected=0; private set
    var eaten=0; private set
    var elapsed=0f; private set
    private var foodIn=3.5f
    private var relicIn=12f
    private var wait=0f
    private fun pick(exclude:Point?=null)=sites.filter{it!=exclude}.random(rng)
    private fun decide(){
        when {
            carried -> go(Intent.RETURN,home)
            energy<.22f -> go(Intent.RETURN,home)
            food!=null && hunger>.42f -> go(Intent.FOOD,food!!)
            relic!=null -> go(Intent.RELIC,relic!!)
            else -> go(Intent.EXPLORE,pick(position))
        }
    }
    private fun go(next:Intent,p:Point){intent=next;target=p;wait=0f}
    private fun begin(next:Intent,duration:Float){intent=next;wait=duration;moving=false}
    fun step(seconds:Float){
        if(!seconds.isFinite()||seconds<=0f)return
        val dt=seconds.coerceAtMost(.1f)
        elapsed+=dt
        hunger=(hunger+dt*.012f).coerceIn(0f,1f)
        if(intent!=Intent.SLEEP)energy=(energy-dt*.015f).coerceIn(0f,1f)
        if(food==null){foodIn-=dt;if(foodIn<=0f)food=pick(relic)}
        if(relic==null&&!carried){relicIn-=dt;if(relicIn<=0f)relic=pick(food)}
        if(intent==Intent.EAT||intent==Intent.IDLE||intent==Intent.SLEEP){
            moving=false;wait-=dt
            if(intent==Intent.SLEEP)energy=(energy+dt*.11f).coerceAtMost(1f)
            if(wait<=0f){
                if(intent==Intent.EAT){food=null;eaten++;hunger=(hunger-.50f).coerceAtLeast(0f);foodIn=8f+rng.nextFloat()*8f}
                decide()
            }
            return
        }
        if(intent==Intent.EXPLORE&&(energy<.22f||(food!=null&&hunger>.42f)||relic!=null))decide()
        val du=target.u-position.u;val dv=target.v-position.v
        val dist=hypot(du,dv)
        val speed=if(intent==Intent.EXPLORE).22f else .29f
        if(dist<=speed*dt+.001f){
            position=target;moving=false
            when(intent){
                Intent.FOOD->begin(Intent.EAT,1.3f)
                Intent.RELIC->{carried=true;relic=null;go(Intent.RETURN,home)}
                Intent.RETURN->{
                    if(carried){collected++;carried=false;relicIn=15f+rng.nextFloat()*10f}
                    if(energy<.32f)begin(Intent.SLEEP,6.5f) else begin(Intent.IDLE,.8f)
                }
                else->begin(Intent.IDLE,1.1f+rng.nextFloat()*1.8f)
            }
        }else{
            moving=true
            if(kotlin.math.abs(du-dv)>.001f)facingRight=du>dv
            val k=speed*dt/dist
            position=Point(position.u+du*k,position.v+dv*k)
        }
    }
}
