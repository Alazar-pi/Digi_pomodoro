package com.francorolhaiser.digipomodoro

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.francorolhaiser.digi.core.PetForm
import com.francorolhaiser.digi.core.SpriteAnimation
import kotlin.math.min

/** Approved v4, four original atlases. Nearest-neighbor integer enlargement.
 * Only exterior black is transparent; the frames are never drawn procedurally. */
internal class DigiSprite(context: Context) : View(context) {
    enum class Mood { NORMAL, CELEBRATE, HAPPY, APPROVE, ENCOURAGE, TALK }
    private val paint = Paint().apply { isAntiAlias = false; isFilterBitmap = false; isDither = false }
    private var mood = SpriteAnimation.IDLE
    private var facing = 0
    private var form = PetForm.COCOON
    private var still = false
    private var since = SystemClock.uptimeMillis()
    init {
        contentDescription = "Digi, tu compañero de estudio"
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    fun update(phase: Phase, mode: Mode, nextMood: Mood = Mood.NORMAL, lookToward: Int = 0,
               reduceMotion: Boolean = false, pet: PetForm = PetForm.COCOON) {
        val animation = when(nextMood) {
            Mood.CELEBRATE -> SpriteAnimation.CELEBRATE
            Mood.HAPPY -> SpriteAnimation.HAPPY
            Mood.APPROVE -> SpriteAnimation.APPROVE
            Mood.ENCOURAGE -> SpriteAnimation.ENCOURAGE
            Mood.TALK -> SpriteAnimation.TALK
            Mood.NORMAL -> when {
                mode == Mode.PAUSED -> SpriteAnimation.PAUSE
                mode == Mode.RUNNING && phase == Phase.FOCUS -> SpriteAnimation.FOCUS
                mode == Mode.RUNNING -> SpriteAnimation.REST
                else -> SpriteAnimation.IDLE
            }
        }
        if (animation != mood || facing != lookToward || still != reduceMotion || form != pet) {
            mood = animation; facing = lookToward; form = pet; still = reduceMotion
            since = SystemClock.uptimeMillis()
            invalidate()
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val frame = mood.at(if(still) 0 else SystemClock.uptimeMillis()-since,form)
        val size = 64
        val available = min(width,height)
        val unit = if (available < size) available.toFloat()/size else (available/size).toFloat()
        val side = size*unit
        val x = ((width-side)/2f).toInt().toFloat()
        val y = ((height-side)/2f).toInt().toFloat()
        val src = Rect(frame.column*size,mood.ordinal*size,(frame.column+1)*size,(mood.ordinal+1)*size)
        val bitmap = atlas(context,form)
        canvas.save()
        if(facing < 0) canvas.scale(-1f,1f,width/2f,height/2f)
        canvas.drawBitmap(bitmap,src,RectF(x,y,x+side,y+side),paint)
        canvas.restore()
        if(!still && isShown && windowVisibility == VISIBLE) postInvalidateDelayed(frame.remainingMs)
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if(visibility == VISIBLE) invalidate()
    }
    companion object {
        private val atlases = HashMap<PetForm,Bitmap>()
        private fun atlas(context: Context, form: PetForm): Bitmap = atlases.getOrPut(form) {
            val key = when(form) {
                PetForm.COCOON -> "cocoon"
                PetForm.SERAPH -> "seraph"
                PetForm.OPHANIM -> "ophanim"
                PetForm.CHERUB -> "cherub"
            }
            context.assets.open("digi/$key.png").use {
                requireNotNull(BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply { inScaled=false }))
                    .also { b -> require(b.width==192 && b.height==576) }
            }
        }
    }
}
