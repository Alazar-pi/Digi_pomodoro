package com.francorolhaiser.digipomodoro

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.francorolhaiser.digi.core.PetForm
import kotlin.math.min

/** Handmade, original 32×32 capullo based on the approved celestial cocoon concept.
 * Frames are drawn to a pixel grid once and displayed using nearest-neighbour scaling. */
internal class DigiSprite(context: Context) : View(context) {
    enum class Mood { NORMAL, CELEBRATE, HAPPY, APPROVE, ENCOURAGE, TALK }
    private val paint = Paint().apply { isAntiAlias = false; isFilterBitmap = false; isDither = false }
    private var currentPhase = Phase.FOCUS
    private var currentMode = Mode.READY
    private var pose = -1
    private var mood = Mood.NORMAL
    private var inward = 0
    private var form = PetForm.COCOON
    private val frames = HashMap<String, Bitmap>()
    init {
        contentDescription = "Digi, tu compañero de estudio"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    fun update(phase: Phase, mode: Mode, nextMood: Mood = Mood.NORMAL, lookToward: Int = 0, reduceMotion: Boolean = false, pet: PetForm = PetForm.COCOON) {
        val t = SystemClock.uptimeMillis() % 2000
        val frame = if (reduceMotion) 0 else when {
            t < 750 -> 0; t < 1250 -> 1; t < 1750 -> 2; else -> 3
        }
        if (pose != frame || phase != currentPhase || mode != currentMode || mood != nextMood || inward != lookToward || form != pet) {
            pose = frame; currentPhase = phase; currentMode = mode; mood = nextMood; inward = lookToward; form = pet
            invalidate()
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = if(form == PetForm.COCOON) 32 else 48
        val unit = min(width, height).let { if (it < size) it.toFloat()/size else (it/size).toFloat() }
        val x0 = (width - size * unit) / 2f
        val y0 = (height - size * unit) / 2f
        val key = "$form/$pose/$currentPhase/$currentMode/$mood/$inward"
        // Cache only a small number of frames to avoid repeated allocations.
        if (frames.size >= 40 && !frames.containsKey(key)) frames.clear()
        val bitmap = frames.getOrPut(key) {
            if(form == PetForm.COCOON) makeFrame(pose.coerceAtLeast(0))
            else EvolutionArt.frame(form,pose.coerceAtLeast(0),mood,inward,
                currentPhase==Phase.REST && currentMode==Mode.RUNNING && mood==Mood.NORMAL,
                currentPhase==Phase.FOCUS && currentMode==Mode.RUNNING && mood==Mood.NORMAL)
        }
        canvas.drawBitmap(bitmap, null, RectF(x0,y0,x0+size*unit,y0+size*unit), paint)
    }
    private fun makeFrame(frame: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(32,32,Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val p = Paint().apply { isAntiAlias = false }
        fun rect(x:Int,y:Int,w:Int,h:Int,color:Int) {
            p.color=color;c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)
        }
        fun oval(l:Int,t:Int,r:Int,b:Int,color:Int) {
            p.color=color;c.drawOval(l.toFloat(),t.toFloat(),r.toFloat(),b.toFloat(),p)
        }
        fun poly(color:Int,vararg xy:Int) {
            p.color=color
            val path=Path();path.moveTo(xy[0].toFloat(),xy[1].toFloat())
            for(i in 2 until xy.size step 2)path.lineTo(xy[i].toFloat(),xy[i+1].toFloat())
            path.close();c.drawPath(path,p)
        }
        val cream = Color.rgb(255,239,211); val highlight = Color.rgb(255,249,231)
        val mid = Color.rgb(205,173,163); val low = Color.rgb(133,116,151)
        val dark = Color.rgb(61,51,77); val gold = Color.rgb(244,183,65)
        val night = Color.rgb(18,15,28)
        val sleeping = currentPhase == Phase.REST && currentMode == Mode.RUNNING && mood == Mood.NORMAL
        val focused = currentPhase == Phase.FOCUS && currentMode == Mode.RUNNING && mood == Mood.NORMAL
        val rise = when {
            mood == Mood.CELEBRATE || mood == Mood.HAPPY -> if (frame in 1..2) 2 else 0
            sleeping || focused || currentMode == Mode.PAUSED -> 0
            frame in 1..2 -> 1
            else -> 0
        }
        c.save(); c.translate(0f,-rise.toFloat())
        // Halo, separately shaded.
        rect(11,2,10,1,gold);rect(9,3,2,2,gold);rect(21,3,2,2,gold)
        rect(11,5,10,1,gold);rect(12,2,8,1,highlight)
        // Rounded cocoon body, layered folded feathers.
        oval(5,11,27,30,dark);oval(6,12,26,29,low);oval(7,11,25,27,mid)
        oval(8,11,24,25,cream);oval(11,12,21,22,night)
        // Left wing fan and mirrored right wing, with distinct primary feather tips.
        fun leftWing() {
            poly(dark,15,8,11,7,7,10,3,15,3,19,7,18,6,22,10,20,12,18,15,13)
            poly(mid,15,8,11,8,7,11,4,16,4,18,8,16,7,20,10,19,13,15)
            poly(cream,15,8,11,8,8,10,5,14,4,16,9,14,8,17,12,15,14,12)
            poly(highlight,14,8,11,9,8,11,6,14,10,12,13,10)
            poly(cream,8,18,9,17,12,19,15,24,14,27,11,25)
        }
        leftWing();c.save();c.translate(32f,0f);c.scale(-1f,1f);leftWing();c.restore()
        poly(low,8,23,12,27,16,29,20,27,24,23,20,25,16,26,12,25)
        poly(cream,10,22,13,23,16,25,19,23,22,22,21,25,16,27,11,25)
        // Two tiny eyes turn toward the dialogue; a blink or closed eyes for rest.
        val eyeY=17
        val gaze=inward.coerceIn(-1,1)
        val eyeColor=if(mood==Mood.CELEBRATE || mood==Mood.APPROVE) Color.rgb(255,224,123) else highlight
        if(sleeping || frame==3 && mood==Mood.NORMAL) {
            rect(12+gaze,eyeY+1,2,1,eyeColor);rect(18+gaze,eyeY+1,2,1,eyeColor)
        } else {
            rect(12+gaze,eyeY,2,2,eyeColor);rect(18+gaze,eyeY,2,2,eyeColor)
            if(mood==Mood.TALK && frame in 1..2)rect(15,20,2,1,mid)
        }
        c.restore()
        if(mood==Mood.CELEBRATE || mood==Mood.APPROVE || mood==Mood.HAPPY) {
            fun star(x:Int,y:Int) { rect(x,y-1,1,3,gold);rect(x-1,y,3,1,gold);rect(x,y,1,1,highlight) }
            star(3,7+frame); if(mood!=Mood.APPROVE)star(28,10-frame)
            if(mood==Mood.CELEBRATE){star(3,25-frame);star(28,23+frame)}
        }
        if(mood==Mood.ENCOURAGE && frame in 1..2) { rect(27,9,1,3,cream);rect(26,10,3,1,cream) }
        return bitmap
    }
}
