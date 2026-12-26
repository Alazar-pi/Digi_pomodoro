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

/** Local habitat: three dietary needs, bounded opportunities, visible-only simulation. */
internal class TerrariumWorld(seed:Int=Random.nextInt(),startingCollected:Long=0L,private val onCollect:(Long)->Unit={}) {
    data class Point(val u:Float,val v:Float)
    enum class FoodType { FOREST, GRASS, FISH }
    enum class FoodSite(val type:FoodType) { FOREST(FoodType.FOREST), GRASS(FoodType.GRASS), POND(FoodType.FISH), RIVER(FoodType.FISH) }
    data class Opportunity(val site:FoodSite,val point:Point,val approach:Point)
    enum class Intent { EXPLORE, IDLE, FOOD, SEARCH, FISH_WAIT, DIP, CARRY_FOOD, EAT, WATER, DRINK, RELIC, RETURN, SLEEP }
    private val rng=Random(seed)
    val home=Point(.22f,.19f)
    val pond=Point(.29f,.43f)
    val pondBank=Point(.39f,.48f)
    val river=Point(.80f,.76f)
    val riverBank=Point(.77f,.65f)
    val forest=Point(.18f,.62f)
    val grassland=Point(.75f,.46f)
    val water=riverBank
    // Normalized coordinates map to a larger physical world (not a camera zoom).
    val worldLength=2.10f
    private val sites=listOf(
        Point(.12f,.28f),Point(.15f,.56f),Point(.18f,.72f),Point(.20f,.87f),
        Point(.34f,.65f),Point(.33f,.82f),Point(.47f,.82f),Point(.52f,.68f),
        Point(.62f,.70f),Point(.81f,.57f),Point(.74f,.43f),Point(.70f,.53f),
        Point(.86f,.34f),Point(.91f,.24f),Point(.74f,.16f),Point(.58f,.13f),
        Point(.44f,.18f),Point(.50f,.31f),Point(.54f,.48f),Point(.43f,.55f),
        Point(.63f,.35f),Point(.64f,.57f),Point(.39f,.29f),Point(.12f,.42f),home
    )
    val explorationSiteCount get()=sites.size
    var position=Point(.39f,.49f); private set
    var target=sites[1]; private set
    private var route=emptyList<Point>()
    private var leg=0
    private val offers=mutableListOf<Opportunity>()
    val opportunities:List<Opportunity> get()=offers
    private var selected:Opportunity?=null
    val activeFood get()=selected
    var carriedFood:FoodType?=null; private set
    var relic:Point?=null; private set
    private var generalHunger=.37f
    private val diet=FloatArray(3){.32f}
    val hunger:Float get()=maxOf(generalHunger,(diet.maxOrNull()?:0f)*.9f)
    fun need(type:FoodType)=diet[type.ordinal]
    var thirst=.34f; private set
    var energy=.85f; private set
    var distanceWalked=0f; private set
    var intent=Intent.EXPLORE; private set
    var facingRight=true; private set
    var moving=false; private set
    var carried=false; private set
    var collected=startingCollected.coerceAtLeast(0L); private set
    var eaten=0; private set
    private val meals=IntArray(3)
    fun mealsOf(type:FoodType)=meals[type.ordinal]
    var drinks=0; private set
    var elapsed=0f; private set
    var fishJump=0f; private set
    var jumpedSite:FoodSite?=null; private set
    private var jumpIn=2f
    private var spawnIn=2.4f
    private var relicIn=19f+rng.nextFloat()*15f
    private val cooldown=FloatArray(3)
    private var nextFishPond=rng.nextBoolean()
    private var wait=0f
    fun isGrass(p:Point)=p.u in .68f.. .86f&&p.v in .35f.. .56f
    val hiddenByGrass get()=isGrass(position)
    private var wasInGrass=false
    private var sneak=true
    private var sneakRemaining=0f
    val crouching get()=(hiddenByGrass&&(sneak||intent==Intent.SEARCH))||intent==Intent.FISH_WAIT||intent==Intent.DIP||intent==Intent.DRINK
    val actionRemaining get()=wait.coerceAtLeast(0f)
    // Elevation falls from the far walls toward the foreground. The river is below the front bank.
    fun elevation(p:Point):Float{
        val cliff=((.48f-p.v)/.40f).coerceIn(0f,1f)*22f
        val forest=((.25f-p.u)/.21f).coerceIn(0f,1f)*6f
        val rear=maxOf(cliff,forest)
        val front=((p.u+p.v-1.38f)/.16f).coerceIn(0f,1f)*5f
        return rear-front
    }
    fun isLand(p:Point)=p.u in .06f.. .94f&&p.v in .06f.. .94f&&p.u+p.v<=1.46f&&
        !(p.u>.21f&&p.u<.37f&&p.v>.35f&&p.v<.51f)
    private fun dist(a:Point,b:Point)=hypot(a.u-b.u,a.v-b.v)
    private fun clear(a:Point,b:Point):Boolean{
        if(!isLand(a)||!isLand(b))return false
        // Exact segment/rectangle intersection, with a narrow safety margin.
        var lo=0f;var hi=1f
        fun slab(origin:Float,delta:Float,min:Float,max:Float):Boolean{
            if(kotlin.math.abs(delta)<1e-7f)return origin in min..max
            val t1=(min-origin)/delta;val t2=(max-origin)/delta
            lo=maxOf(lo,minOf(t1,t2));hi=minOf(hi,maxOf(t1,t2))
            return lo<=hi
        }
        return !(slab(a.u,b.u-a.u,.207f,.373f)&&slab(a.v,b.v-a.v,.347f,.513f))
    }
    // Four shore waypoints + a tiny visibility graph: never walk through the pond.
    internal fun path(a:Point,b:Point):List<Point>{
        if(clear(a,b))return listOf(b)
        val nodes=listOf(a,b,Point(.18f,.32f),Point(.40f,.32f),Point(.40f,.54f),Point(.18f,.54f))
        val costs=FloatArray(nodes.size){Float.POSITIVE_INFINITY};costs[0]=0f
        val prev=IntArray(nodes.size){-1};val used=BooleanArray(nodes.size)
        repeat(nodes.size){
            val i=nodes.indices.filter{!used[it]}.minByOrNull{costs[it]}?:return@repeat
            if(!costs[i].isFinite())return@repeat
            used[i]=true
            for(j in nodes.indices)if(!used[j]&&clear(nodes[i],nodes[j])){
                val d=costs[i]+dist(nodes[i],nodes[j]);if(d<costs[j]){costs[j]=d;prev[j]=i}
            }
        }
        if(prev[1]<0)return emptyList()
        val result=mutableListOf<Point>();var i=1
        while(i!=0){result.add(nodes[i]);i=prev[i]}
        return result.asReversed()
    }
    private fun pick()=sites.filter{it!=position}.random(rng)
    private fun newOffer(type:FoodType):Opportunity=when(type){
        FoodType.FOREST->{val p=Point(.12f+rng.nextFloat()*.12f,.53f+rng.nextFloat()*.16f);Opportunity(FoodSite.FOREST,p,p)}
        FoodType.GRASS->{val p=Point(.70f+rng.nextFloat()*.13f,.37f+rng.nextFloat()*.16f);Opportunity(FoodSite.GRASS,p,p)}
        FoodType.FISH->{
            val result=if(nextFishPond)Opportunity(FoodSite.POND,pond,pondBank) else Opportunity(FoodSite.RIVER,river,riverBank)
            nextFishPond=!nextFishPond;result
        }
    }
    private fun spawnOpportunity(){
        // Shared spawn clock, no more than 2 active resources, no more than one per diet type.
        if(offers.size>=2)return
        val types=FoodType.entries.filter{cooldown[it.ordinal]<=0f&&offers.none{o->o.site.type==it}}
        val type=types.maxByOrNull{diet[it.ordinal]+rng.nextFloat()*.15f}?:return
        offers.add(newOffer(type))
    }
    private fun go(next:Intent,p:Point){
        val path=path(position,p)
        if(path.isEmpty()){begin(Intent.IDLE,.6f);return}
        intent=next;target=p;route=path;leg=0;wait=0f
    }
    private fun begin(next:Intent,duration:Float){intent=next;wait=duration;moving=false}
    private fun decide(){
        val best=offers.maxByOrNull{diet[it.site.type.ordinal]}
        when {
            carriedFood!=null -> go(Intent.CARRY_FOOD,home)
            carried -> go(Intent.RETURN,home)
            energy<.18f -> go(Intent.RETURN,home)
            thirst>.55f&&thirst>=hunger -> go(Intent.WATER,water)
            best!=null&&(hunger>.40f||diet[best.site.type.ordinal]>.43f)->{
                selected=best;go(Intent.FOOD,best.approach)
            }
            thirst>.50f -> go(Intent.WATER,water)
            relic!=null -> go(Intent.RELIC,relic!!)
            else -> go(Intent.EXPLORE,pick())
        }
    }
    private fun travel(to:Point){
        val flat=dist(position,to);val rise=(elevation(to)-elevation(position))/62f
        val d=sqrt(flat*flat+rise*rise)*worldLength
        distanceWalked+=d;generalHunger=(generalHunger+d*.07f).coerceAtMost(1f)
        for(i in diet.indices)diet[i]=(diet[i]+d*.034f).coerceAtMost(1f)
        thirst=(thirst+d*.095f).coerceAtMost(1f);energy=(energy-d*.032f).coerceAtLeast(0f)
        if(kotlin.math.abs((to.u-position.u)-(to.v-position.v))>.001f)facingRight=to.u-position.u>to.v-position.v
        position=to
    }
    private fun catchFood(){
        val offer=selected?:run{decide();return}
        val success=when(offer.site){FoodSite.FOREST->true;FoodSite.GRASS->rng.nextFloat()<.62f;else->rng.nextFloat()<.87f}
        offers.remove(offer);cooldown[offer.site.type.ordinal]=9f+rng.nextFloat()*9f
        selected=null
        if(success){carriedFood=offer.site.type;go(Intent.CARRY_FOOD,home)}
        else begin(Intent.IDLE,.7f)
    }
    private fun arrive(){
        when(intent){
            Intent.FOOD->if(selected?.site?.type==FoodType.FISH)begin(Intent.FISH_WAIT,1.2f+rng.nextFloat()*1.5f) else begin(Intent.SEARCH,1.25f+rng.nextFloat()*1.6f)
            Intent.CARRY_FOOD->begin(Intent.EAT,1.65f)
            Intent.WATER->begin(Intent.DRINK,1.8f)
            Intent.RELIC->{carried=true;relic=null;go(Intent.RETURN,home)}
            Intent.RETURN->{
                if(carried){if(collected<Long.MAX_VALUE)collected++;carried=false;relicIn=26f+rng.nextFloat()*24f;onCollect(collected)}
                if(energy<.32f)begin(Intent.SLEEP,6.5f) else begin(Intent.IDLE,.8f)
            }
            else->begin(Intent.IDLE,1.0f+rng.nextFloat()*1.8f)
        }
    }
    fun step(seconds:Float){
        if(!seconds.isFinite()||seconds<=0f)return
        val dt=seconds.coerceAtMost(.1f)
        elapsed+=dt
        if(hiddenByGrass){
            if(!wasInGrass){sneak=true;sneakRemaining=1.6f+rng.nextFloat()*2.1f}
            sneakRemaining-=dt
            if(sneakRemaining<=0f){sneak=!sneak;sneakRemaining=if(sneak)1.1f+rng.nextFloat()*2.4f else .65f+rng.nextFloat()*1.4f}
        }
        wasInGrass=hiddenByGrass
        generalHunger=(generalHunger+dt*.0015f).coerceAtMost(1f)
        for(i in diet.indices){diet[i]=(diet[i]+dt*.0006f).coerceAtMost(1f);cooldown[i]=(cooldown[i]-dt).coerceAtLeast(0f)}
        thirst=(thirst+dt*.002f).coerceAtMost(1f)
        if(intent!=Intent.SLEEP)energy=(energy-dt*.009f).coerceAtLeast(0f)
        spawnIn-=dt;if(spawnIn<=0f){spawnOpportunity();spawnIn=4f+rng.nextFloat()*4f}
        if(relic==null&&!carried){relicIn-=dt;if(relicIn<=0f)relic=pick()}
        if(fishJump>0f){fishJump=(fishJump-dt).coerceAtLeast(0f);if(fishJump==0f)jumpedSite=null}
        jumpIn-=dt
        if(jumpIn<=0f){
            offers.firstOrNull{it.site.type==FoodType.FISH}?.let{fishJump=.7f;jumpedSite=it.site}
            jumpIn=2.3f+rng.nextFloat()*4f
        }
        when(intent){
            Intent.IDLE,Intent.SEARCH,Intent.FISH_WAIT,Intent.DIP,Intent.EAT,Intent.DRINK,Intent.SLEEP->{
                moving=false;wait-=dt
                if(intent==Intent.SLEEP)energy=(energy+dt*.13f).coerceAtMost(1f)
                if(wait<=0f)when(intent){
                    Intent.SEARCH,Intent.DIP->catchFood()
                    Intent.FISH_WAIT->begin(Intent.DIP,.85f)
                    Intent.EAT->{
                        carriedFood?.let{meals[it.ordinal]++;diet[it.ordinal]=(diet[it.ordinal]-.60f).coerceAtLeast(0f);eaten++;generalHunger=(generalHunger-.47f).coerceAtLeast(0f)}
                        carriedFood=null;decide()
                    }
                    Intent.DRINK->{drinks++;thirst=(thirst-.72f).coerceAtLeast(0f);decide()}
                    else->decide()
                }
                return
            }
            else->Unit
        }
        if(intent==Intent.EXPLORE&&(energy<.18f||thirst>.50f||relic!=null||offers.any{hunger>.40f||diet[it.site.type.ordinal]>.43f}))decide()
        if(leg>=route.size){go(intent,target);if(route.isEmpty())return}
        val dest=route[leg];val d=dist(position,dest)
        val climbing=elevation(dest)>elevation(position)+.2f
        val speed=(if(intent==Intent.EXPLORE).115f else .15f)*(if(climbing).78f else 1f)
        if(d<=speed*dt+.001f){
            travel(dest);leg++;moving=false
            if(leg>=route.size)arrive()
        }else{
            moving=true;val k=speed*dt/d
            travel(Point(position.u+(dest.u-position.u)*k,position.v+(dest.v-position.v)*k))
        }
    }
}
