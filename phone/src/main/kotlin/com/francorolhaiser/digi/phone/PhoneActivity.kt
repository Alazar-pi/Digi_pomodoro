package com.francorolhaiser.digi.phone

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.View
import android.widget.*
import com.francorolhaiser.digi.core.*
import com.francorolhaiser.digi.core.Activity as RestActivity
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.ceil

/** Native, phone-first interface. All scores and findings come from durable local records. */
class PhoneActivity:Activity(){
    private val bg=0xff0c1514.toInt();private val panel=0xff162321.toInt()
    private val border=0xff30443f.toInt();private val ivory=0xfff4efdf.toInt();private val muted=0xffa4b6ac.toInt()
    private val palette=intArrayOf(0xffb4d3ab.toInt(),0xffb7b8d5.toInt(),0xffe5dfbe.toInt(),0xff91c2c3.toInt(),0xffd2b98b.toInt(),0xffdca7a0.toInt())
    private val prefs get()=PhoneEngine.prefs(this)
    private val accent get()=palette[prefs.getInt("accent",0).coerceIn(palette.indices)]
    private val reduced get()=!prefs.getBoolean("animation",true)
    private lateinit var state:State
    private lateinit var feedback:PhoneFeedback
    private lateinit var body:LinearLayout
    private var page=0;private var period=0
    private var showingDiary=false
    private var foreground=false;private var destroyed=false
    private val handler=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private var records:List<Record> = emptyList()
    private var pool:List<SpokenFinding> = emptyList()
    private var diary:List<PhoneHistoryStore.DiaryEntry> = emptyList()
    private var dataReady=false;private var dataError=false
    private var refreshing=false;private var refreshAgain=false;private var analyzedDate:LocalDate?=null
    private val habitat by lazy { TerrariumWorld(startingCollected=prefs.getLong("terrarium_crystals",0L),onCollect={prefs.edit().putLong("terrarium_crystals",it).apply()}) }
    private var timer:TextView?=null;private var progress:ProgressBar?=null;private var sprite:PhoneSprite?=null
    private var message:TextView?=null;private var summary:TextView?=null
    private var reaction:SpriteAnimation?=null;private var reactionUntil=0L
    private var comment:String?=null;private var commentStart=0L;private var commentFinished=0L
    private var lastApiReminder=false
    private var scroll:ScrollView?=null
    private var homeDock:LinearLayout?=null
    private val ticker=object:Runnable{
        override fun run(){
            if(!foreground||destroyed)return
            try{
                val before=state
                state=PhoneEngine.dispatch(this@PhoneActivity,Action.Refresh)
                if(before.stage!=state.stage){stageChanged(before);render()}
                else if(before.revision!=state.revision&&before.records!=state.records)refreshData()
                updateDynamic()
                if(analyzedDate!=LocalDate.now())refreshData()
            }catch(e:Exception){showError()}
            if(foreground)handler.postDelayed(this,if(comment!=null&&commentFinished==0L)70 else 500)
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        window.statusBarColor=bg;window.navigationBarColor=bg
        window.decorView.systemUiVisibility=0
        feedback=PhoneFeedback(this)
        try{state=PhoneEngine.dispatch(this,Action.Refresh,reschedule=true)}catch(e:Exception){showError();return}
        page=savedInstanceState?.getInt("page",0)?:0
        if(evaluating())page=0
        render();refreshData()
    }
    override fun onResume(){
        super.onResume();foreground=true;PhoneEngine.visible=true
        if(!::state.isInitialized)return
        try{val before=state;state=PhoneEngine.dispatch(this,Action.Refresh,reschedule=true);if(before.stage!=state.stage)stageChanged(before);render();refreshData()}
        catch(e:Exception){showError()}
        handler.removeCallbacks(ticker);handler.post(ticker)
    }
    override fun onPause(){foreground=false;PhoneEngine.visible=false;handler.removeCallbacks(ticker);super.onPause()}
    override fun onDestroy(){destroyed=true;handler.removeCallbacksAndMessages(null);worker.shutdown();if(::feedback.isInitialized)feedback.release();super.onDestroy()}
    override fun onSaveInstanceState(outState:Bundle){outState.putInt("page",page);super.onSaveInstanceState(outState)}
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);if(::state.isInitialized){page=0;showingDiary=false;state=PhoneEngine.dispatch(this,Action.Refresh,reschedule=true);render()}}
    private fun showError(){
        if(!foreground&&::state.isInitialized)return
        foreground=false;PhoneEngine.visible=false;handler.removeCallbacks(ticker)
        val v=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(24),dp(32),dp(24),dp(32));setBackgroundColor(bg)}
        v.addView(label("No se pudo leer o guardar el temporizador.",20f,ivory,true))
        v.addView(label("Tus datos no se borraron. Cierra y abre Digi para volver a intentar.",14f,muted))
        v.addView(button("Volver a intentar"){recreate()})
        setContentView(v)
    }
    private fun dp(x:Int)=(x*resources.displayMetrics.density+.5f).toInt()
    private fun label(s:String,size:Float,color:Int=ivory,bold:Boolean=false)=TextView(this).apply{
        text=s;textSize=size;setTextColor(color);includeFontPadding=false
        typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)
        setLineSpacing(dp(2).toFloat(),1f)
    }
    private fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun shape(fill:Int,stroke:Int=Color.TRANSPARENT,radius:Int=13)=GradientDrawable().apply{setColor(fill);cornerRadius=dp(radius).toFloat();setStroke(dp(1),stroke)}
    private fun touch(fill:Int,stroke:Int=Color.TRANSPARENT,radius:Int=13)=RippleDrawable(ColorStateList.valueOf(0x32ffffff),shape(fill,stroke,radius),null)
    private fun bind(v:View,enabled:Boolean=true,action:()->Unit){
        v.isEnabled=enabled
        v.isSoundEffectsEnabled=false;v.isHapticFeedbackEnabled=false
        v.setOnClickListener{if(enabled){feedback.click();action()}}
    }
    private fun button(s:String,primary:Boolean=false,selected:Boolean=false,enabled:Boolean=true,action:()->Unit)=TextView(this).apply{
        text=s;textSize=if(primary)15f else 13f;gravity=Gravity.CENTER
        setTextColor(if(primary||selected)0xff14241d.toInt() else if(enabled)ivory else muted)
        typeface=Typeface.create("sans-serif",Typeface.BOLD);includeFontPadding=false
        setPadding(dp(9),dp(8),dp(9),dp(8));minHeight=dp(45)
        background=touch(if(primary||selected)accent else panel,if(primary||selected)Color.TRANSPARENT else border,12)
        isClickable=true;isFocusable=true
        accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.Button"}}
        bind(this,enabled,action)
        if(!enabled)alpha=.48f
    }
    private fun add(parent:LinearLayout,v:View,top:Int=0,height:Int=-2){
        parent.addView(v,LinearLayout.LayoutParams(-1,if(height<0)height else dp(height)).apply{topMargin=dp(top)})
    }
    private fun equal(parent:LinearLayout,v:View,margin:Int=4,height:Int=-2){
        parent.addView(v,LinearLayout.LayoutParams(0,if(height<0)height else dp(height),1f).apply{marginEnd=dp(margin)})
    }
    private fun card(parent:LinearLayout=body,top:Int=12):LinearLayout=column().apply{
        background=shape(panel,border,18);setPadding(dp(15),dp(15),dp(15),dp(15));add(parent,this,top)
    }
    private fun flexibleLine(parent:LinearLayout,left:String,right:String,top:Int=0){
        val r=row();r.addView(label(left,12f,muted),LinearLayout.LayoutParams(0,-2,1f));r.addView(label(right,12f,accent,true));add(parent,r,top)
    }
    private fun header(title:String,right:String=""){
        val r=row();val mark=label("◇",25f,accent,true).apply{gravity=Gravity.CENTER}
        r.addView(mark,LinearLayout.LayoutParams(dp(30),dp(34)))
        val t=label(title,23f,ivory,true);r.addView(t,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(7)})
        if(right.isNotEmpty())r.addView(label(right,11f,muted))
        add(body,r,0)
    }
    private fun render(){
        if(!::state.isInitialized||destroyed)return
        timer=null;progress=null;sprite=null;message=null;summary=null
        val root=column().apply{setBackgroundColor(bg)}
        val width=(resources.displayMetrics.widthPixels/resources.displayMetrics.density).toInt()
        val horizontal=if(width>560)(width-500)/2 else if(page==0)10 else 20
        val viewport=ScrollView(this).apply{isFillViewport=false;isVerticalScrollBarEnabled=false;setClipToPadding(false)}
        scroll=viewport
        body=column().apply{setPadding(dp(horizontal),dp(15),dp(horizontal),dp(22))}
        viewport.addView(body,FrameLayout.LayoutParams(-1,-2));root.addView(viewport,LinearLayout.LayoutParams(-1,0,1f))
        homeDock=if(page==0&&!evaluating())column().apply{setPadding(dp(horizontal),0,dp(horizontal),dp(4));setBackgroundColor(bg)} else null
        when(page){0->renderHome();1->if(showingDiary)renderDiary() else renderStats();else->renderSettings()}
        homeDock?.takeIf{it.childCount>0}?.let{root.addView(it,LinearLayout.LayoutParams(-1,-2))}
        val nav=row().apply{setPadding(dp(horizontal),dp(6),dp(horizontal),dp(5));background=shape(bg,border,0)}
        listOf("◇" to "Digi","▥" to "Registro","⚙" to "Ajustes").forEachIndexed{i,(icon,name)->
            val item=column().apply{gravity=Gravity.CENTER;minimumHeight=dp(53);background=touch(bg)}
            add(item,label(icon,21f,if(page==i)accent else muted).apply{gravity=Gravity.CENTER})
            add(item,label(name,11f,if(page==i)accent else muted,page==i).apply{gravity=Gravity.CENTER},3)
            item.contentDescription=name;bind(item){page=i;showingDiary=false;render()}
            equal(nav,item,0,53)
        }
        root.addView(nav,LinearLayout.LayoutParams(-1,-2));setContentView(root)
        updateDynamic()
    }
    private fun evaluating()=state.stage==Stage.EVALUATION||state.stage==Stage.REST_EVALUATION
    private fun phase()=state.active?.phase?:state.readyPhase
    private fun focusCount()=state.records.count{it.journey==state.journey&&it.phase==Phase.FOCUS&&it.status==Status.COMPLETE}
    private fun longRest()=prefs.getBoolean("long_rest_on",true)&&focusCount()>0&&focusCount()%4==0
    private fun restMinutes()=if(longRest())prefs.getInt("long_rest",15).coerceIn(1,30) else state.settings.restMinutes
    private fun planned()=state.active?.plannedMs?:if(phase()==Phase.REST)restMinutes()*MINUTE else state.settings.focusMinutes*MINUTE
    private fun visibleRemaining()=if(state.stage==Stage.READY)planned() else state.remaining(PhoneEngine.clock(this))
    private fun mood():SpriteAnimation{
        if(comment!=null)return SpriteAnimation.TALK
        if(SystemClock.uptimeMillis()<reactionUntil)return reaction?:SpriteAnimation.IDLE
        return when(state.stage){Stage.FOCUS->SpriteAnimation.FOCUS;Stage.REST->SpriteAnimation.REST;Stage.PAUSED_FOCUS,Stage.PAUSED_REST->SpriteAnimation.PAUSE;Stage.EVALUATION,Stage.REST_EVALUATION->SpriteAnimation.APPROVE;else->SpriteAnimation.IDLE}
    }
    private fun react(animation:SpriteAnimation,positive:Boolean=true){
        reaction=animation;reactionUntil=SystemClock.uptimeMillis()+2600
        if(foreground)feedback.reaction(positive)
    }
    private fun stageChanged(before:State){
        if(state.stage!=before.stage){
            comment=null
            if(evaluating()){page=0;showingDiary=false;react(SpriteAnimation.APPROVE);refreshData()}
            else if(state.records!=before.records)refreshData()
        }
    }
    private fun commit(action:Action){
        try{
            val before=state
            state=PhoneEngine.dispatch(this,action,before.revision)
            if(state.revision!=before.revision){
                stageChanged(before)
                if(action is Action.Evaluate&&!evaluating()){
                    val score=action.value.score
                    val recent=state.records.filter{it.validFocus}.mapNotNull{it.evaluation?.score}
                    val trend=if(recent.size>=6)recent.takeLast(3).average()-recent.dropLast(3).takeLast(3).average() else 0.0
                    when{
                        action.value.worked==Worked.NO->react(SpriteAnimation.ENCOURAGE,false)
                        score==10->react(SpriteAnimation.CELEBRATE)
                        score!=null&&score>=8->react(SpriteAnimation.HAPPY)
                        score!=null&&score>=5&&trend>-1->react(if(trend>=1)SpriteAnimation.HAPPY else SpriteAnimation.APPROVE)
                        score!=null->react(SpriteAnimation.ENCOURAGE,false)
                    }
                }
                if(action is Action.RestActivity&&!evaluating())react(SpriteAnimation.APPROVE)
                if(state.records!=before.records)refreshData()
            }
            render()
        }catch(e:Exception){showError()}
    }
    private fun requestComment(){
        if(page!=0||evaluating()||state.adaptation.proposal!=null||state.canSkipRest||state.stage==Stage.FOCUS||state.stage==Stage.PAUSED_FOCUS)return
        if(comment!=null){tapComment();return}
        if(!dataReady){Toast.makeText(this,"Digi está revisando tus registros.",Toast.LENGTH_SHORT).show();return}
        val selected=CommentSelector.choose(pool,LocalDate.now())?:return
        comment=selected;commentStart=SystemClock.uptimeMillis();commentFinished=if(reduced)commentStart else 0
        react(SpriteAnimation.TALK);updateDynamic()
    }
    private fun tapComment(){
        val v=comment?:return
        if(commentFinished==0L){commentFinished=SystemClock.uptimeMillis();message?.text=v}
        else{comment=null;reactionUntil=0;updateDynamic()}
    }
    private fun updateDynamic(){
        if(!::state.isInitialized)return
        val now=SystemClock.uptimeMillis()
        val remaining=visibleRemaining();val secs=ceil(remaining/1000.0).toLong()
        timer?.text=String.format(Locale.ROOT,"%02d:%02d",secs/60,secs%60)
        progress?.progress=(1000L*(planned()-remaining).coerceIn(0,planned())/planned().coerceAtLeast(1)).toInt()
        val text=comment
        if(text!=null){
            if(commentFinished==0L){val n=((now-commentStart)/34).toInt().coerceIn(0,text.length);message?.text=text.take(n);if(n==text.length)commentFinished=now}
            else{message?.text=text;if(now-commentFinished>=30000){comment=null;reactionUntil=0}}
        }
        if(comment==null)message?.text=when{
            state.canSkipRest->"No te preocupes, el siguiente será mejor."
            state.adaptation.proposal!=null->"Tengo una propuesta para tus próximos ciclos."
            state.running&&phase()==Phase.FOCUS->"Estoy aquí contigo."
            state.running->"Es momento de descansar."
            state.paused->"Pausa. Cuando estés listo, seguimos."
            reaction==SpriteAnimation.ENCOURAGE&&now<reactionUntil->"Vamos paso a paso. Tú puedes."
            reaction==SpriteAnimation.CELEBRATE&&now<reactionUntil->"¡Excelente trabajo!"
            reaction!=null&&now<reactionUntil->"¡Bien hecho!"
            phase()==Phase.REST->"Tomemos un descanso."
            else->"¿Empezamos a concentrarnos?"
        }
        sprite?.update(mood(),reduced,accent)
    }
    private fun renderHome(){
        val date=LocalDate.now().format(DateTimeFormatter.ofPattern("EEE, d MMM",Locale("es","AR")))
        header("Digi",date)
        if(evaluating()){renderEvaluation();return}
        val art=PhoneSprite(this,world=habitat).apply{update(mood(),reduced,accent);bind(this){requestComment()}}
        sprite=art
        val screenHeight=(resources.displayMetrics.heightPixels/resources.displayMetrics.density).toInt()
        val habitatHeight=(screenHeight*.70f).toInt().coerceIn(260,760)
        add(body,art,6,habitatHeight)
        message=label("",14f,ivory).apply{gravity=Gravity.CENTER;setPadding(dp(8),dp(5),dp(8),dp(5));minHeight=dp(43);bind(this){if(comment!=null)tapComment() else requestComment()}}
        add(body,message!!,0)
        val proposal=state.adaptation.proposal
        if(proposal!=null){
            val c=card();add(c,label("Propuesta de Digi",16f,accent,true));add(c,label("Probemos ${proposal.toMinutes} minutos de concentración en lugar de ${proposal.fromMinutes}.",14f),8)
            val r=row();equal(r,button("Aceptar",true){commit(Action.ResolveProposal(true))},6);equal(r,button("Mantener"){commit(Action.ResolveProposal(false))},0);add(c,r,12)
            return
        }
        if(state.canSkipRest){
            val c=card();add(c,label("¿Quieres hacer el descanso?",16f,ivory,true))
            val r=row();equal(r,button("Descansar",true){commit(Action.KeepRest)},6);equal(r,button("Saltar descanso"){commit(Action.SkipRest)},0);add(c,r,12)
            return
        }
        val c=card(parent=homeDock?:body,top=0).apply{setPadding(dp(12),dp(8),dp(12),dp(8))}
        val focus=phase()==Phase.FOCUS
        val r=row();r.addView(label("●  "+if(focus)"Concentración" else if(longRest())"Descanso largo" else "Descanso",13f,if(focus)accent else 0xff92c9cb.toInt(),true),LinearLayout.LayoutParams(0,-2,1f))
        val index=if(focus)focusCount()%4+1 else ((focusCount()-1).coerceAtLeast(0)%4)+1
        r.addView(label("Ciclo $index de 4",11f,muted));add(c,r)
        timer=label("25:00",38f,ivory).apply{typeface=Typeface.MONOSPACE;gravity=Gravity.CENTER;setSingleLine(true);setAutoSizeTextTypeUniformWithConfiguration(22,40,1,android.util.TypedValue.COMPLEX_UNIT_SP)}
        val control=row();control.addView(timer!!,LinearLayout.LayoutParams(0,dp(48),1f).apply{marginEnd=dp(8)})
        progress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=1000;progressTintList=ColorStateList.valueOf(if(focus)accent else 0xff92c9cb.toInt());progressBackgroundTintList=ColorStateList.valueOf(border)}
        val main=if(state.running)"Ⅱ  Pausar" else if(state.paused)"▶  Reanudar" else if(focus)"▶  Iniciar sesión" else "▶  Iniciar descanso"
        equal(control,button(main,true){
            comment=null
            val action=when{state.running->Action.Pause;state.paused->Action.Resume;phase()==Phase.REST&&longRest()->Action.StartRest(restMinutes());else->Action.Start}
            commit(action)
            if(state.running){requestNotification();if(!PhoneEngine.exact(this)&&!lastApiReminder){lastApiReminder=true;Toast.makeText(this,"Activa alarmas exactas en Ajustes para avisos puntuales con pantalla apagada.",Toast.LENGTH_LONG).show()}}
        },0,48)
        add(c,control,4)
        add(c,progress!!,3,4)
        if(state.running||state.paused){
            val actions=row()
            actions.addView(label("${state.settings.focusMinutes} min / ${restMinutes()} min",11f,muted),LinearLayout.LayoutParams(0,-2,1f))
            val cancel=label("Cancelar sesión",12f,accent,true).apply{gravity=Gravity.CENTER;minimumHeight=dp(32);setPadding(dp(8),0,dp(8),0);bind(this){confirmCancel()}}
            actions.addView(cancel,LinearLayout.LayoutParams(-2,dp(32)));add(c,actions,0)
        }else flexibleLine(c,"${state.settings.focusMinutes} min de foco","${restMinutes()} min de descanso",5)
        summary=label("",13f,muted).apply{setPadding(dp(3),dp(1),dp(3),0)}
        add(body,summary!!,15);updateSummary()
    }
    private fun confirmCancel(){
        AlertDialog.Builder(this).setTitle("¿Cancelar esta sesión?").setMessage("Se conservará el tiempo transcurrido como sesión cancelada, sin atribuir concentración.")
            .setNegativeButton("Seguir"){_,_->feedback.click()}.setPositiveButton("Cancelar sesión"){_,_->feedback.click();commit(Action.Finish(false))}.show()
    }
    private fun renderEvaluation(){
        val pending=state.records.firstOrNull{it.id==state.pending}
        val art=PhoneSprite(this,false,habitat).apply{update(SpriteAnimation.APPROVE,reduced,accent)}
        sprite=art;add(body,art,2,139)
        add(body,label("${(pending?.activeMs?:0)/MINUTE} minutos completados",13f,accent,true),4)
        if(state.stage==Stage.REST_EVALUATION){
            add(body,label("¿Cómo descansaste?",24f,ivory,true),10)
            add(body,label("Elige una actividad principal.",13f,muted),7)
            RestActivity.entries.chunked(2).forEach{activities->
                val r=row();activities.forEachIndexed{i,a->equal(r,button(activityName(a)){commit(Action.RestActivity(a))},if(i==0)6 else 0,45)};add(body,r,7)
            }
            add(body,button("Omitir respuesta"){commit(Action.RestActivity(null))},13);return
        }
        val draft=state.draft?:EvaluationDraft()
        if(draft.worked!=Worked.YES){
            add(body,label("¿Estuviste trabajando?",24f,ivory,true),9)
            add(body,label("No pasa nada si te costó concentrarte.",13f,muted),7)
            add(body,button("Sí, estuve trabajando",true){commit(Action.SaveDraft(EvaluationDraft(Worked.YES)))},21,49)
            add(body,button("No, fue improductivo"){commit(Action.Evaluate(Evaluation(Worked.NO)))},10,48)
            add(body,button("Omitir evaluación"){commit(Action.Evaluate(Evaluation(Worked.OMITTED)))},10,45)
            return
        }
        add(body,label("¿Cuánto lograste concentrarte?",23f,ivory,true),9)
        add(body,label("Evalúa tu concentración durante este ciclo.",13f,muted),7)
        (1..10).chunked(5).forEach{numbers->
            val r=row()
            numbers.forEachIndexed{i,n->equal(r,button(n.toString(),selected=draft.score==n){commit(Action.SaveDraft(draft.copy(score=n)))},if(i==4)0 else 5,45)}
            add(body,r,8)
        }
        flexibleLine(body,"Me costó mucho","Concentración total",8)
        val c=card(top=14);add(c,label("¿Podías continuar un poco más?",14f,ivory,true))
        val r=row();equal(r,button("Sí",selected=draft.canContinue==true){commit(Action.SaveDraft(draft.copy(canContinue=true)))},6);equal(r,button("No",selected=draft.canContinue==false){commit(Action.SaveDraft(draft.copy(canContinue=false)))},0);add(c,r,10)
        add(body,button("Continuar al descanso  →",true,enabled=draft.score!=null&&draft.canContinue!=null){
            val d=state.draft?:return@button;commit(Action.Evaluate(Evaluation(Worked.YES,d.score!!,d.canContinue!!)))
        },15,49)
        add(body,button("Cambiar respuesta anterior"){commit(Action.SaveDraft(EvaluationDraft()))},8)
    }
    private fun activityName(a:RestActivity)=when(a){RestActivity.SWEEP->"Barrer";RestActivity.TIDY->"Ordenar";RestActivity.SLEEP->"Siesta / dormir";RestActivity.PHONE->"Celular";RestActivity.WHATSAPP->"WhatsApp";RestActivity.TIKTOK->"TikTok";RestActivity.WALK->"Caminar";RestActivity.OTHER->"Otra";RestActivity.MUSIC->"Escuchar música";RestActivity.NOTHING->"No hacer nada"}
    private fun refreshData(){
        if(destroyed||!::state.isInitialized)return
        if(refreshing){refreshAgain=true;return}
        refreshing=true;val snapshot=state
        worker.execute{
            val result=runCatching{
                PhoneEngine.mirror(this,snapshot)
                val s=PhoneEngine.store(this);val h=s.history();val day=LocalDate.now()
                Triple(h,s.refreshFindings(day),s.diary()) to day
            }
            handler.post{
                if(destroyed)return@post
                refreshing=false
                result.onSuccess{(data,day)->records=data.first;pool=data.second;diary=data.third;analyzedDate=day;dataReady=true;dataError=false}
                    .onFailure{dataError=true;analyzedDate=LocalDate.now()}
                if(foreground){if(page==1)render();else updateSummary()}
                if(refreshAgain){refreshAgain=false;refreshData()}
            }
        }
    }
    private fun combined():List<Record> = if(dataReady)HistorySync.merge(records,state.records).records else state.records
    private fun updateSummary(){
        val today=LocalDate.now().toString();val valid=combined().filter{it.localDate==today&&it.validFocus};val m=valid.sumOf{it.activeMs}/MINUTE
        summary?.text="${m/60}h ${m%60}m de foco hoy    ·    ${valid.size} ciclos productivos"
    }
    private fun renderStats(){
        header("Registro",LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM",Locale("es","AR"))))
        val filters=row();listOf("Hoy","Semana","Mes").forEachIndexed{i,s->equal(filters,button(s,selected=period==i){period=i;render()},if(i==2)0 else 5,42)};add(body,filters,15)
        val today=LocalDate.now();val start=when(period){0->today;1->today.minusDays(6);else->today.withDayOfMonth(1)}
        val history=combined().filter{runCatching{LocalDate.parse(it.localDate) in start..today}.getOrDefault(false)}
        val focus=history.filter{it.phase==Phase.FOCUS};val valid=focus.filter{it.validFocus};val effective=valid.sumOf{it.activeMs}/MINUTE
        val avg=valid.mapNotNull{it.evaluation?.score}.takeIf{it.isNotEmpty()}?.average()
        val summary=card();add(summary,label("Concentración efectiva",13f,muted));add(summary,label("${effective/60}h ${effective%60}m",30f,ivory,true),5)
        flexibleLine(summary,"${valid.size} ciclos productivos",avg?.let{String.format(Locale("es","AR"),"%.1f / 10",it)}?:"Sin evaluación",9)
        add(summary,label("Temporizador: ${focus.sumOf{it.activeMs}/MINUTE} min · Improductivos: ${focus.count{it.evaluation?.worked==Worked.NO}}",11f,muted),8)
        val hourly=card();add(hourly,label("Concentración por hora",15f,ivory,true))
        val scores=(0..23).map{h->valid.filter{Instant.ofEpochMilli(it.startedWallMs).atZone(ZoneId.of(it.zone)).hour==h}.mapNotNull{it.evaluation?.score}.takeIf{it.isNotEmpty()}?.average()?:0.0}
        add(hourly,PhoneChart(this,scores,accent,10.0,listOf("00","06","12","18","23"),"Concentración media por hora"),9,125)
        if(period!=0){val daily=card();add(daily,label("Minutos efectivos por día",15f,ivory,true))
            val dates=generateSequence(start){it.plusDays(1)}.takeWhile{it<=today}.toList()
            val values=dates.map{d->valid.filter{it.localDate==d.toString()}.sumOf{it.activeMs}.toDouble()/MINUTE}
            add(daily,PhoneChart(this,values,accent,values.maxOrNull()?.coerceAtLeast(1.0)?:1.0,listOf(start.dayOfMonth.toString(),today.dayOfMonth.toString()),"Minutos efectivos por día"),9,116)
        }
        if(valid.isNotEmpty()){
            val c=card();val best=scores.indices.filter{scores[it]>0}.maxByOrNull{scores[it]}
            flexibleLine(c,"Hora con mayor media",best?.let{"%02d:00".format(it)}?:"—")
            add(c,label("Resumen descriptivo; no implica certeza estadística.",11f,muted),6)
        }
        val insight=card();val r=row();val mini=PhoneSprite(this,false).apply{update(SpriteAnimation.TALK,reduced,accent)}
        r.addView(mini,LinearLayout.LayoutParams(dp(65),dp(65)))
        val words=column();add(words,label("Un hallazgo de Digi",14f,accent,true))
        val latest=pool.maxByOrNull{it.unlocked}
        add(words,label(latest?.text?:if(dataError)"No se pudo actualizar el análisis." else if(!dataReady)"Analizando tus registros…" else "Todavía no hay evidencia suficiente.",13f),5)
        r.addView(words,LinearLayout.LayoutParams(0,-2,1f).apply{marginStart=dp(9)});add(insight,r)
        add(insight,button("Abrir diario  →"){showingDiary=true;render()},9)
        val hist=card();add(hist,label("Historial",15f,ivory,true))
        if(history.isEmpty())add(hist,label("Todavía no hay registros en este período.",13f,muted),8)
        history.sortedByDescending{it.startedWallMs}.take(100).forEach{r->
            val outcome=when{r.validFocus->"Foco ${r.evaluation!!.score}/10";r.evaluation?.worked==Worked.NO->"Improductivo";r.phase==Phase.REST&&r.restAnswered->r.activity?.let(::activityName)?:"Sin actividad";r.status==Status.SKIPPED->"Saltado";r.status==Status.CANCELLED->"Cancelado";r.status==Status.EARLY->"Anticipado";else->"Sin evaluación"}
            add(hist,label("${r.localDate} · ${if(r.phase==Phase.FOCUS)"Foco" else "Descanso"} · ${r.activeMs/MINUTE} min · $outcome",12f,muted),10)
        }
    }
    private fun renderDiary(){
        header("Diario")
        add(body,button("← Volver al registro"){showingDiary=false;render()},14)
        if(diary.isEmpty())add(body,label(if(dataError)"No se pudo leer el diario." else "Digi aún no ha encontrado patrones con evidencia suficiente.",14f,muted),20)
        diary.forEach{entry->val c=card();add(c,label(entry.finding.unlocked+if(entry.active)" · Vigente" else " · Histórico",11f,accent));add(c,label(if(entry.active)entry.latestText else entry.finding.text,15f),8)}
    }
    private fun setting(parent:LinearLayout,name:String,value:String,enabled:Boolean=true,action:()->Unit){
        val r=row().apply{minimumHeight=dp(48);background=touch(panel);setPadding(0,dp(6),0,dp(6))}
        r.addView(label(name,13f,if(enabled)ivory else muted),LinearLayout.LayoutParams(0,-2,1f));r.addView(label(value,12f,accent))
        bind(r,enabled,action);add(parent,r)
    }
    private fun toggle(parent:LinearLayout,name:String,key:String,default:Boolean=true,after:()->Unit={}){
        val r=row().apply{minimumHeight=dp(48)}
        r.addView(label(name,13f),LinearLayout.LayoutParams(0,-2,1f))
        val sw=Switch(this).apply{isChecked=prefs.getBoolean(key,default);isSoundEffectsEnabled=false;thumbTintList=ColorStateList.valueOf(accent);trackTintList=ColorStateList.valueOf(border);contentDescription=name
            setOnCheckedChangeListener{_,checked->feedback.click();prefs.edit().putBoolean(key,checked).apply();after()}}
        r.addView(sw);add(parent,r)
    }
    private fun numberDialog(title:String,value:Int,min:Int,max:Int,onApply:(Int)->Unit){
        val input=EditText(this).apply{setText(value.toString());inputType=android.text.InputType.TYPE_CLASS_NUMBER;setSelectAllOnFocus(true)}
        val dlg=AlertDialog.Builder(this).setTitle(title).setView(input).setNegativeButton("Cancelar"){_,_->feedback.click()}.setPositiveButton("Guardar",null).create()
        dlg.setOnShowListener{dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            feedback.click();val n=input.text.toString().toIntOrNull()
            if(n==null||n !in min..max){input.error="Entre $min y $max minutos";return@setOnClickListener};dlg.dismiss();onApply(n)
        }};dlg.show()
    }
    private fun floatingToggle(){
        if(FloatingDigiService.running){
            stopService(Intent(this,FloatingDigiService::class.java))
            handler.postDelayed({if(foreground&&page==2)render()},350)
            return
        }
        if(!AndroidSettings.canDrawOverlays(this)){
            AlertDialog.Builder(this).setTitle("Digi sobre otras aplicaciones")
                .setMessage("Permite que Digi aparezca en una pequeña ventana flotante. No podrá leer el texto ni los toques de otras aplicaciones. Después de conceder el permiso, vuelve aquí y pulsa Activar.")
                .setNegativeButton("Ahora no",null).setPositiveButton("Abrir permisos"){_,_->
                    runCatching{startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))}
                        .onFailure{Toast.makeText(this,"Abre Ajustes > Acceso especial > Aparecer encima.",Toast.LENGTH_LONG).show()}
                }.show()
            return
        }
        runCatching{startForegroundService(Intent(this,FloatingDigiService::class.java))}
            .onSuccess{requestNotification();handler.postDelayed({if(foreground&&page==2)render()},450)}
            .onFailure{Toast.makeText(this,"No se pudo activar Digi flotante.",Toast.LENGTH_LONG).show()}
    }
    private fun usageToggle(){
        if(prefs.getBoolean("floating_usage",false)&&DigiUsage.allowed(this)){
            prefs.edit().putBoolean("floating_usage",false).apply();render();return
        }
        AlertDialog.Builder(this).setTitle("Registrar tiempo de uso")
            .setMessage("Digi puede guardar totales aproximados de tiempo por aplicación, solo mientras esté activo y la pantalla esté desbloqueada. No lee texto, mensajes, pantalla ni toques. Los datos permanecen en el teléfono. Puedes desactivar o borrar el registro cuando quieras.")
            .setNegativeButton("No activar",null).setPositiveButton("Activar"){_,_->
                prefs.edit().putBoolean("floating_usage",true).apply()
                if(!DigiUsage.allowed(this))runCatching{startActivity(Intent(AndroidSettings.ACTION_USAGE_ACCESS_SETTINGS))}
                    .onFailure{Toast.makeText(this,"Abre Ajustes > Acceso de uso.",Toast.LENGTH_LONG).show()}
                else render()
            }.show()
    }
    private fun realPrankToggle(){
        if(prefs.getBoolean("floating_real_pranks",false)){
            prefs.edit().putBoolean("floating_real_pranks",false).apply();render();return
        }
        AlertDialog.Builder(this).setTitle("Travesuras reales: solo calculadora")
            .setMessage("Digi puede pulsar una tecla numérica (0–9) en calculadoras compatibles de Samsung, Google o Android, tras al menos 8 segundos sin interacción. Espera al menos 4 minutos entre travesuras. Puede modificar el número que estabas calculando. No actúa en otras aplicaciones. Requiere un permiso de accesibilidad voluntario; puedes desactivarlo aquí o en Android.")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Activar y abrir ajustes"){_,_->
                prefs.edit().putBoolean("floating_real_pranks",true).apply();render()
                runCatching{startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))}
            }.show()
    }
    private fun renderFloatingSettings(){
        add(body,label("Digi flotante",14f,accent,true),17)
        val f=card(top=8)
        setting(f,"Mascota sobre otras aplicaciones",if(FloatingDigiService.running)"Detener" else "Activar  ›"){floatingToggle()}
        add(f,label("Camina, juega y duerme. Unos pocos mimos lo alegran; demasiados seguidos hacen que proteste y se esconda un rato. Mantén el arrastre para moverlo durante una travesura. Aprende a evitar lugares de los que lo apartas. Mantén pulsado sin mover para alternar sentado, acostado y libre.",11f,muted),3)
        toggle(f,"Travesuras","floating_pranks",true)
        val realOpt=prefs.getBoolean("floating_real_pranks",false)
        setting(f,"Travesuras reales (calculadora)",if(!realOpt)"Desactivadas  ›" else if(DigiClickService.connected())"Activas" else "Pendientes"){realPrankToggle()}
        if(realOpt&&!DigiClickService.connected())setting(f,"Permiso de accesibilidad","Abrir  ›"){runCatching{startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))}}
        setting(f,"Tiempo de uso por aplicación",if(DigiUsage.optedIn(this))"Activo" else "Activar  ›"){usageToggle()}
        add(f,label("Solo totales locales; no se captura lo que escribes, miras o tocas.",11f,muted),2)
        val today=DigiUsage.today(this)
        if(today.isNotEmpty()){
            add(f,label("Uso registrado hoy",13f,accent,true),12)
            today.take(8).forEach{(pkg,ms)->
                val sec=ms/1000;val duration=if(sec>=60)"${sec/60} min" else "${sec} s"
                flexibleLine(f,DigiUsage.label(this,pkg),duration,6)
            }
            setting(f,"Borrar registro de uso","Borrar"){AlertDialog.Builder(this).setTitle("¿Borrar el tiempo de uso?").setMessage("No afecta tus pomodoros ni cristales.").setNegativeButton("Cancelar",null).setPositiveButton("Borrar"){_,_->DigiUsage.clear(this);render()}.show()}
        }
    }
    private fun renderSettings(){
        header("Ajustes")
        val configure=state.stage==Stage.READY&&!state.canSkipRest&&state.adaptation.proposal==null
        add(body,label("Temporizador",14f,accent,true),18)
        val c=card(top=8)
        setting(c,"Concentración","${state.settings.focusMinutes} min  ›",configure){numberDialog("Minutos de concentración",state.settings.focusMinutes,10,90){commit(Action.Configure(state.settings.copy(focusMinutes=it)))}}
        setting(c,"Descanso","${state.settings.restMinutes} min  ›",configure){numberDialog("Minutos de descanso",state.settings.restMinutes,1,30){commit(Action.Configure(state.settings.copy(restMinutes=it)))}}
        setting(c,"Descanso largo","${prefs.getInt("long_rest",15)} min  ›",configure){numberDialog("Descanso largo cada cuatro ciclos",prefs.getInt("long_rest",15),1,30){prefs.edit().putInt("long_rest",it).apply();render()}}
        toggle(c,"Descanso largo cada 4 ciclos","long_rest_on")
        toggle(c,"Ajuste adaptativo","adaptive"){if(state.adaptation.proposal!=null&&!prefs.getBoolean("adaptive",true))commit(Action.ResolveProposal(false))}
        if(!configure)add(c,label("Duraciones editables cuando no hay una sesión ni evaluación pendiente.",11f,muted),6)
        add(body,label("Apariencia",14f,accent,true),17);val a=card(top=8);add(a,label("Color de la interfaz",13f))
        val colors=row();palette.forEachIndexed{i,value->
            val sw=View(this).apply{background=touch(value,if(accent==value)ivory else Color.TRANSPARENT,10);contentDescription=listOf("Dorado","Lavanda","Crema","Celeste","Verde","Rosa")[i];bind(this){prefs.edit().putInt("accent",i).apply();render()}}
            equal(colors,sw,if(i==palette.lastIndex)0 else 7,36)
        };add(a,colors,12)
        toggle(a,"Animación de Digi","animation")
        renderFloatingSettings()
        add(body,label("Sonido y datos",14f,accent,true),17);val d=card(top=8)
        toggle(d,"Sonidos","sound");toggle(d,"Vibración","vibration");toggle(d,"Notificaciones","notifications"){if(prefs.getBoolean("notifications",true)){prefs.edit().putBoolean("asked_notifications",false).apply();requestNotification()}}
        setting(d,"Alarmas exactas",if(PhoneEngine.exact(this))"Permitidas" else "Activar  ›"){if(Build.VERSION.SDK_INT>=31&&!PhoneEngine.exact(this))runCatching{startActivity(Intent(AndroidSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:$packageName")))}else Toast.makeText(this,"Los avisos están habilitados.",Toast.LENGTH_SHORT).show()}
        if(!PhoneEngine.exact(this))add(d,label("Sin este permiso Android puede retrasar el aviso al apagar la pantalla.",11f,muted),2)
        setting(d,"Exportar registros","CSV  ›"){startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type="text/csv";putExtra(Intent.EXTRA_TITLE,"Digi_historial.csv")},81)}
        setting(d,"Diario de hallazgos","›"){page=1;showingDiary=true;render()}
        add(body,label("Digi 0.5 beta · Todo se guarda localmente",11f,muted).apply{gravity=Gravity.CENTER},20)
    }
    private fun requestNotification(){
        if(prefs.getBoolean("notifications",true)&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!prefs.getBoolean("asked_notifications",false)){
            prefs.edit().putBoolean("asked_notifications",true).apply();requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),91)
        }
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==81&&resultCode==RESULT_OK){
            val uri=data?.data?:return;val snapshot=combined()
            runCatching{contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use{out->
                out.appendLine("id,fecha,origen,fase,estado,minutos_planificados,minutos_activos,trabajo,concentracion,puede_continuar,actividad")
                snapshot.forEach{r->out.appendLine(listOf(r.id,r.localDate,r.origin,r.phase,r.status,r.plannedMs/60000.0,r.activeMs/60000.0,r.evaluation?.worked?:"",r.evaluation?.score?:"",r.evaluation?.canContinue?:"",r.activity?:"").joinToString(","))}
            }?:error("No se pudo abrir el archivo")}.onSuccess{Toast.makeText(this,"Registros exportados.",Toast.LENGTH_SHORT).show()}.onFailure{Toast.makeText(this,"No se pudieron exportar los registros.",Toast.LENGTH_LONG).show()}
        }
    }
    override fun onBackPressed(){if(showingDiary){showingDiary=false;render()}else if(page!=0){page=0;render()}else super.onBackPressed()}
}
private class PhoneChart(context:android.content.Context,private val values:List<Double>,private val color:Int,private val maximum:Double,private val ticks:List<String>,description:String):View(context){
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    init{contentDescription="$description: "+values.joinToString(", "){String.format(Locale.ROOT,"%.1f",it)}}
    override fun onDraw(c:Canvas){
        super.onDraw(c);if(values.isEmpty())return
        val d=resources.displayMetrics.density;val bottom=height-19*d;val top=8*d;val spacing=width/values.size.toFloat()
        paint.color=0xff30443f.toInt();c.drawLine(0f,bottom,width.toFloat(),bottom,paint)
        val peak=values.maxOrNull()?:0.0
        values.forEachIndexed{i,v->if(v>0){paint.color=if(v==peak)color else 0xff658678.toInt();c.drawRoundRect(i*spacing+spacing*.16f,bottom-(bottom-top)*(v/maximum).coerceIn(0.0,1.0).toFloat(),(i+1)*spacing-spacing*.16f,bottom,3*d,3*d,paint)}}
        paint.color=0xffa4b6ac.toInt();paint.textSize=10*d;paint.textAlign=Paint.Align.CENTER
        ticks.forEachIndexed{i,v->val x=if(ticks.size==1)width/2f else 12*d+i*(width-24*d)/(ticks.size-1);c.drawText(v,x,height-3*d,paint)}
    }
}
