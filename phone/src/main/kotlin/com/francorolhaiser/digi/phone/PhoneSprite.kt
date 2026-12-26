package com.francorolhaiser.digi.phone

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import com.francorolhaiser.digi.core.SpriteAnimation
import kotlin.math.*

/** Pixel-art terrarium + monochrome rendering of the licensed original Chromium sheet. */
internal class PhoneSprite(context:Context,private val celestial:Boolean=true,private val world:TerrariumWorld=TerrariumWorld()):View(context) {
    private val paint=Paint().apply{isAntiAlias=false;isFilterBitmap=false;isDither=false}
    private var mood=SpriteAnimation.IDLE
    private var since=SystemClock.uptimeMillis()
    private var still=false
    private var lastFrame=0L
    private var highlight=Color.rgb(230,195,142)
    init{contentDescription=if(celestial)"Casa de Digi. Toca para hablar." else "Digi";importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_YES}
    companion object {
        private var sheet:Bitmap?=null
        /** Keep original artwork intact on disk. Make pale pixels transparent at render time. */
        @Synchronized private fun image(c:Context):Bitmap=sheet?:c.assets.open("digi/chromium-trex.png").use{
            val b=requireNotNull(BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inScaled=false}))
            require(b.width==528&&b.height==94)
            val px=IntArray(b.width*b.height);b.getPixels(px,0,b.width,0,0,b.width,b.height)
            for(i in px.indices){val p=px[i];px[i]=if(Color.alpha(p)>0&&Color.red(p)<160)Color.WHITE else Color.TRANSPARENT}
            Bitmap.createBitmap(px,b.width,b.height,Bitmap.Config.ARGB_8888).also{b.recycle();sheet=it}
        }
    }
    fun update(animation:SpriteAnimation,reduced:Boolean,accent:Int){
        if(mood!=animation||still!=reduced){mood=animation;still=reduced;since=SystemClock.uptimeMillis()}
        highlight=accent;invalidate()
    }
    private fun rect(c:Canvas,x:Float,y:Float,w:Float,h:Float,color:Int){paint.color=color;c.drawRect(x,y,x+w,y+h,paint)}
    private fun poly(c:Canvas,color:Int,vararg xy:Float){
        val p=Path();p.moveTo(xy[0],xy[1]);for(i in 2 until xy.size step 2)p.lineTo(xy[i],xy[i+1]);p.close();paint.color=color;c.drawPath(p,paint)
    }
    private fun pos(p:TerrariumWorld.Point)=PointF(round(80+(p.u-p.v)*59),round(27+(p.u+p.v)*26))
    private fun pebble(c:Canvas,x:Float,y:Float){rect(c,x-3,y-1,6f,2f,0xff314943.toInt());rect(c,x-2,y-3,4f,2f,0xff52645c.toInt())}
    private fun grass(c:Canvas,x:Float,y:Float){
        rect(c,x,y-3,1f,3f,0xff77906a.toInt());rect(c,x-1,y-2,1f,1f,0xff77906a.toInt());rect(c,x+1,y-4,1f,2f,0xff77906a.toInt())
    }
    private fun drawScene(c:Canvas){
        // A quiet isometric island, static scenery. No texture packs or moving background.
        poly(c,0xff293b39.toInt(),80f,25f,141f,52f,80f,81f,19f,52f)
        poly(c,0xff182b2a.toInt(),19f,52f,80f,81f,80f,89f,19f,60f)
        poly(c,0xff223332.toInt(),141f,52f,80f,81f,80f,89f,141f,60f)
        poly(c,0xff3e5850.toInt(),80f,25f,141f,52f,80f,80f,19f,52f)
        // small shoreline, pond stays outside the navigable sites
        val p=pos(world.shore)
        poly(c,0xff233e46.toInt(),p.x-15,p.y,p.x,p.y-7,p.x+15,p.y,p.x,p.y+8)
        poly(c,0xff4f7c80.toInt(),p.x-12,p.y,p.x,p.y-5,p.x+12,p.y,p.x,p.y+6)
        rect(c,p.x-5,p.y-1,6f,1f,0xff94b9ae.toInt());rect(c,p.x+4,p.y+2,4f,1f,0xff94b9ae.toInt())
        for((u,v) in listOf(.08f to .65f,.30f to .86f,.80f to .86f,.92f to .64f,.75f to .06f)){
            val g=pos(TerrariumWorld.Point(u,v));grass(c,g.x,g.y)
        }
        pebble(c,35f,52f);pebble(c,101f,65f)
        val h=pos(world.home);val x=h.x-7;val y=h.y-3
        // Little stone shelter, with visible doorway and pitched roof.
        poly(c,0xff796954.toInt(),x-12,y-3,x,y+3,x,y-13,x-12,y-19)
        poly(c,0xffa38b70.toInt(),x,y+3,x+13,y-3,x+13,y-19,x,y-13)
        poly(c,0xff996e58.toInt(),x-15,y-17,x,y-10,x+16,y-17,x+1,y-29)
        poly(c,0xffba8b69.toInt(),x-15,y-17,x+1,y-29,x+4,y-23,x,y-10)
        rect(c,x+4,y-9,5f,8f,0xff292b25.toInt())
        rect(c,x-8,y-12,3f,3f,0xffe3c387.toInt())
        val count=world.collected.coerceAtMost(5)
        for(i in 0 until count){rect(c,h.x+8+(i%3)*3,h.y+2+(i/3)*3,2f,2f,highlight)}
        world.food?.let{val f=pos(it);rect(c,f.x-1,f.y-3,3f,3f,0xffdf8670.toInt());rect(c,f.x+1,f.y-4,1f,1f,0xff91c78a.toInt())}
        world.relic?.let{val r=pos(it);poly(c,highlight,r.x,r.y-5,r.x+3,r.y-2,r.x,r.y+1,r.x-3,r.y-2)}
    }
    private fun frame():Int{
        val seconds=if(celestial)world.elapsed else (SystemClock.uptimeMillis()-since)/1000f
        return when {
            still->0
            mood==SpriteAnimation.TALK->if(((SystemClock.uptimeMillis()-since)/180)%4L==1L)1 else 0
            celestial&&world.moving->if((seconds*5).toInt()%2==0)2 else 3
            celestial&&world.intent==TerrariumWorld.Intent.SLEEP->1
            else->if(seconds%4.6f<.16f)1 else 0
        }
    }
    private fun drawDino(c:Canvas,x:Float,y:Float,size:Float,right:Boolean,frame:Int){
        val src=Rect(frame*88,0,(frame+1)*88,94)
        val dst=RectF(x-size*.5f,y-size*94/88,x+size*.5f,y)
        c.save()
        if(!right)c.scale(-1f,1f,x,y)
        paint.color=Color.WHITE;paint.colorFilter=PorterDuffColorFilter(0xfff4efdf.toInt(),PorterDuff.Mode.SRC_IN)
        c.drawBitmap(image(context),src,dst,paint);paint.colorFilter=null
        c.restore()
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        if(width<=0||height<=0)return
        val now=SystemClock.uptimeMillis()
        val dt=if(lastFrame==0L)0f else ((now-lastFrame).coerceAtMost(100L))/1000f
        lastFrame=now
        if(celestial&&!still&&isShown&&windowVisibility==VISIBLE)world.step(dt)
        val w=width.toFloat();val h=height.toFloat()
        if(celestial){
            val scale=min(w/160f,h/98f)
            canvas.save();canvas.translate((w-160*scale)/2,(h-98*scale)/2);canvas.scale(scale,scale)
            drawScene(canvas)
            val p=pos(world.position)
            val sinceSec=(now-since)/1000f
            val jump=if(!still&&(mood==SpriteAnimation.CELEBRATE||mood==SpriteAnimation.HAPPY))abs(sin(sinceSec*6f))*4f else 0f
            val eat=if(!still&&world.intent==TerrariumWorld.Intent.EAT)sin(world.elapsed*9f)*.8f else 0f
            paint.color=0x66334238;canvas.drawOval(p.x-6,p.y-2,p.x+6,p.y+2,paint)
            drawDino(canvas,p.x,p.y-jump+eat,19f,world.facingRight,frame())
            if(world.carried)rect(canvas,p.x+if(world.facingRight)8f else -10f,p.y-7,2f,2f,highlight)
            if(world.intent==TerrariumWorld.Intent.SLEEP){rect(canvas,p.x+6,p.y-23,2f,1f,highlight);rect(canvas,p.x+8,p.y-26,3f,1f,highlight)}
            canvas.restore()
        }else{
            drawDino(canvas,w/2,h*.90f,min(w,h)*.74f,true,frame())
        }
        if(!still&&celestial&&isShown&&windowVisibility==VISIBLE)postInvalidateDelayed(50)
    }
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);lastFrame=0L;if(visibility==VISIBLE)invalidate()}
}
