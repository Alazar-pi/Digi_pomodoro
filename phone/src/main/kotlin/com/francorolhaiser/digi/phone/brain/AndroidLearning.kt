package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.PowerManager
import android.os.Build
import com.francorolhaiser.digi.phone.resources.DeviceResources
import org.json.JSONObject
import org.json.JSONArray
import kotlin.random.Random

/** All model work is invoked on LocalBrain's single worker. */
internal object AndroidLearning {
    private const val VERSION="tiny-stories-15m-r4-v1"
    private const val MIN_INTERVAL=300_000L
    private fun encode(a:ExplorerAdapter)=JSONArray().apply{a.values.forEach{put(it.toDouble())}}
    private fun decode(j:JSONObject?):ExplorerAdapter{
        if(j==null)return ExplorerAdapter()
        require(j.optString("version")==VERSION)
        val arr=j.getJSONArray("weights");require(arr.length()==ExplorerAdapter.COUNT)
        return ExplorerAdapter(FloatArray(arr.length()){arr.getDouble(it).toFloat()})
    }
    private fun record(s:BrainStore)=runCatching{JSONObject(s.text("learn_checkpoint"))}.getOrNull()
    private fun current(s:BrainStore)=runCatching{decode(record(s))}.getOrElse{
        // Never use a malformed checkpoint.
        ExplorerAdapter()
    }
    private fun load(c:Context)=TinyDecoder(c.assets.open("learning/stories15M.bin"),c.assets.open("learning/tokenizer.bin"))
    fun version(s:BrainStore)=record(s)?.optInt("revision")?:0
    private fun fingerprint(s:BrainStore)=s.recipes().map{it.id}.sorted().joinToString("|")
    fun pending(s:BrainStore):Boolean{
        if(!s.flag("learning",true)||s.recipes().isEmpty())return false
        val key=fingerprint(s)
        return key!=s.text("learn_attempt_key")||s.number("learn_attempts")<3
    }
    fun available(c:Context):Boolean{
        val r=DeviceResources.read(c)
        val pm=c.getSystemService(PowerManager::class.java)
        val rt=Runtime.getRuntime()
        val heapFree=rt.maxMemory()-(rt.totalMemory()-rt.freeMemory())
        return r.charging==true&&(r.battery?:0)>=30&&r.ramAvailable>=350_000_000&&heapFree>=100_000_000&&
            !pm.isPowerSaveMode&&(Build.VERSION.SDK_INT<29||pm.currentThermalStatus<PowerManager.THERMAL_STATUS_MODERATE)
    }
    private fun runningOk(c:Context):Boolean{
        val r=DeviceResources.read(c);val pm=c.getSystemService(PowerManager::class.java)
        return r.charging==true&&(r.battery?:0)>=30&&r.ramAvailable>=200_000_000&&!pm.isPowerSaveMode&&
            (Build.VERSION.SDK_INT<29||pm.currentThermalStatus<PowerManager.THERMAL_STATUS_MODERATE)
    }
    fun due(c:Context,s:BrainStore)=pending(s)&&available(c)&&System.currentTimeMillis()-s.long("learn_last")>=MIN_INTERVAL
    // Baseline or adapted decoder has its own action generation route. No saved recipe is read.
    fun propose(c:Context,s:BrainStore,ch:Challenge,active:()->Boolean):Recipe{
        val rt=Runtime.getRuntime()
        check(rt.maxMemory()-(rt.totalMemory()-rt.freeMemory())>=90_000_000){"Memoria insuficiente para el explorador"}
        val model=load(c)
        val rng=Random(System.nanoTime())
        // A nonzero exploration fraction keeps the search from collapsing after learning.
        val random=if(version(s)==0||rng.nextInt(4)==0)rng else null
        val seed=ExplorerTask.generate(model,current(s),ch,rng.nextInt(4),active,random)
        s.diary("Propuesta neuronal","TinyStories: "+seed.steps.joinToString(", ").ifBlank{"(fin inmediato)"})
        if(RecipeLab.verify(seed).accepted)return seed
        return BoundedDiscovery.improve(ch,seed,active)
    }
    fun sleep(c:Context,s:BrainStore,active:()->Boolean,report:(String)->Unit){
        if(!pending(s)){s.put("learn_status","Sin nuevas experiencias o lote agotado");return}
        if(!due(c,s)){s.put("learn_status","En espera: cargador, batería ≥30%, RAM libre, temperatura y pausa de 5 min");return}
        val key=fingerprint(s);val number=if(key==s.text("learn_attempt_key"))s.number("learn_attempts") else 0
        val start=System.currentTimeMillis();var lastCheck=0L;var good=true
        fun guard():Boolean{
            val now=System.currentTimeMillis()
            if(now-lastCheck>1500){lastCheck=now;good=runningOk(c)}
            return good&&active()&&s.flag("learning",true)&&now-start<180_000
        }
        s.putLong("learn_last",start)
        try{
            report("Autoentrenamiento: pesos LoRA locales")
            val model=load(c)
            val result=SleepLearning.train(model,current(s),s.recipes(),::guard)
            check(guard()){"Descanso interrumpido; candidato descartado"}
            val summary="Pérdida %.3f → %.3f; pruebas %d → %d/%d; pesos modificados %d".format(java.util.Locale.US,
                result.lossBefore,result.lossAfter,result.functionalBefore,result.functionalAfter,result.total,result.changed)
            if(result.accepted){
                val old=record(s)?:JSONObject().put("version",VERSION).put("revision",0).put("weights",encode(ExplorerAdapter()))
                val next=JSONObject().put("version",VERSION).put("revision",version(s)+1)
                    .put("weights",encode(result.candidate)).put("time",System.currentTimeMillis())
                check(s.commitLearning(next.toString(),old.toString())){"No se guardó el checkpoint"}
                s.put("learn_status","Adaptador activo · "+summary)
                s.diary("Aprendizaje de pesos","Actualización aceptada: "+summary)
            }else{
                s.put("learn_status","Candidato rechazado · "+summary)
                s.diary("Aprendizaje de pesos","Se conserva la versión anterior: "+summary)
            }
            s.put("learn_attempt_key",key);s.number("learn_attempts",number+1,true)
        }catch(e:Exception){
            s.put("learn_status","Sin cambio de pesos: "+(e.message?:"error").take(150))
            s.diary("Aprendizaje de pesos","Candidato no instalado; continúa el adaptador anterior.")
        }catch(e:OutOfMemoryError){s.put("learn_status","Sin cambio: memoria insuficiente")}
    }
    fun rollback(s:BrainStore):Boolean{
        val previous=s.text("learn_previous")
        if(previous.isBlank())return false
        val parsed=runCatching{JSONObject(previous)}.getOrNull()?:return false
        if(runCatching{decode(parsed)}.isFailure)return false
        val ok=s.commitLearning(previous,"")
        if(ok){s.put("learn_status","Adaptador anterior restaurado");s.diary("Aprendizaje de pesos","Reversión manual.")}
        return ok
    }
}
