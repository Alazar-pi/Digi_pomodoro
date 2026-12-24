package com.francorolhaiser.digipomodoro

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import kotlin.math.min

/** Original 16×16 pixel creature. Four idle poses, integer pixels, no bitmaps or network. */
internal class DigiSprite(context: Context) : View(context) {
    private val pixels = arrayOf(
        "................",
        "...oo......oo...",
        "..ohho....ohho..",
        "..ohhho..ohhho..",
        "...ohhoooohho...",
        "..oohhhhhhhhoo..",
        ".oohhhhhhhhhhoo.",
        ".ohhkhhhhhkhhho.",
        ".ohhkhhhhhkhhho.",
        ".ohpphhkhhpphho.",
        ".ohhhhhhhhhhhho.",
        "..oshhhhhhhhso..",
        "..osssssssssso..",
        "...ooossssooo...",
        "....oo....oo....",
        "................"
    )
    private val paint = Paint().apply { isAntiAlias = false; isDither = false }
    private var currentPhase = Phase.FOCUS
    private var currentMode = Mode.READY
    private var pose = -1
    init {
        contentDescription = "Digi, tu compañero de estudio"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        require(pixels.size == 16 && pixels.all { it.length == 16 })
    }

    fun update(phase: Phase, mode: Mode) {
        val t = SystemClock.uptimeMillis() % 2000
        val frame = when {
            t < 750 -> 0
            t < 1250 -> 1
            t < 1750 -> 2
            else -> 3
        }
        if (pose != frame || phase != currentPhase || mode != currentMode) {
            pose = frame
            currentPhase = phase
            currentMode = mode
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val unit = (min(width, height) / 18).coerceAtLeast(1)
        val x0 = (width - 16 * unit) / 2
        val y0 = (height - 16 * unit) / 2
        // Small breathing motion, a tiny settling pose and a blink.
        val rise = if (pose == 1 || pose == 2) 1 else 0
        val resting = currentPhase == Phase.REST
        val body = if (resting) Color.rgb(136, 193, 255) else Color.rgb(119, 231, 185)
        val shade = if (resting) Color.rgb(74, 124, 182) else Color.rgb(57, 152, 123)
        val outline = if (resting) Color.rgb(42, 69, 108) else Color.rgb(38, 86, 75)
        // Shadow stays on the floor while the sprite bobs.
        paint.color = Color.rgb(30, 47, 50)
        val shadowWidth = if (rise == 1) 8 else 10
        canvas.drawRect(
            (x0 + ((16-shadowWidth)/2) * unit).toFloat(),
            (y0 + 15 * unit).toFloat(),
            (x0 + ((16+shadowWidth)/2) * unit).toFloat(),
            (y0 + 16 * unit).toFloat(), paint
        )
        for (y in pixels.indices) for (x in pixels[y].indices) {
            var tile = pixels[y][x]
            // Open-eye frame, raised frame, smile, and one-frame blink.
            if (pose == 3 && (x == 4 || x == 10) && y == 7 && tile == 'k') tile = 'h'
            if (pose == 2 && y == 10 && (x == 7 || x == 8)) tile = 'k'
            if (tile == '.') continue
            paint.color = when (tile) {
                'o' -> outline
                'h' -> body
                's' -> shade
                'p' -> Color.rgb(255, 179, 153)
                else -> Color.rgb(16, 34, 37)
            }
            val top = y0 + (y - rise) * unit
            val left = x0 + x * unit
            canvas.drawRect(left.toFloat(), top.toFloat(), (left + unit).toFloat(), (top + unit).toFloat(), paint)
        }
    }
}
