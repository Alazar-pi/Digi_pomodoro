package com.francorolhaiser.digi.phone

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.hardware.*
import android.os.*
import android.view.WindowManager
import com.francorolhaiser.digi.phone.brain.Growth
import com.francorolhaiser.digi.phone.brain.Growth.Vector

/** One window per explicit tap. A single listener is active only during that window. */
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
    fun close(){
        closed=true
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
        if(values.size>=3)points[key]?.add(Vector(values[0].toDouble(),values[1].toDouble(),values[2].toDouble()))
    }
    fun start(sensor:String?=null,warning:String=""){
        if(closed)return
        val selected=sensors.filterValues{sensor==null||sensor==it}
        if(selected.isEmpty()){
            close()
            AlertDialog.Builder(host).setMessage("Falta el sensor necesario en este dispositivo.").setPositiveButton("Cerrar",null).show()
            return
        }
        val position=if(step%2==0)"hacia arriba" else "hacia abajo"
        val title=if(sensor==null)"Medición "+(step+1)+" de 4" else "Consultar posición"
        val text=if(sensor==null)"Coloca la pantalla $position." else "Elige una posición horizontal."
        val d=AlertDialog.Builder(host).setTitle(title).setMessage(warning+text+
            " Al pulsar Medir tendrás 4 segundos para acomodar el teléfono sobre una mesa. Déjalo quieto 2 segundos más y vuelve a mirar la pantalla.")
            .setNegativeButton("Cancelar"){_,_->close()}.setPositiveButton("Medir",null)
            .setOnCancelListener{close()}.show()
        dialog=d
        d.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{button->
            button.isEnabled=false
            d.setMessage("$text\nMidiendo en 4 segundos. Mantén la posición hasta que pasen 6 segundos.")
            timer.postDelayed({
                points.clear()
                for((type,key) in selected){
                    points[key]=mutableListOf()
                    manager.registerListener(this,manager.getDefaultSensor(type),SensorManager.SENSOR_DELAY_GAME)
                }
                timer.postDelayed({finishWindow(sensor)},1700)
            },4000)
        }
    }
    private fun finishWindow(sensor:String?){
        manager.unregisterListener(this)
        dialog?.dismiss()
        val stable=points.mapNotNull{(k,v)->Growth.stable(v.takeLast(60))?.let{k to it}}.toMap()
        if(stable.isEmpty()||data.keys.any{it !in stable}){
            start(sensor,"Lectura inestable. Repite este paso.\n\n");return
        }
        if(step==0)stable.keys.forEach{data[it]=mutableListOf()}
        if(step%2==1&&data.any{(k,history)->
            val a=history.last();val b=stable.getValue(k)
            a.x*b.x+a.y*b.y+a.z*b.z > -72.0
        }){
            start(sensor,"Las posiciones no son opuestas. Gira el teléfono.\n\n");return
        }
        data.forEach{(k,v)->v.add(stable.getValue(k))}
        step++
        if(sensor!=null||step==4){close();done(data.mapValues{it.value.toList()})}
        else start()
    }
}
