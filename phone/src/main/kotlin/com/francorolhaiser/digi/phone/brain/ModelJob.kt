package com.francorolhaiser.digi.phone.brain

import android.app.job.*
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import com.francorolhaiser.digi.phone.PhoneActivity
import com.francorolhaiser.digi.phone.R
import android.content.*
import android.net.*
import android.os.*
import java.io.*
import java.net.*
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

internal object TransferRules {
    fun accepts(code:Int,range:String?,offset:Long,total:Long):Boolean {
        if(code==200)return offset==0L
        if(code!=206)return false
        val m=Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matchEntire(range.orEmpty())?:return false
        val (a,b,n)=m.destructured
        return a.toLongOrNull()==offset && (b.toLongOrNull()?:-1L) in offset until total && n.toLongOrNull()==total
    }
    fun append(part:File,source:InputStream,total:Long,active:()->Boolean,progress:(Long)->Unit){
        var count=part.length()
        FileOutputStream(part,true).use{dst->
            val buf=ByteArray(131072)
            while(active()){
                val n=source.read(buf)
                if(n<0||!active())break
                check(count+n<=total){"Archivo inesperado"}
                dst.write(buf,0,n);count+=n
                progress(count)
            }
            dst.fd.sync()
        }
    }
    fun percent(bytes:Long,total:Long)=(bytes.coerceIn(0,total)*100/total).toInt()
    @JvmStatic fun main(args:Array<String>){
        check(accepts(200,null,0,100))
        check(!accepts(200,null,40,100))
        check(accepts(206,"bytes 40-99/100",40,100))
        check(!accepts(206,"bytes 39-99/100",40,100))
        check(!accepts(206,"bytes 40-99/101",40,100))
        check(!accepts(206,null,40,100))
        check(!accepts(416,null,40,100))
        check(percent(2583085056L,2583085056L)==100)
        val f=File.createTempFile("digi-resume",".part")
        try{
            val data=ByteArray(480001){(it%251).toByte()}
            var run=true
            append(f,data.inputStream(),data.size.toLong(),{run}){run=false}
            val offset=f.length().toInt()
            check(offset in 1 until data.size)
            check(f.readBytes().contentEquals(data.copyOf(offset)))
            check(accepts(206,"bytes $offset-480000/480001",offset.toLong(),480001))
            append(f,ByteArrayInputStream(data,offset,data.size-offset),480001,{true}){}
            check(f.readBytes().contentEquals(data))
            check(runCatching{append(f,byteArrayOf(1).inputStream(),480001,{true}){}}.isFailure)
            check(f.length()==480001L)
        }finally{f.delete()}
        println("TransferRules: 8 range/progress checks and 6 file interruption/resume checks passed")
    }
}

internal object LibraryModels {
    val all:List<Transfer> by lazy { listOf(ModelDownload,Qwen,TrainWeights) }
    fun prefs(c:Context)=c.getSharedPreferences("digi_transfers_7",0)
    fun wifi(c:Context)=prefs(c).getBoolean("wifi",true)
    fun Transfer.jobId()=4070+all.indexOf(this)
    fun Transfer.running(c:Context)=prefs(c).getBoolean(key,false)&&!installed(c)
    fun Transfer.file(c:Context)=externalModel(c)?.let{File(it.parentFile,PART)}
    fun Transfer.installed(c:Context)=selected(c)&&externalModel(c)?.length()==size
    fun Transfer.bytes(c:Context)=if(installed(c))size else file(c)?.length()?:0L
    fun Transfer.note(c:Context,s:String){prefs(c).edit().putString(key+".state",s).apply()}
    fun Transfer.state(c:Context)=prefs(c).getString(key+".state",null)?:"Sin instalar"
    fun Transfer.schedule(c:Context){
        if(id(c)>0||installed(c))return
        val js=c.getSystemService(JobScheduler::class.java)
        val b=JobInfo.Builder(jobId(),ComponentName(c,ModelJob::class.java))
            .setPersisted(true).setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL)
        if(bytes(c)<size && (externalModel(c)?.length()!=size || file(c)?.exists()==true)){
            if(wifi(c))b.setRequiredNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build())
            else b.setRequiredNetworkType(JobInfo.NETWORK_TYPE_NOT_ROAMING)
        }else b.setMinimumLatency(1L)
        prefs(c).edit().putBoolean(key,true).putString(key+".state",if(wifi(c))"En cola · Wi-Fi" else "En cola").commit()
        try{check(js.schedule(b.build())==JobScheduler.RESULT_SUCCESS)}
        catch(e:Exception){pause(c,"No se pudo programar · reintenta")}
    }
    fun Transfer.pause(c:Context,reason:String="En pausa"){
        prefs(c).edit().putBoolean(key,false).putString(key+".state",reason).commit()
        c.getSystemService(JobScheduler::class.java).cancel(jobId())
        c.getSystemService(NotificationManager::class.java).cancel(jobId())
    }
    fun reconcile(c:Context){
        for(t in all)with(t){
            if(id(c)>0||installed(c))return@with
            if(running(c)){
                if(c.getSystemService(JobScheduler::class.java).getPendingJob(jobId())==null)schedule(c)
            }else if(externalModel(c)?.length()==size && !selected(c) &&
                !prefs(c).contains(key) && !(this===ModelDownload && LocalBrain.hasModel(c)))schedule(c)
        }
    }
}

