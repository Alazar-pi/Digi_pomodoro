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
        for((i,title) in listOf("Social","Growth ⏸","Rest").withIndex()){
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
    private val offsets=IntArray(5)
    private fun go(i:Int){
        if(::pageScroll.isInitialized)offsets[tab]=pageScroll.scrollY
        finishPage();tab=i;enterPage();render()
    }
    private fun route(i:Intent?){
        val target=i?.getIntExtra("panel",-1)?:-1
        if(target in 0..4){
            if(target==0)expanded.add("Model library")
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
        tracked[title]=key
        title.setOnClickListener{if(!expanded.remove(key)){expanded.add(key);Usage.hit(this,key)};draw()}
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
        override fun run(){if(!visible)return;refreshStatus();sample();handler.postDelayed(this,if(tab==1&&LocalBrain.isBusy())220L else 1200L)}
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
        val code=text.substringBefore(" · ")
        tracked[this]=code
        setOnClickListener{Usage.hit(context,if(this.text.toString()=="Cancel")"Cancel" else code);action()}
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
    override fun onResume(){super.onResume();visible=true;enterPage();AppUpdates.resume(this);if(pendingPermission){pendingPermission=false;if(Settings.canDrawOverlays(this)&&!FloatingDigiService.running)toggleOverlay()};handler.removeCallbacks(refresh);handler.post(refresh)}
    override fun onPause(){finishPage();fieldStudy?.close();fieldStudy=null;visible=false;handler.removeCallbacks(refresh);super.onPause()}
    private var updateButton:Button?=null
    private var updateStatus:TextView?=null
    private fun render(){
        tracked.clear();impressions.clear();labRefresh=null;refreshPower=null
        val page=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(bg);setPadding(dp(16),dp(12),dp(16),dp(12))}
        pageBox=page
        val header=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;orientation=LinearLayout.HORIZONTAL}
        val logo=ImageView(this).apply{setImageResource(R.drawable.ic_app);contentDescription="Digi icon"}
        header.addView(logo,LinearLayout.LayoutParams(dp(46),dp(46)).apply{rightMargin=dp(12)})
        val head=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        nameLabel=head.addText(DigiMemory.identity(this).name,25f,ink,true)
        val installedVersion=runCatching{packageManager.getPackageInfo(packageName,0).versionName}.getOrNull() ?: "—"
        subtitle=head.addText("Digi · $installedVersion",12f,secondary)
        subtitle.tag=installedVersion
        header.addView(head,LinearLayout.LayoutParams(0,-2,1f));page.addView(header)
        updateStatus=null
        updateButton=if(tab==3)button("Update"){
            if(Lab.running.get())noticeResult("Wait until the lab finishes.")
            else AppUpdates.tap(this)
        }.also{header.addView(it)} else null
        ring=if(tab==1)contextRing().also{header.addView(it,LinearLayout.LayoutParams(dp(50),dp(50)))} else null
        val nav=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        for((i,t) in listOf(3 to "Home",1 to "Chat",2 to "Mind",0 to "System",4 to "Lab")){
            val item=button("Open "+t,tab==i){if(tab!=i)go(i) else pageScroll.smoothScrollTo(0,0)}
            item.text=t;item.setPadding(dp(2),0,dp(2),0);item.textSize=12f;item.isSelected=tab==i
            nav.addView(item,LinearLayout.LayoutParams(0,-2,1f).apply{rightMargin=dp(if(i==0)0 else 4)})
        }
        
        val scroll=ScrollView(this).apply{isFillViewport=true}
        root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        pageScroll=scroll;scroll.addView(root);page.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));setContentView(page)
        when(tab){0->home();1->chat();2->brain();4->laboratory();else->diagnostic()}
        page.addView(nav,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        refreshStatus()
        fun switches(v:View){if(v is Switch)tracked[v]=v.text.toString() else if(v is android.view.ViewGroup)for(j in 0 until v.childCount)switches(v.getChildAt(j))}
        switches(page)
        val initial=offsets[tab]
        if(tab!=1)scroll.post{scroll.scrollTo(0,initial)}
    }
    private fun home(){
        library()
        performance(LocalBrain.store(this))
        controls()
        val control=section(root);control.addText("Widget settings",18f,ink,true)
        status=control.addText("",14f,secondary)
        start=control.addButton("Enable",true){toggleOverlay()}
        control.addText("Tap to pet, double-tap to chat. Drag to move or hold to change posture.",13f,secondary)
        animation=Switch(this).apply{text="Animations";setTextColor(ink);isChecked=DigiMemory.prefs(this@PhoneActivity).getBoolean("animation",true)
            setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());DigiMemory.prefs(this@PhoneActivity).edit().putBoolean("animation",on).apply()}}
        control.addView(animation)
        val prefs=DigiMemory.prefs(this)
        for((key,title) in listOf("discreet" to "Translucent widget","dock" to "Snap to edge","haptic" to "Haptic feedback","sound" to "Pet sound")){
            control.addView(Switch(this).apply{
                text=title;minHeight=dp(48);setTextColor(ink);isChecked=prefs.getBoolean(key,key=="haptic"||key=="discreet")
                setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());prefs.edit().putBoolean(key,on).apply()}
            })
        }
        val themes=arrayOf("Dark","Light","AMOLED black")
        control.addButton("Theme · "+themes[themeIndex]){
            AlertDialog.Builder(this).setTitle("Theme").setSingleChoiceItems(themes,themeIndex){dialog,i->
                prefs.edit().putInt("theme",i).apply();dialog.dismiss();recreate()
            }.show()
        }
        val sizes=listOf(56,72,88)
        val names=arrayOf("Small","Medium","Large")
        fun sizeIndex()=sizes.indexOf(overlaySize(prefs.getInt("pet_size",88)))
        control.addButton("Size · "+names[sizeIndex()]){
            AlertDialog.Builder(this).setTitle("Widget size").setSingleChoiceItems(names,sizeIndex()){dialog,i->
                prefs.edit().putInt("pet_size",sizes[i]).apply();dialog.dismiss();render()
            }.show()
        }
        control.addView(Switch(this).apply{
            text="State symbols";setTextColor(ink);isChecked=prefs.getBoolean("signals",true)
            setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());prefs.edit().putBoolean("signals",on).apply()}
        })
        control.addText("!  Invitation     ?  Exploring     …  Thinking\nZ  Resting     +  Learning",13f,secondary)
        val settings=section(root);settings.addText("App activity",18f,ink,true)
        usageToggle=Switch(this).apply{text="Measure app time";setTextColor(ink)
            isChecked=DigiMemory.prefs(this@PhoneActivity).getBoolean("floating_usage",false)
            setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());
                DigiMemory.prefs(this@PhoneActivity).edit().putBoolean("floating_usage",on).apply()
                if(on&&!DigiUsage.allowed(this@PhoneActivity))openUsageSettings()
                refreshStatus()
            }}
        settings.addView(usageToggle)
        usageStatus=settings.addText("",13f,secondary)
        settings.addButton("Usage permission"){openUsageSettings()}
        settings.addButton("View today"){showUsage()}
        settings.addButton("Hide in apps"){
            val previous=prefs.getStringSet("hiddenApps",emptySet()).orEmpty()
            val names=(previous+DigiUsage.today(this).map{it.first}).distinct().sorted()
            if(names.isEmpty()){noticeResult("Enable app time and use the apps you want to select first.");return@addButton}
            val chosen=previous.toMutableSet()
            AlertDialog.Builder(this).setTitle("Hide while using")
                .setMultiChoiceItems(names.map{DigiUsage.label(this,it)}.toTypedArray(),BooleanArray(names.size){names[it] in previous}){_,i,on->
                    if(on)chosen.add(names[i])else chosen.remove(names[i])
                }.setPositiveButton("Save"){_,_->prefs.edit().putStringSet("hiddenApps",chosen).apply()}.setNegativeButton("Cancel",null).show()
        }
        settings.addButton("Clear app time"){AlertDialog.Builder(this).setTitle("Clear recorded time?")
            .setMessage("Identity and memories will be preserved.").setNegativeButton("Cancel",null)
            .setPositiveButton("Clear"){_,_->DigiUsage.clear(this);Toast.makeText(this,"History cleared",Toast.LENGTH_SHORT).show()}.show()}
        val id=section(root);id.addText("Identity",18f,ink,true)
        val profile=LocalBrain.store(this)
        id.addText("User · "+profile.text("user_name").ifBlank{"Not set"},14f,accent)
        id.addButton("Your name"){
            val input=EditText(this).apply{setSingleLine(true);hint="Name or nickname";filters=arrayOf(android.text.InputFilter.LengthFilter(48));setText(profile.text("user_name"))}
            AlertDialog.Builder(this).setTitle("What should I call you?").setView(input)
                .setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->
                    profile.put("user_name",input.text.toString().trim());render()
                }.show()
        }
        id.addButton("Companion name"){val e=EditText(this).apply{setSingleLine(true);setText(DigiMemory.identity(this@PhoneActivity).name)}
            AlertDialog.Builder(this).setTitle("Name").setView(e).setNegativeButton("Cancel",null)
                .setPositiveButton("Save"){_,_->DigiMemory.rename(this,e.text.toString());render()}.show()}
        id.addText("Local identity and memory backup",13f,secondary)
        id.addButton("Save memories"){
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{type="application/json";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,"Digi-memories.json")},71)
        }
        id.addButton("Restore memories"){
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="application/json";addCategory(Intent.CATEGORY_OPENABLE)},72)
        }
        id.addButton("Sprite credits"){val license=assets.open("digi/chromium-trex-LICENSE.txt").bufferedReader().use{it.readText()}
            AlertDialog.Builder(this).setTitle("Credits and license").setMessage(license).setPositiveButton("Close",null).show()}
    }
    private fun toggleOverlay(){
        if(FloatingDigiService.running){
            stopService(Intent(this,FloatingDigiService::class.java));handler.postDelayed({if(visible)refreshStatus()},300);return
        }
        if(!Settings.canDrawOverlays(this)){
            pendingPermission=true
            runCatching{startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))}
                .onFailure{pendingPermission=false;Toast.makeText(this,"Allow Digi to appear on top in Settings.",Toast.LENGTH_LONG).show()}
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
            else Toast.makeText(this,"Enable notifications to start Digi.",Toast.LENGTH_LONG).show()
        }
    }
    private fun launchDigi(){runCatching{startForegroundService(Intent(this,FloatingDigiService::class.java))}
        .onFailure{Toast.makeText(this,"Could not start Digi",Toast.LENGTH_LONG).show()}
        handler.postDelayed({if(visible)refreshStatus()},500)
    }
    private fun openUsageSettings(){runCatching{startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))}
        .onFailure{Toast.makeText(this,"Permission unavailable",Toast.LENGTH_SHORT).show()}}
    private fun formatTime(ms:Long):String{val m=ms/60000;return if(m>=60)"${m/60} h ${m%60} min" else if(m>0)"$m min" else "${ms/1000} s"}
    private fun showUsage(){
        if(!DigiUsage.optedIn(this)){Toast.makeText(this,"Enable tracking and grant permission first.",Toast.LENGTH_LONG).show();return}
        val rows=DigiUsage.today(this).take(30).joinToString("\n"){(pkg,time)->"${DigiUsage.label(this,pkg)} · ${formatTime(time)}"}.ifBlank{"No activity yet. Time is measured while Digi is active."}
        AlertDialog.Builder(this).setTitle("Today’s app time").setMessage(rows).setPositiveButton("Close",null).show()
    }
    private fun chat(){
        val handoff=DigiMemory.prefs(this).getString("handoff","").orEmpty()
        if(handoff.isNotBlank()){
            draft=listOf(draft,handoff).filter{it.isNotBlank()}.joinToString("\n")
            DigiMemory.prefs(this).edit().remove("handoff").apply()
        }
        currentChat=pageBox.addText("",13f,accent)
        if(!LocalBrain.hasModel(this))root.addButton("Set up model"){expanded.add("Model library");go(0)}
        root.addButton("Copy chat"){
            val chat=LocalBrain.store(this).rows("chat",24).joinToString("\n\n"){
                it.optString("role")+": "+it.optString("text")
            }
            if(chat.isNotBlank()){
                val clip=android.content.ClipData.newPlainText("Digi chat",chat)
                if(android.os.Build.VERSION.SDK_INT>=33)clip.description.extras=android.os.PersistableBundle().apply{
                    putBoolean("android.content.extra.IS_SENSITIVE",true)
                }
                (getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
            }
            android.widget.Toast.makeText(this,if(chat.isBlank())"Chat is empty" else "Chat copied",android.widget.Toast.LENGTH_SHORT).show()
        }
        val pref=LocalBrain.store(this)
        pageBox.addView(Switch(this).apply{text="Deep thinking";setTextColor(ink);isChecked=pref.flag("deep");setOnCheckedChangeListener{_,on->pref.flag("deep",on,true);Usage.hit(context,"Deep thinking")}})
        chatLog=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        root.addView(chatLog);lastChatSnapshot=""
        val bar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        val input=EditText(this).apply{
            hint="Message";setTextColor(ink);setHintTextColor(secondary);maxLines=4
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
        submitChat=button("Send",true){
            if(LocalBrain.isBusy()){LocalBrain.cancel();return@button}
            val text=draft.trim()
            if(text.isEmpty()){input.requestFocus();return@button}
            val accepted=LocalBrain.chat(this,text){reply->
                if(!isDestroyed){
                    if(reply.startsWith("Could not")){
                        if(draft.isBlank()){draft=text;if(tab==1)composer.setText(text)}
                        noticeResult(reply)
                    }
                    if(tab==1)populateChat()
                }
            }
            if(accepted){input.text.clear();populateChat()}
            else noticeResult(if(LocalBrain.hasModel(this))"Digi is busy" else "Install Gemma in System")
        }
        bar.addView(submitChat);pageBox.addView(bar)
        populateChat()
    }
    private fun populateChat(){
        if(!::chatLog.isInitialized)return
        val store=LocalBrain.store(this)
        val busy=LocalBrain.isBusy()
        ring?.apply{contentDescription="Working memory "+store.loadPercent()+" %";invalidate()}
        if(!busy)LocalBrain.readyAt=0
        currentChat.text=when{
            Lab.running.get()->"Lab running · "+Lab.count+"/"+Lab.total
            busy->formatTime(SystemClock.elapsedRealtime()-LocalBrain.since)+" · "+LocalBrain.status+".".repeat(1+((SystemClock.uptimeMillis()/400)%3).toInt())
            !LocalBrain.hasModel(this)->"Local commands available. Install Gemma to chat."
            LocalBrain.sleeping(this)->"Back after saving memories."

            else->"Hold a reply to rate or edit it."
        }
        submitChat.text=if(busy)"Cancel" else "Send"
        submitChat.isEnabled=true
        submitChat.alpha=if(submitChat.isEnabled)1f else .55f
        val rows=store.rows("chat",24)
        val live=if(busy&&!Lab.running.get())LocalBrain.pendingQuestion else ""
        val partial=if(live.isNotEmpty())LocalBrain.partial else ""
        val signature=live+partial+rows.joinToString("|"){it.toString()}
        if(signature==lastChatSnapshot&&chatLog.childCount>0)return
        val follow=lastChatSnapshot.isEmpty()||pageScroll.scrollY+pageScroll.height>=root.height-dp(90)
        lastChatSnapshot=signature;chatLog.removeAllViews()
        if(rows.isEmpty())chatLog.addText("Send a message to start.",14f,secondary)
        rows.forEachIndexed{i,j->
            val role=j.optString("role")
            val original=j.optString("text")
            val view=chatLog.addText((if(role=="Tú")"You" else role)+"\n"+original,14f,if(role=="Tú")ink else accent)
            val mine=role=="Tú"
            if(!mine&&i>0&&rows[i-1].optString("role")=="Tú"){
                val question=rows[i-1].optString("text")
                view.setOnLongClickListener{
                    Usage.hit(this,"Rate reply")
                    val field=EditText(this).apply{setText(original);maxLines=6;isSaveEnabled=false}
                    AlertDialog.Builder(this).setTitle("Preferred reply").setView(field)
                        .setMessage("Approve or edit the reply. This saves a private example without training the model.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Save"){_,_->
                            val preferred=field.text.toString().trim()
                            if(preferred.length !in 1..1200)noticeResult("Enter 1–1200 characters.")
                            else {store.preference(question,preferred,original);noticeResult("Preference saved")}
                        }.show()
                    true
                }
            }
            view.setPadding(dp(14),dp(10),dp(14),dp(12))
            view.background=surface(if(mine&&light)0xffd8f3e8.toInt() else if(mine)0xff263c39.toInt() else card,17)
            view.textSize=16f
            (view.layoutParams as LinearLayout.LayoutParams).apply{if(mine)leftMargin=dp(34) else rightMargin=dp(34)}
        }
        if(live.isNotBlank()){chatLog.addText("You\n"+live,16f,ink);if(partial.isNotBlank())chatLog.addText(idName()+"\n"+partial,16f,accent)}
        if(follow||live.isNotBlank()){val scroll=pageScroll;scroll.post{scroll.fullScroll(View.FOCUS_DOWN)}}
    }
    private fun noticeResult(error:String?){
        if(isDestroyed)return
        Toast.makeText(this,error?:"Done",Toast.LENGTH_LONG).show()
        if(tab==2)refreshBrain()
    }
    private lateinit var chart:ActivityChart
    private lateinit var habitat:Habitat
    private val modelUpdates=mutableListOf<()->Unit>()
    private fun library()=with(LibraryModels){
        modelUpdates.clear()
        val c=this@PhoneActivity
        val box=section(root)
        box.addText("Model library",19f,ink,true)
        box.addText("Gemma runs chat and tests. Qwen training is paused.",14f,secondary)
        box.addView(Switch(c).apply{
            text="Wi-Fi only";minHeight=dp(48);setTextColor(ink);isChecked=wifi(c)
            setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());
                prefs(c).edit().putBoolean("wifi",on).apply()
                for(t in all)if(t.running(c))t.schedule(c)
            }
        })
        box.addText("Turning this off allows mobile data.",12f,secondary)
        for((i,t) in all.withIndex()){
            if(i==2){
                if(t.running(c))t.pause(c)
                if(t.id(c)<=0)continue
            }
            box.addText(listOf("Gemma 4 E2B   /   Chat","Qwen3 0.6B   /   Paused","Qwen3 LoRA · Paused")[i],16f,ink,true)
            val detail=box.addText("",13f,secondary)
            val bar=ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal).apply{
                max=100;progressTintList=android.content.res.ColorStateList.valueOf(listOf(accent,0xff79a8ff.toInt(),0xffb59aff.toInt())[i])
            }
            box.addView(bar,LinearLayout.LayoutParams(-1,dp(10)).apply{bottomMargin=dp(8)})
            val act=button("Download",true){
                Usage.hit(c,"Model "+i+" gestionar")
                when{
                    t.id(c)>0->AlertDialog.Builder(c).setTitle("Cancel previous download?").setMessage("Android may remove partial data.").setNegativeButton("Back",null).setPositiveButton("Cancel download"){_,_->t.cancel(c)}.show()
                    t.running(c)->t.pause(c)
                    else->t.schedule(c)
                }
                refreshBrain()
            }
            val clear=button("Discard"){
                Usage.hit(c,"Model "+i+" descartar")
                AlertDialog.Builder(c).setTitle("Discard partial file?").setMessage("Download progress will be lost."+t.label+".").setNegativeButton("Back",null).setPositiveButton("Discard"){_,_->
                    if(!t.running(c)&&t.id(c)<=0){
                        if(t.file(c)?.delete()==true)t.note(c,"Not installed")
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
                    old->"Android · "+when(i){0->LocalBrain.downloadStatus;1->LocalBrain.qStatus;else->LocalBrain.trainStatus}
                    ready->if(i==0&&LocalBrain.loaded(c))"Loaded" else "Installed"
                    else->t.state(c)
                }
                detail.text=if(old)state else "$state  ·  $percent %\n${bytes/1000000} of ${t.size/1000000} MB"
                act.visibility=if(ready&&!old)View.GONE else View.VISIBLE
                act.text=when{old->"Cancel";t.running(c)->"Pause";bytes==t.size->"Verify";bytes>0->"Resume";else->"Download"}
                clear.visibility=if(!ready&&!old&&!t.running(c)&&bytes>0)View.VISIBLE else View.GONE
            }
        }
        box.addText("Gemma 4 E2B   /   Starter LoRA",16f,ink,true)
        box.addText("Optional untrained adapter for the external trainer. Not used by chat.",13f,secondary)
        val loraInfo=box.addText("",13f,secondary)
        val loraButton=box.addButton("Download Gemma LoRA"){
            if(GemmaAdapter.ready(c)){
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
                    type="application/octet-stream";addCategory(Intent.CATEGORY_OPENABLE)
                    putExtra(Intent.EXTRA_TITLE,GemmaAdapter.name)
                },83)
            }else GemmaAdapter.download(c,wifi(c))
        }
        modelUpdates.add{
            val saved=GemmaAdapter.ready(c)
            loraInfo.text="2,69 MB · "+if(saved)"Ready · untrained" else GemmaAdapter.status
            loraButton.isEnabled=!GemmaAdapter.downloading()
            loraButton.text=if(saved)"Save adapter" else "Download Gemma LoRA"
        }
        box.addButton("Save installed model"){
            val installed=all.filter{it.installed(c)}
            if(installed.isEmpty()){noticeResult("No installed models.");return@addButton}
            AlertDialog.Builder(c).setTitle("Save a copy").setItems(installed.map{it.label}.toTypedArray()){_,i->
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
                Usage.hit(context,"Context");val used=store.number("chat_tokens")
                val last=store.long("chat_compacted")
                val rest=store.long("rested_at")
                val detail=if(store.flag("chat_estimated"))"Estimated active context" else "Last measured usage"
                AlertDialog.Builder(this@PhoneActivity).setTitle("Working memory")
                    .setMessage("$detail\n$used of 2048 tokens\n\n256 tokens for replies and 128 in reserve. Z appears at 75%. At 95%, the conversation is summarized. Your visible history stays intact."+
                        (if(last>0)"\n\nLast summary · "+formatTime(System.currentTimeMillis()-last) else "")+
                        (if(rest>0)"\nLast rest · "+formatTime(System.currentTimeMillis()-rest) else ""))
                    .setPositiveButton("Close",null).show()
            }
        }
    }
    private var fieldStudy:FieldStudy?=null
    private fun exportJson(code:Int,file:String){
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{
            type="application/json";addCategory(Intent.CATEGORY_OPENABLE);putExtra(Intent.EXTRA_TITLE,file)
        },code)
    }
    private var pageStart=0L
    private fun finishPage(){
        if(pageStart>0L)Usage.hit(this,Usage.pages[tab],(SystemClock.elapsedRealtime()-pageStart).coerceAtLeast(1))
        pageStart=0
    }
    private fun enterPage(){
        impressions.clear()
        if(visible&&Usage.enabled(this)){
            pageStart=SystemClock.elapsedRealtime()
            Usage.hit(this,Usage.pages[tab])
        }
    }
    private val tracked=java.util.WeakHashMap<View,String>()
    private val impressions=mutableSetOf<String>()
    private fun sample(){
        if(!visible||!hasWindowFocus()||!Usage.enabled(this))return
        val rect=android.graphics.Rect()
        val ids=mutableSetOf<String>()
        for((view,id) in tracked)if(id !in impressions&&view.isShown&&view.isEnabled&&view.height>0&&view.getGlobalVisibleRect(rect)&&rect.height()*2>=view.height)ids.add(id)
        Usage.visible(this,tab,ids);impressions.addAll(ids)
    }
    private var downX=0f
    private var downY=0f
    private var tap=false
    override fun dispatchTouchEvent(e:android.view.MotionEvent):Boolean{
        val x=e.x;val y=e.y
        when(e.actionMasked){
            0->{downX=x;downY=y;tap=visible&&Usage.enabled(this)&&hasWindowFocus()}
            2->if(kotlin.math.abs(x-downX)+kotlin.math.abs(y-downY)>android.view.ViewConfiguration.get(this).scaledTouchSlop)tap=false
            1->if(tap&&e.eventTime-e.downTime<650&&::pageBox.isInitialized){
                val location=IntArray(2);pageBox.getLocationInWindow(location)
                val px=x-location[0];val py=y-location[1]
                val input=android.graphics.Rect()
                if(px>=0&&py>=0&&px<pageBox.width&&py<pageBox.height&&
                    !(tab==1&&::composer.isInitialized&&composer.getGlobalVisibleRect(input)&&input.contains(e.rawX.toInt(),e.rawY.toInt())))
                    Usage.tap(this,tab,(py*4/pageBox.height).toInt()*3+(px*3/pageBox.width).toInt())
                tap=false
            }
            else->tap=false
        }
        return super.dispatchTouchEvent(e)
    }
    private fun showText(title:String,msg:String){AlertDialog.Builder(this).setTitle(title).setMessage(msg.ifBlank{"Nothing here yet."}).setPositiveButton("Close",null).show()}
    private fun controls(){
        val box=section(root)
        box.addText("Usage report",18f,ink,true)
        box.addText("Last 30 days on this device. Counts visits, controls, widget gestures and tap zones. No screenshots, typing or other apps. Separate from memory. Publishing creates a public GitHub issue.",13f,secondary)
        box.addView(Switch(this).apply{
            text="Record locally";setTextColor(ink);isChecked=Usage.enabled(context)
            setOnCheckedChangeListener{_,on->finishPage();Usage.enable(context,on);enterPage()}
        })
        box.addButton("Review usage"){showText("Usage",Usage.report(this).body)}
        box.addButton("Publish usage"){LabShare.preview(this,Usage.report(this))}
        box.addButton("Clear counters"){
            AlertDialog.Builder(this).setMessage("Erase local interface statistics?").setNegativeButton("Cancel",null)
                .setPositiveButton("Clear"){_,_->finishPage();Usage.clear(this);enterPage()}.show()
        }
        fold(box)
    }
    private fun laboratory(){
        val cards=mutableListOf<Pair<Button,TextView>>()
        val stamps=LongArray(3){-1L}
        val sessions=arrayOfNulls<org.json.JSONObject>(3)
        val descriptions=listOf(
            "15–20 min target. Keep this screen open for GPU and CPU. Switch off when prompted. After 6 minutes off, toggle the screen during the final 3 minutes. Watch the notification.",
            "Six five-turn conversations. Includes corrections, follow-up questions and imperfect English.",
            "30 simulated days. Compare keyword retrieval and ranked memories, corrections and promises.")
        for((id,name) in Run85.names.withIndex()){
            val box=section(root)
            box.addText(name,19f,ink,true);box.addText(descriptions[id],14f,secondary)
            val result=box.addText("",14f,accent)
            fun startLab(resume:Boolean){
                if(!LocalBrain.ready85(this)){noticeResult("Install Gemma 4 E2B from System first.");return}
                if(LocalBrain.isBusy()||Lab.running.get())return
                runCatching{startForegroundService(Intent(this,LabService::class.java).putExtra("module",id).putExtra("resume",resume))}
                    .onFailure{noticeResult("Unable to start the lab.")}
            }
            val action=box.addButton("Start "+name,true){
                val old=Run85.current(this,id)
                if(old==null)startLab(false)
                else AlertDialog.Builder(this).setTitle(name).setMessage("A new run replaces only this module. Export first to keep it.")
                    .setNegativeButton("Cancel",null).setNeutralButton("New run"){_,_->startLab(false)}
                    .apply{if(old.optString("state")!="complete")setPositiveButton("Continue"){_,_->startLab(true)}}.show()
            }
            cards.add(action to result)
        }
        val box=section(root)
        val stop=box.addButton("Cancel"){if(Lab.running.get()){Lab.cancel=true;LocalBrain.cancel()}}
        box.addText("Share the latest runs together. Includes synthetic prompts, replies and device measurements. No personal chat or interface history.",13f,secondary)
        val publish=box.addButton("Publish to GitHub"){
            Thread{
                val report=runCatching{Run85.report(this)}.getOrNull()
                runOnUiThread{if(!isDestroyed){if(report==null)noticeResult("No results yet") else LabShare.preview(this,report)}}
            }.start()
        }
        val local=box.addButton("Save JSON"){exportJson(76,"Digi-0.8.8.json")}
        box.addButton("GitHub settings"){LabShare.configure(this)}
        labRefresh={
            val running=Lab.running.get()
            box.keepScreenOn=running&&Lab.keepScreen
            var any=false
            cards.forEachIndexed{id,(action,result)->
                val live=running&&Lab.module==id
                val stamp=if(live)-1L else Run85.stamp(this,id)
                if(stamps[id]!=stamp){
                    stamps[id]=stamp
                    sessions[id]=if(live)null else Run85.current(this,id)?.apply{remove("rows")}
                }
                val session=sessions[id]
                if(session!=null)any=true
                action.isEnabled=!running&&!LocalBrain.isBusy()
                action.alpha=if(action.isEnabled)1f else .45f
                result.text=when{
                    live->(Lab.count+1).coerceAtMost(Lab.total).toString()+"/"+Lab.total+" · "+Lab.label
                    session==null->"Ready"
                    else->session.optInt("next").toString()+"/"+Run85.total(id)+" · "+(if(session.optString("state")=="complete")"Complete" else "Partial")+" "+session.optString("reason")
                }
            }
            stop.visibility=if(running)View.VISIBLE else View.GONE
            local.isEnabled=any&&!running;publish.isEnabled=local.isEnabled
        }
        labRefresh?.invoke()
    }
    private fun inspect(s:BrainStore){
        val query=EditText(this).apply{hint="Search memories";isSingleLine=true}
        val list=ListView(this)
        val column=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;addView(query);addView(list)}
        val dialog=AlertDialog.Builder(this).setTitle("Memory inspector").setView(column).setPositiveButton("Close",null).create()
        var found=listOf<String>()
        fun search(){
            found=s.inspection().filter{Guide.norm(it).contains(Guide.norm(query.text.toString()))}
            list.adapter=ArrayAdapter(this,android.R.layout.simple_list_item_1,found.map{if(s.stats(it).optBoolean("pin"))"★ $it" else it})
            dialog.setTitle("Memories · "+found.size)
        }
        query.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(v:CharSequence?,a:Int,b:Int,d:Int){}
            override fun onTextChanged(v:CharSequence?,a:Int,b:Int,d:Int){}
            override fun afterTextChanged(v:android.text.Editable?){search()}
        })
        list.setOnItemClickListener{_,_,i,_->
            val value=found[i];val meta=s.stats(value)
            fun date(key:String)=meta.optLong(key).takeIf{it>0}?.let{DateFormat.getDateInstance(DateFormat.MEDIUM,java.util.Locale.ENGLISH).format(Date(it))}?:"—"
            val pin=meta.optBoolean("pin")
            fun modify(next:String?,important:Boolean,action:String){
                if(LocalBrain.isBusy()){noticeResult("Wait for the current task.");return}
                runCatching{s.revise(value,next,important)}.onFailure{noticeResult(it.message)}.onSuccess{Usage.hit(this,action);search()}
            }
            AlertDialog.Builder(this).setTitle(if(pin)"★ Pinned" else "Memory")
                .setMessage("$value\n\nSource · "+meta.optString("source","Previous version")+"\nFirst seen · "+date("first")+"\nDistinct days · "+meta.optInt("days")+"\nRecalled · "+meta.optInt("uses")+" times\nLast recalled · "+date("recalled")+"\n\nEditing or deleting clears active context. Visible chat history stays intact.")
                .setPositiveButton(if(pin)"Unpin" else "Pin"){_,_->modify(value,!pin,"Pin memory")}
                .setNeutralButton("Edit"){_,_->val field=EditText(this).apply{setText(value)}
                    AlertDialog.Builder(this).setTitle("Edit memory").setView(field).setNegativeButton("Cancel",null)
                        .setPositiveButton("Save"){_,_->modify(field.text.toString().trim(),pin,"Edit memory")}.show()}
                .setNegativeButton("Delete"){_,_->AlertDialog.Builder(this).setMessage("Delete this memory?").setNegativeButton("Cancel",null)
                    .setPositiveButton("Delete"){_,_->modify(null,false,"Delete memory")}.show()}.show()
        }
        search();dialog.show()
    }
    private fun agentPanel(store:BrainStore){
        val hub=AgentHub(this,store)
        val box=section(root)
        box.addText(idName(),21f,ink,true)
        box.addText(hub.life(),14f,secondary)
        box.addText(hub.feel(),14f,secondary)
        box.addButton("Memory inspector",true){inspect(store)}
        box.addButton("Last sleep"){showText("Consolidated memories",store.text("last_sleep"))}
        val commands=section(root)
        commands.addText("Notes and actions",18f,ink,true)
        commands.addText("Try “Move left”, “Make yourself bigger”, “Pause greetings for 2 hours”, “Save note radio: buy cable”, “Read note radio” or “When I say beacon, reply sky”.",14f,secondary)
        commands.addButton("Promises"){showText("Promises",Commitments.command(store,"my promises").orEmpty())}
        commands.addButton("History"){showText("History",hub.history())}
        commands.addButton("Undo"){noticeResult(runCatching{hub.change(Action("undo"))}.getOrElse{it.message?:"Unavailable"})}
        fold(commands)
        val choices=section(root)
        choices.addText("Chat preferences",18f,ink,true)
        choices.addText("Hold a reply to save a preferred version. Training is paused. Preferences stay on this device.",13f,secondary)
        choices.addButton("Preferences"){showText("Preferences",store.rows("preferences",100).joinToString("\n\n"){it.optString("q")+"\n"+it.optString("a")})}
        choices.addButton("Export preferences"){exportJson(78,"preferences.json")}
        choices.addButton("Clear preferences"){AlertDialog.Builder(this).setMessage("Delete saved preferences?").setNegativeButton("Cancel",null).setPositiveButton("Clear"){_,_->store.put("preferences","[]")}.show()}
        fold(choices)
    }
    private var refreshPower:(()->Unit)?=null
    private fun performance(s:BrainStore){
        val box=section(root)
        box.addText("Performance",18f,ink,true)
        val device=if(Build.MODEL.uppercase().contains("X6853"))"Note 40 · Helio G99 Ultimate · Mali-G57 MC2" else Build.MODEL
        box.addText(device,14f,secondary)
        val live=box.addText("Reading device stats…",14f,ink)
        box.addText("CPU per core may exceed 100%. Current and temperature refer to the phone battery.",13f,secondary)
        val report=box.addText("",14f,ink)
        box.addText("GPU is preferred on the Note 40. CPU is available as a fallback.",13f,secondary)
        fold(box,true)
        val meter=PowerPanel()
        val reading=java.util.concurrent.atomic.AtomicBoolean(false)
        refreshPower={
            val engine=if(s.flag("gpu"))"GPU" else "CPU"
            report.text="Chat · $engine · 2048 tokens\nDeep thinking reserves up to 512 reasoning tokens."
            if(live.isShown&&reading.compareAndSet(false,true)){
                android.os.AsyncTask.THREAD_POOL_EXECUTOR.execute{
                    val sample=runCatching{meter.read(applicationContext)}.getOrDefault("Readings unavailable")
                    reading.set(false)
                    handler.post{if(live.isAttachedToWindow)live.text=sample}
                }
            }
        }
    }
    private fun brain(){
        val store=LocalBrain.store(this)
        agentPanel(store)
        val model=section(root);model.addText("Local model",21f,ink,true)
        brainStatus=model.addText("",14f,secondary)
        model.addText("Only import if you have a compatible .litertlm file. The built-in download is sufficient.",13f,secondary)
        model.addButton("Import model"){if(LocalBrain.isBusy()){Toast.makeText(this,"Model busy",Toast.LENGTH_SHORT).show();return@addButton}
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE)},62)}
        model.addButton("Choose engine"){
            AlertDialog.Builder(this).setTitle("Inference engine").setItems(arrayOf("CPU","GPU")){_,i->
                if(!LocalBrain.changeBackend(this,i==1))noticeResult("Model busy") else refreshBrain()
            }.show()
        }
        model.addButton("Stop initiative"){LocalBrain.enable(this,false);render()}
        val instincts=section(root);instincts.addText("Instincts",18f,ink,true)
        val auto=Switch(this).apply{text="Autonomous initiative";setTextColor(ink);isChecked=store.flag("enabled");setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());LocalBrain.enable(this@PhoneActivity,on)}}
        instincts.addView(auto)
        val bgMode=Switch(this).apply{text="Screen-off rest";setTextColor(ink);isChecked=store.flag("background",true)
            setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());store.flag("background",on,true);refreshBrain()}}
        instincts.addView(bgMode)
        instincts.addText("Allow rest while the screen is off. New greetings wait until you return.",13f,secondary)
        instincts.addButton("Start background service"){
            store.flag("background",true,true);LocalBrain.enable(this,true);bgMode.isChecked=true;auto.isChecked=true
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),51)
            else launchDigi()
        }
        instincts.addButton("Stop service"){stopService(Intent(this,FloatingDigiService::class.java));LocalBrain.enable(this,false);render()}
        instincts.addText("With initiative enabled, Digi checks its needs every few minutes.",13f,secondary)
        val soc=Switch(this).apply{text="Social invitations";setTextColor(ink);isChecked=store.flag("social");setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());LocalBrain.social(this@PhoneActivity,on)}}
        instincts.addView(soc)
        instincts.addText("Greetings adapt to your response patterns in four-hour periods. Ignored invitations increase the wait.",13f,secondary)
        instincts.addText("Growth is paused at 50%. Sleep saves memories and clears active context.",13f,secondary)
        instincts.addButton("Run one cycle"){
            val r=DeviceResources.read(this)
            if(!LocalBrain.tick(this,true,r.battery,r.charging,force=true))Toast.makeText(this,"Enable initiative or wait for the current task.",Toast.LENGTH_LONG).show()
        }
        instincts.addButton("Sleep now"){if(!LocalBrain.manualSleep(this,::noticeResult))Toast.makeText(this,"Model busy",Toast.LENGTH_SHORT).show()}
        val social=section(root);social.addText("Social",18f,ink,true)
        brainInvite=social.addText("",14f,secondary)
        social.addButton("Accept"){if(LocalBrain.resolveInvitation(this,true)){go(1)}else Toast.makeText(this,"No invitation or model busy",Toast.LENGTH_SHORT).show()}
        social.addButton("Later"){if(LocalBrain.resolveInvitation(this,false))refreshBrain()}
        fold(model,!LocalBrain.hasModel(this)||LocalBrain.downloading(this))
        fold(instincts)
        fold(social,store.text("invite").isNotBlank())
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
                        else if(requestCode==76)stream.write(Run85.export(this).toString(2).toByteArray())
                        else if(requestCode==78)stream.write(LocalBrain.store(this).text("preferences","[]").toByteArray())
                        else stream.write(Social.snapshot(LocalBrain.store(this),LocalBrain.needs(this).social,true).toString(2).toByteArray())
                    }
                }
                runOnUiThread{Toast.makeText(this,if(result.isSuccess)"Report saved" else "Could not save report",Toast.LENGTH_LONG).show()}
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
                runOnUiThread{noticeResult(if(result.isSuccess)"Adapter exported" else "Export failed")}
            }.start()
        }
        if(requestCode in 80..82&&resultCode==RESULT_OK)data?.data?.let{uri->
            val model=LibraryModels.all[requestCode-80]
            Toast.makeText(this,"Exporting. Keep Digi open.",Toast.LENGTH_LONG).show()
            Thread{
                val result=runCatching{
                    requireNotNull(model.externalModel(applicationContext)).inputStream().use{src->
                        requireNotNull(contentResolver.openOutputStream(uri,"wt")).use{out->check(src.copyTo(out,262144)==model.size)}
                    }
                }
                runOnUiThread{noticeResult(if(result.isSuccess)"Model exported" else "Export interrupted. Delete the incomplete file.")}
            }.start()
        }
        if(requestCode in 71..72&&resultCode==RESULT_OK)data?.data?.let{uri->
            Thread{
                try{
                    if(requestCode==71){
                        Archive.save(applicationContext,uri)
                        runOnUiThread{noticeResult("Copy saved")}
                    }else{
                        val backup=Archive.read(applicationContext,uri)
                        runOnUiThread{
                            if(!isDestroyed&&!isFinishing){
                                fun restore(identity:Boolean){
                                    if(LocalBrain.isBusy()||FloatingDigiService.running){noticeResult("Stop Digi and wait for the current task first.");return}
                                    runCatching{Archive.merge(this,backup,identity)}.onSuccess{render();noticeResult("Memories restored")}.onFailure{noticeResult("Restore failed")}
                                }
                                AlertDialog.Builder(this).setTitle("Backup of "+backup.getString("name")).setMessage("Merge memories and recent events. Restoring identity replaces the current name, ID and birth date.")
                                    .setPositiveButton("Memories only"){_,_->restore(false)}.setNeutralButton("Include identity"){_,_->restore(true)}.setNegativeButton("Cancel",null).show()
                            }
                        }
                    }
                }catch(e:Exception){runOnUiThread{noticeResult("Could not read or save the file.")}}
            }.start()
        }
        if(requestCode==62&&resultCode==RESULT_OK)data?.data?.let{uri->
            if(!LocalBrain.import(this,uri,::noticeResult))Toast.makeText(this,"Model busy",Toast.LENGTH_SHORT).show()
        }
    }
    private fun refreshBrain(){
        if(!::brainStatus.isInitialized)return

        val s=LocalBrain.store(this)
        brainStatus.text=if(LocalBrain.hasModel(this)){
            val current=LocalBrain.modelLabel(this).substringBefore(" · ")
            "$current · "+(LocalBrain.modelSize(this)/1_000_000)+" MB\n"+if(LocalBrain.isBusy())LocalBrain.status else "Ready for offline chat."
        }else LocalBrain.downloadStatus.ifBlank{"Download Gemma from System."}
        brainInvite.text=s.text("invite").ifBlank{"No pending invitation."}
    }
    private fun idName()=DigiMemory.identity(this).name
    private fun diagnostic(){
        val overview=section(root)
        overview.background=surface(if(light)card else 0xff12171e.toInt(),20,if(light)0xffdbe3e8.toInt() else 0xff2b353d.toInt())
        habitat=Habitat(this).apply{
            contentDescription="Open chat"
            setOnClickListener{Usage.hit(context,"Status");if(LocalBrain.hasModel(this@PhoneActivity))go(1) else {expanded.add("Model library");go(0)}}
        }
        overview.addView(habitat,LinearLayout.LayoutParams(-1,dp(122)).apply{bottomMargin=dp(14)})
        summary=overview.addText("",19f,accent,true)
        meters(overview)
        activityLine=overview.addText("",13f,secondary)
        contextLine=overview.addText("",14f,secondary)
        contextAction=button("Chat shortcut",true){
            val store=LocalBrain.store(this)
            when{
                !LocalBrain.hasModel(this)->{expanded.add("Model library");offsets[0]=0;go(0)}
                store.text("invite").isNotBlank()->{
                    if(LocalBrain.resolveInvitation(this,true))go(1) else noticeResult("Digi is busy")
                }
                else->go(1)
            }
        }
        overview.addView(contextAction,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
        petAction=button("Toggle widget"){toggleOverlay()}
        sleepAction=button("Sleep"){
            if(!LocalBrain.manualSleep(this,::noticeResult))noticeResult("Digi is busy")
            refreshStatus()
        }
        pair(overview,petAction,sleepAction)
        updateStatus=overview.addText("",13f,secondary)
        AppUpdates.checkLatest(applicationContext)
        overview.addText("Tap to pet · Double-tap to chat · Hold to change pose. Drag to move.",13f,secondary)
        val pref=LocalBrain.store(this)
        overview.addView(Switch(this).apply{
            text="Greetings";setTextColor(ink);minHeight=dp(48)
            isChecked=pref.flag("enabled")&&pref.flag("social")
            setOnCheckedChangeListener{_,on->Usage.hit(context,text.toString());
                if(on)LocalBrain.enable(this@PhoneActivity,true)
                LocalBrain.social(this@PhoneActivity,on);refreshStatus()
            }
        })
        overview.addText("Enables initiative too. Show the widget and install Gemma to receive greetings.",12f,secondary)
        val events=section(root);events.addText("Last 7 days",17f,ink,true)
        chart=ActivityChart(this)
        events.addView(chart,LinearLayout.LayoutParams(-1,dp(104)))
        val legend=LinearLayout(this)
        for((title,tint) in listOf("Growth" to 0xff79a8ff,"Social" to 0xff79e2b3,"Rest" to 0xffb59aff,"Other" to 0xffaebbc9)){
            legend.addView(label(title,12f,if(light)when(title){"Growth"->0xff204e9f.toInt();"Social"->accent;"Rest"->0xff6536ab.toInt();else->secondary}else tint.toInt()).apply{gravity=Gravity.CENTER},LinearLayout.LayoutParams(0,dp(36),1f))
        }
        events.addView(legend)
        events.addText("Based on the last 64 events",12f,secondary)
        events.addText("Life so far",17f,ink,true)
        recent=events.addText("",14f,secondary)
        val s=section(root);s.addText("Device",18f,ink,true)
        diagnostics=s.addText("",14f,secondary)
        fold(s)
    }
    private fun refreshStatus(){
        updateButton?.let{ it.text=AppUpdates.button();it.isEnabled=AppUpdates.enabled() }
        updateStatus?.let{it.text=AppUpdates.status;it.visibility=if(it.text.isBlank())View.GONE else View.VISIBLE}
        LocalBrain.refreshDownload(this)
        val state=LocalBrain.presence(this)
        subtitle.text=state.title+"   ·   v"+subtitle.tag
        when(tab){
            4->labRefresh?.invoke()
            0->{refreshPower?.invoke();modelUpdates.forEach{it()};if(!::status.isInitialized)return
                status.text=if(FloatingDigiService.running)"Widget active" else "Stopped"
                start.text=if(FloatingDigiService.running)"Stop Digi" else if(!Settings.canDrawOverlays(this))"Allow overlay" else "Start Digi"
                usageStatus.text=when{DigiUsage.optedIn(this)->"Active · last 30 days";!DigiUsage.allowed(this)->"Permission missing";else->"Off"}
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
                    asleep->"Resting"
                    invite.isNotBlank()&&has->"Let’s talk"
                    floating->idName()+" on screen"
                    else->"Home · "+idName()
                }
                val body=if(floating)bodyLabel(FloatingDigiService.bodyState) else if(active)"Background only" else "Hidden"
                val r=DeviceResources.read(this)
                val low=r.battery?.let{it<=15&&r.charging!=true}==true
                val needs=LocalBrain.needs(this,low)
                val levels=listOf(needs.social,needs.exploration,needs.rest)
                for((i,meter) in needMeters.withIndex()){
                    meter.first.progress=levels[i];meter.second.text=levels[i].toString()+" %"
                }
                val quiet=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) in 0..5||low
                val chatAllowed=System.currentTimeMillis()>=brain.long("quiet_until")&&has&&brain.flag("social")&&invite.isBlank()&&!quiet&&Social.allowed(brain,System.currentTimeMillis())
                val exploreAllowed=false
                forecast.text=when{
                    asleep->"Resting · activity reduced"
                    busy->"Running · "+LocalBrain.phase
                    !brain.flag("enabled")->"Enable initiative in Mind → Instincts"
                    !active->"Show the widget to start"
                    invite.isNotBlank()->"Ready to chat"
                    else->when(needs.choose(chatAllowed,exploreAllowed,true)){
                        Instinct.CONSERVACION->"Next · sleep"
                        Instinct.SOCIABILIDAD->"Next · chat"
                        Instinct.EXPLORACION->"Next · explore"
                        null->if(quiet)"Quiet hours or low battery" else "Idle"
                    }
                }
                activityLine.text=body+"   ·   "+brain.rows("autobiography",256).size+" recuerdos   ·   "+brain.working().size+" mensajes activos"
                contextLine.text=when{
                    busy->LocalBrain.status
                    !has->with(LibraryModels){if(ModelDownload.running(this@PhoneActivity))"Gemma · "+TransferRules.percent(ModelDownload.bytes(this@PhoneActivity),ModelDownload.size)+" % · "+ModelDownload.state(this@PhoneActivity) else LocalBrain.downloadStatus.ifBlank{"Install Gemma in System to chat."}}
                    invite.isNotBlank()->invite
                    asleep->"Waking up after saving memories."
                    else->"Tap the landscape to chat."
                }
                contextAction.text=when{!has->"Set up model";invite.isNotBlank()->"Accept";else->"Open chat"}
                petAction.text=if(active)"Stop Digi" else "Show widget"
                sleepAction.isEnabled=!LocalBrain.isBusy()
                sleepAction.text=if(asleep)"Saving…" else "Sleep"
                recent.text=AgentHub(this,brain).life()
                diagnostics.text="Battery · "+(r.battery?:"—")+" %\nAvailable RAM · "+r.ramAvailable/1048576+" MB\nFree storage · "+r.diskAvailable/1048576+" MB"
            }
        }
    }
}
