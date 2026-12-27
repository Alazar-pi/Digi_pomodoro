package com.francorolhaiser.digi.phone

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.provider.Settings as AndroidSettings
import android.util.AtomicFile
import com.francorolhaiser.digi.core.*
import java.io.*
import java.time.ZoneId
import java.util.UUID

/** The phone timer owns its own durable snapshot; prior watch records remain in the diary database. */
internal object PhoneEngine {
    private var repository: TimerRepository? = null
    private var history: PhoneHistoryStore? = null
    private var mirrored: List<Record>? = null
    @Volatile var visible = false
    private val processId=UUID.randomUUID().toString()
    fun prefs(c:Context)=c.getSharedPreferences("phone_v04",Context.MODE_PRIVATE)
    fun clock(c:Context):Sample {
        val boot=runCatching{AndroidSettings.Global.getInt(c.contentResolver,AndroidSettings.Global.BOOT_COUNT,-1)}.getOrDefault(-1)
        return Sample(System.currentTimeMillis(),SystemClock.elapsedRealtime(),if(boot>=0)"boot-$boot" else processId,ZoneId.systemDefault().id)
    }
    @Synchronized fun store(c:Context):PhoneHistoryStore = history ?: PhoneHistoryStore(c.applicationContext).also{history=it}
    @Synchronized private fun repo(c:Context):TimerRepository = repository ?: TimerRepository(PhoneSnapshotStorage(c.applicationContext)){
        State(origin=Origin.PHONE,pet=Pet(PetForm.SERAPH,System.currentTimeMillis()))
    }.also{repository=it}
    @Synchronized fun state(c:Context)=repo(c).state.value
    @Synchronized fun mirror(c:Context,s:State){
        if(mirrored==s.records)return
        val previous=mirrored?.associateBy{it.id}.orEmpty()
        val changes=s.records.filter{previous[it.id]!=it}
        if(changes.isNotEmpty())store(c).ingest(changes)
        mirrored=s.records
    }
    @Synchronized fun dispatch(c:Context,a:Action,expected:Long?=null,reschedule:Boolean=false):State{
        val r=repo(c);val before=r.state.value
        val result=r.dispatch(Event(UUID.randomUUID(),expected?:before.revision,a),clock(c))
        var s=result.state
        if(s.adaptation.proposal!=null&&!prefs(c).getBoolean("adaptive",true)){
            s=r.dispatch(Event(UUID.randomUUID(),s.revision,Action.ResolveProposal(false)),clock(c)).state
        }
        // The timer snapshot is authoritative even if the history projection cannot currently be written.
        runCatching{mirror(c,s)}.onFailure{android.util.Log.e("Digi","History projection pending",it)}
        if(reschedule||s.stage!=before.stage||s.active?.id!=before.active?.id||s.active?.checkpoint?.bootId!=before.active?.checkpoint?.bootId)
            runCatching{schedule(c,s)}.onFailure{android.util.Log.e("Digi","Alarm schedule failed",it)}
        if(result.completed!=null&&!visible)runCatching{
            notifyEnd(c,s.records.first{it.id==result.completed}.phase)
        }
        if(before.stage in listOf(Stage.EVALUATION,Stage.REST_EVALUATION)&&s.stage!=before.stage)c.getSystemService(NotificationManager::class.java).cancel(71)
        return s
    }
    fun exact(c:Context)=Build.VERSION.SDK_INT<31||c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    private fun schedule(c:Context,s:State){
        val am=c.getSystemService(AlarmManager::class.java)
        val pi=PendingIntent.getBroadcast(c,61,Intent(c,PhoneTimerReceiver::class.java).putExtra("session",s.active?.id?.toString()),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        am.cancel(pi)
        if(!s.running)return
        val now=clock(c);val end=now.elapsedMs+s.remaining(now)
        if(exact(c))try{am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,end,pi);return}catch(_:SecurityException){}
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,end,pi)
    }
    private fun notifyEnd(c:Context,phase:Phase){
        val p=prefs(c)
        if(!p.getBoolean("notifications",true))return
        if(Build.VERSION.SDK_INT>=33&&c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val sound=p.getBoolean("sound",true);val vibrate=p.getBoolean("vibration",true)
        val id="digi_end_${sound}_${vibrate}"
        val nm=c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(id,"Fin de sesión Digi",NotificationManager.IMPORTANCE_HIGH).apply{
            enableVibration(vibrate)
            if(!sound)setSound(null,null) else setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION),
                android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build())
        })
        val open=PendingIntent.getActivity(c,62,Intent(c,PhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(71,Notification.Builder(c,id).setSmallIcon(R.drawable.ic_digi_notification).setContentTitle(if(phase==Phase.FOCUS)"¡Concentración terminada!" else "¡Descanso terminado!")
            .setContentText(if(phase==Phase.FOCUS)"Digi quiere saber cómo te fue." else "Cuéntale a Digi cómo descansaste.").setContentIntent(open).setAutoCancel(true).build())
    }
}
private class PhoneSnapshotStorage(c:Context):SnapshotStorage{
    private val f=AtomicFile(File(c.filesDir,"phone-timer-v04.bin"))
    override fun read():ByteArray?=try{f.readFully()}catch(e:FileNotFoundException){if(f.baseFile.exists())throw e else null}
    override fun replace(bytes:ByteArray){
        val out=f.startWrite()
        try{out.write(bytes);f.finishWrite(out)}catch(e:Exception){f.failWrite(out);throw e}
    }
}
class PhoneTimerReceiver:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        runCatching{
            val s=PhoneEngine.state(context)
            val expected=intent.getStringExtra("session")
            if(expected==null||expected==s.active?.id?.toString())PhoneEngine.dispatch(context,Action.Refresh,reschedule=true)
        }.onFailure{android.util.Log.e("Digi","Timer recovery failed",it)}
    }
}
