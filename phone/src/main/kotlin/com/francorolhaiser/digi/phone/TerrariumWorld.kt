package com.francorolhaiser.digi.phone

import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random

/** Progressive base-nine collection. White=1, darkest=9^8; final tier has no further merge. */
internal object CrystalCollection {
    const val LEVELS=9
    const val BASE=9
    const val BLACK_VALUE=43_046_721L
    fun tiers(total:Long):LongArray {
        var n=total.coerceAtLeast(0L)
        return LongArray(LEVELS){i->if(i==LEVELS-1)n else (n%BASE).also{n/=BASE}}
    }
}

/** Independent, visible-only little world. Seconds are simulation time, never Pomodoro time. */
internal class TerrariumWorld(seed:Int=Random.nextInt(),startingCollected:Long=0L,private val onCollect:(Long)->Unit={}) {
    data class Point(val u:Float,val v:Float)
    enum class Intent { EXPLORE, IDLE, FOOD, EAT, WATER, DRINK, RELIC, RETURN, SLEEP }
    private val rng=Random(seed)
    val home=Point(.18f,.29f)
    val water=Point(.83f,.23f)
    private val sites=listOf(Point(.22f,.68f),Point(.65f,.7f),Point(.80f,.48f),Point(.47f,.79f),Point(.37f,.49f),Point(.84f,.73f))
    var position=Point(.42f,.47f); private set
    var target=sites[1]; private set
    var food:Point?=null; private set
    var relic:Point?=null; private set
    var hunger=.37f; private set
    var thirst=.34f; private set
    var energy=.85f; private set
    var distanceWalked=0f; private set
    var intent=Intent.EXPLORE; private set
    var facingRight=true; private set
    var moving=false; private set
    var carried=false; private set
    var collected=startingCollected.coerceAtLeast(0L); private set
    var eaten=0; private set
    var drinks=0; private set
    var elapsed=0f; private set
    private var foodIn=3.5f
    private var relicIn=9f
    private var wait=0f
    fun elevation(p:Point)=((p.u-.53f)/.18f).coerceIn(0f,1f)*9f
    private fun pick(exclude:Point?=null)=sites.filter{it!=exclude}.random(rng)
    private fun spawn(exclude:Point?):Point{
        repeat(12){
            val p=Point(.20f+rng.nextFloat()*.68f,.40f+rng.nextFloat()*.44f)
            if(exclude==null||hypot(p.u-exclude.u,p.v-exclude.v)>.12f)return p
        }
        return pick(exclude)
    }
    private fun decide(){
        when {
            carried -> go(Intent.RETURN,home)
            energy<.19f -> go(Intent.RETURN,home)
            thirst>.55f&&(food==null||thirst>=hunger) -> go(Intent.WATER,water)
            food!=null && hunger>.43f -> go(Intent.FOOD,food!!)
            thirst>.50f -> go(Intent.WATER,water)
            relic!=null -> go(Intent.RELIC,relic!!)
            else -> go(Intent.EXPLORE,pick(position))
        }
    }
    private fun go(next:Intent,p:Point){intent=next;target=p;wait=0f}
    private fun begin(next:Intent,duration:Float){intent=next;wait=duration;moving=false}
    private fun travel(to:Point){
        val flat=hypot(to.u-position.u,to.v-position.v)
        val rise=(elevation(to)-elevation(position))/62f
        val dist=sqrt(flat*flat+rise*rise)
        distanceWalked+=dist
        hunger=(hunger+dist*.075f).coerceAtMost(1f)
        thirst=(thirst+dist*.10f).coerceAtMost(1f)
        energy=(energy-dist*.035f).coerceAtLeast(0f)
        position=to
    }
    fun step(seconds:Float){
        if(!seconds.isFinite()||seconds<=0f)return
        val dt=seconds.coerceAtMost(.1f)
        elapsed+=dt
        // A very small resting metabolism; movement is the dominant source of hunger and thirst.
        hunger=(hunger+dt*.0015f).coerceIn(0f,1f)
        thirst=(thirst+dt*.0020f).coerceIn(0f,1f)
        if(intent!=Intent.SLEEP)energy=(energy-dt*.009f).coerceIn(0f,1f)
        if(food==null){foodIn-=dt;if(foodIn<=0f)food=spawn(relic)}
        if(relic==null&&!carried){relicIn-=dt;if(relicIn<=0f)relic=spawn(food)}
        if(intent==Intent.EAT||intent==Intent.DRINK||intent==Intent.IDLE||intent==Intent.SLEEP){
            moving=false;wait-=dt
            if(intent==Intent.SLEEP)energy=(energy+dt*.13f).coerceAtMost(1f)
            if(wait<=0f){
                when(intent){
                    Intent.EAT->{food=null;eaten++;hunger=(hunger-.55f).coerceAtLeast(0f);foodIn=7f+rng.nextFloat()*7f}
                    Intent.DRINK->{drinks++;thirst=(thirst-.72f).coerceAtLeast(0f)}
                    else->Unit
                }
                decide()
            }
            return
        }
        if(intent==Intent.EXPLORE&&(energy<.19f||(food!=null&&hunger>.43f)||thirst>.50f||relic!=null))decide()
        val du=target.u-position.u;val dv=target.v-position.v
        val dist=hypot(du,dv)
        val climbing=elevation(target)>elevation(position)+.2f
        val speed=(if(intent==Intent.EXPLORE).22f else .29f)*(if(climbing).78f else 1f)
        if(dist<=speed*dt+.001f){
            if(dist>.001f){if(kotlin.math.abs(du-dv)>.001f)facingRight=du>dv;travel(target)}else position=target
            moving=false
            when(intent){
                Intent.FOOD->begin(Intent.EAT,1.5f)
                Intent.WATER->begin(Intent.DRINK,1.8f)
                Intent.RELIC->{carried=true;relic=null;go(Intent.RETURN,home)}
                Intent.RETURN->{
                    if(carried){if(collected<Long.MAX_VALUE)collected++;carried=false;relicIn=12f+rng.nextFloat()*9f;onCollect(collected)}
                    if(energy<.32f)begin(Intent.SLEEP,6.5f) else begin(Intent.IDLE,.8f)
                }
                else->begin(Intent.IDLE,1.1f+rng.nextFloat()*1.8f)
            }
        }else{
            moving=true
            if(kotlin.math.abs(du-dv)>.001f)facingRight=du>dv
            val k=speed*dt/dist
            travel(Point(position.u+du*k,position.v+dv*k))
        }
    }
}
