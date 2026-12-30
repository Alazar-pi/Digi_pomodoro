package com.francorolhaiser.digi.phone.brain

import com.francorolhaiser.digi.phone.storage.StorageContract

import android.app.DownloadManager
import android.content.Context

import android.os.PowerManager
import java.io.File
import java.security.MessageDigest

/** Keep old DownloadManager identifiers readable across the 0.7 transition. */
internal object ModelDownload:Transfer("Gemma",StorageContract.MODEL_TRANSFER,LocalBrain.MODEL_URL,LocalBrain.MODEL_SIZE,
    "ab7838cdfc8f77e54d8ca45eadceb20452d9f01e4bfade03e5dce27911b27e42","gemma-download.part","gemma-4-E2B-it.litertlm")
internal object Qwen:Transfer("Qwen3 0.6B","digi_qwen_v1",
    "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",613722264L,
    "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108","qwen.part","Qwen3-0.6B.litertlm"){
    fun ready(c:Context)=selected(c)&&externalModel(c)?.length()==size
}
internal open class Transfer(val label:String,val key:String,val url:String,val size:Long,
    val HASH:String,val PART:String,val FINAL:String){
    private fun prefs(c:Context)=c.getSharedPreferences(key,Context.MODE_PRIVATE)
    private fun manager(c:Context)=c.getSystemService(DownloadManager::class.java)
    private fun directory(c:Context)=c.getExternalFilesDir(StorageContract.MODEL_DIRECTORY)
    private fun part(c:Context)=File(requireNotNull(directory(c)){"Almacenamiento no disponible"},PART)
    fun externalModel(c:Context):File?=directory(c)?.let{File(it,FINAL)}
    fun activate(c:Context){check(prefs(c).edit().putBoolean("external_selected",true).putString("download_message","Modelo verificado").commit())}
    fun selected(c:Context)=prefs(c).getBoolean("external_selected",false)
    fun selectInternal(c:Context){check(prefs(c).edit().putBoolean("external_selected",false).commit())}
    fun id(c:Context)=prefs(c).getLong("download_id",-1L)
    fun message(c:Context)=prefs(c).getString("download_message","")?:""
    fun start(c:Context)=with(LibraryModels){this@Transfer.schedule(c)}
    @Synchronized fun cancel(c:Context):Boolean{
        val job=id(c)
        if(job<=0)return with(LibraryModels){
            if(!this@Transfer.running(c))false else {this@Transfer.pause(c);true}
        }
        manager(c).remove(job)
        runCatching{part(c).delete()}
        prefs(c).edit().remove("download_id").putString("download_message","Descarga cancelada por el usuario").commit()
        return true
    }
    data class Snapshot(val id:Long,val state:Int,val bytes:Long,val reason:Int)
    fun snapshot(c:Context):Snapshot?{
        val job=id(c);if(job<=0)return null
        manager(c).query(DownloadManager.Query().setFilterById(job)).use{cursor->
            if(!cursor.moveToFirst())return Snapshot(job,-1,0,0)
            return Snapshot(job,cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
        }
    }
    fun describe(s:Snapshot):String{
        val progress="${s.bytes.coerceAtLeast(0)/1_000_000} / ${size/1_000_000} MB"
        return when(s.state){
            DownloadManager.STATUS_PENDING->"Descarga en cola · $progress"
            DownloadManager.STATUS_RUNNING->"Descarga en segundo plano · $progress"
            DownloadManager.STATUS_PAUSED->"Android espera conexión o reintento · $progress (motivo ${s.reason})"
            DownloadManager.STATUS_SUCCESSFUL->"Descarga terminada; verificando integridad"
            DownloadManager.STATUS_FAILED->"Descarga fallida (motivo ${s.reason}); toca Descargar para reintentar"
            else->"Android retiró la descarga; toca Descargar para reintentar"
        }
    }
    @Synchronized fun fail(c:Context,s:Snapshot,why:String){
        if(id(c)!=s.id)return
        prefs(c).edit().remove("download_id").putString("download_message",why).commit()
    }
    /** Check length and SHA-256 before making the completed file the selected model. */
    fun finish(c:Context,s:Snapshot,active:()->Boolean):Boolean{
        require(s.state==DownloadManager.STATUS_SUCCESSFUL)
        val pending=part(c);val final=requireNotNull(externalModel(c))
        val candidate=if(pending.isFile)pending else final
        check(candidate.isFile&&candidate.length()==size){"Modelo incompleto o tamaño incorrecto"}
        val pm=c.getSystemService(PowerManager::class.java)
        val lock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Digi:VerifyModel")
        lock.acquire(10*60_000L)
        try{
            val hash=MessageDigest.getInstance("SHA-256")
            candidate.inputStream().buffered().use{input->
                val buffer=ByteArray(1024*1024)
                while(true){
                    if(id(c)!=s.id||!active())return false
                    val count=input.read(buffer);if(count<0)break;hash.update(buffer,0,count)
                }
            }
            check(hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==HASH){"La suma SHA-256 no coincide"}
            synchronized(this){
                if(id(c)!=s.id||!active())return false
                if(candidate==pending)android.system.Os.rename(pending.absolutePath,final.absolutePath)
                // Same-directory rename; a local import or previous model is untouched until verified.
                check(prefs(c).edit().remove("download_id").putBoolean("external_selected",true)
                    .putString("download_message","$label descargado y verificado (SHA-256)").commit()){"No se pudo guardar el estado"}
                runCatching{manager(c).remove(s.id)}
                return true
            }
        }finally{if(lock.isHeld)lock.release()}
    }
}

internal object TrainWeights:Transfer("Qwen3 LoRA","digi_qwen_train_v1",
    "https://huggingface.co/Qwen/Qwen3-0.6B/resolve/main/model.safetensors",1503300328L,
    "f47f71177f32bcd101b7573ec9171e6a57f4f4d31148d38e382306f42996874b","qwen-train.part","model.safetensors"){
    fun ready(c:Context)=selected(c)&&externalModel(c)?.length()==size
}