class ModelJob:JobService(){
    private fun notice(t:Transfer,text:String,count:Long?=null){
        runCatching{
            val nm=getSystemService(NotificationManager::class.java)
            if(!nm.areNotificationsEnabled())return
            val channel="digi_models"
            nm.createNotificationChannel(NotificationChannel(channel,"Modelos de Digi",NotificationManager.IMPORTANCE_LOW))
            val id=with(LibraryModels){t.jobId()}
            val intent=Intent(this,PhoneActivity::class.java).putExtra("panel",2)
            val builder=Notification.Builder(this,channel).setSmallIcon(R.drawable.ic_digi_notification)
                .setContentTitle(t.label).setContentText(text).setOnlyAlertOnce(true).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(this,id,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            if(count!=null)builder.setProgress(100,TransferRules.percent(count,t.size),false)
            nm.notify(id,builder.build())
        }
    }
    private class Session { @Volatile var stopped=false }
    private val jobs=ConcurrentHashMap<Int,Session>()
    private val main=Handler(Looper.getMainLooper())
    override fun onStartJob(p:JobParameters):Boolean=with(LibraryModels){
        val t=all.firstOrNull{it.jobId()==p.jobId}?:return false
        if(!t.running(this@ModelJob))return false
        val session=Session()
        jobs.put(p.jobId,session)?.stopped=true
        Thread({
            val c=this@ModelJob
            fun active()=!session.stopped && jobs[p.jobId]===session && t.running(c)
            var retry=false
            var result="Verificado"
            try{
                synchronized(t.key.intern()){
                    if(active())transfer(t,p){active()}
                }
            }catch(e:IOException){
                retry=true;result="Interrupción · reintento automático"
            }catch(e:Exception){result=e.message?.take(100)?:"Error de descarga"}
            main.post{
                if(jobs.remove(p.jobId,session)&&!session.stopped&&prefs(c).getBoolean(t.key,false)){
                    t.note(c,result);notice(t,result)
                    if(!retry)prefs(c).edit().putBoolean(t.key,false).commit()
                    jobFinished(p,retry)
                }
            }
        },"Digi-model-"+p.jobId).start()
        true
    }
    override fun onStopJob(p:JobParameters):Boolean=with(LibraryModels){
        jobs.remove(p.jobId)?.stopped=true
        val t=all.firstOrNull{it.jobId()==p.jobId}?:return false
        if(t.running(this@ModelJob)){t.note(this@ModelJob,"En espera · Android reanudará");notice(t,"En espera · Android reanudará")}
        t.running(this@ModelJob)
    }
    private fun transfer(t:Transfer,p:JobParameters,active:()->Boolean)=with(LibraryModels){
        val c=this@ModelJob
        val final=requireNotNull(t.externalModel(c)){"Almacenamiento no disponible"}
        val part=requireNotNull(t.file(c))
        val candidate=if(final.length()==t.size && !part.exists())final else part
        val start=candidate.length()
        check(start<=t.size){"Tamaño incorrecto · descarta el parcial"}
        if(start<t.size){
            check(final.parentFile!!.usableSpace>=t.size-start+50_000_000){"Espacio insuficiente"}
            val net=p.network?:throw IOException()
            if(wifi(c)&&getSystemService(ConnectivityManager::class.java).getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)!=true)throw IOException()
            val conn=net.openConnection(URL(t.url)) as HttpURLConnection
            try{
                conn.connectTimeout=20000;conn.readTimeout=25000
                conn.setRequestProperty("Accept-Encoding","identity")
                if(start>0)conn.setRequestProperty("Range","bytes=$start-")
                val code=conn.responseCode
                if(code>=500||code==429||code==408)throw IOException()
                check(TransferRules.accepts(code,conn.getHeaderField("Content-Range"),start,t.size)){
                    if(start>0)"No se pudo reanudar ($code) · parcial guardado" else "Servidor no disponible ($code)"
                }
                var count=start;var last=start;var at=SystemClock.elapsedRealtime()
                t.note(c,"Descargando")
                conn.inputStream.use{src->
                    TransferRules.append(part,src,t.size,active){written->
                        count=written
                        val now=SystemClock.elapsedRealtime()
                        if(now-at>=2000){
                            val rate=(count-last)*1000/(now-at)
                            if(rate>0){
                                val detail="%.1f MB/s · ~%d min".format(rate/1e6,1+(t.size-count)/rate/60)
                                t.note(c,detail);notice(t,detail,count)
                            }
                            at=now;last=count
                        }
                    }
                }
            }finally{conn.disconnect()}
        }
        if(!active())return@with
        if(candidate.length()!=t.size)throw IOException()
        t.note(c,"Verificando SHA-256");notice(t,"Verificando SHA-256",t.size)
        val hash=MessageDigest.getInstance("SHA-256")
        candidate.inputStream().use{src->
            val buf=ByteArray(1048576)
            while(active()){val n=src.read(buf);if(n<0)break;hash.update(buf,0,n)}
        }
        if(!active())return@with
        if(hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}!=t.HASH){
            if(candidate==final&&!part.exists())android.system.Os.rename(final.path,part.path)
            error("Archivo no válido · descarta y reintenta")
        }
        if(candidate==part)android.system.Os.rename(part.path,final.path)
        t.activate(c)
        if(t===ModelDownload)LocalBrain.store(c).put("model_name","Gemma 4 E2B IT")
    }
}
