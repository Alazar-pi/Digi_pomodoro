package com.francorolhaiser.digi.phone.brain

import android.content.Context
import com.francorolhaiser.digi.phone.resources.DeviceResources
import java.io.File
import org.json.JSONObject
import org.json.JSONArray

internal object Style{
    private fun path(c:Context,v:Int)=if(v==0)"" else File(c.filesDir,"style-v1-$v.lora").absolutePath
    private fun tokens(c:Context)=StyleTokens(c.assets.open("qwen/bpe.bin"))
    fun save(s:BrainStore,q:String,original:String,chosen:String):Boolean{
        val a=chosen.trim()
        if(a.isBlank()||q.isBlank()||!s.flag("style")||LocalBrain.isBusy())return false
        val item=JSONObject().put("q",q).put("a",a).put("b",if(a==original)"" else original)
        val rows=s.rows("styles").filter{it.optString("q")!=q}.takeLast(15)+item
        val updated=JSONArray(rows).toString()
        if(updated==s.text("styles"))return false
        s.put("styles",updated);s.putLong("style_seq",s.long("style_seq")+1)
        s.put("style_status","Ejemplo guardado. Se necesitan 3 mensajes distintos.")
        return true
    }
    fun due(c:Context,s:BrainStore)=s.flag("style")&&s.long("style_seq")!=s.long("style_done")&&
        s.rows("styles").size>=3&&TrainWeights.ready(c)&&AndroidLearning.available(c)&&
        System.currentTimeMillis()-s.long("style_last")>=300000
    fun sleep(c:Context,s:BrainStore,active:()->Boolean,report:(String)->Unit){
        val seq=s.long("style_seq")
        val v=s.number("style_v")
        val tmp=File(c.filesDir,"style.tmp")
        s.putLong("style_last",System.currentTimeMillis())
        try{
            report("Personalidad · evaluación de preferencias")
            val t=tokens(c)
            val rows=s.rows("styles",5)
            val data=rows.map{t.pack(it.getString("q"),it.getString("a"),it.getString("b"))}
            check(data.map{it.take(it.first()+1)}.distinct().size==data.size){"Usa mensajes con finales diferentes"}
            val r=QBridge.run(AndroidLearning.dir(c),path(c,v),tmp.absolutePath,data.flatten().toIntArray(),-2)
            check(active()&&s.flag("style")&&s.long("style_seq")==seq&&AndroidLearning.available(c)){"Sesión interrumpida"}
            check(r.size==4&&r.all{it.isFinite()})
            val ok=r[1]<r[0]-.001f&&r[3]>=r[2]
            if(ok)android.system.Os.rename(tmp.absolutePath,path(c,v+1))
            check(if(ok)s.styleCommit(v+1,v,seq) else s.styleCommit(v,s.number("style_prev",-1),seq))
            if(ok&&v>1)File(path(c,v-1)).delete()
            val msg=(if(ok)"Aceptado" else "Descartado")+" · pérdida en ejemplo reservado %.4f → %.4f · margen %.4f → %.4f".format(r[0],r[1],r[2],r[3])
            s.put("style_status",msg);s.diary("Personalidad",msg)
        }catch(e:Exception){s.put("style_status","Sin cambios · "+e.message?.take(120))}
        catch(e:LinkageError){s.put("style_status","Motor no disponible")}
        finally{tmp.delete()}
    }
    fun choose(c:Context,s:BrainStore,q:String,a:String,b:String):String{
        check(DeviceResources.read(c).ramAvailable>3900000000L){"RAM insuficiente"}
        val v=s.number("style_v")
        val gains=QBridge.run(AndroidLearning.dir(c),path(c,v),"",tokens(c).pack(q,a,b).toIntArray(),-2)
        check(gains.size==2&&gains.all{it.isFinite()})
        val second=gains[1]>gains[0]+.001f
        s.put("style_chat","Última elección r$v · opción "+(if(second)2 else 1)+" · ventaja %.4f / %.4f".format(gains[0],gains[1]))
        return if(second&&s.flag("style"))b else a
    }
    fun restore(c:Context,s:BrainStore,erase:Boolean):Boolean{
        if(LocalBrain.isBusy())return false
        val v=if(erase)0 else s.number("style_prev",-1)
        if(v<0||!s.styleCommit(v,-1,if(erase)0L else s.long("style_seq")))return false
        if(erase){
            s.flag("style",false,true);s.put("styles","[]");s.putLong("style_seq",0);s.putLong("style_last",0)
        }
        s.put("style_status",if(erase)"Personalidad eliminada" else "Restaurada revisión $v")
        s.put("style_chat","")
        return c.filesDir.listFiles()?.filter{(it.name.startsWith("style-v1-")||it.name=="style.tmp")&&it.absolutePath!=path(c,v)}?.map{it.delete()}?.all{it}==true
    }
}
