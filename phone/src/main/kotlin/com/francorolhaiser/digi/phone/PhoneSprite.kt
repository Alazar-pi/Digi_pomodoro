package com.francorolhaiser.digi.phone

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.francorolhaiser.digi.core.PetForm
import com.francorolhaiser.digi.core.SpriteAnimation
import kotlin.math.min

/** Displays the approved 64×64 atlas, without interpolation or artwork changes. */
internal class PhoneSprite(context:Context,private val celestial:Boolean=true):View(context) {
    private val paint=Paint().apply{isAntiAlias=false;isFilterBitmap=false;isDither=false}
    private val backdrop=Paint(Paint.ANTI_ALIAS_FLAG)
    private var mood=SpriteAnimation.IDLE
    private var since=SystemClock.uptimeMillis()
    private var still=false
    private var highlight=Color.rgb(230,195,142)
    init{contentDescription="Digi, tu compañero de concentración";importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES}
    companion object{
        private var atlas:Bitmap?=null
        @Synchronized private fun image(c:Context):Bitmap=atlas?:c.assets.open("digi/seraph.png").use{
            requireNotNull(BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inScaled=false})).also{atlas=it}
        }
    }
    fun update(animation:SpriteAnimation,reduced:Boolean,accent:Int){
        if(mood!=animation||still!=reduced){mood=animation;still=reduced;since=SystemClock.uptimeMillis()}
        highlight=accent;invalidate()
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        if(width<=0||height<=0)return
        val w=width.toFloat();val h=height.toFloat()
        if(celestial){
            backdrop.shader=RadialGradient(w/2,h*.48f,min(w,h)*.57f,intArrayOf(0xff43314e.toInt(),0xff21172a.toInt(),0x000d0b12),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
            canvas.drawRect(0f,0f,w,h,backdrop);backdrop.shader=null
            val points=arrayOf(.14f to .23f,.84f to .19f,.22f to .72f,.8f to .76f,.32f to .08f,.67f to .11f)
            for((i,p) in points.withIndex()){
                val x=p.first*w;val y=p.second*h;val r=resources.displayMetrics.density*(if(i<2)2.8f else 1.4f)
                val path=Path().apply{moveTo(x,y-r);quadTo(x,y,x+r,y);quadTo(x,y,x,y+r);quadTo(x,y,x-r,y);quadTo(x,y,x,y-r);close()}
                backdrop.color=highlight;backdrop.alpha=150;canvas.drawPath(path,backdrop);backdrop.alpha=255
            }
            backdrop.color=0x24b8a2ca;canvas.drawOval(w*.32f,h*.94f,w*.68f,h*.975f,backdrop)
        }
        val frame=mood.at(if(still)0 else SystemClock.uptimeMillis()-since,PetForm.SERAPH)
        val available=min(w,h*(if(celestial).84f else .98f));val factor=if(available>=64)(available.toInt()/64).toFloat() else available/64
        val side=64*factor;val x=((w-side)/2).toInt().toFloat();val y=((h-side)/2-(if(celestial)h*.04f else 0f)).toInt().toFloat()
        val src=Rect(frame.column*64,mood.ordinal*64,(frame.column+1)*64,(mood.ordinal+1)*64)
        canvas.drawBitmap(image(context),src,RectF(x,y,x+side,y+side),paint)
        if(!still&&isShown&&windowVisibility==VISIBLE)postInvalidateDelayed(frame.remainingMs)
    }
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE)invalidate()}
}
