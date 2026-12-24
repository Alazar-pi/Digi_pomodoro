package com.francorolhaiser.digi.phone

import android.app.Activity
import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import android.app.AlertDialog
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import com.francorolhaiser.digi.core.*
import java.time.*
import java.util.Locale
import kotlin.math.max

/** Local history and basic descriptive statistics, without invented data or LLM. */
class PhoneActivity:Activity() {
    private val bgColor=Color.rgb(9,8,14)
    private val panel=Color.rgb(27,23,40)
    private val gold=Color.rgb(244,209,140)
    private val light=Color.rgb(242,235,249)
    private val muted=Color.rgb(186,174,200)
    private lateinit var store:PhoneHistoryStore
    private lateinit var body:LinearLayout
    private var period=7
    private lateinit var sync:PhoneSyncServer
    private var syncStatus="Selecciona tu reloj vinculado"
    private val prefs get()=getSharedPreferences("local_sync",MODE_PRIVATE)
    private var foreground=false
    private fun dp(x:Int)=(x*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        store=PhoneHistoryStore(this)
        sync=PhoneSyncServer(this,store){status->runOnUiThread{syncStatus=status;if(foreground)render()}}
        window.statusBarColor=bgColor;window.navigationBarColor=bgColor
        render()
    }
    override fun onResume(){super.onResume();foreground=true;if(::store.isInitialized){render();startSync()}}
    override fun onPause(){foreground=false;if(::sync.isInitialized)sync.stop();super.onPause()}
    override fun onDestroy(){if(::sync.isInitialized)sync.dispose();super.onDestroy()}
    private fun permitted()=Build.VERSION.SDK_INT<31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED
    private fun startSync(){
        if(!permitted())return
        prefs.getString("watch",null)?.let{sync.start(it)}
    }
    private fun chooseWatch(){
        if(!permitted()){requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT),12);return}
        val devices=runCatching{getSystemService(BluetoothManager::class.java).adapter?.bondedDevices?.toList().orEmpty()}.getOrDefault(emptyList())
        if(devices.isEmpty()){Toast.makeText(this,"No hay dispositivos Bluetooth vinculados",Toast.LENGTH_SHORT).show();return}
        val names=devices.map{runCatching{it.name?:it.address}.getOrDefault(it.address)}.toTypedArray()
        AlertDialog.Builder(this).setTitle("Selecciona tu Galaxy Watch").setItems(names){_,i->
            prefs.edit().putString("watch",devices[i].address).apply();startSync();render()
        }.setNegativeButton("Cancelar",null).show()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==12 && permitted()) chooseWatch()
    }
    private fun text(value:String,size:Float,color:Int=light,bold:Boolean=false)=TextView(this).apply{
        this.text=value;setTextColor(color);textSize=size
        if(bold)setTypeface(Typeface.DEFAULT,Typeface.BOLD)
    }
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun col()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun rounded(color:Int,radius:Int=16)=GradientDrawable().apply{setColor(color);cornerRadius=dp(radius).toFloat()}
    private fun button(label:String,action:()->Unit)=Button(this).apply{
        text=label;isAllCaps=false;setTextColor(light);background=rounded(panel,10)
        setPadding(dp(12),dp(6),dp(12),dp(6));setOnClickListener{action()}
    }
    private fun card():LinearLayout=col().apply{
        background=rounded(panel);setPadding(dp(16),dp(14),dp(16),dp(14))
        body.addView(this,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
    }
    private fun render(){
        val scroll=ScrollView(this).apply{setBackgroundColor(bgColor);isFillViewport=true}
        body=col().apply{setPadding(dp(20),dp(20),dp(20),dp(30))}
        scroll.addView(body);setContentView(scroll)
        body.addView(text("Digi",32f,gold,true))
        body.addView(text("Tu diario de concentración",15f,muted))
        val filters=row()
        listOf(7 to "7 días",28 to "28 días",0 to "Este mes").forEach{(days,label)->
            val b=button(label){period=days;render()};if(period==days)b.setTextColor(gold)
            filters.addView(b,LinearLayout.LayoutParams(0,dp(48),1f).apply{marginEnd=dp(4)})
        }
        body.addView(filters,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(14)})
        val all=try{store.history()}catch(_:Exception){
            card().addView(text("No se pudo leer el historial. Se conservan tus datos.",16f));return
        }
        val today=LocalDate.now()
        val start=if(period==0)today.withDayOfMonth(1) else today.minusDays(period.toLong()-1)
        val records=all.filter{runCatching{LocalDate.parse(it.localDate) in start..today}.getOrDefault(false)}
        val focos=records.filter{it.phase==Phase.FOCUS}
        val valid=focos.filter{it.validFocus}
        val effective=valid.sumOf{it.activeMs}/MINUTE
        val timer=focos.sumOf{it.activeMs}/MINUTE
        val average=valid.mapNotNull{it.evaluation?.score}.takeIf{it.isNotEmpty()}?.average()
        val summary=card()
        summary.addView(text("Trabajo efectivo",14f,muted))
        summary.addView(text("${effective/60} h ${effective%60} min",30f,gold,true))
        summary.addView(text("Tiempo de temporizador: ${timer/60} h ${timer%60} min",14f,muted))
        summary.addView(text("Concentración media: ${average?.let{String.format(Locale.ROOT,"%.1f / 10",it)}?:"—"} · n=${valid.size}",15f))
        summary.addView(text("Productivos: ${valid.size}   Improductivos: ${focos.count{it.evaluation?.worked==Worked.NO}}",14f,muted))
        val daily=card()
        daily.addView(text("Minutos efectivos por día",17f,light,true))
        val values=generateSequence(start){it.plusDays(1)}.takeWhile{it<=today}
            .map{d->valid.filter{it.localDate==d.toString()}.sumOf{it.activeMs}/MINUTE}.toList()
        daily.addView(HistoryChart(this,values,gold),LinearLayout.LayoutParams(-1,dp(142)))
        if(records.isEmpty()){
            card().addView(text("Todavía no hay registros en este período.",15f,muted))
        }else{
            val history=card()
            history.addView(text("Historial",17f,light,true))
            records.sortedByDescending{it.startedWallMs}.take(80).forEach{r->
                val status=when{
                    r.phase==Phase.REST->when(r.activity){
                        com.francorolhaiser.digi.core.Activity.SWEEP->"Barrer"
                        com.francorolhaiser.digi.core.Activity.TIDY->"Ordenar"
                        com.francorolhaiser.digi.core.Activity.SLEEP->"Dormir"
                        com.francorolhaiser.digi.core.Activity.PHONE->"Celular"
                        com.francorolhaiser.digi.core.Activity.WHATSAPP->"WhatsApp"
                        com.francorolhaiser.digi.core.Activity.TIKTOK->"TikTok"
                        com.francorolhaiser.digi.core.Activity.WALK->"Caminar"
                        com.francorolhaiser.digi.core.Activity.OTHER->"Otra"
                        com.francorolhaiser.digi.core.Activity.MUSIC->"Escuchar música"
                        com.francorolhaiser.digi.core.Activity.NOTHING->"No hacer nada"
                        null->if(r.status==Status.SKIPPED)"Saltado" else if(r.status==Status.COMPLETE)"Sin actividad" else "Incompleto"
                    }
                    r.validFocus->"Concentración ${r.evaluation!!.score}/10"
                    r.evaluation?.worked==Worked.NO->"Improductivo"
                    r.evaluation?.worked==Worked.OMITTED->"Sin evaluación"
                    else->when(r.status){Status.EARLY->"Anticipado";Status.CANCELLED->"Cancelado";else->"Sin evaluación"}
                }
                val type=if(r.phase==Phase.FOCUS)"Foco" else "Descanso"
                history.addView(text("${r.localDate} · $type · ${r.activeMs/MINUTE} min · $status",13f,muted).apply{setPadding(0,dp(10),0,0)})
            }
        }
        card().apply{
            addView(text("Sincronización Bluetooth",17f,light,true))
            addView(text(syncStatus,14f,muted))
            addView(button("Seleccionar reloj"){chooseWatch()})
            addView(text("Abre Digi en ambos dispositivos para sincronizar esta versión de prueba.",13f,muted))
            addView(text("Los hallazgos de Digi y su diario se incorporarán en P6.",14f,muted))
        }
        body.addView(button("Borrar copia local"){
            AlertDialog.Builder(this).setTitle("¿Borrar historial del teléfono?")
                .setMessage("No se elimina el historial del reloj. Podrá volver a sincronizarse.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Borrar"){_,_->sync.resetGeneration();store.clearLocal();startSync();render()}.show()
        },LinearLayout.LayoutParams(-1,dp(48)).apply{topMargin=dp(12)})
    }
}
private class HistoryChart(context:android.content.Context, private val values:List<Long>, private val gold:Int):View(context){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    init{contentDescription="Gráfico de minutos efectivos por día: "+values.joinToString(", ")}
    override fun onDraw(c:Canvas){
        super.onDraw(c);if(values.isEmpty())return
        val top=12f;val bottom=height-20f;val maxValue=max(1L,values.maxOrNull()?:0)
        val spacing=width/values.size.toFloat()
        p.color=Color.rgb(100,83,119);c.drawLine(0f,bottom,width.toFloat(),bottom,p)
        values.forEachIndexed{i,v->
            p.color=gold;val left=i*spacing+spacing*.18f;val right=(i+1)*spacing-spacing*.18f
            if(v>0)c.drawRoundRect(left,bottom-(bottom-top)*v/maxValue,right,bottom,3f,3f,p)
        }
    }
}
