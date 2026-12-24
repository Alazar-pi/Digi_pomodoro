package com.francorolhaiser.digipomodoro

import android.Manifest
import android.app.Activity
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
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

private val BG = Color.rgb(9, 14, 18)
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
    private lateinit var start: Button
    private lateinit var finish: Button
    private lateinit var skip: Button
    private lateinit var settings: Button
    private lateinit var focusValue: TextView
    private lateinit var restValue: TextView
    private var screen = ""
    private var draftFocus = 25
    private var draftRest = 5
    private var state = State()
    private var renderedRevision = -1L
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
                state = WearEngine.reconcile(this@MainActivity)
                showState()
            } catch (e: Exception) { showError(); return }
            handler.postDelayed(this, 250L)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TimerStore.createChannel(this)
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
        handler.removeCallbacks(tick)
        if (screen != "error") handler.post(tick)
    }
    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }
    private fun reload() {
        try { state = WearEngine.reconcile(this, reschedule = true); screen = ""; showState() }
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
    private fun color() = if (phase == CorePhase.FOCUS) MINT else BLUE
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
            showState()
        } catch (e: Exception) { showError() }
    }
    private fun showState() {
        if (evaluation) {
            if (screen != "evaluate" || renderedRevision != state.revision) evaluationScreen()
        } else if (state.adaptation.proposal != null || state.canSkipRest) {
            if (screen != "decision" || renderedRevision != state.revision) decisionScreen()
        } else if (screen == "settings" && state.stage == Stage.READY) {
            // Do not overwrite user edits while they are in the settings screen.
        } else {
            if (screen != "timer") mainScreen()
            renderTimer()
        }
    }
    private fun mainScreen() {
        screen = "timer"
        root = RoundPanel(this, true)
        phaseLabel = label("", 13, MINT, true)
        root.place(phaseLabel, .26f, .08f, .48f, .115f)
        settings = button("⚙", 19) { openSettings() }
        settings.contentDescription = "Ajustar duración"
        root.place(settings, .70f, .16f, .145f, .145f)
        digi = DigiSprite(this)
        root.place(digi, .28f, .18f, .44f, .28f)
        timeLabel = label("25:00", 42, WHITE, true)
        root.place(timeLabel, .15f, .455f, .70f, .15f)
        start = button("Iniciar", 16, true) {
            val action = when { state.running -> Action.Pause; state.paused -> Action.Resume; else -> Action.Start }
            commit(action)
            if (state.running && !TimerStore.exactAllowed(this)) {
                Toast.makeText(this, "Los avisos pueden retrasarse sin alarmas exactas", Toast.LENGTH_SHORT).show()
            }
        }
        root.place(start, .18f, .61f, .64f, .155f)
        finish = button("Terminar", 12) { confirmFinish() }
        finish.contentDescription = "Terminar antes o cancelar"
        root.place(finish, .20f, .775f, .29f, .135f)
        skip = button("Saltar", 12) {
            val revision = state.revision
            AlertDialog.Builder(this).setTitle("¿Saltar el descanso?")
                .setPositiveButton("Sí") { _, _ -> commit(Action.SkipRest, revision) }
                .setNegativeButton("No", null).show()
        }
        root.place(skip, .51f, .775f, .29f, .135f)
        setContentView(root)
        renderedRevision = -1L
    }
    private fun confirmFinish() {
        if (!state.running && !state.paused) return
        val revision = state.revision
        AlertDialog.Builder(this).setTitle("¿Finalizar la fase?")
            .setItems(arrayOf("Terminar antes", "Cancelar fase", "Volver")) { _, index ->
                if (index == 0) commit(Action.Finish(true), revision)
                else if (index == 1) commit(Action.Finish(false), revision)
            }.show()
    }
    private fun renderTimer() {
        val remaining = state.remaining(WearEngine.clock(this))
        val duration = state.active?.plannedMs ?: state.settings.duration(state.readyPhase)
        val sec = ceil(remaining / 1000.0).toInt()
        timeLabel.text = String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60)
        digi.update(spritePhase, spriteMode)
        root.tint = color()
        root.fraction = (remaining.toDouble() / duration).toFloat().coerceIn(0f, 1f)
        root.invalidate()
        if (renderedRevision == state.revision) return
        renderedRevision = state.revision
        phaseLabel.text = if (phase == CorePhase.FOCUS) "FOCO" else "DESCANSO"
        phaseLabel.setTextColor(color())
        start.background = pill(color())
        start.text = if (state.running) "Pausar" else if (state.paused) "Continuar" else "Iniciar"
        settings.isEnabled = state.stage == Stage.READY
        finish.visibility = if (state.running || state.paused) View.VISIBLE else View.INVISIBLE
        skip.visibility = if (state.canSkipRest) View.VISIBLE else View.INVISIBLE
        settings.alpha = if (settings.isEnabled) 1f else .35f
    }

    /** Functional interim questions; the celestial transition, bubbles and typing effect are P3. */
    private fun evaluationScreen() {
        screen = "evaluate"
        renderedRevision = state.revision
        root = RoundPanel(this, false)
        val creature = DigiSprite(this)
        creature.update(spritePhase, Mode.READY)
        root.place(creature, .39f, .08f, .22f, .18f)
        if (state.stage == Stage.REST_EVALUATION) {
            root.place(label("¿Cómo descansaste?", 16, WHITE, true), .12f, .27f, .76f, .15f)
            root.place(button("Elegir actividad", 13, true) { chooseActivity() }, .17f, .48f, .66f, .16f)
            root.place(button("Omitir", 13) { commit(Action.RestActivity(null)) }, .29f, .69f, .42f, .14f)
        } else {
            val draft = state.draft ?: EvaluationDraft()
            when {
                draft.worked != Worked.YES -> {
                    root.place(label("¿Estuviste trabajando?", 16, WHITE, true), .11f, .27f, .78f, .15f)
                    root.place(button("Sí", 14, true) { commit(Action.SaveDraft(EvaluationDraft(Worked.YES))) }, .15f, .48f, .33f, .16f)
                    root.place(button("No", 14) { commit(Action.Evaluate(Evaluation(Worked.NO))) }, .52f, .48f, .33f, .16f)
                    root.place(button("Omitir", 13) { commit(Action.Evaluate(Evaluation(Worked.OMITTED))) }, .28f, .69f, .44f, .14f)
                }
                draft.score == null -> {
                    root.place(label("Concentración 1–10", 16, WHITE, true), .12f, .27f, .76f, .15f)
                    for (i in 1..10) {
                        val col = (i - 1) % 5; val row = (i - 1) / 5
                        root.place(button(i.toString(), 15) {
                            commit(Action.SaveDraft(draft.copy(score = i)))
                        }, .12f + col * .154f, .44f + row * .15f, .14f, .13f)
                    }
                    root.place(button("Omitir", 12) { commit(Action.Evaluate(Evaluation(Worked.OMITTED))) }, .30f, .76f, .40f, .12f)
                }
                else -> {
                    root.place(label("¿Podías continuar?", 16, WHITE, true), .12f, .27f, .76f, .15f)
                    root.place(button("Sí", 14, true) { commit(Action.Evaluate(Evaluation(Worked.YES, draft.score, true))) }, .15f, .48f, .33f, .16f)
                    root.place(button("No", 14) { commit(Action.Evaluate(Evaluation(Worked.YES, draft.score, false))) }, .52f, .48f, .33f, .16f)
                    root.place(button("Omitir", 12) { commit(Action.Evaluate(Evaluation(Worked.OMITTED))) }, .28f, .69f, .44f, .14f)
                }
            }
        }
        setContentView(root)
    }
    /** Decisions are durable, do not auto-dismiss and must be resolved before the next phase. */
    private fun decisionScreen() {
        screen = "decision"
        renderedRevision = state.revision
        val revision = state.revision
        root = RoundPanel(this, false)
        val creature = DigiSprite(this)
        creature.update(spritePhase, Mode.READY)
        root.place(creature, .39f, .08f, .22f, .18f)
        val proposal = state.adaptation.proposal
        if (proposal != null) {
            val title = if (proposal.toMinutes > proposal.fromMinutes) "¡Vas muy bien!" else "Vamos paso a paso"
            root.place(label(title, 17, WHITE, true), .15f, .26f, .70f, .11f)
            root.place(label("¿Ajustamos el foco?", 14), .14f, .39f, .72f, .10f)
            root.place(label("${proposal.fromMinutes} → ${proposal.toMinutes} min", 20, MINT, true), .18f, .50f, .64f, .13f)
            root.place(button("Aceptar", 13, true) { commit(Action.ResolveProposal(true), revision) }, .12f, .68f, .37f, .15f)
            root.place(button("Mantener", 13) { commit(Action.ResolveProposal(false), revision) }, .51f, .68f, .37f, .15f)
        } else {
            root.place(label("No te preocupes", 17, WHITE, true), .15f, .27f, .70f, .12f)
            root.place(label("El siguiente puede ir mejor.", 13), .12f, .40f, .76f, .10f)
            root.place(label("¿Saltar el descanso?", 15), .14f, .52f, .72f, .11f)
            root.place(button("Saltar", 13) { commit(Action.SkipRest, revision) }, .14f, .68f, .35f, .15f)
            root.place(button("Descansar", 13, true) { commit(Action.KeepRest, revision) }, .51f, .68f, .35f, .15f)
        }
        setContentView(root)
    }

    private fun chooseActivity() {
        val values = arrayOf(RestActivity.SWEEP, RestActivity.TIDY, RestActivity.SLEEP, RestActivity.PHONE,
            RestActivity.WHATSAPP, RestActivity.TIKTOK, RestActivity.WALK, RestActivity.OTHER)
        val labels = arrayOf("Barrer", "Ordenar", "Dormir", "Mirar el celular", "WhatsApp", "TikTok", "Caminar", "Otra")
        val revision = state.revision
        AlertDialog.Builder(this).setTitle("Actividad principal").setItems(labels) { _, i ->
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
        if (screen == "settings") { screen = ""; showState() }
        else super.onBackPressed()
    }
}
private class RoundPanel(context: Context, private val drawRing: Boolean) : ViewGroup(context) {
    private data class Position(val x: Float, val y: Float, val w: Float, val h: Float)
    private val positions = mutableListOf<Position>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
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
        val inset = d*.036f
        val rect = RectF((width-d)/2+inset, (height-d)/2+inset, (width+d)/2-inset, (height+d)/2-inset)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d*.017f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = PANEL
        canvas.drawOval(rect, paint)
        paint.color = tint
        if (fraction >= .9999f) canvas.drawOval(rect, paint)
        else if (fraction > 0) canvas.drawArc(rect, -90f, 360f*fraction, false, paint)
    }
}
