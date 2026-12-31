package com.francorolhaiser.digi.phone

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.hardware.*
import android.os.*
import android.view.WindowManager
import com.francorolhaiser.digi.phone.brain.Growth
import com.francorolhaiser.digi.phone.brain.Growth.Vector

/** Collect four stable windows in the foreground without extra taps. */
internal class FieldStudy(private val host:Activity,private val done:(Map<String,List<Vector>>)->Unit):SensorEventListener {
    private val manager=host.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensors=mapOf(Sensor.TYPE_ACCELEROMETER to "acelerometro", Sensor.TYPE_GRAVITY to "gravedad")
        .filterKeys{manager.getDefaultSensor(it)!=null}
    private val timer=Handler(Looper.getMainLooper())
    private val points=mutableMapOf<String,MutableList<Vector>>()
    private val data=mutableMapOf<String,MutableList<Vector>>()
    private var dialog:AlertDialog?=null
    private var step=0
    private var closed=false
    private var tone:android.media.ToneGenerator?=null
    fun close(){
        closed=true
        tone?.release()
        tone=null
        timer.removeCallbacksAndMessages(null)
        manager.unregisterListener(this)
        dialog?.dismiss()
        dialog=null
        points.clear()
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int){}
    override fun onSensorChanged(e:SensorEvent){
        val values=e.values
        val key=sensors[e.sensor.type]?:return
        if(values.size>=3)points[key]?.let{
            if(it.size>=50)it.removeAt(0)
            it.add(Vector(values[0].toDouble(),values[1].toDouble(),values[2].toDouble()))
        }
    }
    fun start(sensor:String?=null){
        if(closed)return
        val selected=sensors.filterValues{sensor==null||sensor==it}
        val batch=sensor==null
        val d=AlertDialog.Builder(host).setTitle(if(batch)"Orientación · 1 de 4" else "Consultar posición")
            .setMessage(if(batch)"Deja la pantalla hacia arriba sobre una mesa. Al oír cada tono, gira el teléfono. Si está en silencio, mantén cada posición unos 4 segundos.\n\nArriba → abajo → arriba → abajo."
                else "Coloca el teléfono en horizontal. Se medirá en 4 segundos.")
            .setNegativeButton("Cancelar"){_,_->close()}.setOnCancelListener{close()}
        if(batch)d.setNeutralButton("Omitir orientación"){_,_->close();done(emptyMap())}
        dialog=d.show()
        dialog?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if(batch)tone=runCatching{android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC,55)}.getOrNull()
        for((type,key) in selected){
            if(manager.registerListener(this,manager.getDefaultSensor(type),SensorManager.SENSOR_DELAY_GAME))
                points[key]=mutableListOf()
        }
        if(points.isEmpty()){
            close()
            if(batch)done(emptyMap()) else android.widget.Toast.makeText(host,"Sensor no disponible",android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if(!batch){
            timer.postDelayed({finishWindow()},4100)
            return
        }
        timer.postDelayed({ advance() },1500)
        timer.postDelayed({close();done(emptyMap())},90000)
    }
    private fun advance(){
        if(closed)return
        val ready=points.mapNotNull{(k,values)->
            Growth.stable(values)?.takeIf{Growth.positionReady(it,step)}?.let{k to it}
        }.toMap()
        if(ready.isEmpty()||data.keys.any{it !in ready}){
            timer.postDelayed({advance()},300);return
        }
        if(step==0)ready.keys.forEach{data[it]=mutableListOf()}
        data.forEach{(k,values)->values.add(ready.getValue(k))}
        points.values.forEach{it.clear()}
        step++
        val last=step==4
        runCatching{tone?.startTone(if(last)android.media.ToneGenerator.TONE_PROP_ACK else android.media.ToneGenerator.TONE_PROP_BEEP,250)}
        if(last){
            manager.unregisterListener(this)
            timer.removeCallbacksAndMessages(null)
            dialog?.setTitle("Mediciones completas")
            dialog?.setMessage("Ya puedes levantar el teléfono.")
            timer.postDelayed({close();done(data.mapValues{it.value.toList()})},400)
            return
        }
        dialog?.setTitle("Orientación · "+(step+1)+" de 4")
        val side=if(step%2==0)"arriba" else "abajo"
        dialog?.setMessage("Gira el teléfono y déjalo con la pantalla hacia $side. Mantén cada posición hasta el tono o unos 4 segundos.\n\nArriba → abajo → arriba → abajo.")
        timer.postDelayed({advance()},1300)
    }
    private fun finishWindow(){
        manager.unregisterListener(this)
        dialog?.dismiss()
        val stable=points.mapNotNull{(k,v)->Growth.stable(v.takeLast(60))?.let{k to it}}.toMap()
        close()
        if(stable.isEmpty())android.widget.Toast.makeText(host,"Lectura inestable. Repite la consulta.",android.widget.Toast.LENGTH_LONG).show()
        else done(stable.mapValues{listOf(it.value)})
    }
}
