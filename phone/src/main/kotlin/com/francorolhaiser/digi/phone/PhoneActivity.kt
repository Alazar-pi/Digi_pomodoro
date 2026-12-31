package com.francorolhaiser.digi.phone

import android.Manifest
import com.francorolhaiser.digi.phone.brain.*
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
import com.francorolhaiser.digi.phone.memory.DigiMemory
import com.francorolhaiser.digi.phone.perception.DigiUsage
import com.francorolhaiser.digi.phone.resources.DeviceResources
import java.text.DateFormat
import java.util.Date

/** Configuration and inspection only; the phone itself is Digi's habitat. */
class PhoneActivity:Activity(){
    companion object { @Volatile internal var visible=false }
    private val themeIndex by lazy { DigiMemory.prefs(this).getInt("theme",0).coerceIn(0,2) }
    private val light get()=themeIndex==1
    private val bg get()=when(themeIndex){1->0xffedf1f4.toInt();2->Color.BLACK;else->0xff08090b.toInt()}
    private val card get()=if(light)Color.WHITE else 0xff15171b.toInt()
    private val ink get()=if(light)0xff101821.toInt() else 0xfff4f4f0.toInt()
    private val secondary get()=if(light)0xff465565.toInt() else 0xffabb5c3.toInt()
    private val accent get()=if(light)0xff09634d.toInt() else 0xff79e2b3.toInt()
    private val dark get()=if(light)Color.WHITE else 0xff0c1917.toInt()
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
    private lateinit var pageScroll:ScrollView
    private lateinit var pageBox:LinearLayout
    private lateinit var recent:TextView
    private lateinit var summary:TextView
    private lateinit var activityLine:TextView
    private val needMeters=mutableListOf<Pair<ProgressBar,TextView>>()
    private lateinit var forecast:TextView
    private fun meters(box:LinearLayout){
        needMeters.clear()
        val colors=if(light)listOf(0xff09634d,0xff204e9f,0xff6536ab)else listOf(0xff79e2b3,0xff79a8ff,0xffb59aff)
        for((i,title) in listOf("Socializar","Crecer ⏸","Descansar").withIndex()){
            val row=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
            val tint=colors[i].toInt()
            row.addView(label(title,14f,ink),LinearLayout.LayoutParams(dp(94),-2))
            val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{
                max=100;progressTintList=android.content.res.ColorStateList.valueOf(tint)
                progressBackgroundTintList=android.content.res.ColorStateList.valueOf(if(light)0xffdce5ea.toInt()else 0xff34404a.toInt())
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            row.addView(bar,LinearLayout.LayoutParams(0,dp(12),1f))
            val value=label("",13f,tint,true).apply{gravity=Gravity.END}
            row.addView(value,LinearLayout.LayoutParams(dp(54),-2))
            needMeters.add(bar to value)
            box.addView(row,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(5)})
        }
        forecast=box.addText("",13f,secondary)
    }
    private lateinit var contextLine:TextView
    private lateinit var contextAction:Button
    private lateinit var petAction:Button
    private lateinit var sleepAction:Button
    private lateinit var currentChat:TextView
    private lateinit var composer:EditText
    private lateinit var submitChat:Button
    private lateinit var subtitle:TextView
    private var draft=""
    private var pendingPermission=false
    private val expanded=mutableSetOf<String>()
    private val offsets=IntArray(4)
    private fun go(i:Int){
        if(::pageScroll.isInitialized)offsets[tab]=pageScroll.scrollY
        tab=i;render()
    }
    private fun route(i:Intent?){
        val target=i?.getIntExtra("panel",-1)?:-1
        if(target in 0..3){
            if(target==2)expanded.add("Biblioteca de modelos")
            i?.removeExtra("panel")
            go(target)
        }
    }
    override fun onNewIntent(i:Intent){super.onNewIntent(i);setIntent(i);route(i)}
    private fun fold(box:LinearLayout,initial:Boolean=false){
        val title=box.getChildAt(0) as TextView
        val key=title.text.toString()
        if(initial&&expanded.add("seen:"+key))expanded.add(key)
        fun draw(){
            val open=key in expanded
            title.text=(if(open)"−   " else "+   ")+key
            title.setTextColor(if(open)accent else ink)
            title.textSize=17f;title.minHeight=dp(48);title.gravity=Gravity.CENTER_VERTICAL
            title.contentDescription=key+if(open)", contraer" else ", ampliar"
            for(j in 1 until box.childCount)box.getChildAt(j).visibility=if(open)View.VISIBLE else View.GONE
        }
        title.setOnClickListener{if(!expanded.remove(key))expanded.add(key);draw()}
        draw()
    }
    private fun pair(box:LinearLayout,a:Button,b:Button){
        val row=LinearLayout(this)
        row.addView(a,LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=dp(6)})
        row.addView(b,LinearLayout.LayoutParams(0,-2,1f))
        box.addView(row,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
    }
    private lateinit var brainStatus:TextView
    private lateinit var brainDiary:TextView
    private lateinit var brainInvite:TextView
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
        background=surface(if(primary)accent else if(light)0xffe1e8ee.toInt() else 0xff242a33.toInt(),10);minHeight=dp(48);setPadding(dp(12),dp(8),dp(12),dp(8))
        setOnClickListener{action()}
    }
    private fun LinearLayout.addButton(text:String,primary:Boolean=false,action:()->Unit):Button=
        button(text,primary,action).also{addView(it,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5);bottomMargin=dp(7)})}
    private fun section(parent:LinearLayout):LinearLayout=LinearLayout(this).apply{
        orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(16),dp(16),dp(12));background=surface(card)
        parent.addView(this,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(13)})
    }
    override fun onCreate(saved:Bundle?){
        if(light)setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(saved);window.statusBarColor=bg;window.navigationBarColor=bg
        if(light)window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        DigiMemory.identity(this)
        LibraryModels.reconcile(this)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        tab=saved?.getInt("tab")?:3
        draft=saved?.getString("draft").orEmpty()
        pendingPermission=saved?.getBoolean("pendingPermission")?:false
        saved?.getStringArrayList("expanded")?.let{expanded.addAll(it)}
        if(saved==null&&intent.getIntExtra("panel",-1) in 0..3)route(intent) else render()
    }
    override fun onSaveInstanceState(out:Bundle){out.putInt("tab",tab);out.putString("draft",draft);out.putBoolean("pendingPermission",pendingPermission);out.putStringArrayList("expanded",ArrayList(expanded));super.onSaveInstanceState(out)}
    override fun onResume(){super.onResume();visible=true;AppUpdates.resume(this);if(pendingPermission){pendingPermission=false;if(Settings.canDrawOverlays(this)&&!FloatingDigiService.running)toggleOverlay()};handler.removeCallbacks(refresh);handler.post(refresh)}
    override fun onPause(){fieldStudy?.close();fieldStudy=null;visible=false;handler.removeCallbacks(refresh);super.onPause()}
    private var updateButton:Button?=null
    private var updateStatus:TextView?=null
    private fun render(){
        val page=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(bg);setPadding(dp(16),dp(12),dp(16),dp(12))}
        pageBox=page
        val header=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;orientation=LinearLayout.HORIZONTAL}
        val logo=ImageView(this).apply{setImageResource(R.drawable.ic_app);contentDescription="Icono de Digi"}
        header.addView(logo,LinearLayout.LayoutParams(dp(46),dp(46)).apply{rightMargin=dp(12)})
        val head=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        nameLabel=head.addText(DigiMemory.identity(this).name,25f,ink,true)
        val installedVersion=runCatching{packageManager.getPackageInfo(packageName,0).versionName}.getOrNull() ?: "—"
        subtitle=head.addText("Digi · $installedVersion",12f,secondary)
        subtitle.tag=installedVersion
        header.addView(head,LinearLayout.LayoutParams(0,-2,1f));page.addView(header)
        updateStatus=null
        updateButton=if(tab==3)button("Actualizar"){
            if(Lab.running.get())noticeResult("Espera a que termine el laboratorio.")
            else AppUpdates.tap(this)
        }.also{header.addView(it)} else null
        ring=if(tab==1)contextRing().also{header.addView(it,LinearLayout.LayoutParams(dp(50),dp(50)))} else null
        val nav=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        for((i,t) in listOf(3 to "Inicio",1 to "Chat",2 to "Mente",0 to "Sistema")){
            val item=button(t,tab==i){if(tab!=i)go(i) else pageScroll.smoothScrollTo(0,0)}
            item.setPadding(dp(2),0,dp(2),0);item.textSize=13f;item.isSelected=tab==i
            nav.addView(item,LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=dp(if(i==0)0 else 4)})
        }
        
        val scroll=ScrollView(this).apply{isFillViewport=true}
        root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        pageScroll=scroll;scroll.addView(root);page.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));setContentView(page)
        when(tab){0->home();1->chat();2->brain();else->diagnostic()}
        page.addView(nav,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        refreshStatus()
        val initial=offsets[tab]
        if(tab!=1)scroll.post{scroll.scrollTo(0,initial)}
    }
    private fun home(){
        val control=section(root);control.addText("Digi flotante",18f,ink,true)
        status=control.addText("",14f,secondary)
        start=control.addButton("Activar",true){toggleOverlay()}
        control.addText("Al activarlo, Digi permanece visible también sobre su panel de observación. Toca una vez para mimarlo, dos para conversar. Arrastra para moverlo. Mantén pulsado para cambiar de postura.",13f,secondary)
        animation=Switch(this).apply{text="Animaciones";setTextColor(ink);isChecked=DigiMemory.prefs(this@PhoneActivity).getBoolean("animation",true)
            setOnCheckedChangeListener{_,on->DigiMemory.prefs(this@PhoneActivity).edit().putBoolean("animation",on).apply()}}
        control.addView(animation)
        val prefs=DigiMemory.prefs(this)
        for((key,title) in listOf("discreet" to "Transparencia discreta","dock" to "Acoplar al borde al soltar","haptic" to "Vibración al acariciar","sound" to "Sonido breve al acariciar")){
            control.addView(Switch(this).apply{
                text=title;minHeight=dp(48);setTextColor(ink);isChecked=prefs.getBoolean(key,key=="haptic"||key=="discreet")
                setOnCheckedChangeListener{_,on->prefs.edit().putBoolean(key,on).apply()}
            })
        }
        val themes=arrayOf("Oscuro","Claro","Negro AMOLED")
        control.addButton("Tema · "+themes[themeIndex]){
            AlertDialog.Builder(this).setTitle("Tema del panel").setSingleChoiceItems(themes,themeIndex){dialog,i->
                prefs.edit().putInt("theme",i).apply();dialog.dismiss();recreate()
            }.show()
        }
        val sizes=listOf(56,72,88)
        val names=arrayOf("Pequeño","Mediano","Grande")
        fun sizeIndex()=sizes.indexOf(overlaySize(prefs.getInt("pet_size",88)))
        control.addButton("Tamaño · "+names[sizeIndex()]){
            AlertDialog.Builder(this).setTitle("Tamaño de Digi").setSingleChoiceItems(names,sizeIndex()){dialog,i->
                prefs.edit().putInt("pet_size",sizes[i]).apply();dialog.dismiss();render()
            }.show()
        }
        control.addView(Switch(this).apply{
            text="Mostrar señales sobre Digi";setTextColor(ink);isChecked=prefs.getBoolean("signals",true)
            setOnCheckedChangeListener{_,on->prefs.edit().putBoolean("signals",on).apply()}
        })
        control.addText("!  Invitación     ?  Exploración     …  Pensando\nZ  Descanso     +  Aprendizaje",13f,secondary)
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
        settings.addButton("Ocultar Digi en aplicaciones"){
            val previous=prefs.getStringSet("hiddenApps",emptySet()).orEmpty()
            val names=(previous+DigiUsage.today(this).map{it.first}).distinct().sorted()
            if(names.isEmpty()){noticeResult("Se necesitan aplicaciones recientes con el registro de uso activo.");return@addButton}
            val chosen=previous.toMutableSet()
            AlertDialog.Builder(this).setTitle("Ocultar mientras estén abiertas")
                .setMultiChoiceItems(names.map{DigiUsage.label(this,it)}.toTypedArray(),BooleanArray(names.size){names[it] in previous}){_,i,on->
                    if(on)chosen.add(names[i])else chosen.remove(names[i])
                }.setPositiveButton("Guardar"){_,_->prefs.edit().putStringSet("hiddenApps",chosen).apply()}.setNegativeButton("Cancelar",null).show()
        }
        settings.addButton("Borrar registro de uso"){AlertDialog.Builder(this).setTitle("¿Borrar tiempos registrados?")
            .setMessage("No se borrará la identidad ni la memoria de Digi.").setNegativeButton("Cancelar",null)
            .setPositiveButton("Borrar"){_,_->DigiUsage.clear(this);Toast.makeText(this,"Registro borrado",Toast.LENGTH_SHORT).show()}.show()}
        val id=section(root);id.addText("Identidad",18f,ink,true)
        val profile=LocalBrain.store(this)
        id.addText("Usuario · "+profile.text("user_name").ifBlank{"Sin configurar"},14f,accent)
        id.addButton("Tu nombre"){
            val input=EditText(this).apply{setSingleLine(true);hint="Nombre o apodo";filters=arrayOf(android.text.InputFilter.LengthFilter(48));setText(profile.text("user_name"))}
            AlertDialog.Builder(this).setTitle("Cómo quieres que te llame Digi").setView(input)
                .setNegativeButton("Cancelar",null).setPositiveButton("Guardar"){_,_->
                    profile.put("user_name",input.text.toString().trim());render()
                }.show()
        }
        id.addButton("Nombre de Digi"){val e=EditText(this).apply{setSingleLine(true);setText(DigiMemory.identity(this@PhoneActivity).name)}
            AlertDialog.Builder(this).setTitle("Nombre").setView(e).setNegativeButton("Cancelar",null)
                .setPositiveButton("Guardar"){_,_->DigiMemory.rename(this,e.text.toString());render()}.show()}
        id.addText("Copia local de identidad, recuerdos y diario. El JSON contiene información personal sin cifrar. Guárdalo en un lugar privado.",13f,secondary)
        id.addButton("Guardar copia de recuerdos"){
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{type="application/json";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"Digi-recuerdos.json")},71)
        }
        id.addButton("Restaurar recuerdos"){
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="application/json";addCategory(Intent.CATEGORY_OPENABLE)},72)
        }
        id.addButton("Créditos del sprite"){val license=assets.open("digi/chromium-trex-LICENSE.txt").bufferedReader().use{it.readText()}
            AlertDialog.Builder(this).setTitle("Créditos y licencia").setMessage(license).setPositiveButton("Cerrar",null).show()}
    }
    private fun toggleOverlay(){
        if(FloatingDigiService.running){
            stopService(Intent(this,FloatingDigiService::class.java));handler.postDelayed({if(visible)refreshStatus()},300);return
        }
        if(!Settings.canDrawOverlays(this)){
            pendingPermission=true
            runCatching{startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))}
                .onFailure{pendingPermission=false;Toast.makeText(this,"Abre Ajustes y autoriza ventanas superpuestas.",Toast.LENGTH_LONG).show()}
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
        val handoff=DigiMemory.prefs(this).getString("handoff","").orEmpty()
        if(handoff.isNotBlank()){
            draft=listOf(draft,handoff).filter{it.isNotBlank()}.joinToString("\n")
            DigiMemory.prefs(this).edit().remove("handoff").apply()
        }
        currentChat=pageBox.addText("",13f,accent)
        if(!LocalBrain.hasModel(this))root.addButton("Configurar modelo en Mente"){expanded.add("Biblioteca de modelos");go(2)}
        root.addButton("Copiar chat"){
            val chat=LocalBrain.store(this).rows("chat",24).joinToString("\n\n"){
                it.optString("role")+": "+it.optString("text")
            }
            if(chat.isNotBlank()){
                val clip=android.content.ClipData.newPlainText("Chat de Digi",chat)
                if(android.os.Build.VERSION.SDK_INT>=33)clip.description.extras=android.os.PersistableBundle().apply{
                    putBoolean("android.content.extra.IS_SENSITIVE",true)
                }
                (getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
            }
            android.widget.Toast.makeText(this,if(chat.isBlank())"El chat está vacío" else "Chat copiado",android.widget.Toast.LENGTH_SHORT).show()
        }
        chatLog=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        root.addView(chatLog);lastChatSnapshot=""
        val bar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        val input=EditText(this).apply{
            hint="Mensaje";setTextColor(ink);setHintTextColor(secondary);maxLines=4
            setPadding(dp(12),dp(12),dp(12),dp(12));background=surface(card,16)
            filters=arrayOf(android.text.InputFilter.LengthFilter(500))
            setText(draft);setSelection(length())
            addTextChangedListener(object:android.text.TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){draft=s.toString()}
                override fun afterTextChanged(s:android.text.Editable?){}
            })
        }
        composer=input
        bar.addView(input,LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=dp(8)})
        submitChat=button("Enviar",true){
            if(LocalBrain.isBusy()){LocalBrain.cancel();return@button}
            val text=draft.trim()
            if(text.isEmpty()){input.requestFocus();return@button}
            val accepted=LocalBrain.chat(this,text){reply->
                if(!isDestroyed){
                    if(reply.startsWith("No se pudo")){
                        if(draft.isBlank()){draft=text;if(tab==1)composer.setText(text)}
                        noticeResult(reply)
                    }
                    if(tab==1)populateChat()
                }
            }
            if(accepted){input.text.clear();populateChat()}
            else noticeResult(if(LocalBrain.hasModel(this))"Digi está ocupado" else "Instala el modelo en Mente")
        }
        bar.addView(submitChat);pageBox.addView(bar)
        populateChat()
    }
    private fun populateChat(){
        if(!::chatLog.isInitialized)return
        val store=LocalBrain.store(this)
        val busy=LocalBrain.isBusy()
        ring?.apply{contentDescription="Memoria de trabajo "+store.loadPercent()+" %";invalidate()}
        currentChat.text=when{
            Lab.running.get()->"Evaluación en curso · "+Lab.count+"/"+Lab.total
            busy->formatTime(SystemClock.elapsedRealtime()-LocalBrain.since)+" · "+LocalBrain.status
            !LocalBrain.hasModel(this)->"Órdenes locales disponibles. Instala el modelo para conversar."
            LocalBrain.sleeping(this)->"Volverá al chat al terminar de guardar."

            else->"Mantén pulsada una respuesta para guardar tu preferencia."
        }
        submitChat.text=if(busy)"Cancelar" else "Enviar"
        submitChat.isEnabled=true
        submitChat.alpha=if(submitChat.isEnabled)1f else .55f
        val rows=store.rows("chat",24)
        val signature=rows.joinToString("|"){it.toString()}
        if(signature==lastChatSnapshot&&chatLog.childCount>0)return
        val follow=lastChatSnapshot.isEmpty()||pageScroll.scrollY+pageScroll.height>=root.height-dp(90)
        lastChatSnapshot=signature;chatLog.removeAllViews()
        if(rows.isEmpty())chatLog.addText("Escribe un mensaje a Digi.",14f,secondary)
        rows.forEachIndexed{i,j->
            val role=j.optString("role")
            val original=j.optString("text")
            val view=chatLog.addText(role+"\n"+original,14f,if(role=="Tú")ink else accent)
            val mine=role=="Tú"
            if(!mine&&i>0&&rows[i-1].optString("role")=="Tú"){
                val question=rows[i-1].optString("text")
                view.setOnLongClickListener{
                    val field=EditText(this).apply{setText(original);maxLines=6;isSaveEnabled=false}
                    AlertDialog.Builder(this).setTitle("Respuesta preferida").setView(field)
                        .setMessage("Aprueba el texto o corrígelo. Se guarda en este teléfono sin cambiar el chat ni entrenar Gemma.")
                        .setNegativeButton("Cancelar",null).setPositiveButton("Guardar"){_,_->
                            val preferred=field.text.toString().trim()
                            if(preferred.length !in 1..1200)noticeResult("Escribe entre 1 y 1200 caracteres.")
                            else {store.preference(question,preferred,original);noticeResult("Preferencia guardada")}
                        }.show()
                    true
                }
            }
            view.setPadding(dp(14),dp(10),dp(14),dp(12))
            view.background=surface(if(mine&&light)0xffd8f3e8.toInt() else if(mine)0xff263c39.toInt() else card,17)
            view.textSize=16f
            (view.layoutParams as LinearLayout.LayoutParams).apply{if(mine)leftMargin=dp(34) else rightMargin=dp(34)}
        }
        if(follow){val scroll=pageScroll;scroll.post{scroll.fullScroll(View.FOCUS_DOWN)}}
    }
    private fun noticeResult(error:String?){
        if(isDestroyed)return
        Toast.makeText(this,error?:"Operación terminada",Toast.LENGTH_LONG).show()
        if(tab==2)refreshBrain()
    }
    private lateinit var chart:ActivityChart
    private lateinit var habitat:Habitat
    private val modelUpdates=mutableListOf<()->Unit>()
    private fun library()=with(LibraryModels){
        modelUpdates.clear()
        val c=this@PhoneActivity
        val box=section(root)
        box.addText("Biblioteca de modelos",19f,ink,true)
        box.addText("Para conversar instala Gemma. Para comparar agentes instala también Qwen.",14f,secondary)
        box.addView(Switch(c).apply{
            text="Solo Wi-Fi";minHeight=dp(48);setTextColor(ink);isChecked=wifi(c)
            setOnCheckedChangeListener{_,on->
                prefs(c).edit().putBoolean("wifi",on).apply()
                for(t in all)if(t.running(c))t.schedule(c)
            }
        })
        box.addText("Al desactivar «Solo Wi-Fi» se permiten datos móviles. Las descargas iniciadas en 0.6 siguen bajo control de Android.",12f,secondary)
        for((i,t) in all.withIndex()){
            if(i==2){
                if(t.running(c))t.pause(c)
                if(t.id(c)<=0)continue
            }
            box.addText(listOf("Gemma 4 E2B   /   Conversar","Qwen3 0.6B   /   Explorar","Qwen3 LoRA · En pausa")[i],16f,ink,true)
            val detail=box.addText("",13f,secondary)
            val bar=ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal).apply{
                max=100;progressTintList=android.content.res.ColorStateList.valueOf(listOf(accent,0xff79a8ff.toInt(),0xffb59aff.toInt())[i])
            }
            box.addView(bar,LinearLayout.LayoutParams(-1,dp(10)).apply{bottomMargin=dp(8)})
            val act=button("Descargar",true){
                when{
                    t.id(c)>0->AlertDialog.Builder(c).setTitle("¿Cancelar descarga anterior?").setMessage("Android puede eliminar el progreso de esta descarga.").setNegativeButton("Volver",null).setPositiveButton("Cancelar descarga"){_,_->t.cancel(c)}.show()
                    t.running(c)->t.pause(c)
                    else->t.schedule(c)
                }
                refreshBrain()
            }
            val clear=button("Descartar"){
                AlertDialog.Builder(c).setTitle("¿Borrar el archivo parcial?").setMessage("Se perderá el progreso de "+t.label+".").setNegativeButton("Volver",null).setPositiveButton("Descartar"){_,_->
                    if(!t.running(c)&&t.id(c)<=0){
                        if(t.file(c)?.delete()==true)t.note(c,"Sin instalar")
                        refreshBrain()
                    }
                }.show()
            }
            pair(box,act,clear)
            modelUpdates.add{
                val old=t.id(c)>0
                val ready=t.installed(c)
                val bytes=t.bytes(c)
                val percent=TransferRules.percent(bytes,t.size)
                bar.progress=percent
                val state=when{
                    old->"En Android · "+when(i){0->LocalBrain.downloadStatus;1->LocalBrain.qStatus;else->LocalBrain.trainStatus}
                    ready->if(i==0&&LocalBrain.loaded(c))"En memoria" else "Instalado"
                    else->t.state(c)
                }
                detail.text=if(old)state else "$state  ·  $percent %\n${bytes/1000000} de ${t.size/1000000} MB"
                act.visibility=if(ready&&!old)View.GONE else View.VISIBLE
                act.text=when{old->"Cancelar";t.running(c)->"Pausar";bytes==t.size->"Verificar";bytes>0->"Reanudar";else->"Descargar"}
                clear.visibility=if(!ready&&!old&&!t.running(c)&&bytes>0)View.VISIBLE else View.GONE
            }
        }
        box.addText("Gemma 4 E2B   /   LoRA inicial",16f,ink,true)
        box.addText("Adaptador de rango 4 para el entrenador externo de Digi. Es opcional y aún no tiene aprendizaje. No se aplica al chat de Android.",13f,secondary)
        val loraInfo=box.addText("",13f,secondary)
        val loraButton=box.addButton("Descargar LoRA de Gemma"){
            if(GemmaAdapter.ready(c)){
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                    type="application/octet-stream";addCategory(Intent.CATEGORY_OPENABLE)
                    putExtra(Intent.EXTRA_TITLE,GemmaAdapter.name)
                },83)
            }else GemmaAdapter.download(c,wifi(c))
        }
        modelUpdates.add{
            val saved=GemmaAdapter.ready(c)
            loraInfo.text="2,69 MB · "+if(saved)"Preparado · sin entrenar" else GemmaAdapter.status
            loraButton.isEnabled=!GemmaAdapter.downloading()
            loraButton.text=if(saved)"Guardar copia del adaptador" else "Descargar LoRA de Gemma"
        }
        box.addButton("Exportar modelo instalado"){
            val installed=all.filter{it.installed(c)}
            if(installed.isEmpty()){noticeResult("No hay modelos de la biblioteca instalados.");return@addButton}
            AlertDialog.Builder(c).setTitle("Guardar una copia").setItems(installed.map{it.label}.toTypedArray()){_,i->
                val t=installed[i]
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{type="application/octet-stream";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,t.FINAL)},80+all.indexOf(t))
            }.show()
        }
        fold(box,!LocalBrain.hasModel(c)||all.any{it.running(c)||it.id(c)>0})
    }
    private var ring:View?=null
    private var labRefresh:(()->Unit)?=null
    private fun contextRing():View{
        val store=LocalBrain.store(this)
        return object:View(this){
            val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c:android.graphics.Canvas){
                val pct=store.loadPercent()
                val mid=width/2f
                val r=mid-dp(6)
                paint.style=android.graphics.Paint.Style.STROKE
                paint.strokeWidth=dp(3).toFloat()
                paint.strokeCap=android.graphics.Paint.Cap.ROUND
                paint.color=secondary;paint.alpha=65
                c.drawCircle(mid,mid,r,paint)
                paint.color=when{pct>=95->0xffec6973.toInt();pct>=90->0xffff993f.toInt();pct>=75->0xffe6b43a.toInt();else->accent}
                c.drawArc(mid-r,mid-r,mid+r,mid+r,-90f,pct*3.6f,false,paint)
                paint.style=android.graphics.Paint.Style.FILL
                paint.color=ink;paint.textSize=dp(11).toFloat();paint.textAlign=android.graphics.Paint.Align.CENTER
                c.drawText("$pct%",mid,mid-(paint.descent()+paint.ascent())/2,paint)
            }
        }.apply{
            setOnClickListener{
                val used=store.number("chat_tokens")
                val last=store.long("chat_compacted")
                val rest=store.long("rested_at")
                val detail=if(store.flag("chat_estimated"))"Estimación de la conversación activa" else "Último uso registrado"
                AlertDialog.Builder(this@PhoneActivity).setTitle("Memoria de trabajo · ${store.loadPercent()} %")
                    .setMessage("$detail\n$used de 2048 tokens\n\nEl anillo reserva 256 para responder y 128 de margen. A partir del 75 % aparece Z. Al 95 % se resume la conversación. El historial visible se conserva."+
                        (if(last>0)"\n\nÚltimo resumen breve · "+formatTime(System.currentTimeMillis()-last) else "")+
                        (if(rest>0)"\nÚltimo descanso · "+formatTime(System.currentTimeMillis()-rest) else ""))
                    .setPositiveButton("Cerrar",null).show()
            }
        }
    }
    private var fieldStudy:FieldStudy?=null
    private fun exportJson(code:Int,file:String){
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
            type="application/json";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,file)
        },code)
    }
    private fun laboratory(){
        val s=LocalBrain.store(this)
        val box=section(root)
        box.addText("Experimentos",18f,ink,true)
        box.addText("Lenguaje, orientación y agentes",15f,ink,true)
        box.addText("Hasta 108 casos de herramientas simuladas con ambos modelos. Puede tardar varios minutos. Comienza con la pantalla hacia arriba y gira al oír cada tono. Puedes omitir orientación sin perder las otras pruebas.",13f,secondary)
        val result=box.addText("",14f,accent)
        val action=box.addButton("Iniciar",true){
            if(LocalBrain.isBusy()){
                if(LocalBrain.phase=="Experimentos")LocalBrain.cancel()
                return@addButton
            }
            if(!LocalBrain.hasModel(this)&&!Qwen.ready(this)){
                noticeResult("Instala un modelo en Mente para comenzar.");return@addButton
            }
            fieldStudy=FieldStudy(this){samples->
                val start=Intent(this,LabService::class.java)
                if(samples.isNotEmpty()){
                    val data=org.json.JSONObject()
                    samples.forEach{(k,v)->data.put(k,org.json.JSONArray(v.map{listOf(it.x,it.y,it.z)}))}
                    start.putExtra("samples",data.toString())
                }
                runCatching{startForegroundService(start)}.onFailure{noticeResult("No se pudo iniciar el laboratorio")}
                labRefresh?.invoke()
            }.also{it.start()}
        }
        val github=box.addButton("Exportar a GitHub"){
            val snapshot=Research.snapshot(s)?:return@addButton
            val report=runCatching{Research.report(snapshot)}.getOrNull()
            if(report==null)noticeResult("Faltan resultados") else LabShare.preview(this,report,Research.review(snapshot))
        }
        val local=box.addButton("Guardar localmente"){exportJson(76,"Digi-experimentos.json")}
        box.addText("Revisa el informe antes de publicarlo. Puedes incluir las respuestas de matemáticas para una segunda evaluación. El chat y las preferencias quedan fuera.",13f,secondary)
        val eight=section(root)
        eight.addText("Detalles y ajustes de experimentos",17f,ink,true)
        val seven=eight
        val inventory=eight.addText("",14f,accent)
        eight.addButton("Explorar capacidades"){
            val sm=getSystemService(android.hardware.SensorManager::class.java)
            val groups=listOf("Hardware · sensores","Software · modelos y acciones","Habilidades verificadas")
            AlertDialog.Builder(this).setTitle("Capacidades de este teléfono").setItems(groups.toTypedArray()){_,i->
                val detail=when(i){
                    0->sm.getSensorList(android.hardware.Sensor.TYPE_ALL).map{it.name}.distinct().sorted().joinToString("\n")
                    1->LocalBrain.modelLabel(this)+"\nQwen · "+if(Qwen.ready(this))"instalado\n" else "ausente\n"
                    else->Growth.decode(s.text("orientation_v1"))?.let{"Pantalla hacia arriba si "+it.sensor+" · "+"XYZ"[it.axis]+(if(it.sign>0)" > " else " < ")+it.threshold+" m/s²\nMargen mínimo de 2 m/s². Solo en reposo."}?:"Todavía no hay una regla verificada."
                }
                AlertDialog.Builder(this).setTitle(groups[i]).setMessage(detail.ifBlank{"Sin sensores disponibles"}+
                    if(i==1)"Archivos propios · notas, carpetas y ayuda\nInterfaz · tamaño y posición\nMemoria · compromisos y descanso" else "").setPositiveButton("Cerrar",null).show()
            }.show()
        }
        eight.addButton("Ver último resultado"){
            val session=Research.snapshot(s)?:return@addButton
            val details=(7..(if(session.has("lab9"))9 else 8)).joinToString("\n\n"){id->
                val doc=session.optJSONObject("lab$id")?:return@joinToString "Lab $id · Sin datos"
                if(id==9)return@joinToString "Agentes\n"+AgentBench.summary(doc,true)+"\nLas respuestas y consignas de cada caso están en el JSON local."
                val arr=doc.getJSONArray("results")
                val lines=(0 until arr.length()).map{i->
                    val r=arr.getJSONObject(i)
                    val item=if(r.optBoolean("error"))"Error · "+r.optString("detail")
                        else if(id==7)listOf("Base","Ejemplos","Recarga")[i/3]+" · "+r.optString("question")+"\n"+r.optString("answer")
                        else (if(r.optBoolean("qwen"))"Qwen" else "Principal")+" · "+r.optString("stage")+"\n"+r.getJSONArray("trace").join(" → ")
                    item+"\n"+r.optLong("ms")+" ms · memoria del proceso "+r.optLong("pssKB")/1024+" MB"
                }
                "Lab $id\n"+lines.joinToString("\n\n").ifBlank{"Sin respuestas guardadas."}
            }
            AlertDialog.Builder(this).setTitle("Última sesión · Solo en este teléfono").setMessage(details).setPositiveButton("Cerrar",null).show()
        }
        val reuse=eight.addButton("Usar habilidad guardada"){
            val rule=Growth.decode(s.text("orientation_v1"))?:return@addButton
            fieldStudy=FieldStudy(this){samples->
                val value=samples.getValue(rule.sensor).first()
                val position=when(rule.decide(value)){true->"Hacia arriba";false->"Hacia abajo";null->"Posición incierta"}
                AlertDialog.Builder(this).setTitle(position).setMessage("Regla guardada · "+rule.sensor+"\n"+value.text()+" m/s²").setPositiveButton("Cerrar",null).show()
            }.also{it.start(rule.sensor)}
        }
        eight.addButton("Configurar envío a GitHub"){LabShare.configure(this)}
        val preferences=seven.addText("",14f,accent)
        seven.addText("Mantén pulsada una respuesta del chat para aprobarla o corregirla. Se guardan hasta 100 ejemplos personales. Nunca se adjuntan al informe público.",13f,secondary)
        seven.addButton("Revisar preferencias"){
            val rows=s.rows("preferences",100)
            AlertDialog.Builder(this).setTitle("Preferencias privadas").setMessage(rows.joinToString("\n\n"){"Tú · "+it.optString("q")+"\nPreferida · "+it.optString("a")}.ifBlank{"Sin ejemplos."})
                .setNegativeButton("Cerrar",null).setNeutralButton("Eliminar todas"){_,_->
                    AlertDialog.Builder(this).setMessage("¿Eliminar todas las preferencias guardadas?").setNegativeButton("Cancelar",null)
                        .setPositiveButton("Eliminar"){_,_->s.put("preferences","[]")}.show()
                }.show()
        }
        seven.addButton("Exportar preferencias privadas"){
            AlertDialog.Builder(this).setMessage("La copia contiene tus preguntas y respuestas completas en texto legible. Elige una ubicación privada.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Elegir ubicación"){_,_->exportJson(78,"preferencias-privadas.json")}.show()
        }
        labRefresh={
            val busy=LocalBrain.isBusy()
            val running=busy&&LocalBrain.phase=="Experimentos"
            val session=Research.snapshot(s)
            val available=session!=null&&Research.hasRows(session)
            action.isEnabled=!busy||running
            action.text=if(running)"Cancelar" else "Iniciar"
            for(b in listOf(github,local))b.isEnabled=!running&&available
            for(b in listOf(action,github,local))b.alpha=if(b.isEnabled)1f else .45f
            result.text=if(session==null)"Listo para iniciar" else {
                val title=when{
                    running->"En curso · "+Lab.count+"/"+Lab.total+" · "+when(session.optInt("active")){9->"Agentes";8->"Orientación";else->"Lenguaje"}
                    session.optString("state")=="legacy"->"Resultados anteriores · 0.8.0"
                    session.optString("state")=="complete"->"Sesión finalizada"
                    else->"Sesión parcial"
                }
                val language=session.optJSONObject("lab7")?.optString("label")?:if(running)"Pendiente" else "Sin modelo principal o sin datos"
                val growth=session.optJSONObject("lab8")?.optString("label")?:if(running)"Pendiente" else "Sin mediciones o sin datos"
                val agents=session.optJSONObject("lab9")?.optString("label")?:if(running)"Pendiente" else "Sin datos"
                val end=if(!running&&Lab.label.startsWith("Evaluación detenida"))"\n"+Lab.label else ""
                "$title$end\n\nAgentes\n$agents\n\nLenguaje\n$language\n\nOrientación\n$growth"
            }
            preferences.text="Preferencias locales · "+s.rows("preferences",100).size
            reuse.isEnabled=s.text("orientation_v1").isNotBlank()&&!LocalBrain.isBusy()
            inventory.text=(if(LocalBrain.hasModel(this))"Principal disponible" else "Sin modelo principal")+
                (if(Qwen.ready(this))" · Qwen disponible" else " · Sin Qwen")
        }
        fold(eight)
    }
    private fun agentPanel(store:BrainStore){
        val hub=AgentHub(this,store)
        val box=section(root)
        box.addText("Acciones y memoria",18f,ink,true)
        box.addText("Prueba en el chat «agranda tu widget», «no me molestes durante dos horas» o «guarda nota radio: elegir antena».",14f,secondary)
        box.addButton("Compromisos del chat"){
            val items=Commitments.list(store)
            val dialog=AlertDialog.Builder(this).setTitle("Compromisos del chat").setNegativeButton("Cerrar",null)
            if(items.isEmpty())dialog.setMessage(Commitments.help)
            else dialog.setItems((items.map{it.label()}+"Cómo crear uno").toTypedArray()){_,i->
                val item=items.getOrNull(i)
                val detail=AlertDialog.Builder(this).setMessage(item?.label() ?: Commitments.help).setNegativeButton("Cerrar",null)
                if(item!=null)detail.setPositiveButton("Cancelar compromiso"){_,_->
                    Toast.makeText(this,Commitments.remove(store,item),Toast.LENGTH_LONG).show()
                }
                detail.show()
            }
            dialog.show()
        }
        box.addButton("Guía de comandos"){
            val topics=arrayOf("Preguntar por su estado","Ajustar el widget","Guardar y consultar notas","Organizar y deshacer cambios")
            val examples=listOf(
                listOf("¿Qué necesitas?","¿Dónde estás guardado?","¿Qué hiciste mientras no estaba?"),
                listOf("Muévete a la izquierda","Hazte más pequeño y ve a dormir","Reanuda los saludos","Activa las señales"),
                listOf("Crea carpeta ideas","Guarda nota ideas/radio: elegir antena","Añade nota ideas/radio: comprar cable","Lee nota ideas/radio"),
                listOf("Lista documentos","Busca nota antena","Mueve nota ideas/radio a radio","Borra nota radio","Deshaz lo último"))
            AlertDialog.Builder(this).setTitle("Conversar y actuar").setItems(topics){_,i->
                AlertDialog.Builder(this).setTitle(topics[i]).setMessage(examples[i].joinToString("\n\n"))
                    .setPositiveButton("Cerrar",null).show()
            }.setNegativeButton("Cerrar",null).show()
        }
        box.addButton("Historial de cambios"){
            AlertDialog.Builder(this).setTitle("Últimos 50 cambios").setMessage(hub.history().ifBlank{"Sin cambios registrados."}).setPositiveButton("Cerrar",null).show()
        }
        box.addButton("Deshacer último cambio"){
            if(LocalBrain.isBusy())noticeResult("Digi está ocupado")
            else noticeResult(runCatching{hub.change(Action("undo"))}.getOrElse{it.message?:"No se pudo deshacer"})
        }
        box.addButton("Último descanso"){
            AlertDialog.Builder(this).setTitle(if(store.flag("sleep_generated"))"Resumen del modelo" else "Extracto local")
                .setMessage(store.text("last_sleep").ifBlank{"Todavía no hay un resumen."}).setPositiveButton("Cerrar",null).show()
        }
        fold(box)
        val social=section(root)
        social.addText("Contacto y saludos",18f,ink,true)
        social.addText("La barra sube con el tiempo sin contacto. Desde el 80 % puede invitarte a conversar. Hay al menos 90 minutos entre saludos.",14f,secondary)
        social.addButton("¿Por qué me saluda o espera?"){
            val now=System.currentTimeMillis()
            val last=store.long("last_contact")
            val pct=LocalBrain.needs(this).social
            val next=maxOf(store.long("quiet_until"),store.long("invite_at")+90*Needs.MINUTE)
            val device=DeviceResources.read(this)
            val reason=when{
                store.text("invite").isNotBlank()->"Ya tienes una invitación. Puedes responder desde Inicio."
                LocalBrain.sleeping(this)->"Está descansando."
                !store.flag("social")||!store.flag("enabled")->"Los saludos están desactivados. Puedes activarlos en Inicio."
                !FloatingDigiService.running->"El widget está detenido. Pulsa Mostrar Digi en Inicio."
                !LocalBrain.hasModel(this)->"Instala el modelo de conversación en Mente."
                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)<6->"Los saludos se pausan de medianoche a las 6."
                (device.battery?:100)<=15&&device.charging!=true->"Espera a que cargues el teléfono."
                next>now->"Los saludos están en pausa otros "+((next-now+59999)/60000)+" min como mínimo."
                pct<80->"Todavía no ha llegado al 80 %."
                else->"Puede saludarte en un próximo ciclo si la pantalla está encendida y está libre."
            }
            val contact=if(last>0)"Último contacto registrado hace "+((now-last).coerceAtLeast(0)/60000)+" min." else "Todavía no hay un contacto registrado."
            AlertDialog.Builder(this).setTitle("Necesidad de contacto · $pct %")
                .setMessage("$contact\n\n$reason\n\nPuedes abrir el chat en cualquier momento.")
                .setPositiveButton("Cerrar",null).show()
        }
        social.addButton("Ver simulación experimental"){
            val r=Social.snapshot(store,LocalBrain.needs(this).social)
            val n=r.optInt("sessions")
            val simulated=(100*r.getDouble("S")).toInt()
            AlertDialog.Builder(this).setTitle("Simulación sin efecto en los saludos")
                .setMessage("Barra real: "+r.optInt("actualPercent")+" %\nEstimación experimental: $simulated %\n\nConversaciones iniciadas por ti y finalizadas: $n en los últimos 30 días.\n\nLa estimación usa la frecuencia y el número de interacciones. Con menos de tres muestras válidas por medida se usan valores iniciales.")
                .setPositiveButton("Cerrar",null).show()
        }
        social.addButton("Exportar observaciones y rendimiento"){
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                type="application/json";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"Digi-observaciones.json")
            },75)
        }
        fold(social)
    }
    private var refreshPower:(()->Unit)?=null
    private fun performance(s:BrainStore){
        val box=section(root)
        box.addText("Rendimiento",18f,ink,true)
        val device=if(Build.MODEL.uppercase().contains("X6853"))"Note 40 · Helio G99 Ultimate · Mali-G57 MC2" else Build.MODEL
        box.addText(device,14f,secondary)
        val live=box.addText("Leyendo consumo…",14f,ink)
        box.addText("CPU de Digi por núcleo (puede superar 100 %). La corriente y la temperatura son de la batería del teléfono. Corriente negativa indica descarga.",13f,secondary)
        val report=box.addText("",14f,ink)
        box.addText("Compara el modelo principal con 3 tareas locales idénticas después de calentar cada motor. Se activa GPU si acierta las 3 y tarda al menos un 10 % menos. Mantén esta pantalla abierta.",13f,secondary)
        val start=box.addButton("Optimizar CPU y GPU",true){
            if(!LocalBrain.tune(this,::noticeResult))noticeResult("Instala el modelo y espera a que quede libre.")
            refreshPower?.invoke()
        }
        val cancel=box.addButton("Cancelar prueba"){if(LocalBrain.testingDevice)LocalBrain.cancel()}
        val manual=box.addButton("Volver a CPU"){
            if(LocalBrain.changeBackend(this,false))refreshPower?.invoke()
        }
        fold(box,true)
        val meter=PowerPanel()
        val reading=java.util.concurrent.atomic.AtomicBoolean(false)
        refreshPower={
            val busy=LocalBrain.isBusy()
            val testing=LocalBrain.testingDevice
            val engine=if(s.flag("gpu"))"GPU" else "CPU"
            report.text=if(testing)"Optimizando · "+LocalBrain.status else "Configurado · "+engine+"\n"+s.text("tune_report","Sin mediciones")
            start.isEnabled=!busy
            cancel.visibility=if(testing)View.VISIBLE else View.GONE
            manual.visibility=if(!busy&&s.flag("gpu"))View.VISIBLE else View.GONE
            if(live.isShown&&reading.compareAndSet(false,true)){
                android.os.AsyncTask.THREAD_POOL_EXECUTOR.execute{
                    val sample=runCatching{meter.read(applicationContext)}.getOrDefault("Consumo no disponible")
                    reading.set(false)
                    handler.post{if(live.isAttachedToWindow)live.text=sample}
                }
            }
        }
    }
    private fun brain(){
        val store=LocalBrain.store(this)
        performance(store)
        laboratory()
        agentPanel(store)
        library()
        val model=section(root);model.addText("Cerebro local",21f,ink,true)
        brainStatus=model.addText("",14f,secondary)
        model.addText("Si ya descargaste Gemma, no necesitas importar nada. Usa esta opción solo para cambiar el modelo de chat por un archivo compatible .litertlm de tu teléfono.",13f,secondary)
        model.addButton("Elegir otro modelo desde el teléfono"){if(LocalBrain.isBusy()){Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show();return@addButton}
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE)},62)}
        model.addButton("Cambiar motor manualmente"){
            AlertDialog.Builder(this).setTitle("Motor de inferencia").setItems(arrayOf("CPU","GPU (experimental)")){_,i->
                if(!LocalBrain.changeBackend(this,i==1))noticeResult("Cerebro ocupado") else refreshBrain()
            }.show()
        }
        model.addButton("Desactivar iniciativa y detener tarea"){LocalBrain.enable(this,false);render()}
        val instincts=section(root);instincts.addText("Instintos",18f,ink,true)
        val auto=Switch(this).apply{text="Iniciativa autónoma";setTextColor(ink);isChecked=store.flag("enabled");setOnCheckedChangeListener{_,on->LocalBrain.enable(this@PhoneActivity,on)}}
        instincts.addView(auto)
        val bgMode=Switch(this).apply{text="Actividad con pantalla apagada";setTextColor(ink);isChecked=store.flag("background",true)
            setOnCheckedChangeListener{_,on->store.flag("background",on,true);refreshBrain()}}
        instincts.addView(bgMode)
        instincts.addText("Inicia el servicio de Digi y habilita iniciativa autónoma. Con la pantalla apagada se permite descansar y no se envían invitaciones sociales nuevas. Mantener el procesador activo puede gastar batería; se respeta ahorro de energía y temperatura.",13f,secondary)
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
        instincts.addText("Con el personaje visible y el chat instalado, Digi puede saludarte a partir del 80 % de necesidad social. Toca el saludo para responder. Si no respondes, espera al menos 90 minutos entre saludos.",13f,secondary)
        instincts.addText("Crecimiento automático en pausa al 50 %. El laboratorio funciona a petición. Descanso aumenta con el tiempo, las conversaciones y la batería baja. Al dormir se guardan notas y se vacía el contexto activo.",13f,secondary)
        instincts.addButton("Ejecutar un ciclo de prueba"){
            val r=DeviceResources.read(this)
            if(!LocalBrain.tick(this,true,r.battery,r.charging,force=true))Toast.makeText(this,"Activa la iniciativa o espera a que termine el trabajo.",Toast.LENGTH_LONG).show()
        }
        instincts.addButton("Dormir ahora"){if(!LocalBrain.manualSleep(this,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()}
        val learning=section(root);learning.addText("Aprendizaje durante el descanso",18f,ink,true)
        learning.addText("Entrenamiento de Qwen en pausa. Se conserva la revisión anterior. Las pruebas usan los modelos sin adaptadores. El descanso sigue consolidando recuerdos.",14f,secondary)
        brainLearning=learning.addText("",14f,secondary)
        val style=section(root)
        style.addText("Personalidad · experimental",18f,ink,true)
        style.addText("En pausa. El modelo de chat responde directamente. Se conservan los ejemplos y ajustes anteriores.",13f,secondary)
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
                    noticeResult(if(ok)"Estilo eliminado" else "No se completó el borrado. Intenta cuando Digi esté libre.")
                }.show()
        }
        val social=section(root);social.addText("Iniciativa de Digi",18f,ink,true)
        brainInvite=social.addText("",14f,secondary)
        social.addButton("Aceptar y conversar"){if(LocalBrain.resolveInvitation(this,true)){go(1)}else Toast.makeText(this,"Sin iniciativa disponible o cerebro ocupado",Toast.LENGTH_SHORT).show()}
        social.addButton("Posponer"){if(LocalBrain.resolveInvitation(this,false))refreshBrain()}
        val diary=section(root);diary.addText("Diario y experiencias",18f,ink,true)
        brainDiary=diary.addText("",13f,secondary)
        diary.addButton("Ver pruebas técnicas anteriores"){
            val history=store.rows("diary").asReversed().filter{LabText.technical(it)}.take(12)
            val text=history.joinToString("\n\n"){LabText.test(it)}.ifBlank{"Sin ensayos anteriores."}
            AlertDialog.Builder(this).setTitle("Historial de pruebas").setMessage(text).setPositiveButton("Cerrar",null).show()
        }
        fold(model,!LocalBrain.hasModel(this)||LocalBrain.downloading(this))
        fold(instincts);fold(learning);fold(style)
        fold(social,store.text("invite").isNotBlank());fold(diary)
        refreshBrain()
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode in 74..78&&resultCode==RESULT_OK){
            val dest=data?.data?:return
            Thread{
                val result=runCatching{
                    requireNotNull(contentResolver.openOutputStream(dest,"wt")).use{stream->
                        if(requestCode==74)Lab.file(this).inputStream().use{it.copyTo(stream)}
                        else if(requestCode==76)stream.write(requireNotNull(Research.snapshot(LocalBrain.store(this))).toString(2).toByteArray())
                        else if(requestCode==78)stream.write(LocalBrain.store(this).text("preferences","[]").toByteArray())
                        else stream.write(Social.snapshot(LocalBrain.store(this),LocalBrain.needs(this).social,true).toString(2).toByteArray())
                    }
                }
                runOnUiThread{Toast.makeText(this,if(result.isSuccess)"Informe guardado" else "No se pudo guardar el informe",Toast.LENGTH_LONG).show()}
            }.start()
            return
        }
        if(requestCode==83&&resultCode==RESULT_OK)data?.data?.let{uri->
            Thread{
                val result=runCatching{
                    requireNotNull(contentResolver.openOutputStream(uri,"wt")).use{out->
                        GemmaAdapter.file(applicationContext).inputStream().use{check(it.copyTo(out)==GemmaAdapter.bytes)}
                    }
                }
                runOnUiThread{noticeResult(if(result.isSuccess)"Adaptador exportado" else "No se pudo exportar")}
            }.start()
        }
        if(requestCode in 80..82&&resultCode==RESULT_OK)data?.data?.let{uri->
            val model=LibraryModels.all[requestCode-80]
            Toast.makeText(this,"Exportando. Mantén Digi abierto hasta terminar.",Toast.LENGTH_LONG).show()
            Thread{
                val result=runCatching{
                    requireNotNull(model.externalModel(applicationContext)).inputStream().use{src->
                        requireNotNull(contentResolver.openOutputStream(uri,"wt")).use{out->check(src.copyTo(out,262144)==model.size)}
                    }
                }
                runOnUiThread{noticeResult(if(result.isSuccess)"Modelo exportado" else "Exportación incompleta. Revisa el espacio disponible.")}
            }.start()
        }
        if(requestCode in 71..72&&resultCode==RESULT_OK)data?.data?.let{uri->
            Thread{
                try{
                    if(requestCode==71){
                        Archive.save(applicationContext,uri)
                        runOnUiThread{noticeResult("Copia guardada")}
                    }else{
                        val backup=Archive.read(applicationContext,uri)
                        runOnUiThread{
                            if(!isDestroyed&&!isFinishing){
                                fun restore(identity:Boolean){
                                    if(LocalBrain.isBusy()||FloatingDigiService.running){noticeResult("Detén a Digi y espera a que finalice su actividad antes de restaurar.");return}
                                    runCatching{Archive.merge(this,backup,identity)}.onSuccess{render();noticeResult("Recuerdos restaurados")}.onFailure{noticeResult("No se pudo restaurar la copia")}
                                }
                                AlertDialog.Builder(this).setTitle("Copia de "+backup.getString("name")).setMessage("Se combinarán los registros y se conservarán los 256 recuerdos, 128 pendientes y 64 eventos más recientes. Restaurar la identidad también reemplaza el nombre, identificador y fecha de nacimiento.")
                                    .setPositiveButton("Solo recuerdos"){_,_->restore(false)}.setNeutralButton("Incluir identidad"){_,_->restore(true)}.setNegativeButton("Cancelar",null).show()
                            }
                        }
                    }
                }catch(e:Exception){runOnUiThread{noticeResult("No se pudo leer o guardar la copia de Digi")}}
            }.start()
        }
        if(requestCode==62&&resultCode==RESULT_OK)data?.data?.let{uri->
            if(!LocalBrain.import(this,uri,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()
        }
    }
    private fun refreshBrain(){
        if(!::brainStatus.isInitialized)return
        labRefresh?.invoke()
        refreshPower?.invoke()
        modelUpdates.forEach{it()}
        val s=LocalBrain.store(this)
        brainStatus.text=if(LocalBrain.hasModel(this)){
            val current=LocalBrain.modelLabel(this).substringBefore(" · ")
            "$current · "+(LocalBrain.modelSize(this)/1_000_000)+" MB\n"+if(LocalBrain.isBusy())LocalBrain.status else "Instalado para conversar sin conexión."
        }else LocalBrain.downloadStatus.ifBlank{"Descarga Gemma en Biblioteca de modelos para iniciar el chat."}
        if(::brainLearning.isInitialized)brainLearning.text="Qwen · revisión guardada "+AndroidLearning.version(s)+" · Entrenamiento desactivado"
        brainInvite.text=s.text("invite").ifBlank{"Sin invitación pendiente."}
        brainDiary.text=LabText.events(s,20).joinToString("\n\n"){LabText.event(it)}.ifBlank{"Aún no hay experiencias registradas."}
    }
    private fun idName()=DigiMemory.identity(this).name
    private fun diagnostic(){
        val overview=section(root)
        overview.background=surface(if(light)card else 0xff12171e.toInt(),20,if(light)0xffdbe3e8.toInt() else 0xff2b353d.toInt())
        habitat=Habitat(this).apply{
            contentDescription="Abrir la conversación de Digi"
            setOnClickListener{if(LocalBrain.hasModel(this@PhoneActivity))go(1) else {expanded.add("Biblioteca de modelos");go(2)}}
        }
        overview.addView(habitat,LinearLayout.LayoutParams(-1,dp(122)).apply{bottomMargin=dp(14)})
        summary=overview.addText("",19f,accent,true)
        meters(overview)
        activityLine=overview.addText("",13f,secondary)
        contextLine=overview.addText("",14f,secondary)
        contextAction=button("",true){
            val store=LocalBrain.store(this)
            when{
                !LocalBrain.hasModel(this)->{expanded.add("Biblioteca de modelos");offsets[2]=0;go(2)}
                store.text("invite").isNotBlank()->{
                    if(LocalBrain.resolveInvitation(this,true))go(1) else noticeResult("Digi está ocupado")
                }
                else->go(1)
            }
        }
        overview.addView(contextAction,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
        petAction=button(""){toggleOverlay()}
        sleepAction=button(""){
            if(!LocalBrain.manualSleep(this,::noticeResult))noticeResult("Digi está ocupado")
            refreshStatus()
        }
        pair(overview,petAction,sleepAction)
        updateStatus=overview.addText("",13f,secondary)
        AppUpdates.checkLatest(applicationContext)
        overview.addText("Un toque para mimarlo · Dos para conversar\nArrastra para moverlo · Mantén pulsado para cambiar la postura\nSi insistes con los toques o lo sacudes, se soltará y buscará refugio.",13f,secondary)
        val pref=LocalBrain.store(this)
        overview.addView(Switch(this).apply{
            text="Saludos espontáneos";setTextColor(ink);minHeight=dp(48)
            isChecked=pref.flag("enabled")&&pref.flag("social")
            setOnCheckedChangeListener{_,on->
                if(on)LocalBrain.enable(this@PhoneActivity,true)
                LocalBrain.social(this@PhoneActivity,on);refreshStatus()
            }
        })
        overview.addText("Activarlos también habilita la iniciativa autónoma. Para recibirlos, muestra a Digi e instala el modelo de chat.",12f,secondary)
        val events=section(root);events.addText("Últimos 7 días",17f,ink,true)
        chart=ActivityChart(this)
        events.addView(chart,LinearLayout.LayoutParams(-1,dp(104)))
        val legend=LinearLayout(this)
        for((title,tint) in listOf("Explora" to 0xff79a8ff,"Social" to 0xff79e2b3,"Reposo" to 0xffb59aff,"Otros" to 0xffaebbc9)){
            legend.addView(label(title,12f,if(light)when(title){"Explora"->0xff204e9f.toInt();"Social"->accent;"Reposo"->0xff6536ab.toInt();else->secondary}else tint.toInt()).apply{gravity=Gravity.CENTER},LinearLayout.LayoutParams(0,dp(36),1f))
        }
        events.addView(legend)
        events.addText("Eventos por día entre los últimos 64 registros",12f,secondary)
        events.addText("Actividad reciente",17f,ink,true)
        recent=events.addText("",14f,secondary)
        val s=section(root);s.addText("Diagnóstico del dispositivo",18f,ink,true)
        diagnostics=s.addText("",14f,secondary)
        val self=section(root);self.addText("Autopercepción y entorno",18f,ink,true)
        selfView=self.addText("",13f,secondary)
        val memories=section(root);memories.addText("Memoria autobiográfica",18f,ink,true)
        memoriesView=memories.addText("",13f,secondary)
        memories.addButton("Descansar y consolidar"){if(!LocalBrain.manualSleep(this,::noticeResult))Toast.makeText(this,"Cerebro ocupado",Toast.LENGTH_SHORT).show()}
        val h=section(root);h.addText("Historial local",18f,ink,true)
        history=h.addText("",13f,secondary)
        h.addButton("Limpiar historial"){AlertDialog.Builder(this).setTitle("¿Limpiar diagnóstico?")
            .setMessage("Se conservarán identidad y recuerdos de zonas evitadas.").setNegativeButton("Cancelar",null)
            .setPositiveButton("Limpiar"){_,_->DigiMemory.clearHistory(this);refreshStatus()}.show()}
        fold(s);fold(self);fold(memories);fold(h)
    }
    private fun refreshStatus(){
        updateButton?.let{ it.text=AppUpdates.button();it.isEnabled=AppUpdates.enabled() }
        updateStatus?.let{it.text=AppUpdates.status;it.visibility=if(it.text.isBlank())View.GONE else View.VISIBLE}
        LocalBrain.refreshDownload(this)
        val state=LocalBrain.presence(this)
        subtitle.text=state.title+"   ·   v"+subtitle.tag
        when(tab){
            0->{if(!::status.isInitialized)return
                status.text=if(FloatingDigiService.running)"Activo · personaje flotante" else "Detenido"
                start.text=if(FloatingDigiService.running)"Detener Digi" else if(!Settings.canDrawOverlays(this))"Autorizar ventana flotante" else "Activar Digi"
                usageStatus.text=when{DigiUsage.optedIn(this)->"Activo · registro local limitado a 30 días";!DigiUsage.allowed(this)->"Permiso no concedido. Digi puede funcionar sin él.";else->"Desactivado"}
            }
            1->populateChat()
            2->refreshBrain()
            3->{if(!::diagnostics.isInitialized)return
                habitat.state=state;habitat.invalidate();chart.update()
                val brain=LocalBrain.store(this)
                val active=FloatingDigiService.running
                val floating=active&&Settings.canDrawOverlays(this)
                val has=LocalBrain.hasModel(this)
                val invite=brain.text("invite")
                val busy=LocalBrain.isBusy()
                val asleep=LocalBrain.sleeping(this)
                summary.text=when{
                    busy->LocalBrain.phase.ifBlank{state.title}
                    asleep->"En descanso"
                    invite.isNotBlank()&&has->"Tengo una propuesta"
                    floating->idName()+" en pantalla"
                    else->"Panel de "+idName()
                }
                val body=if(floating)bodyLabel(FloatingDigiService.bodyState) else if(active)"Solo segundo plano" else "Oculto"
                val r=DeviceResources.read(this)
                val low=r.battery?.let{it<=15&&r.charging!=true}==true
                val needs=LocalBrain.needs(this,low)
                val levels=listOf(needs.social,needs.exploration,needs.rest)
                for((i,meter) in needMeters.withIndex()){
                    meter.first.progress=levels[i];meter.second.text=levels[i].toString()+" %"
                }
                val quiet=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 0..5||low
                val chatAllowed=System.currentTimeMillis()>=brain.long("quiet_until")&&has&&brain.flag("social")&&invite.isBlank()&&!quiet&&System.currentTimeMillis()-brain.long("invite_at")>=90*Needs.MINUTE
                val exploreAllowed=false
                forecast.text=when{
                    asleep->"En descanso · se redujo la actividad"
                    busy->"En curso · "+LocalBrain.phase
                    !brain.flag("enabled")->"Activa la iniciativa en Mente → Instintos"
                    !active->"Muestra a Digi para activar sus instintos"
                    invite.isNotBlank()->"Le gustaría conversar"
                    else->when(needs.choose(chatAllowed,exploreAllowed,true)){
                        Instinct.CONSERVACION->"Próximo ciclo · descanso"
                        Instinct.SOCIABILIDAD->"Próximo ciclo · conversar"
                        Instinct.EXPLORACION->"Próximo ciclo · explorar"
                        null->if(quiet)"Pausa por horario o batería" else "En espera"
                    }
                }
                activityLine.text=body+"   ·   "+brain.rows("autobiography",256).size+" recuerdos   ·   "+brain.working().size+" mensajes activos"
                contextLine.text=when{
                    busy->LocalBrain.status
                    !has->with(LibraryModels){if(ModelDownload.running(this@PhoneActivity))"Gemma · "+TransferRules.percent(ModelDownload.bytes(this@PhoneActivity),ModelDownload.size)+" % · "+ModelDownload.state(this@PhoneActivity) else LocalBrain.downloadStatus.ifBlank{"Instala el modelo local para conversar."}}
                    invite.isNotBlank()->invite
                    asleep->"Se despertará al terminar de guardar."
                    else->LabText.events(brain,1).firstOrNull()?.let{LabText.event(it).take(100)}?:"Toca el paisaje para conversar."
                }
                contextAction.text=when{!has->"Configurar modelo";invite.isNotBlank()->"Aceptar y conversar";else->"Abrir chat"}
                petAction.text=if(active)"Detener Digi" else "Mostrar Digi"
                sleepAction.isEnabled=!LocalBrain.isBusy()
                sleepAction.text=if(asleep)"Guardando…" else "Dormir"
                recent.text=LabText.events(brain,3).joinToString("\n\n"){row->
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(row.optLong("time")))+"   ·   "+LabText.event(row)
                }.ifBlank{"Aquí aparecerán sus exploraciones, descansos y aprendizajes."}
                selfView.text=com.francorolhaiser.digi.phone.brain.CapabilityCatalog.describe(this,brain)
                memoriesView.text="Usuario: "+brain.text("user_name").ifBlank{"Sin nombre registrado"}+"\nPendientes: "+brain.rows("memory_pending",128).size+" · Consolidados: "+brain.rows("autobiography",256).size+"\n\n"+
                    brain.rows("autobiography",12).asReversed().joinToString("\n\n"){it.optString("kind")+" · "+it.optString("text")}.ifBlank{"Aún no hay recuerdos consolidados."}
                val id=DigiMemory.identity(this);val trace=FloatingDigiService.lastDecision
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

