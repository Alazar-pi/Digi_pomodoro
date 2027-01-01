package com.francorolhaiser.digi.phone.brain

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.*
import com.francorolhaiser.digi.phone.PhoneActivity
import com.francorolhaiser.digi.phone.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal object Lab {
    @Volatile var keepScreen=false
    @Volatile var module=0
    @Volatile var total=5
    val running=AtomicBoolean(false)
    @Volatile var cancel=false
    @Volatile var label=""
    @Volatile var count=0
    fun file(c:Context)=File(c.filesDir,"digi-lab.json")
    fun restore(c:Context){
        if(!running.get()&&label.isEmpty()&&file(c).exists())runCatching{
            val saved=JSONObject(file(c).readText())
            if(saved.optString("mode")!="representation"||saved.optString("version") !in setOf("0.7.8","0.7.9",Trials.version))return
            count=saved.getJSONArray("turns").length()
            label=if(saved.optString("status")=="running")"Interrumpido · resultados parciales" else saved.getString("summary")
        }
    }
}

class LabService:Service(){
    private var lock:PowerManager.WakeLock?=null
    private var owner=false
    override fun onBind(intent:Intent?)=null
    private fun note():Notification{
        val flags=PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open=PendingIntent.getActivity(this,741,Intent(this,PhoneActivity::class.java).putExtra("panel",4),flags)
        val stop=PendingIntent.getService(this,742,Intent(this,LabService::class.java).setAction("cancel"),flags)
        return Notification.Builder(this,"lab").setSmallIcon(R.drawable.ic_digi_notification)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).setContentTitle("Lab · ${Lab.count}/${Lab.total}")
            .setContentText(Lab.label).setProgress(Lab.total,Lab.count,false).addAction(0,"Cancel",stop).build()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="cancel"){Lab.cancel=true;if(owner)LocalBrain.cancel();if(!owner)stopSelf();return START_NOT_STICKY}
        if(!Lab.running.compareAndSet(false,true))return START_NOT_STICKY
        owner=true;Lab.module=(intent?.getIntExtra("module",0)?:0).coerceIn(0,2);Lab.total=Run85.total(Lab.module);Lab.cancel=false;Lab.count=0;Lab.label="Preparing model"
        val nm=getSystemService(NotificationManager::class.java)
        try{
            nm.createNotificationChannel(NotificationChannel("lab","Laboratory",NotificationManager.IMPORTANCE_LOW))
            startForeground(742,note())
            lock=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Digi:Lab").apply{acquire(14400000L)}
            var last=0L
            Usage.hit(applicationContext,"Laboratorio iniciado")
            if(!LocalBrain.study(applicationContext,intent?.getBooleanExtra("resume",false)==true,{
                if(lock?.isHeld==false)lock?.acquire(14400000L)
                if(SystemClock.elapsedRealtime()-last>=1500){last=SystemClock.elapsedRealtime();runCatching{nm.notify(742,note())}}
            },{err->
                    Usage.hit(applicationContext,when{err!=null->"Laboratorio con error";Lab.cancel->"Laboratorio cancelado";Run85.current(applicationContext)?.optString("state")=="complete"->"Laboratorio terminado";else->"Laboratorio parcial"})
                    if(err!=null)Lab.label="Stopped · "+err
                    stopSelf()
                })){Lab.label="Model missing or busy";stopSelf()}
        }catch(e:Exception){Lab.label="Could not start · "+e.javaClass.simpleName;stopSelf()}
        return START_NOT_STICKY
    }
    override fun onDestroy(){
        if(owner){
            Lab.keepScreen=false;Lab.cancel=true
            lock?.takeIf{it.isHeld}?.release()
            Lab.running.set(false)
        }
        super.onDestroy()
    }
}
