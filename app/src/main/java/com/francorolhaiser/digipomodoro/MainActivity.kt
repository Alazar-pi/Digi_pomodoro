package com.francorolhaiser.digipomodoro

import android.Manifest
import android.app.Activity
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
    private lateinit var reset: Button
    private lateinit var switch: Button
    private lateinit var settings: Button
    private lateinit var focusValue: TextView
    private lateinit var restValue: TextView
    private var settingScreen = false
    private var draftFocus = 25
    private var draftRest = 5
    private var state = TimerState()
    private var renderedMode: Mode? = null
    private var renderedPhase: Phase? = null

    private val tick = object : Runnable {
        override fun run() {
            state = TimerStore.reconcile(this@MainActivity)
            if (!settingScreen) render()
            handler.postDelayed(this, 250L)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TimerStore.createChannel(this)
        state = TimerStore.reconcile(this, reschedule = true)
        mainScreen()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("notificationAsked", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notificationAsked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }
    override fun onResume() {
        super.onResume()
        state = TimerStore.reconcile(this, reschedule = true)
        handler.removeCallbacks(tick)
        handler.post(tick)
    }
    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }
    private fun color() = if (state.phase == Phase.FOCUS) MINT else BLUE

    private fun label(value: String, textSize: Int, tint: Int = WHITE, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            setTextColor(tint)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setSingleLine(true)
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
            setPadding(0, 0, 0, 0); includeFontPadding = false
            setSingleLine(true)
            setAutoSizeTextTypeUniformWithConfiguration(9, textSize, 1, TypedValue.COMPLEX_UNIT_SP)
            setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
            setTextColor(if (primary) BG else WHITE)
            background = pill(if (primary) color() else PANEL)
            setOnClickListener { action() }
        }
    private fun commit(s: TimerState) {
        state = TimerStore.replace(this, s)
        TimerStore.clearNotification(this)
        render()
    }
    private fun mainScreen() {
        settingScreen = false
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
            state = TimerStore.reconcile(this)
            when (state.mode) {
                Mode.RUNNING -> commit(state.pause(TimerStore.clock(this)))
                else -> {
                    commit(state.start(TimerStore.clock(this)))
                    if (!TimerStore.exactAllowed(this)) {
                        Toast.makeText(this, "Permite alarmas exactas para avisos puntuales", Toast.LENGTH_LONG).show()
                        if (Build.VERSION.SDK_INT >= 31) runCatching {
                            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                        }
                    }
                }
            }
        }
        root.place(start, .18f, .61f, .64f, .155f)
        reset = button("↻", 20) { state = TimerStore.reconcile(this); commit(state.reset()) }
        reset.contentDescription = "Reiniciar temporizador"
        root.place(reset, .235f, .775f, .19f, .135f)
        switch = button("Descanso", 12) { state = TimerStore.reconcile(this); commit(state.switchPhase()) }
        root.place(switch, .445f, .775f, .32f, .135f)
        setContentView(root)
        renderedMode = null; renderedPhase = null
        render()
    }
    private fun render() {
        if (settingScreen) return
        val remaining = state.remaining(TimerStore.clock(this))
        val sec = ceil(remaining / 1000.0).toInt()
        val text = String.format(Locale.ROOT, "%02d:%02d", sec / 60, sec % 60)
        if (timeLabel.text.toString() != text) timeLabel.text = text
        digi.update(state.phase, state.mode)
        root.tint = color()
        root.fraction = (remaining.toDouble() / state.durationMs).toFloat().coerceIn(0f, 1f)
        root.invalidate()
        if (renderedMode == state.mode && renderedPhase == state.phase) return
        renderedMode = state.mode; renderedPhase = state.phase
        phaseLabel.text = if (state.phase == Phase.FOCUS) "FOCO" else "DESCANSO"
        phaseLabel.setTextColor(color())
        start.background = pill(color())
        start.text = when (state.mode) {
            Mode.READY -> "Iniciar"
            Mode.RUNNING -> "Pausar"
            Mode.PAUSED -> "Continuar"
        }
        settings.isEnabled = state.mode == Mode.READY
        reset.isEnabled = state.mode != Mode.READY
        switch.isEnabled = state.mode == Mode.READY
        for (b in listOf(settings, reset, switch)) b.alpha = if (b.isEnabled) 1f else .35f
        switch.text = if (state.phase == Phase.FOCUS) "Descanso" else "Foco"
        switch.contentDescription = if (state.phase == Phase.FOCUS) "Cambiar a descanso" else "Cambiar a foco"
    }
    private fun openSettings() {
        if (state.mode != Mode.READY) return
        settingScreen = true
        draftFocus = state.focusMinutes
        draftRest = state.restMinutes
        root = RoundPanel(this, false)
        root.place(label("Duraciones", 18, WHITE, true), .20f, .09f, .60f, .13f)
        root.place(label("FOCO · MIN", 11, MINT, true), .26f, .245f, .48f, .08f)
        root.place(button("−", 21) { draftFocus = (draftFocus - 1).coerceAtLeast(1); updateDraft() }.apply {
            contentDescription = "Reducir minutos de foco"
        }, .15f, .33f, .21f, .16f)
        focusValue = label(draftFocus.toString(), 29, WHITE, true)
        root.place(focusValue, .38f, .32f, .24f, .18f)
        root.place(button("+", 21) { draftFocus = (draftFocus + 1).coerceAtMost(90); updateDraft() }.apply {
            contentDescription = "Aumentar minutos de foco"
        }, .64f, .33f, .21f, .16f)
        root.place(label("DESCANSO · MIN", 11, BLUE, true), .25f, .51f, .50f, .08f)
        root.place(button("−", 21) { draftRest = (draftRest - 1).coerceAtLeast(1); updateDraft() }.apply {
            contentDescription = "Reducir minutos de descanso"
        }, .15f, .59f, .21f, .16f)
        restValue = label(draftRest.toString(), 29, WHITE, true)
        root.place(restValue, .38f, .58f, .24f, .18f)
        root.place(button("+", 21) { draftRest = (draftRest + 1).coerceAtMost(30); updateDraft() }.apply {
            contentDescription = "Aumentar minutos de descanso"
        }, .64f, .59f, .21f, .16f)
        root.place(button("Guardar", 14, true) {
            state = TimerStore.replace(this, state.withDurations(draftFocus, draftRest))
            mainScreen()
        }, .26f, .79f, .48f, .15f)
        setContentView(root)
        updateDraft()
    }
    private fun updateDraft() {
        focusValue.text = draftFocus.toString()
        restValue.text = draftRest.toString()
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (settingScreen) mainScreen() else super.onBackPressed()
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
