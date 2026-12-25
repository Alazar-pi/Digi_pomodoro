package com.francorolhaiser.digi.phone

import android.app.*
import android.content.Intent
import android.os.IBinder
import android.os.Build
import android.content.pm.ServiceInfo

/** Explicit opt-in background listener with visible Android foreground-service indicator.
 * Only the selected paired watch can connect. The phone remains usable when disabled. */
class PhoneSyncService:Service(){
    private var server:PhoneSyncServer?=null
    private var store:PhoneHistoryStore?=null
    private val prefs get()=getSharedPreferences("local_sync",MODE_PRIVATE)
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val address=prefs.getString("watch",null)
        if(!prefs.getBoolean("background",false) || address==null){stopSelf();return START_NOT_STICKY}
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("digi_sync","Sincronización Digi",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,3,Intent(this,PhoneActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification=Notification.Builder(this,"digi_sync").setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Digi · sincronización Bluetooth").setContentText("Esperando al reloj vinculado")
            .setContentIntent(open).setOngoing(true).build()
        try{
            if(Build.VERSION.SDK_INT>=29)startForeground(42,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            else startForeground(42,notification)
        }catch(_:Exception){prefs.edit().putBoolean("background",false).putString("status","No se pudo activar el servicio").apply();stopSelf();return START_NOT_STICKY}
        if(store==null)store=PhoneHistoryStore(this)
        server?.dispose()
        server=PhoneSyncServer(this,store!!){status->prefs.edit().putString("status",status).apply()}.also{it.start(address)}
        return START_STICKY
    }
    override fun onDestroy(){server?.dispose();server=null;super.onDestroy()}
}
