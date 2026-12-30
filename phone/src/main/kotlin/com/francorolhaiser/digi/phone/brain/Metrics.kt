package com.francorolhaiser.digi.phone.brain

import android.app.ActivityManager
import android.content.*
import android.os.*
import org.json.JSONObject

internal object Metrics {
    fun snapshot(c:Context):JSONObject{
        val pm=c.getSystemService(PowerManager::class.java)
        val m=ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java).getMemoryInfo(m)
        val b=c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        return JSONObject().put("time",System.currentTimeMillis()).put("interactive",pm.isInteractive)
            .put("powerSave",pm.isPowerSaveMode).put("ramFreeMB",m.availMem/1048576).put("lowMemory",m.lowMemory)
            .put("battery",b?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1))
            .put("batteryTemperatureC",b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-1)?.takeIf{it>=0}?.div(10.0))
            .put("thermal",if(Build.VERSION.SDK_INT>=29)pm.currentThermalStatus else null)
    }
    fun record(c:Context,kind:String,started:Long,uptime:Long,count:Int=0){
        runCatching{
            val elapsed=SystemClock.elapsedRealtime()-started
            val item=snapshot(c).put("kind",kind).put("ms",elapsed).put("suspendedMs",(elapsed-SystemClock.uptimeMillis()+uptime).coerceAtLeast(0))
                .put("tokensAfter",count).put("slow",elapsed>60000L)
            LocalBrain.store(c).append("metrics",item,160)
        }
    }
}
