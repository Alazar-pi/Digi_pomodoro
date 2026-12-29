package com.francorolhaiser.digi.phone

import android.Manifest
import com.francorolhaiser.digi.phone.brain.Style
import com.francorolhaiser.digi.phone.brain.TrainWeights
import com.francorolhaiser.digi.phone.brain.Qwen
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import com.francorolhaiser.digi.phone.communication.*
import com.francorolhaiser.digi.phone.communication.Message
import com.francorolhaiser.digi.phone.brain.LocalBrain
import com.francorolhaiser.digi.phone.brain.AndroidLearning
import com.francorolhaiser.digi.phone.brain.RecipeLab
import com.francorolhaiser.digi.phone.memory.DigiMemory
import com.francorolhaiser.digi.phone.perception.DigiUsage
import com.francorolhaiser.digi.phone.resources.DeviceResources
import java.text.DateFormat
import java.util.Date

/** Configuration and inspection only; the phone itself is Digi's habitat. */
class PhoneActivity:Activity(){
    companion object { @Volatile internal var visible=false }
    private val bg=0xff101416.toInt()
    private val card=0xff1b2224.toInt()
    private val ink=0xfff1f5f1.toInt()
    private val secondary=0xffa9bbb4.toInt()
    private val accent=0xffc4e8b7.toInt()
    private val dark=0xff16251b.toInt()
    private lateinit var root:LinearLayout
    private lateinit var status:TextView
    private lateinit var start:Button
    private lateinit var usageStatus:TextView
    private lateinit var nameLabel:TextView
    private lateinit var diagnostics:TextView
    private lateinit var history:TextView
    private lateinit var selfView:TextView
    private lateinit var memoriesView:TextView
    private lateinit var usageToggle:Switch
    private lateinit var animation:Switch
    private var tab=3
    private lateinit var explorerStatus:TextView
    private lateinit var brainStatus:TextView
    private lateinit var brainDiary:TextView
    private lateinit var brainSkills:TextView
    private lateinit var brainInvite:TextView
    private lateinit var brainWeb:TextView
    private lateinit var brainLearning:TextView
    private lateinit var chatLog:LinearLayout
    private var lastChatSnapshot=""
    private val handler=Handler(Looper.getMainLooper())
    private val refresh=object:Runnable{
        override fun run(){if(!visible)return;refreshStatus();handler.postDelayed(this,2000)}
    }
    private fun dp(n:Int)=(resources.displayMetrics.density*n+.5f).toInt()
    private fun surface(color:Int,radius:Int=14,stroke:Int?=null)=GradientDrawable().apply{
        setColor(color);cornerRadius=dp(radius).toFloat();if(stroke!=null)setStroke(dp(1),stroke)
    }
    private fun label(text:String,size:Float=14f,color:Int=ink,bold:Boolean=false)=TextView(this).apply{
        this.text=text;textSize=size;setTextColor(color);if(bold)typeface=Typeface.DEFAULT_BOLD
        setLineSpacing(dp(2).toFloat(),1f)
    }
    private fun LinearLayout.addText(text:String,size:Float=14f,color:Int=ink,bold:Boolean=false):TextView=
        label(text,size,color,bold).also{addView(it,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(10)})}
    private fun button(text:String,primary:Boolean=false,action:()->Unit)=Button(this).apply{
        this.text=text;isAllCaps=false;textSize=14f;setTextColor(if(primary)dark else ink)
        background=surface(if(primary)accent else 0xff2a3534.toInt(),10);minHeight=dp(48);setPadding(dp(12),dp(8),dp(12),dp(8))
        setOnClickListener{action()}
    }
    private fun LinearLayout.addButton(text:String,primary:Boolean=false,action:()->Unit):Button=
        button(text,primary,action).also{addView(it,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5);bottomMargin=dp(7)})}
    private fun section(parent:LinearLayout):LinearLayout=LinearLayout(this).apply{
        orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(16),dp(16),dp(12));background=surface(card)
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(13)})
    }
    override fun onCreate(saved:Bundle?){
        super.onCreate(saved);window.statusBarColor=bg;window.navigationBarColor=bg
        DigiMemory.identity(this)
        tab=saved?.getInt("tab")?:3;render()
    }
    override fun onSaveInstanceState(out:Bundle){out.putInt("tab",tab);super.onSaveInstanceState(out)}
    override fun onResume(){super.onResume();visible=true;handler.removeCallbacks(refresh);handler.post(refresh)}
    override fun onPause(){visible=false;handler.removeCallbacks(refresh);super.onPause()}
    private fun render(){
        val page=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(bg);setPadding(dp(16),dp(12),dp(16),dp(12))}
        val header=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;orientation=LinearLayout.HORIZONTAL}
        val logo=ImageView(this).apply{setImageResource(R.drawable.ic_app);contentDescription="Icono de Digi"}
        header.addView(logo,LinearLayout.LayoutParams(dp(46),dp(46)).apply{rightMargin=dp(12)})
        val head=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        nameLabel=head.addText(DigiMemory.identity(this).name,25f,ink,true)
        val installedVersion=runCatching{packageManager.getPackageInfo(packageName,0).versionName}.getOrNull() ?: "—"
        head.addText("Versión $installedVersion",12f,secondary)
        header.addView(head,LinearLayout.LayoutParams(0,-2,1f));page.addView(header)
        val nav=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        listOf("Ajustes","Chat","Cerebro","Estado").forEachIndexed{i,t->
            nav.addView(button(t,tab==i){tab=i;render()},LinearLayout.LayoutParams(0,dp(48),1f).apply{rightMargin=dp(if(i==3)0 else 4)})
        }
        page.addView(nav,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(10);bottomMargin=dp(14)})
        val scroll=ScrollView(this).apply{isFillViewport=true}
        root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        scroll.addView(root);page.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));setContentView(page)
        when(tab){0->home();1->chat();2->brain();else->diagnostic()}
        refreshStatus()
    }
    private fun home(){
        val control=section(root);control.addText("Digi flotante",18f,ink,true)
        status=control.addText("",14f,secondary)
        start=control.addButton("Activar",true){toggleOverlay()}
        control.addText("Al activarlo, Digi permanece visible también sobre su panel de observación. Dos toques abren la viñeta; escribe o usa Micrófono. Puedes detenerlo aquí o en la notificación.",13f,secondary)
        animation=Switch(this).apply{text="Animaciones";setTextColor(ink);isChecked=DigiMemory.prefs(this@PhoneActivity).getBoolean("animation",true)
            setOnCheckedChangeListener{_,on->DigiMemory.prefs(this@PhoneActivity).edit().putBoolean("animation",on).apply()}}
        control.addView(animation)
        val settings=section(root);settings.addText("Percepción",18f,ink,true)
        usageToggle=Switch(this).apply{text="Registrar tiempo de aplicaciones";setTextColor(ink)
            isChecked=DigiMemory.prefs(this@PhoneActivity).getBoolean("floating_usage",false)
            setOnCheckedChangeListener{_,on->
                DigiMemory.prefs(this@PhoneActivity).edit().putBoolean("floating_usage",on).apply()
                if(on&&!DigiUsage.allowed(this@PhoneActivity))openUsageSettings()
                refreshStatus()
            }}
        settings.addView(usageToggle)
        usageStatus=settings.addText("",13f,secondary)
        settings.addButton("Permiso de uso"){openUsageSettings()}
        settings.addButton("Ver tiempo de hoy"){showUsage()}
        settings.addButton("Borrar registro de uso"){AlertDialog.Builder(this).setTitle("¿Borrar tiempos registrados?")
            .setMessage("No se borrará la identidad ni la memoria de Digi.").setNegativeButton("Cancelar",null)
            .setPositiveButton("Borrar"){_,_->DigiUsage.clear(this);Toast.makeText(this,"Registro borrado",Toast.LENGTH_SHORT).show()}.show()}
        val id=section(root);id.addText("Identidad",18f,ink,true)
        id.addButton("Cambiar nombre"){val e=EditText(this).apply{setSingleLine(true);setText(DigiMemory.identity(this@PhoneActivity).name)}
            AlertDialog.Builder(this).setTitle("Nombre").setView(e).setNegativeButton("Cancelar",null)
                .setPositiveButton("Guardar"){_,_->DigiMemory.rename(this,e.text.toString());render()}.show()}
        id.addButton("Créditos del sprite"){val license=assets.open("digi/chromium-trex-LICENSE.txt").bufferedReader().use{it.readText()}
            AlertDialog.Builder(this).setTitle("Créditos y licencia").setMessage(license).setPositiveButton("Cerrar",null).show()}
    }
    private fun toggleOverlay(){
        if(FloatingDigiService.running){
            stopService(Intent(this,FloatingDigiService::class.java));handler.postDelayed({if(visible)refreshStatus()},300);return
        }
        if(!Settings.canDrawOverlays(this)){
            runCatching{startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))}
                .onFailure{Toast.makeText(this,"Abre Ajustes y autoriza ventanas superpuestas.",Toast.LENGTH_LONG).show()}
            return
        }
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),51);return
        }
        launchDigi()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results)
        if(code==51){
            if(results.firstOrNull()==PackageManager.PERMISSION_GRANTED)launchDigi()
            else Toast.makeText(this,"Se requiere la notificación para detener Digi desde otra app.",Toast.LENGTH_LONG).show()
        }
    }
    private fun launchDigi(){runCatching{startForegroundService(Intent(this,FloatingDigiService::class.java))}
        .onFailure{Toast.makeText(this,"No se pudo iniciar Digi",Toast.LENGTH_LONG).show()}
        handler.postDelayed({if(visible)refreshStatus()},500)
    }
    private fun openUsageSettings(){runCatching{startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))}
        .onFailure{Toast.makeText(this,"Permiso no disponible",Toast.LENGTH_SHORT).show()}}
    private fun formatTime(ms:Long):String{val m=ms/60000;return if(m>=60)"${m/60} h ${m%60} min" else if(m>0)"$m min" else "${ms/1000} s"}
    private fun showUsage(){
        if(!DigiUsage.optedIn(this)){Toast.makeText(this,"Activa el registro y el permiso de uso primero.",Toast.LENGTH_LONG).show();return}
        val rows=DigiUsage.today(this).take(30).joinToString("\n"){(pkg,time)->"${DigiUsage.label(this,pkg)} · ${formatTime(time)}"}.ifBlank{"Sin actividad registrada. Solo se mide mientras Digi está activo."}
        AlertDialog.Builder(this).setTitle("Tiempo de uso de hoy").setMessage(rows).setPositiveButton("Cerrar",null).show()
    }
    private fun chat(){
        root.addText("Conversación local",21f,ink,true)
        root.addText("El cerebro responde en el dispositivo. La conversación principal está en la viñeta (doble toque). Toca una respuesta para aprobarla o corregirla si activaste Personalidad en Cerebro.",13f,secondary)
        chatLog=section(root);lastChatSnapshot="";populateChat()
        val input=EditText(this).apply{hint="Mensaje";setTextColor(ink);setHintTextColor(secondary);maxLines=3;setSingleLine(false);setPadding(dp(12),dp(12),dp(12),dp(12));background=surface(card)}
        root.addView(input,LinearLayout.LayoutParams(-1,-2))
        root.addButton("Enviar",true){
            val text=input.text.toString().trim();if(text.isBlank())return@addButton
            if(!LocalBrain.hasModel(this)){Toast.makeText(this,"Configura el modelo en Cerebro.",Toast.LENGTH_LONG).show();return@addButton}
            val accepted=LocalBrain.chat(this,text){reply->
                if(!isDestroyed&&tab==1){populateChat();if(reply.startsWith("No se pudo"))Toast.makeText(this,reply,Toast.LENGTH_LONG).show()}
            }
            if(accepted){input.text.clear();Toast.makeText(this,"Digi está pensando…",Toast.LENGTH_SHORT).show()}
            else Toast.makeText(this,"Cerebro ocupado. Intenta nuevamente.",Toast.LENGTH_SHORT).show()
        }
    }
    private fun populateChat(){
        if(!::chatLog.isInitialized)return
        val rows=LocalBrain.store(this).rows("chat",24)
        val signature=rows.joinToString("|"){it.toString()}
        if(signature==lastChatSnapshot&&chatLog.childCount>0)return
        lastChatSnapshot=signature;chatLog.removeAllViews()
        if(rows.isEmpty())chatLog.addText("Escribe un mensaje a Digi.",14f,secondary)
        rows.forEachIndexed{i,j->
            val role=j.optString("role")
            val original=j.optString("text")
            val view=chatLog.addText(role+"\n"+original,14f,if(role=="Tú")ink else accent)
            val prev=rows.getOrNull(i-1)
            if(role!="Tú"&&prev!=null&&prev.optString("role")=="Tú")view.setOnClickListener{
                val s=LocalBrain.store(this)
                if(!s.flag("style")){noticeResult("Activa Personalidad en Cerebro.");return@setOnClickListener}
                val q=prev.optString("text")
                val edit=EditText(this).apply{setText(original);maxLines=6;filters=arrayOf(android.text.InputFilter.LengthFilter(1200))}
                AlertDialog.Builder(this).setTitle("Enseñar a Digi")
                    .setMessage("Tu mensaje\n$q\n\nAprueba la respuesta tal cual o escribe la que preferirías. Se guardan localmente el mensaje, la original y tu versión. Se usan hasta 48 tokens finales del mensaje y 64 iniciales de cada respuesta.")
                    .setView(edit).setNegativeButton("Cancelar",null).setPositiveButton("Guardar ejemplo"){_,_->
                        noticeResult(if(Style.save(s,q,original,edit.text.toString()))"Guardado · "+s.rows("styles").size+" mensajes distintos" else "Sin cambios. Revisa el texto y espera a que Digi esté libre.")
                    }.show()
            }
        }
    }
    private fun noticeResult(error:String?){
        if(isDestroyed)return
        Toast.makeText(this,error?:"Operación terminada",Toast.LENGTH_LONG).show()
        if(tab==2)refreshBrain()
    }
    private fun brain(){
        val store=LocalBrain.store(this)
        val model=section(root);model.addText("Cerebro local",21f,ink,true)
        brainStatus=model.addText("",14f,secondary)
        model.addButton("Descargar Gemma 4 E2B (2,58 GB)",true){
            AlertDialog.Builder(this).setTitle("Descargar el modelo")
                .setMessage("Gemma 4 E2B IT, licencia Apache 2.0. Recomendamos Wi-Fi y al menos 8 GB de RAM según la configuración de referencia de Google. Android gestionará la descarga aun con pantalla apagada. Puede consumir datos móviles; recomendamos Wi-Fi. El archivo se verifica antes de seleccionar el nuevo modelo.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Descargar"){_,_->
                    if(!LocalBrain.download(this,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()
                }.show()
        }
        model.addButton("Importar modelo .litertlm"){if(LocalBrain.isBusy()){Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show();return@addButton}
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE)},62)}
        val gpu=Switch(this).apply{text="Usar GPU (experimental)";setTextColor(ink);isChecked=store.flag("gpu")
            setOnCheckedChangeListener{v,on->if(!LocalBrain.changeBackend(this@PhoneActivity,on)){v.setOnCheckedChangeListener(null);v.isChecked=!on;Toast.makeText(this@PhoneActivity,"Cerebro ocupado; vuelve a abrir esta pantalla",Toast.LENGTH_SHORT).show()}}}
        model.addView(gpu)
        model.addButton("Cancelar descarga de Gemma"){if(!LocalBrain.cancelDownload(this))Toast.makeText(this,"No hay descarga en curso",Toast.LENGTH_SHORT).show();refreshBrain()}
        model.addButton("Detener procesamiento cognitivo"){LocalBrain.enable(this,false);render()}
        val explorer=section(root)
        explorer.addText("Exploración con herramientas",18f,ink,true)
        explorerStatus=explorer.addText("",14f,secondary)
        explorer.addButton("Descargar Qwen3 0.6B · 614 MB",true){
            AlertDialog.Builder(this).setTitle("Qwen3 para exploración local")
                .setMessage("Descarga independiente de Gemma. Android puede usar datos móviles. Qwen se usa para inferencia, sin entrenamiento de sus pesos.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Descargar"){_,_->LocalBrain.fetchQwen(this)}.show()
        }
        explorer.addButton("Cancelar descarga de Qwen"){LocalBrain.cancelQwen(this);refreshBrain()}
        explorer.addView(Switch(this).apply{
            text="Usar Qwen en ciclos autónomos";setTextColor(ink);isChecked=store.flag("q_auto",true)
            setOnCheckedChangeListener{_,v->store.flag("q_auto",v,true)}
        })
        explorer.addText("Cada prueba pide dos acciones de lectura en orden. Ambos modelos recorren los mismos cuatro objetivos. El diario guarda los resultados.",13f,secondary)
        for(q in listOf(true,false))explorer.addButton(if(q)"Probar Qwen" else "Probar modelo principal"){
            if(!LocalBrain.practice(this,q,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()
        }
        val instincts=section(root);instincts.addText("Instintos",18f,ink,true)
        val auto=Switch(this).apply{text="Iniciativa autónoma";setTextColor(ink);isChecked=store.flag("enabled");setOnCheckedChangeListener{_,on->LocalBrain.enable(this@PhoneActivity,on)}}
        instincts.addView(auto)
        val bgMode=Switch(this).apply{text="Actividad con pantalla apagada";setTextColor(ink);isChecked=store.flag("background",true)
            setOnCheckedChangeListener{_,on->store.flag("background",on,true);refreshBrain()}}
        instincts.addView(bgMode)
        instincts.addText("Inicia el servicio de Digi y habilita iniciativa autónoma. Con la pantalla apagada se permite explorar y descansar; no se envían invitaciones sociales nuevas. Mantener el procesador activo puede gastar batería; se respeta ahorro de energía y temperatura.",13f,secondary)
        instincts.addButton("Iniciar servicio en segundo plano"){
            store.flag("background",true,true);LocalBrain.enable(this,true);bgMode.isChecked=true;auto.isChecked=true
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),51)
            else launchDigi()
        }
        instincts.addButton("Detener servicio de Digi"){stopService(Intent(this,FloatingDigiService::class.java));LocalBrain.enable(this,false);render()}
        instincts.addText("Digi activo: ensaya un ciclo como máximo cada 3 minutos, con descanso por la noche o batería baja. Las pruebas de laboratorio no ejecutan código generado.",13f,secondary)
        val soc=Switch(this).apply{text="Iniciativas sociales";setTextColor(ink);isChecked=store.flag("social");setOnCheckedChangeListener{_,on->LocalBrain.social(this@PhoneActivity,on)}}
        instincts.addView(soc)
        instincts.addButton("Ejecutar un ciclo de prueba"){
            val r=DeviceResources.read(this)
            if(!LocalBrain.tick(this,true,r.battery,r.charging,force=true))Toast.makeText(this,"Activa iniciativa, despierta a Digi o espera a que termine el trabajo.",Toast.LENGTH_LONG).show()
        }
        instincts.addButton("Dormir ahora"){if(!LocalBrain.manualSleep(this,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()}
        instincts.addButton("Despertar"){LocalBrain.wake(this);refreshBrain()}
        val learning=section(root);learning.addText("Aprendizaje durante el descanso",18f,ink,true)
        learning.addText("Qwen3 LoRA experimental · ARM64. Entrena la selección de herramientas sobre pasos verificados. Usa pesos SafeTensors independientes de Qwen LiteRT. El estilo tiene su propio interruptor y adaptador.",13f,secondary)
        learning.addButton("Descargar pesos de entrenamiento · 1,50 GB"){
            AlertDialog.Builder(this).setTitle("Qwen3 para entrenamiento").setMessage("Descarga adicional. Puede usar datos móviles. Se recomienda Wi-Fi. Para aplicar el adaptador a las prácticas instala también Qwen3 de 614 MB.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Descargar"){_,_->LocalBrain.fetchTrainWeights(this)}.show()
        }
        learning.addButton("Cancelar descarga de pesos"){LocalBrain.cancelTrainWeights(this)}
        val train=Switch(this).apply{text="Aprender herramientas";setTextColor(ink);isChecked=store.flag("learning",true)
            setOnCheckedChangeListener{_,on->store.flag("learning",on,true);refreshBrain()}}
        learning.addView(train)
        brainLearning=learning.addText("",14f,secondary)
        learning.addText("Las herramientas se entrenan con procedimientos verificados. Actualiza durante el descanso al cargar, con batería ≥30%, temperatura normal y más de 3,9 GB de RAM disponible. El dispositivo conserva la versión anterior si la evaluación falla.",13f,secondary)
        learning.addButton("Restaurar pesos anteriores"){if(LocalBrain.rollbackLearning(this))refreshBrain() else Toast.makeText(this,"Sin checkpoint anterior o cerebro ocupado.",Toast.LENGTH_SHORT).show()}
        val style=section(root)
        style.addText("Personalidad · experimental",18f,ink,true)
        val toggle=Switch(this).apply{
            text="Aprender y aplicar mi estilo preferido";setTextColor(ink);isChecked=store.flag("style")
            setOnCheckedChangeListener{_,on->store.flag("style",on,true);refreshBrain()}
        }
        style.addView(toggle)
        style.addText("Usa los pesos de 1,50 GB. En Chat toca las respuestas que quieras enseñar. Se conservan hasta 16 ejemplos privados. Desde 3 mensajes distintos, al dormir prueba los últimos 5 y reserva el primero para evaluar. Tras aceptar un ajuste, Qwen elige entre dos respuestas del modelo principal. Puede tardar más. Al apagarlo se conserva el aprendizaje sin aplicarlo.",13f,secondary)
        style.addButton("Ver ejemplos guardados"){
            val log=store.rows("styles").joinToString("\n\n"){j->"Tú · "+j.optString("q")+"\nPreferida · "+j.optString("a")+j.optString("b").let{if(it.isBlank())"" else "\nOriginal · "+it}}
            AlertDialog.Builder(this).setTitle("Ejemplos locales").setMessage(log.ifBlank{"Sin ejemplos"}).setPositiveButton("Cerrar",null).show()
        }
        style.addButton("Revertir último ajuste de estilo"){
            noticeResult(if(Style.restore(this,store,false))"Estilo restaurado" else "Sin revisión anterior o cerebro ocupado")
        }
        style.addButton("Borrar ejemplos y ajustes de estilo"){
            AlertDialog.Builder(this).setTitle("¿Borrar el aprendizaje de estilo?").setMessage("Se eliminan los ejemplos y adaptadores de personalidad. Se conservan el chat, la memoria y las herramientas.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Borrar"){_,_->
                    val ok=Style.restore(this,store,true)
                    toggle.isChecked=store.flag("style")
                    noticeResult(if(ok)"Estilo eliminado" else "No se completó el borrado. Intenta cuando Digi esté libre.")
                }.show()
        }
        val web=section(root);web.addText("Exploración de internet",18f,ink,true)
        val webSwitch=Switch(this).apply{text="Proponer investigaciones públicas";setTextColor(ink);isChecked=store.flag("suggest_web");setOnCheckedChangeListener{_,on->store.flag("suggest_web",on,true)}}
        web.addView(webSwitch);web.addText("Digi propone consultas por iniciativa propia. Solo se envían a Wikipedia si autorizas el texto exacto; no salen conversaciones ni recuerdos.",13f,secondary)
        brainWeb=web.addText("",14f,secondary)
        web.addButton("Proponer investigación"){if(!LocalBrain.webProposal(this,::noticeResult))Toast.makeText(this,"Cerebro ocupado o sin modelo",Toast.LENGTH_SHORT).show()}
        web.addButton("Autorizar consulta"){
            val query=LocalBrain.store(this).text("web_query")
            if(query.isBlank()){Toast.makeText(this,"No hay una consulta pendiente",Toast.LENGTH_SHORT).show();return@addButton}
            AlertDialog.Builder(this).setTitle("Autorizar búsqueda pública").setMessage("Se enviará a es.wikipedia.org únicamente: "+query)
               .setNegativeButton("Cancelar",null).setPositiveButton("Buscar"){_,_->if(!LocalBrain.approveWeb(this,query,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()}.show()
        }
        web.addButton("Descartar consulta"){LocalBrain.dismissWeb(this);refreshBrain()}
        val social=section(root);social.addText("Iniciativa de Digi",18f,ink,true)
        brainInvite=social.addText("",14f,secondary)
        social.addButton("Aceptar y conversar"){if(LocalBrain.resolveInvitation(this,true)){tab=1;render()}else Toast.makeText(this,"Sin iniciativa disponible o cerebro ocupado",Toast.LENGTH_SHORT).show()}
        social.addButton("Posponer"){if(LocalBrain.resolveInvitation(this,false))refreshBrain()}
        val skill=section(root);skill.addText("Habilidades adquiridas",18f,ink,true)
        brainSkills=skill.addText("",13f,secondary)
        skill.addButton("Probar habilidad adquirida"){
            val recipes=LocalBrain.store(this).recipes()
            if(recipes.isEmpty()){Toast.makeText(this,"Aún no hay una habilidad validada",Toast.LENGTH_SHORT).show();return@addButton}
            AlertDialog.Builder(this).setTitle("Elegir procedimiento").setItems(recipes.map{it.id}.toTypedArray()){_,i->
                val e=EditText(this).apply{hint="Elementos separados por comas"}
                AlertDialog.Builder(this).setTitle("Probar receta").setView(e).setNegativeButton("Cancelar",null)
                    .setPositiveButton("Ejecutar"){_,_->val input=e.text.toString().take(1500).split(',').take(100).map{it.take(500)}
                        val output=RecipeLab.apply(recipes[i].steps,input)
                        LocalBrain.store(this).diary("Reutilización","${recipes[i].challenge}: ${input.size} entradas → ${output.size} resultados")
                        AlertDialog.Builder(this).setTitle("Salida comprobable").setMessage(output.joinToString(", ")).setPositiveButton("Cerrar",null).show()
                    }.show()
            }.show()
        }
        val diary=section(root);diary.addText("Diario y experiencias",18f,ink,true)
        brainDiary=diary.addText("",13f,secondary)
        refreshBrain()
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==62&&resultCode==RESULT_OK)data?.data?.let{uri->
            if(!LocalBrain.import(this,uri,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()
        }
    }
    private fun refreshBrain(){
        if(!::brainStatus.isInitialized)return
        val s=LocalBrain.store(this)
        explorerStatus.text=(if(Qwen.ready(this))"Qwen3 · archivo verificado" else LocalBrain.qStatus.ifBlank{Qwen.message(this).ifBlank{"Qwen3 no instalado"}})+"\n\nMemoria de trabajo\n"+s.text("work","Sin pruebas registradas")
        brainStatus.text=listOf(if(LocalBrain.hasModel(this))"Modelo: "+s.text("model_name","Importado")+" · "+(LocalBrain.modelSize(this)/1_000_000)+" MB" else "Sin modelo instalado",
            LocalBrain.status,LocalBrain.progress,LocalBrain.downloadStatus,"Instinto: "+LocalBrain.instinct+" · "+LocalBrain.phase,
            "Intentos del objetivo: "+s.number("attempts")+" · Habilidades/mejoras validadas: "+s.number("unlocks")).filter{it.isNotBlank()}.joinToString("\n")
        if(::brainLearning.isInitialized)brainLearning.text=(if(TrainWeights.ready(this))"Pesos verificados" else LocalBrain.trainStatus.ifBlank{TrainWeights.message(this).ifBlank{"Faltan pesos"}})+"\nQwen LoRA · revisión "+AndroidLearning.version(s)+" · Experiencias verificadas: "+AndroidLearning.samples(s).size+
            "\n"+s.text("q_status","Aún no entrenado")
        if(::brainLearning.isInitialized){
            val count=s.rows("styles").size
            val state=when{
                !s.flag("style")->"Desactivado"
                !TrainWeights.ready(this)->"Faltan pesos de entrenamiento"
                count<3->"Faltan "+(3-count)+" ejemplos"
                s.long("style_seq")!=s.long("style_done")->"Pendiente de descanso con carga y RAM suficiente (pausa de 5 min)"
                else->"Sin ejemplos nuevos"
            }
            brainLearning.append("\n\nPersonalidad r"+s.number("style_v")+" · "+count+" ejemplos\n"+state+"\n"+s.text("style_status")+"\n"+s.text("style_chat"))
        }
        brainInvite.text=s.text("invite").ifBlank{"Sin invitación pendiente."}
        brainWeb.text=s.text("web_query").ifBlank{"Sin consulta propuesta."}+"\n"+s.text("web_goal")
        brainSkills.text=s.recipes().joinToString("\n\n"){it.challenge+" · "+it.steps.joinToString(" → ")+" · "+RecipeLab.verify(it).let{v->"${v.passed}/${v.total} pruebas"}}.ifBlank{"Explora para desbloquear procedimientos comprobados."}
        brainDiary.text=s.rows("diary",20).asReversed().joinToString("\n\n"){it.optString("kind")+" · "+it.optString("text")}.ifBlank{"Aún no hay experiencias registradas."}
    }
    private fun diagnostic(){
        val s=section(root);s.addText("Estado del agente",18f,ink,true)
        diagnostics=s.addText("",14f,secondary)
        s.addButton("Activar o detener Digi"){toggleOverlay()}
        s.addText("Doble toque sobre Digi: conversación por teclado o micrófono.",13f,secondary)
        s.addButton("Actualizar ahora"){refreshStatus()}
        val self=section(root);self.addText("Autopercepción y entorno",18f,ink,true)
        selfView=self.addText("",13f,secondary)
        val memories=section(root);memories.addText("Memoria autobiográfica",18f,ink,true)
        memoriesView=memories.addText("",13f,secondary)
        memories.addButton("Descansar y consolidar"){if(!LocalBrain.manualSleep(this,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()}
        memories.addButton("Despertar"){LocalBrain.wake(this);refreshStatus()}
        val h=section(root);h.addText("Historial local",18f,ink,true)
        history=h.addText("",13f,secondary)
        h.addButton("Limpiar historial"){AlertDialog.Builder(this).setTitle("¿Limpiar diagnóstico?")
            .setMessage("Se conservarán identidad y recuerdos de zonas evitadas.").setNegativeButton("Cancelar",null)
            .setPositiveButton("Limpiar"){_,_->DigiMemory.clearHistory(this);refreshStatus()}.show()}
    }
    private fun refreshStatus(){
        LocalBrain.refreshDownload(this)
        when(tab){
            0->{if(!::status.isInitialized)return
                status.text=if(FloatingDigiService.running)"Activo · personaje flotante" else "Detenido"
                start.text=if(FloatingDigiService.running)"Detener Digi" else if(!Settings.canDrawOverlays(this))"Autorizar ventana flotante" else "Activar Digi"
                usageStatus.text=when{DigiUsage.optedIn(this)->"Activo · registro local limitado a 30 días";!DigiUsage.allowed(this)->"Permiso no concedido. Digi puede funcionar sin él.";else->"Desactivado"}
            }
            1->populateChat()
            2->refreshBrain()
            3->{if(!::diagnostics.isInitialized)return
                val brain=LocalBrain.store(this)
                selfView.text=com.francorolhaiser.digi.phone.brain.CapabilityCatalog.describe(this,brain)
                memoriesView.text="Usuario: "+brain.text("user_name").ifBlank{"Sin nombre registrado"}+"\nPendientes: "+brain.rows("memory_pending",128).size+" · Consolidados: "+brain.rows("autobiography",256).size+"\n\n"+
                    brain.rows("autobiography",12).asReversed().joinToString("\n\n"){it.optString("kind")+" · "+it.optString("text")}.ifBlank{"Aún no hay recuerdos consolidados."}
                val id=DigiMemory.identity(this);val r=DeviceResources.read(this);val trace=FloatingDigiService.lastDecision
                val now=SystemClock.elapsedRealtime();val last=FloatingDigiService.lastInteraction
                fun mb(n:Long)=n/1048576
                diagnostics.text=listOf(
                    "Identidad: ${id.name}\n${id.id}",
                    "Modelo local: "+(if(LocalBrain.hasModel(this)) "Disponible · ${LocalBrain.modelSize(this)/1_000_000} MB" else "No instalado"),
                    "Nacimiento del registro: ${DateFormat.getDateTimeInstance().format(Date(id.born))}",
                    "Cuerpo: ${FloatingDigiService.bodyState}",
                    "Mente: ${LocalBrain.instinct} · ${LocalBrain.phase} · ${LocalBrain.status}",
                    "Habilidades disponibles: ${DigiMemory.skillIds(this).joinToString(", ").ifBlank{"Activa Digi para cargar el catálogo"}}",
                    "Objetivo: ${trace?.goal?:"Sin decisión"}",
                    "Acción: ${trace?.action?:"—"} · ${trace?.result?.outcome?:"—"}",
                    "Hora: ${DateFormat.getDateTimeInstance().format(Date())}",
                    "Último contacto con Digi: ${if(last>0)formatTime((now-last).coerceAtLeast(0))+" atrás" else "Sin datos"}",
                    "Aplicación observada: ${if(DigiUsage.optedIn(this)) FloatingDigiService.foregroundApp?.let{DigiUsage.label(this,it)}?:"Sin dato" else "Permiso no concedido o desactivado"}",
                    "Batería: ${r.battery?.let{"$it%"}?:"Sin dato"} · ${r.charging?.let{if(it)"cargando" else "sin carga"}?:"estado desconocido"}",
                    "RAM del sistema: ${mb(r.ramAvailable)} / ${mb(r.ramTotal)} MB disponibles",
                    "Heap Java/Kotlin de Digi: ${mb(r.heapUsed)} MB (no RAM total del proceso)",
                    "Almacenamiento libre: ${mb(r.diskAvailable)} MB"
                ).joinToString("\n\n")
                history.text=DigiMemory.history(this).take(20).joinToString("\n\n").ifBlank{"Sin eventos todavía. Activa Digi para probarlo."}
            }
        }
    }
}
