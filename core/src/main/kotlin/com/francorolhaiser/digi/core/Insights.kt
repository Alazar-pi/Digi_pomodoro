package com.francorolhaiser.digi.core

import java.time.*
import java.util.UUID
import kotlin.math.*
import kotlin.random.Random

enum class Certainty { WEAK, MODERATE, STRONG, VERY_STRONG, OBSERVED }
data class GroupStats(val n:Int,val dates:Int,val mean:Double,val variance:Double)
data class Evidence(
    val first:GroupStats,val second:GroupStats?,val difference:Double,
    val low:Double,val high:Double,val adjustedP:Double?,val method:String,val certainty:Certainty
)
data class FindingCandidate(val key:String,val function:Int,val text:String,val evidence:Evidence,val validThrough:String?=null)
private data class Observation(val group:String,val value:Double,val date:String,val cluster:String=date)

/** Exploratory beta analysis, not a causal model. Date-cluster bootstrap preserves within-day
 * dependence, and F5 is paired before resampling. Bonferroni covers the candidate comparisons
 * within each function (including selection of extremes), not a claim of confirmed discovery. */
object Insights {
    private fun stats(xs:List<Observation>):GroupStats {
        val mean=xs.map{it.value}.average()
        val variance=if(xs.size>1)xs.sumOf{(it.value-mean).pow(2)}/(xs.size-1) else 0.0
        return GroupStats(xs.size,xs.map{it.date}.distinct().size,mean,variance)
    }
    private fun contrast(a:List<Observation>,b:List<Observation>?,multiplicity:Int,seed:Int,minEffect:Double):Evidence? {
        if(a.isEmpty() || b?.isEmpty()==true)return null
        val aa=stats(a);val bb=b?.let(::stats)
        val diff=aa.mean-(bb?.mean?:0.0)
        if(abs(diff)<minEffect)return null
        // Each draw resamples a complete date: scores/pairs within the same date stay together.
        val clusters=(a.map{it.cluster}+b.orEmpty().map{it.cluster}).distinct().sorted()
        if(clusters.size<5)return null
        val aBy=a.groupBy{it.cluster}.mapValues{(_,v)->v.sumOf{it.value} to v.size}
        val bBy=b.orEmpty().groupBy{it.cluster}.mapValues{(_,v)->v.sumOf{it.value} to v.size}
        val random=Random(seed)
        val draws=ArrayList<Double>(2000)
        repeat(2000){
            var sa=0.0;var sb=0.0;var na=0;var nb=0
            repeat(clusters.size){
                val key=clusters[random.nextInt(clusters.size)]
                aBy[key]?.let{sa+=it.first;na+=it.second}
                bBy[key]?.let{sb+=it.first;nb+=it.second}
            }
            if(na>0 && (b==null || nb>0)) draws.add(sa/na-(if(b==null)0.0 else sb/nb))
        }
        if(draws.size<1600)return null // unstable group coverage
        draws.sort()
        val low=draws[(.05*(draws.size-1)).roundToInt()]
        val high=draws[(.95*(draws.size-1)).roundToInt()]
        if(low<=0 && high>=0)return null
        val p=((1.0+draws.count{abs(it-diff)>=abs(diff)})/(draws.size+1)*multiplicity).coerceAtMost(1.0)
        val nominal=when{
            p<=.001->Certainty.VERY_STRONG;p<=.01->Certainty.STRONG;p<=.05->Certainty.MODERATE;p<=.10->Certainty.WEAK
            else->return null
        }
        // Small numbers of independent clusters and completely degenerate variance cannot
        // support strong wording even if a resampling distribution happens to be separated.
        val level=if(clusters.size<8 || (aa.variance==0.0 && (bb?.variance?:0.0)==0.0))Certainty.WEAK
            else if(clusters.size<12 && nominal.ordinal>Certainty.MODERATE.ordinal)Certainty.MODERATE else nominal
        return Evidence(aa,bb,diff,low,high,p,"Bootstrap por fecha · 2000 · Bonferroni · exploratorio v1",level)
    }
    private fun prefix(c:Certainty)=when(c){
        Certainty.WEAK->"Me parece que";Certainty.MODERATE->"Creo que";Certainty.STRONG->"He notado que"
        Certainty.VERY_STRONG->"Estoy bastante seguro de que";Certainty.OBSERVED->""
    }
    private fun finding(id:Int,key:String,description:String,e:Evidence)=FindingCandidate("F$id:$key",id,"${prefix(e.certainty)} $description",e)
    private fun validGroups(xs:List<Observation>,minN:Int=5,minDates:Int=3)=xs.groupBy{it.group}
        .filterValues{it.size>=minN && it.map{v->v.date}.distinct().size>=minDates}
        .entries.sortedByDescending{stats(it.value).mean}
    /** Selected extreme vs the nearest eligible comparison; uniform minimum across groups. */
    private fun extreme(id:Int,xs:List<Observation>,best:Boolean=true,minMean:Double?=null,
                        phrase:(String,String)->String):FindingCandidate?{
        val groups=validGroups(xs)
        if(groups.size<2)return null
        val a=if(best)groups[0] else groups.last()
        val b=if(best)groups[1] else groups[groups.lastIndex-1]
        if(minMean!=null && stats(a.value).mean<minMean)return null
        val comparisons=max(1,groups.size*(groups.size-1)/2)
        val e=contrast(a.value,b.value,comparisons,id*37+a.key.hashCode(),1.0)?:return null
        return finding(id,if(id==6)"${a.key}|${b.key}" else a.key,phrase(a.key,b.key),e)
    }
    private val weekdays=listOf("lunes","martes","miércoles","jueves","viernes","sábado","domingo")
    private fun hourGroup(r:Record):String{
        val h=Instant.ofEpochMilli(r.startedWallMs).atZone(ZoneId.of(r.zone)).hour
        return when(h){in 6..9->"6–10";in 10..13->"10–14";in 14..17->"14–18";in 18..21->"18–22";else->"noche"}
    }
    private fun activity(a:Activity)=when(a){
        Activity.SWEEP->"barrer o limpiar";Activity.TIDY->"ordenar";Activity.WALK->"caminar";Activity.SLEEP->"dormir o echar una siesta"
        Activity.PHONE->"mirar el celular";Activity.WHATSAPP->"usar WhatsApp";Activity.TIKTOK->"usar TikTok";Activity.MUSIC->"escuchar música"
        Activity.NOTHING->"no hacer nada";Activity.OTHER->"otra actividad"
    }
    private fun restBin(ms:Long)=when(ms/MINUTE){in 0..4->"menos de 5";in 5..9->"5–9";in 10..14->"10–14";else->"15 o más"}
    fun calculate(history:List<Record>,today:LocalDate):List<FindingCandidate>{
        val ordered=history.distinctBy{it.id}.sortedWith(compareBy<Record>{it.startedWallMs}.thenBy{it.id.toString()})
        val valid=ordered.filter{it.validFocus && runCatching{LocalDate.parse(it.localDate)<=today}.getOrDefault(false)}
        val lower=today.minusDays(27)
        fun inWindow(r:Record)=runCatching{LocalDate.parse(r.localDate) in lower..today}.getOrDefault(false)
        val recent=valid.filter(::inWindow)
        fun observations(group:(Record)->String)=recent.map{Observation(group(it),it.evaluation!!.score!!.toDouble(),it.localDate)}
        val result=mutableListOf<FindingCandidate>()
        extreme(1,observations(::hourGroup)){a,_->if(a=="noche")"tu foco suele ser mayor por la noche." else "tu foco suele ser mayor entre las $a horas."}?.let(result::add)
        val day=observations{weekdays[LocalDate.parse(it.localDate).dayOfWeek.value-1]}
        extreme(2,day){a,_->"los $a sueles concentrarte mejor."}?.let(result::add)
        extreme(3,day,false){a,_->"los $a te suele costar más mantener el foco. Vamos paso a paso."}?.let(result::add)
        extreme(4,observations{val m=(it.activeMs/MINUTE/10)*10;"$m–${m+9}"}){a,_->"los bloques de $a minutos se asocian con mayor foco."}?.let(result::add)
        // F5: first actual focus vs the earliest later cycle with sufficient paired evidence.
        val journeys=ordered.filter{it.phase==Phase.FOCUS}.groupBy{it.journey}.values
        val fatigue=mutableMapOf<Int,MutableList<Observation>>()
        for(j in journeys){
            val first=j.firstOrNull()?:continue
            if(!first.validFocus || !inWindow(first))continue
            for(i in 1 until j.size){
                val later=j[i]
                if(!later.validFocus || !inWindow(later))continue
                fatigue.getOrPut(i+1){mutableListOf()}.add(Observation("ciclo ${i+1}",
                    first.evaluation!!.score!!.toDouble()-later.evaluation!!.score!!,first.localDate))
            }
        }
        val eligible=fatigue.filterValues{it.size>=5 && it.map{v->v.date}.distinct().size>=3}
        for((cycle,points) in eligible.toSortedMap()){
            val e=contrast(points,null,eligible.size,500+cycle,1.5)
            if(e!=null && e.difference>=1.5){result.add(finding(5,"$cycle","en la misma jornada tu foco suele bajar hacia el ciclo $cycle. Un descanso puede ayudarte.",e));break}
        }
        // F6/F8: complete rests with two valid consecutive focus blocks in a single journey.
        val byId=ordered.associateBy{it.id}
        val focusByJourney=ordered.filter{it.phase==Phase.FOCUS}.groupBy{it.journey}
        val method=mutableListOf<Observation>();val duration=mutableListOf<Observation>()
        for(rest in ordered.filter{it.phase==Phase.REST && it.status==Status.COMPLETE && it.restAnswered && inWindow(it)}){
            val before=byId[rest.previousFocus]?:continue;val after=byId[rest.nextFocus]?:continue
            if(!before.validFocus || !after.validFocus || !inWindow(before) || !inWindow(after))continue
            if(before.journey!=rest.journey || after.journey!=rest.journey)continue
            val f=focusByJourney[rest.journey]?:continue
            if(f.indexOf(after)!=f.indexOf(before)+1 || before.startedWallMs>rest.startedWallMs || rest.startedWallMs>after.startedWallMs)continue
            val recovery=after.evaluation!!.score!!.toDouble()-before.evaluation!!.score!!
            rest.activity?.let{method.add(Observation(activity(it),recovery,rest.localDate))}
            duration.add(Observation(restBin(rest.activeMs),recovery,rest.localDate))
        }
        extreme(6,method){a,b->"después de $a sueles recuperar más foco que después de $b."}?.let(result::add)
            ?: extreme(6,method,false){a,_->"después de $a tu foco suele recuperarse menos."}?.let(result::add)
        // F7: current month vs previous (not the 28-day window).
        val month=YearMonth.from(today);val prev=month.minusMonths(1)
        val currentObs=valid.filter{YearMonth.from(LocalDate.parse(it.localDate))==month}.map{Observation("actual",it.evaluation!!.score!!.toDouble(),it.localDate)}
        val previousObs=valid.filter{YearMonth.from(LocalDate.parse(it.localDate))==prev}.map{Observation("anterior",it.evaluation!!.score!!.toDouble(),it.localDate)}
        if(currentObs.size>=10 && previousObs.size>=10 && stats(currentObs).dates>=5 && stats(previousObs).dates>=5){
            contrast(currentObs,previousObs,1,707,1.0)?.let{
                result.add(finding(7,month.toString()+if(it.difference>0)":up" else ":down","tu concentración media este mes ${if(it.difference>0)"subió" else "bajó"} respecto del anterior. El mes aún puede estar incompleto.",it))
            }
        }
        extreme(8,duration,minMean=.5){a,_->"los descansos de $a minutos se asocian con mejor recuperación del foco."}?.let(result::add)
        // F9: longest recent high-rated focus, compared against at least five previous valid blocks.
        val latest=valid.filter{it.evaluation!!.score!!>=8}.maxByOrNull{it.activeMs}
        if(latest!=null && LocalDate.parse(latest.localDate) in today.minusDays(6)..today){
            val prior=valid.takeWhile{it.id!=latest.id}
            val old=prior.filter{it.evaluation!!.score!!>=8}.maxOfOrNull{it.activeMs}
            if(prior.size>=5 && old!=null && latest.activeMs-old>=5*MINUTE){
                val e=Evidence(GroupStats(1,1,latest.evaluation!!.score!!.toDouble(),0.0),null,(latest.activeMs-old).toDouble()/MINUTE,0.0,0.0,null,"Récord observado",Certainty.OBSERVED)
                result.add(FindingCandidate("F9:${latest.id}",9,"¡Nuevo récord! Completaste ${latest.activeMs/MINUTE} minutos con foco de ${latest.evaluation!!.score}/10.",e,LocalDate.parse(latest.localDate).plusDays(6).toString()))
            }
        }
        return result
    }
}
