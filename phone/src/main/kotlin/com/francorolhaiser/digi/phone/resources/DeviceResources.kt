package com.francorolhaiser.digi.phone.resources
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.StatFs

internal data class ResourceSnapshot(val ramAvailable:Long,val ramTotal:Long,val diskAvailable:Long,val battery:Int?,val charging:Boolean?,val heapUsed:Long)
internal object DeviceResources{
    fun read(c:Context):ResourceSnapshot{
        val mi=ActivityManager.MemoryInfo();c.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        val battery=c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level=battery?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)?:-1
        val scale=battery?.getIntExtra(BatteryManager.EXTRA_SCALE,-1)?:-1
        val status=battery?.getIntExtra(BatteryManager.EXTRA_STATUS,-1)
        val r=Runtime.getRuntime()
        return ResourceSnapshot(mi.availMem,mi.totalMem,StatFs(c.filesDir.absolutePath).availableBytes,
            if(level>=0&&scale>0)level*100/scale else null,
            status?.takeIf{it>=0}?.let{it==BatteryManager.BATTERY_STATUS_CHARGING||it==BatteryManager.BATTERY_STATUS_FULL},r.totalMemory()-r.freeMemory())
    }
}
