package com.francorolhaiser.digi.phone.brain

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.*

internal class PowerPanel {
    private var at=0L
    private var cpu=0L
    fun read(c:Context):String{
        val now=SystemClock.elapsedRealtime()
        val time=android.os.Process.getElapsedCpuTime()
        val delta=now-at
        val percent=if(at==0L||delta !in 200L..6000L)"…" else "${100*(time-cpu)/delta} %"
        at=now
        cpu=time
        val info=ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        val battery=c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp=battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,-1)?.takeIf{it>0}?.let{"${it/10.0} °C"}?:"s/d"
        val current=c.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val amps=if(current==Int.MIN_VALUE)"s/d" else "${current/1000} mA"
        val thermal=if(Build.VERSION.SDK_INT>=29)when(c.getSystemService(PowerManager::class.java).currentThermalStatus){
            0->"normal";1->"leve";2->"moderado";else->"alto"
        }else "s/d"
        val level=battery?.getIntExtra(BatteryManager.EXTRA_LEVEL,-1)?:-1
        val scale=battery?.getIntExtra(BatteryManager.EXTRA_SCALE,0)?:0
        val charge=if(level>=0&&scale>0)"${level*100/scale} %" else "s/d"
        return "Interfaz · CPU $percent · RAM ≈ ${Debug.getPss()/1024} MiB\n"+
            (LocalBrain.lastWorker.ifEmpty{"Gemma · sin medición"}+"\n")+
            "Teléfono · ${info.availMem/1048576} MiB disponibles\n"+
            "Batería · $charge · $temp · $amps\nEstado térmico · $thermal"
    }
}

internal object Tuning {
    data class Score(val hits:Int,val ms:Long,val load:Long,val ram:Long){
        fun show()="$hits/3 · mediana $ms ms\nCarga $load ms · RAM tras prueba ≈ $ram MiB"
    }
    fun useGpu(cpu:Score,gpu:Score?)=gpu!=null && gpu.hits==3 && gpu.ms*10<=cpu.ms*9 && gpu.ms>0
    val cases=listOf(
        "La nota de viaje dice: llevar mapa. Responde solo con el objeto que se debe llevar." to "mapa",
        "Para revisar el porcentaje de batería elige entre carga, alarma y nota. Responde solo con el nombre." to "carga",
        "La clave del taller es 427. La de la mesa es 851. Devuelve solo la clave del taller." to "427")
}
