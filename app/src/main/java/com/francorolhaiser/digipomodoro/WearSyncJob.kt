package com.francorolhaiser.digipomodoro

import android.Manifest
import android.app.job.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/** Best-effort periodic sync; Android decides execution time and can delay it for battery. */
class WearSyncJob:JobService(){
    private var client:WearSyncClient?=null
    private var running=false
    override fun onStartJob(params:JobParameters):Boolean{
        val address=getSharedPreferences("local_sync",MODE_PRIVATE).getString("phone",null)?:return false
        if(Build.VERSION.SDK_INT>=31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)return false
        running=true
        val worker=WearSyncClient(this){_ -> }
        client=worker
        if(!worker.trySync(address){
                Handler(Looper.getMainLooper()).post{
                    if(running){running=false;client?.dispose();client=null;jobFinished(params,false)}
                }
            }){
            running=false;worker.dispose();client=null;return false
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean{
        running=false;client?.dispose();client=null;return false
    }
    companion object {
        fun schedule(context:Context){
            val scheduler=context.getSystemService(JobScheduler::class.java)
            if(scheduler.getPendingJob(307)!=null)return
            val job=JobInfo.Builder(307,ComponentName(context,WearSyncJob::class.java))
                .setPeriodic(15*60_000L).setPersisted(true).setRequiresBatteryNotLow(true).build()
            runCatching{scheduler.schedule(job)}
        }
    }
}
