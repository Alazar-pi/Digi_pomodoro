package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.francorolhaiser.digi.phone.resources.DeviceResources
import java.io.File

internal object QBridge{
    init{System.loadLibrary("digiq")}
    external fun run(dir:String,old:String,next:String,examples:IntArray,key:Int):FloatArray
}
internal object AndroidLearning{
    val tools=listOf("capacidades","estado","archivos","leer_ayuda","entorno","habilidades","recuerdos")
    fun version(s:BrainStore)=s.number("q_revision")
    fun record(s:BrainStore,index:Int,step:Int,id:String){
        val label=tools.indexOf(id)
        if(label>=0)s.number("q_example_"+(index*2+step),label+1,true)
    }
    fun samples(s:BrainStore)=(0..7).mapNotNull{i->s.number("q_example_"+i).takeIf{it in 1..7}?.let{i*10+it-1}}
    fun pending(s:BrainStore)=s.flag("learning",true)&&samples(s).isNotEmpty()&&
        (samples(s).joinToString()!=s.text("q_batch")||s.number("q_trials")<3)
    fun available(c:Context):Boolean{
        val r=DeviceResources.read(c);val pm=c.getSystemService(PowerManager::class.java)
        return r.charging==true&&(r.battery?:0)>=30&&r.ramAvailable>3900000000L&&!pm.isPowerSaveMode&&
            (Build.VERSION.SDK_INT<29||pm.currentThermalStatus<PowerManager.THERMAL_STATUS_MODERATE)
    }
    fun due(c:Context,s:BrainStore)=Style.due(c,s)||TrainWeights.ready(c)&&pending(s)&&available(c)&&System.currentTimeMillis()-s.long("q_last")>=300000
    fun dir(c:Context):String{
        check(TrainWeights.ready(c)){"Faltan pesos de Qwen"}
        val d=requireNotNull(TrainWeights.externalModel(c)?.parentFile)
        c.assets.open("qwen/config.json").use{File(d,"config.json").writeBytes(it.readBytes())}
        return d.absolutePath
    }
    private fun path(c:Context,v:Int)=if(v==0)"" else File(c.filesDir,"qwen-v1-$v.lora").absolutePath
    fun choose(c:Context,s:BrainStore,key:Int):String{
        check(DeviceResources.read(c).ramAvailable>3500000000L){"RAM insuficiente para Qwen LoRA"}
        return tools[QBridge.run(dir(c),path(c,version(s)),"",intArrayOf(),key).single().toInt()]
    }
    fun sleep(c:Context,s:BrainStore,active:()->Boolean,report:(String)->Unit){
        if(Style.due(c,s)){Style.sleep(c,s,active,report);return}
        if(!due(c,s)){
            s.put("q_status",when{
                !TrainWeights.ready(c)->"Descarga los pesos de entrenamiento"
                !pending(s)->"Sin lote pendiente. Practica con herramientas."
                else->"En espera: cargador, batería ≥30%, RAM libre >3,9 GB, temperatura y pausa de 5 min"
            });return
        }
        val data=samples(s);val key=data.joinToString()
        val trials=if(s.text("q_batch")==key)s.number("q_trials") else 0
        val v=version(s)
        val tmp=File(c.filesDir,"candidate.tmp")
        s.putLong("q_last",System.currentTimeMillis())
        try{
            report("Qwen3 · entrenamiento LoRA y prueba de recarga")
            val r=QBridge.run(dir(c),path(c,v),tmp.absolutePath,data.toIntArray(),-1)
            check(active()&&s.flag("learning",true)&&available(c)){"Sesión interrumpida"}
            check(r.size==6&&r.all{it.isFinite()}){"Evaluación inválida"}
            val ok=r[5]>0f&&r[1]<r[0]-.001f&&r[4]==0f
            val result=(if(ok)"Aceptado" else "Descartado")+" · pérdida entre herramientas %.3f → %.3f · aciertos %d → %d/%d · cambio máximo %.5f".format(r[0],r[1],r[2].toInt(),r[3].toInt(),data.size,r[5])
            if(ok){
                android.system.Os.rename(tmp.absolutePath,path(c,v+1))
                check(s.qCommit(v+1,v))
                if(v>1)File(path(c,v-1)).delete()
            }
            s.put("q_batch",key);s.number("q_trials",trials+1,true)
            s.put("q_status",result);s.diary("Qwen LoRA",result)
        }catch(e:Exception){s.put("q_status","Sin cambios: "+e.message?.take(170))}
        catch(e:LinkageError){s.put("q_status","Motor nativo no disponible para este teléfono")}
        finally{tmp.delete()}
    }
    fun rollback(s:BrainStore):Boolean{
        val prev=s.number("q_prev",-1)
        return prev>=0&&s.qCommit(prev,-1).also{if(it)s.put("q_status","Restaurada revisión $prev")}
    }
}
