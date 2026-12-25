package com.francorolhaiser.digipomodoro

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.os.SystemClock
import android.graphics.Path
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.hypot
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import com.francorolhaiser.digi.core.Action
import com.francorolhaiser.digi.core.Activity as RestActivity
import com.francorolhaiser.digi.core.Evaluation
import com.francorolhaiser.digi.core.EvaluationDraft
import com.francorolhaiser.digi.core.Phase as CorePhase
import com.francorolhaiser.digi.core.Settings as CoreSettings
import com.francorolhaiser.digi.core.Stage
import com.francorolhaiser.digi.core.State
import com.francorolhaiser.digi.core.Worked
import com.francorolhaiser.digi.core.PetForm
import com.francorolhaiser.digi.core.CommentSelector
import com.francorolhaiser.digi.core.PoolCodec
import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private val BG = Color.BLACK
private val GOLD = Color.rgb(255, 218, 133)
private val PAUSE_GRAY = Color.rgb(146, 147, 160)
private val MINT = Color.rgb(119, 231, 185)
private val BLUE = Color.rgb(136, 193, 255)
private val WHITE = Color.rgb(239, 245, 245)
private val MUTED = Color.rgb(155, 177, 182)
private val PANEL = Color.rgb(29, 43, 49)

class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: RoundPanel
    private lateinit var phaseLabel: TextView
    private lateinit var timeLabel: TextView
    private lateinit var digi: DigiSprite
    private lateinit var focusValue: TextView
    private lateinit var restValue: TextView
    private var screen = ""
    private var draftFocus = 25
    private var draftRest = 5
    private var state = State()
    private var renderedRevision = -1L
    private var revealUntil = 0L
    private var reactionUntil = 0L
    private var reaction = DigiSprite.Mood.NORMAL
    private var evolutionStart = 0L
    private var reduceMotion = false
    private var typing: Runnable? = null
    private var typedLabel: TextView? = null
    private var commentDeadline=0L
    private var fullQuestion = ""
    private var overlay: AlertDialog? = null
    private lateinit var sync:WearSyncClient
    private var lastSync=0L
    private var syncStatus="Sin teléfono seleccionado"
    private val syncPrefs get()=getSharedPreferences("local_sync",MODE_PRIVATE)
    private val evaluation get() = state.stage == Stage.EVALUATION || state.stage == Stage.REST_EVALUATION
    private val phase get() = state.active?.phase ?: when (state.stage) {
        Stage.EVALUATION -> CorePhase.FOCUS
        Stage.REST_EVALUATION -> CorePhase.REST
        else -> state.readyPhase
    }
    private val spritePhase get() = if (phase == CorePhase.FOCUS) Phase.FOCUS else Phase.REST
    private val spriteMode get() = if (state.running) Mode.RUNNING else if (state.paused) Mode.PAUSED else Mode.READY

    private val tick = object : Runnable {
        override fun run() {
            if (screen == "error") return
            try {
                val previous = state
                state = WearEngine.reconcile(this@MainActivity)
                markCompletion(previous)
                showState()
                animateDialogue()
                maybeSync()
            } catch (e: Exception) { showError(); return }
            handler.postDelayed(this, 500L)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sync=WearSyncClient(this){status->runOnUiThread{syncStatus=status}}
        TimerStore.createChannel(this)
        reduceMotion = getPreferences(MODE_PRIVATE).getBoolean("reduceMotion", false)
        reload()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("notificationAsked", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notificationAsked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }
    override fun onResume() {
        super.onResume()
        reload()
        lastSync=0L
        handler.removeCallbacks(tick)
        if (screen != "error") handler.post(tick)
    }
    override fun onPause() {
        handler.removeCallbacks(tick)
        finishTyping()
        overlay?.dismiss();overlay=null
        if(::sync.isInitialized)sync.stop()
        super.onPause()
    }
    override fun onDestroy(){if(::sync.isInitialized)sync.dispose();super.onDestroy()}
    private fun syncPermitted()=Build.VERSION.SDK_INT<31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED
    private fun maybeSync(force:Boolean=false){
        if(!::sync.isInitialized || !syncPermitted())return
        val address=syncPrefs.getString("phone",null)?:return
        val now=SystemClock.elapsedRealtime()
        if(force || lastSync==0L || now-lastSync>=60_000){
            WearSyncJob.schedule(this)
            // A background job can hold the Bluetooth client. Retry shortly, not in a tight loop.
            if(sync.trySync(address)){
                lastSync=now
                syncStatus="Sincronizando…"
            }else lastSync=now-55_000
        }
    }
    private fun choosePhone(){
        if(!syncPermitted()){requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT),13);return}
        val devices=runCatching{getSystemService(BluetoothManager::class.java).adapter?.bondedDevices?.toList().orEmpty()}.getOrDefault(emptyList())
        if(devices.isEmpty()){Toast.makeText(this,"No hay teléfonos vinculados",Toast.LENGTH_SHORT).show();return}
        overlay=AlertDialog.Builder(this).setTitle("Selecciona teléfono").setItems(devices.map{runCatching{it.name?:it.address}.getOrDefault(it.address)}.toTypedArray()){_,i->
            sync.stop()
            if(syncPrefs.getString("phone",null)!=devices[i].address)
                getSharedPreferences("digi_comments",MODE_PRIVATE).edit().remove("pool").apply()
            syncPrefs.edit().putString("phone",devices[i].address).apply()
            syncStatus="Buscando teléfono";lastSync=0L;maybeSync(true)
        }.setNegativeButton("Cancelar",null).show()
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray){
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==13 && syncPermitted() && screen=="timer")choosePhone()
    }
    private fun reload() {
        try { val previous = state; state = WearEngine.reconcile(this, reschedule = true); markCompletion(previous); screen = ""; showState() }
        catch (e: Exception) { showError() }
    }
    private fun showError() {
        screen = "error"
        root = RoundPanel(this, false)
        root.place(label("No pude guardar", 18, WHITE, true), .15f, .24f, .7f, .16f)
        root.place(label("Tus datos se conservan", 12, MUTED), .13f, .42f, .74f, .12f)
        root.place(button("Reintentar", 14, true) {
            reload()
            if (screen != "error") { handler.removeCallbacks(tick); handler.post(tick) }
        }, .20f, .60f, .60f, .16f)
        setContentView(root)
    }
    private fun color() = if (state.paused) PAUSE_GRAY else if (phase == CorePhase.FOCUS) GOLD else BLUE
    private fun label(value: String, textSize: Int, tint: Int = WHITE, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value; setTextColor(tint); gravity = Gravity.CENTER
            includeFontPadding = false; setSingleLine(true)
            setTypeface(Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL))
            setAutoSizeTextTypeUniformWithConfiguration(9, textSize, 1, TypedValue.COMPLEX_UNIT_SP)
        }
    private fun pill(fill: Int): RippleDrawable {
        val shape = GradientDrawable().apply { setColor(fill); cornerRadius = 100f * resources.displayMetrics.density }
        return RippleDrawable(ColorStateList.valueOf(Color.argb(50, 255, 255, 255)), shape, null)
    }
    private fun button(value: String, textSize: Int = 14, primary: Boolean = false, action: () -> Unit): Button =
        Button(this).apply {
            text = value; isAllCaps = false; gravity = Gravity.CENTER
            stateListAnimator = null
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(0, 0, 0, 0); includeFontPadding = false; setSingleLine(true)
            setAutoSizeTextTypeUniformWithConfiguration(9, textSize, 1, TypedValue.COMPLEX_UNIT_SP)
            setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
            setTextColor(if (primary) BG else WHITE)
            background = pill(if (primary) color() else PANEL)
            setOnClickListener { action() }
        }
    private fun commit(action: Action, revision: Long = state.revision) {
        try {
            val prior = state
            state = WearEngine.dispatch(this, action, revision)
            if (state.revision != prior.revision && !evaluation) TimerStore.clearNotification(this)
            if (action is Action.Evaluate && state.revision != prior.revision) {
                val score = action.value.score
                val recent = state.records.filter { it.validFocus }.mapNotNull { it.evaluation?.score }
                val trend = if (recent.size >= 6) recent.takeLast(3).average() - recent.dropLast(3).takeLast(3).average() else 0.0
                reaction = when {
                    action.value.worked == Worked.NO -> DigiSprite.Mood.ENCOURAGE
                    score == null -> DigiSprite.Mood.NORMAL
                    score == 10 -> DigiSprite.Mood.CELEBRATE
                    score >= 8 -> DigiSprite.Mood.HAPPY
                    score >= 5 && trend > -1 -> if (trend >= 1) DigiSprite.Mood.HAPPY else DigiSprite.Mood.APPROVE
                    else -> DigiSprite.Mood.ENCOURAGE
                }
                reactionUntil = SystemClock.uptimeMillis() + 2500
            }
            if (prior.pet.form != state.pet.form) {
                evolutionStart = SystemClock.uptimeMillis()
                reaction = DigiSprite.Mood.CELEBRATE
                reactionUntil = evolutionStart + 3500
            }
            showState()
            if(action is Action.Evaluate || action is Action.RestActivity)maybeSync(true)
        } catch (e: Exception) { showError() }
    }
    private fun markCompletion(previous: State) {
        if (state.stage != previous.stage && evaluation) {
            reaction = DigiSprite.Mood.APPROVE
            reactionUntil = SystemClock.uptimeMillis() + 1800
        }
    }
    private fun showState() {
        if ((evaluation && screen != "evaluate") || ((state.adaptation.proposal != null || state.canSkipRest) && screen != "decision")) {
            overlay?.dismiss(); overlay = null
        }
        if (evaluation) {
            if (screen != "evaluate" || renderedRevision != state.revision) evaluationScreen()
        } else if (state.adaptation.proposal != null || state.canSkipRest) {
            if (screen != "decision" || renderedRevision != state.revision) decisionScreen()
        } else if (screen == "comment" && eligibleComment()) {
            if(commentDeadline>0L && SystemClock.uptimeMillis()>=commentDeadline){screen="";showState()}
        } else if (screen == "settings" && state.stage == Stage.READY) {
            // Do not overwrite user edits while they are in the settings screen.
        } else {
            if (screen != "timer") mainScreen()
            renderTimer()
        }
    }
    private fun mainScreen() {
        val returning = screen == "evaluate" || screen == "decision"
        finishTyping()
        screen = "timer"
        root = RoundPanel(this, true)
        root.contentDescription = "Santuario de Digi. Doble toque en el fondo para iniciar o pausar. Mantén pulsado para abrir el menú. Toca el anillo para ver el tiempo."
        root.isFocusable = true
        digi = DigiSprite(this)
        root.place(digi, .21f, .16f, .58f, .58f)
        phaseLabel = label("", 12, WHITE, true)
        root.place(phaseLabel, .28f, .09f, .44f, .08f)
        timeLabel = label("", 23, WHITE, true).apply { setBackgroundColor(BG) }
        root.place(timeLabel, .26f, .70f, .48f, .12f)
        phaseLabel.visibility = View.INVISIBLE; timeLabel.visibility = View.INVISIBLE
        fun onRing(e: MotionEvent): Boolean {
            val d = min(root.width, root.height).toFloat()
            if (d <= 0f) return false
            return hypot((e.x-root.width/2f).toDouble(), (e.y-root.height/2f).toDouble()) >= d*.40
        }
        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (onRing(e)) revealTimer()
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!onRing(e)) toggleTimer() else revealTimer()
                return true
            }
            override fun onLongPress(e: MotionEvent) { if (!onRing(e)) openMenu() }
        })
        root.setOnTouchListener { _, event -> gestures.onTouchEvent(event) }
        root.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(0x01010001, "Iniciar, pausar o continuar"))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(0x01010002, "Mostrar tiempo restante"))
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(0x01010003, "Abrir menú"))
            }
            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                when (action) {
                    0x01010001 -> toggleTimer()
                    0x01010002 -> revealTimer()
                    0x01010003 -> openMenu()
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                return true
            }
        }
        // Digi is reserved for conversation, not the timer.
        digi.setOnClickListener { requestComment() }
        setContentView(root)
        if (returning && !reduceMotion) slideSprite(digi, enteringDialogue = false)
        renderedRevision = -1L
    }
    private fun eligibleComment()=state.stage in setOf(Stage.READY,Stage.REST,Stage.PAUSED_REST) &&
        state.adaptation.proposal==null && !state.canSkipRest
    private fun requestComment(){
        if(screen!="timer" || !eligibleComment())return
        val pool=runCatching{
            val encoded=getSharedPreferences("digi_comments",MODE_PRIVATE).getString("pool",null)
            if(encoded==null)emptyList() else PoolCodec.decode(android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP))
        }.getOrDefault(emptyList())
        val message=CommentSelector.choose(pool,LocalDate.now())?:return
        commentScreen(message)
    }
    private fun commentScreen(message:String){
        screen="comment";commentDeadline=0L
        root=RoundPanel(this,false)
        val creature=DigiSprite(this);dialogueSprite=creature
        root.place(creature,.20f,.10f,.25f,.25f)
        creature.update(spritePhase,Mode.READY,DigiSprite.Mood.TALK,lookToward=1,reduceMotion=reduceMotion,pet=displayedPet())
        val bubble=question(message,16).apply{maxLines=6;setAutoSizeTextTypeUniformWithConfiguration(10,16,1,TypedValue.COMPLEX_UNIT_SP)}
        root.place(bubble,.13f,.35f,.74f,.40f)
        fun tap(){
            if(typedLabel!=null)finishTyping()
            else {screen="";showState()}
        }
        bubble.setOnClickListener{tap()};creature.setOnClickListener{tap()}
        root.setOnClickListener{tap()}
        root.place(label("Toca para continuar",11,MUTED),.24f,.77f,.52f,.10f)
        setContentView(root);if(reduceMotion)commentDeadline=SystemClock.uptimeMillis()+30_000
        slideSprite(creature,true)
    }
    private fun revealTimer() {
        if (screen != "timer") return
        revealUntil = SystemClock.uptimeMillis() + 5000
        renderTimer()
    }
    private fun toggleTimer() {
        if (screen != "timer" || evaluation || state.adaptation.proposal != null || state.canSkipRest) return
        val action = when { state.running -> Action.Pause; state.paused -> Action.Resume; else -> Action.Start }
        commit(action)
        if (state.running && !TimerStore.exactAllowed(this)) {
            Toast.makeText(this, "Los avisos pueden retrasarse sin alarmas exactas", Toast.LENGTH_SHORT).show()
        }
    }
    private fun openMenu() {
        if (screen != "timer") return
        val labels = mutableListOf(if (state.running) "Pausar" else if (state.paused) "Continuar" else "Iniciar")
        val actions = mutableListOf<() -> Unit>({ toggleTimer() })
        if (state.running || state.paused) {
            labels.add("Finalizar o cancelar"); actions.add { confirmFinish() }
        } else {
            labels.add("Duraciones"); actions.add { openSettings() }
        }
        labels.add(if (reduceMotion) "Activar animaciones" else "Reducir animaciones")
        actions.add {
            reduceMotion = !reduceMotion
            getPreferences(MODE_PRIVATE).edit().putBoolean("reduceMotion", reduceMotion).apply()
            if (screen == "timer") renderTimer()
        }
        labels.add("Sincronizar teléfono")
        actions.add {
            if(syncPrefs.getString("phone",null)==null)choosePhone()
            else {maybeSync(true);Toast.makeText(this,syncStatus,Toast.LENGTH_SHORT).show()}
        }
        labels.add("Cambiar teléfono")
        actions.add { choosePhone() }
        labels.add("Vista de prueba")
        actions.add { previewSprites() }
        labels.add("Permisos de alarmas")
        actions.add {
            if (Build.VERSION.SDK_INT >= 31) runCatching {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        overlay = AlertDialog.Builder(this).setTitle("Digi").setItems(labels.toTypedArray()) { _, i -> actions[i]() }
            .setNegativeButton("Volver", null).show()
    }
    /** Isolated visual preview: does not change real evolution, time, records or settings. */
    private fun previewSprites() {
        val forms=PetForm.values()
        val names=arrayOf("Capullo","Serafín","Ofanim","Querubín")
        overlay=AlertDialog.Builder(this).setTitle("Vista de prueba").setItems(names){_,i->
            val sample=DigiSprite(this)
            val size=(resources.displayMetrics.density*144).toInt()
            val layout=android.widget.FrameLayout(this).apply{
                setBackgroundColor(BG);addView(sample,android.widget.FrameLayout.LayoutParams(size,size,Gravity.CENTER))
            }
            var index=0
            val states=listOf(
                Triple("Reposo",Phase.FOCUS,Mode.READY),
                Triple("Concentración",Phase.FOCUS,Mode.RUNNING),
                Triple("Descanso",Phase.REST,Mode.RUNNING),
                Triple("Pausa",Phase.FOCUS,Mode.PAUSED),
                Triple("Conversación",Phase.FOCUS,Mode.READY),
                Triple("Aprobación",Phase.FOCUS,Mode.READY),
                Triple("Alegría",Phase.FOCUS,Mode.READY),
                Triple("Ánimo",Phase.FOCUS,Mode.READY),
                Triple("Celebración",Phase.FOCUS,Mode.READY))
            val moods=listOf(DigiSprite.Mood.NORMAL,DigiSprite.Mood.NORMAL,DigiSprite.Mood.NORMAL,
                DigiSprite.Mood.NORMAL,DigiSprite.Mood.TALK,DigiSprite.Mood.APPROVE,
                DigiSprite.Mood.HAPPY,DigiSprite.Mood.ENCOURAGE,DigiSprite.Mood.CELEBRATE)
            sample.minimumHeight=size;layout.minimumHeight=size
            val dialog=AlertDialog.Builder(this).setTitle(names[i]+" · Reposo").setView(layout)
                .setPositiveButton("Siguiente",null).setNegativeButton("Cerrar",null).create()
            fun display(){
                val (title,phase,mode)=states[index]
                dialog.setTitle(names[i]+" · "+title)
                sample.update(phase,mode,moods[index],lookToward=if(index==4)1 else 0,
                    reduceMotion=reduceMotion,pet=forms[i])
            }
            dialog.setOnShowListener{
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    index=(index+1)%states.size;display()
                }
                display()
            }
            overlay=dialog;dialog.show()
        }.setNegativeButton("Volver",null).show()
    }
    private fun confirmFinish() {
        if (!state.running && !state.paused) return
        val revision = state.revision
        overlay = AlertDialog.Builder(this).setTitle("¿Finalizar la fase?")
            .setItems(arrayOf("Terminar antes", "Cancelar fase", "Volver")) { _, index ->
                if (index == 0) commit(Action.Finish(true), revision)
                else if (index == 1) commit(Action.Finish(false), revision)
            }.show()
    }
    private fun displayedPet(): PetForm =
        if (!reduceMotion && evolutionStart > 0 && SystemClock.uptimeMillis()-evolutionStart < 900) PetForm.COCOON else state.pet.form
    private fun renderTimer() {
        val remaining = state.remaining(WearEngine.clock(this))
        val duration = state.active?.plannedMs ?: state.settings.duration(state.readyPhase)
        val sec = ceil(remaining / 1000.0).toInt()
        timeLabel.text = String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60)
        val now = SystemClock.uptimeMillis()
        val mood = if (now < reactionUntil) reaction else DigiSprite.Mood.NORMAL
        digi.update(spritePhase, spriteMode, mood, reduceMotion = reduceMotion, pet = displayedPet())
        root.tint = color()
        root.fraction = (remaining.toDouble() / duration).toFloat().coerceIn(0f, 1f)
        root.invalidate()
        phaseLabel.text = if (state.paused) "PAUSA" else if (phase == CorePhase.FOCUS) "FOCO" else "DESCANSO"
        phaseLabel.setTextColor(color())
        val visible = if (now < revealUntil) View.VISIBLE else View.INVISIBLE
        phaseLabel.visibility = visible; timeLabel.visibility = visible
        renderedRevision = state.revision
    }

    private fun finishTyping() {
        typing?.let { handler.removeCallbacks(it) }; typing = null
        typedLabel?.let {
            it.text = fullQuestion
            if(screen=="comment")commentDeadline=SystemClock.uptimeMillis()+30_000
            else {it.setOnClickListener(null);it.isClickable=false}
        }
        typedLabel = null
    }
    private fun question(value: String, size: Int = 16): TextView {
        finishTyping()
        val view = label(value, size, WHITE, true)
        view.setSingleLine(false); view.maxLines = 2
        view.background = GradientDrawable().apply {
            setColor(Color.rgb(30,24,39));setStroke(1,Color.rgb(119,90,120))
            cornerRadius = 12f*resources.displayMetrics.density
        }
        val pad = (4*resources.displayMetrics.density).roundToInt()
        view.setPadding(pad,0,pad,0)
        if (reduceMotion) return view
        typedLabel = view; fullQuestion = value; view.text = ""
        view.contentDescription = value
        var i = 0
        val job = object : Runnable {
            override fun run() {
                if (typedLabel !== view) return
                i = (i+1).coerceAtMost(value.length); view.text = value.substring(0,i)
                if (i < value.length) handler.postDelayed(this,35) else finishTyping()
            }
        }
        typing = job
        view.setOnClickListener { finishTyping() }
        handler.post(job)
        return view
    }
    private fun slideSprite(view: View, enteringDialogue: Boolean) {
        if (reduceMotion) return
        view.post {
            if (!view.isAttachedToWindow) return@post
            val d=min(root.width,root.height).toFloat()
            view.translationX = if(enteringDialogue) .23f*d else -.23f*d
            view.translationY = if(enteringDialogue) .24f*d else -.24f*d
            view.animate().translationX(0f).translationY(0f).setDuration(260).start()
        }
    }
    private var dialogueSprite: DigiSprite? = null
    private fun animateDialogue() {
        if (screen != "evaluate" && screen != "decision" && screen != "comment") return
        val mood = if (SystemClock.uptimeMillis() < reactionUntil) reaction else DigiSprite.Mood.TALK
        dialogueSprite?.update(spritePhase, Mode.READY, mood, lookToward = 1, reduceMotion = reduceMotion, pet = displayedPet())
    }
    /** Persistent questions with a separate, dismissible text reveal; answers never time out. */
    private fun evaluationScreen() {
        val entering = screen != "evaluate" && screen != "decision"
        finishTyping()
        screen = "evaluate"
        renderedRevision = state.revision
        root = RoundPanel(this, false)
        val creature = DigiSprite(this)
        dialogueSprite = creature
        creature.update(spritePhase, Mode.READY, if(SystemClock.uptimeMillis()<reactionUntil) reaction else DigiSprite.Mood.TALK, lookToward = 1, reduceMotion = reduceMotion, pet = displayedPet())
        root.place(creature, .23f, .07f, .22f, .20f)
        if (state.stage == Stage.REST_EVALUATION) {
            root.place(question("¿Cómo descansaste?", 16), .12f, .27f, .76f, .15f)
            root.place(button("Elegir actividad", 13, true) { chooseActivity() }, .17f, .48f, .66f, .16f)
            root.place(button("Omitir", 13) { commit(Action.RestActivity(null)) }, .29f, .69f, .42f, .14f)
        } else {
            val draft = state.draft ?: EvaluationDraft()
            when {
                draft.worked != Worked.YES -> {
                    root.place(question("¿Estuviste trabajando?", 16), .11f, .27f, .78f, .15f)
                    root.place(button("Sí", 14, true) { commit(Action.SaveDraft(EvaluationDraft(Worked.YES))) }, .15f, .48f, .33f, .16f)
                    root.place(button("No", 14) { commit(Action.Evaluate(Evaluation(Worked.NO))) }, .52f, .48f, .33f, .16f)
                    root.place(button("Omitir", 13) { commit(Action.Evaluate(Evaluation(Worked.OMITTED))) }, .28f, .69f, .44f, .14f)
                }
                draft.score == null -> {
                    root.place(question("Concentración 1–10", 16), .12f, .27f, .76f, .15f)
                    for (i in 1..10) {
                        val col = (i - 1) % 5; val row = (i - 1) / 5
                        root.place(button(i.toString(), 15) {
                            commit(Action.SaveDraft(draft.copy(score = i)))
                        }, .12f + col * .154f, .44f + row * .15f, .14f, .13f)
                    }
                    root.place(button("Omitir", 12) { commit(Action.Evaluate(Evaluation(Worked.OMITTED))) }, .30f, .76f, .40f, .12f)
                }
                else -> {
                    root.place(question("¿Podías continuar?", 16), .12f, .27f, .76f, .15f)
                    root.place(button("Sí", 14, true) { commit(Action.Evaluate(Evaluation(Worked.YES, draft.score, true))) }, .15f, .48f, .33f, .16f)
                    root.place(button("No", 14) { commit(Action.Evaluate(Evaluation(Worked.YES, draft.score, false))) }, .52f, .48f, .33f, .16f)
                    root.place(button("Omitir", 12) { commit(Action.Evaluate(Evaluation(Worked.OMITTED))) }, .28f, .69f, .44f, .14f)
                }
            }
        }
        setContentView(root)
        if (entering) slideSprite(creature, enteringDialogue = true)
    }
    /** Decisions are durable, do not auto-dismiss and must be resolved before the next phase. */
    private fun decisionScreen() {
        val entering = screen != "evaluate" && screen != "decision"
        finishTyping()
        screen = "decision"
        renderedRevision = state.revision
        val revision = state.revision
        root = RoundPanel(this, false)
        val creature = DigiSprite(this)
        dialogueSprite = creature
        creature.update(spritePhase, Mode.READY, if(SystemClock.uptimeMillis()<reactionUntil) reaction else DigiSprite.Mood.TALK, lookToward = 1, reduceMotion = reduceMotion, pet = displayedPet())
        root.place(creature, .23f, .07f, .22f, .20f)
        val proposal = state.adaptation.proposal
        if (proposal != null) {
            val title = if (proposal.toMinutes > proposal.fromMinutes) "¡Vas muy bien!" else "Vamos paso a paso"
            root.place(label(title, 17, WHITE, true), .15f, .26f, .70f, .11f)
            root.place(question("¿Ajustamos el foco?", 14), .14f, .39f, .72f, .10f)
            root.place(label("${proposal.fromMinutes} → ${proposal.toMinutes} min", 20, MINT, true), .18f, .50f, .64f, .13f)
            root.place(button("Aceptar", 13, true) { commit(Action.ResolveProposal(true), revision) }, .12f, .68f, .37f, .15f)
            root.place(button("Mantener", 13) { commit(Action.ResolveProposal(false), revision) }, .51f, .68f, .37f, .15f)
        } else {
            root.place(label("No te preocupes", 17, WHITE, true), .15f, .27f, .70f, .12f)
            root.place(label("El siguiente puede ir mejor.", 13), .12f, .40f, .76f, .10f)
            root.place(question("¿Saltar el descanso?", 15), .14f, .52f, .72f, .11f)
            root.place(button("Saltar", 13) { commit(Action.SkipRest, revision) }, .14f, .68f, .35f, .15f)
            root.place(button("Descansar", 13, true) { commit(Action.KeepRest, revision) }, .51f, .68f, .35f, .15f)
        }
        setContentView(root)
        if (entering) slideSprite(creature, enteringDialogue = true)
    }

    private fun chooseActivity() {
        val values = arrayOf(RestActivity.SWEEP, RestActivity.TIDY, RestActivity.SLEEP, RestActivity.PHONE,
            RestActivity.WHATSAPP, RestActivity.TIKTOK, RestActivity.WALK, RestActivity.MUSIC, RestActivity.NOTHING, RestActivity.OTHER)
        val labels = arrayOf("Barrer", "Ordenar", "Dormir", "Mirar el celular", "WhatsApp", "TikTok", "Caminar", "Escuchar música", "No hacer nada", "Otra")
        val revision = state.revision
        overlay = AlertDialog.Builder(this).setTitle("Actividad principal").setItems(labels) { _, i ->
            commit(Action.RestActivity(values[i]), revision)
        }.setNegativeButton("Volver", null).show()
    }
    private fun openSettings() {
        if (state.stage != Stage.READY || state.adaptation.proposal != null || state.canSkipRest) return
        screen = "settings"
        draftFocus = state.settings.focusMinutes; draftRest = state.settings.restMinutes
        root = RoundPanel(this, false)
        root.place(label("Duraciones", 18, WHITE, true), .20f, .09f, .60f, .13f)
        root.place(label("FOCO · MIN", 11, MINT, true), .26f, .245f, .48f, .08f)
        root.place(button("−", 21) { draftFocus = (draftFocus - 1).coerceAtLeast(10); updateDraft() }, .15f, .33f, .21f, .16f)
        focusValue = label(draftFocus.toString(), 29, WHITE, true)
        root.place(focusValue, .38f, .32f, .24f, .18f)
        root.place(button("+", 21) { draftFocus = (draftFocus + 1).coerceAtMost(90); updateDraft() }, .64f, .33f, .21f, .16f)
        root.place(label("DESCANSO · MIN", 11, BLUE, true), .25f, .51f, .50f, .08f)
        root.place(button("−", 21) { draftRest = (draftRest - 1).coerceAtLeast(1); updateDraft() }, .15f, .59f, .21f, .16f)
        restValue = label(draftRest.toString(), 29, WHITE, true)
        root.place(restValue, .38f, .58f, .24f, .18f)
        root.place(button("+", 21) { draftRest = (draftRest + 1).coerceAtMost(30); updateDraft() }, .64f, .59f, .21f, .16f)
        root.place(button("Guardar", 14, true) {
            screen = ""
            commit(Action.Configure(CoreSettings(draftFocus, draftRest)))
        }, .26f, .79f, .48f, .15f)
        setContentView(root)
        updateDraft()
    }
    private fun updateDraft() { focusValue.text = draftFocus.toString(); restValue.text = draftRest.toString() }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (screen == "settings" || screen == "comment") { screen = ""; showState() }
        else super.onBackPressed()
    }
}
private class RoundPanel(context: Context, private val drawRing: Boolean) : ViewGroup(context) {
    private data class Position(val x: Float, val y: Float, val w: Float, val h: Float)
    private val positions = mutableListOf<Position>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pixelPaint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val shrine by lazy { CelestialBackdrop.create() }
    var fraction = 1f
    var tint = MINT
    init { setWillNotDraw(false); setBackgroundColor(BG) }
    fun place(view: View, x: Float, y: Float, w: Float, h: Float) {
        positions.add(Position(x, y, w, h))
        addView(view)
    }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val d = min(w, h)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            val p = positions[i]
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec((d*p.w).roundToInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((d*p.h).roundToInt(), MeasureSpec.EXACTLY))
        }
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val d = min(width, height)
        val x0 = (width-d)/2f
        val y0 = (height-d)/2f
        for (i in 0 until childCount) {
            val p = positions[i]
            val v = getChildAt(i)
            val x = (x0+d*p.x).roundToInt()
            val y = (y0+d*p.y).roundToInt()
            v.layout(x, y, x+v.measuredWidth, y+v.measuredHeight)
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!drawRing) return
        val d = min(width,height).toFloat()
        val x0=(width-d)/2; val y0=(height-d)/2
        canvas.drawBitmap(shrine,null,RectF(x0,y0,x0+d,y0+d),pixelPaint)
        val inset = d*.036f
        val rect = RectF((width-d)/2+inset, (height-d)/2+inset, (width+d)/2-inset, (height+d)/2-inset)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d*.017f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.rgb(85,61,92)
        canvas.drawOval(rect, paint)
        paint.color = tint
        if (fraction >= .9999f) canvas.drawOval(rect, paint)
        else if (fraction > 0) canvas.drawArc(rect, -90f, 360f*fraction, false, paint)
        if(fraction > 0 && fraction < .9999f) {
            val angle = Math.toRadians(-90.0+360*fraction)
            val sx = rect.centerX()+rect.width()/2*kotlin.math.cos(angle).toFloat()
            val sy = rect.centerY()+rect.height()/2*kotlin.math.sin(angle).toFloat()
            val r = d*.022f
            val path = Path().apply { moveTo(sx,sy-r);lineTo(sx+r*.4f,sy-r*.4f);lineTo(sx+r,sy);lineTo(sx+r*.4f,sy+r*.4f);lineTo(sx,sy+r);lineTo(sx-r*.4f,sy+r*.4f);lineTo(sx-r,sy);lineTo(sx-r*.4f,sy-r*.4f);close() }
            paint.style=Paint.Style.FILL; paint.color=tint;canvas.drawPath(path,paint)
        }
    }
}
