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
    private var highlight=Color.rgb(180,211,171)
    private var visualTime=0f
    private var nextBlink=2.1f+kotlin.random.Random.nextFloat()*3.4f
    private var blinkUntil=-1f
    private var blinking=false
    private val crystalColors=IntArray(CrystalCollection.LEVELS){i->val shade=255-(255*i/8);Color.rgb(shade,shade,shade)}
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
    private fun pos(p:TerrariumWorld.Point,lowered:Boolean=false)=PointF(round(80+(p.u-p.v)*59),round(27+(p.u+p.v)*26-(if(lowered)0f else world.elevation(p))))
    private fun surface(c:Canvas,u0:Float,u1:Float,color:Int){
        val a=pos(TerrariumWorld.Point(u0,0f));val b=pos(TerrariumWorld.Point(u1,0f))
        val d=pos(TerrariumWorld.Point(u0,1f));val e=pos(TerrariumWorld.Point(u1,1f))
        poly(c,color,a.x,a.y,b.x,b.y,e.x,e.y,d.x,d.y)
    }
    private fun crystal(c:Canvas,x:Float,y:Float,color:Int){
        // A boundary keeps the final black tier readable on dark terrain.
        poly(c,0xff93a79d.toInt(),x,y-3,x+3,y,x,y+3,x-3,y)
        poly(c,color,x,y-2,x+2,y,x,y+2,x-2,y)
    }
    private fun pebble(c:Canvas,x:Float,y:Float){rect(c,x-3,y-1,6f,2f,0xff314943.toInt());rect(c,x-2,y-3,4f,2f,0xff52645c.toInt())}
    private fun grass(c:Canvas,x:Float,y:Float){
        rect(c,x,y-3,1f,3f,0xff77906a.toInt());rect(c,x-1,y-2,1f,1f,0xff77906a.toInt());rect(c,x+1,y-4,1f,2f,0xff77906a.toInt())
    }
    private fun drawScene(c:Canvas){
        // A quiet sloping island, with a raised plateau and an actual navigable incline.
        poly(c,0xff182b2a.toInt(),21f,53f,80f,79f,80f,88f,21f,62f)
        val high=pos(TerrariumWorld.Point(1f,0f));val highFront=pos(TerrariumWorld.Point(1f,1f))
        val slope0=pos(TerrariumWorld.Point(.53f,1f));val slope1=pos(TerrariumWorld.Point(.71f,1f))
        poly(c,0xff263d34.toInt(),slope0.x,slope0.y,slope1.x,slope1.y,highFront.x,highFront.y,80f,88f,slope0.x,slope0.y+9)
        poly(c,0xff31483a.toInt(),high.x,high.y,highFront.x,highFront.y,80f,88f,139f,62f)
        surface(c,0f,.53f,0xff3e5850.toInt())
        surface(c,.53f,.59f,0xff475f50.toInt())
        surface(c,.59f,.65f,0xff536a55.toInt())
        surface(c,.65f,.71f,0xff5a705a.toInt())
        surface(c,.71f,1f,0xff627b60.toInt())
        // Tiny spring on the plateau instead of the former large pond.
        val p=pos(world.water)
        poly(c,0xff304942.toInt(),p.x-8,p.y,p.x,p.y-4,p.x+8,p.y,p.x,p.y+4)
        poly(c,0xff658e90.toInt(),p.x-6,p.y,p.x,p.y-3,p.x+6,p.y,p.x,p.y+3)
        rect(c,p.x-3,p.y-1,4f,1f,0xffc1e0d8.toInt())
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
        // Each row is a different shade; eight at most, except the final black tier.
        val counts=CrystalCollection.tiers(world.collected)
        var row=0
        for(i in counts.indices){
            val k=counts[i].coerceAtMost(8L).toInt()
            if(k==0)continue
            for(j in 0 until k)crystal(c,h.x-15-j*4,h.y+4+row*5,crystalColors[i])
            row++
        }
        world.food?.let{val f=pos(it);rect(c,f.x-1,f.y-3,3f,3f,0xffdf8670.toInt());rect(c,f.x+1,f.y-4,1f,1f,0xff91c78a.toInt())}
        world.relic?.let{val r=pos(it);crystal(c,r.x,r.y-2,crystalColors[0])}
        // Count is deliberately tiny and doesn't compete with the Pomodoro.
        paint.color=0xffa4b6ac.toInt();paint.textSize=5f;paint.typeface=Typeface.MONOSPACE
        paint.textAlign=Paint.Align.LEFT
        c.drawText("Cristales: ${world.collected}",8f,95f,paint)
        paint.typeface=Typeface.DEFAULT
    }
    private fun frame():Int{
        if(still)return 0
        if(celestial&&world.moving)return if((world.distanceWalked*20).toInt()%2==0)2 else 3
        if(celestial&&world.intent==TerrariumWorld.Intent.SLEEP)return 1
        return if(blinking)1 else 0
    }
    private fun mouthOpen():Boolean{
        if(still)return false
        if(mood==SpriteAnimation.TALK)return (visualTime*5.2f).toInt()%3!=2
        if(celestial&&world.intent==TerrariumWorld.Intent.EAT)return (visualTime*4.7f).toInt()%2==0
        if(celestial&&world.intent==TerrariumWorld.Intent.DRINK)return (visualTime*3.1f).toInt()%2==0
        return false
    }
    private fun drawDino(c:Canvas,x:Float,y:Float,size:Float,right:Boolean,frame:Int){
        val src=Rect(frame*88,0,(frame+1)*88,94)
        val dst=RectF(x-size*.5f,y-size*94/88,x+size*.5f,y)
        c.save()
        if(!right)c.scale(-1f,1f,x,y)
        val sleepy=celestial&&world.intent==TerrariumWorld.Intent.SLEEP
        if(!still){
            if(sleepy)c.scale(1f,.91f,x,y)
            if(celestial&&world.intent==TerrariumWorld.Intent.DRINK)c.rotate(8f,x,y-size*.18f)
            if(celestial&&world.intent==TerrariumWorld.Intent.EAT)c.rotate(sin(visualTime*7f)*3f,x,y-size*.18f)
        }
        paint.color=Color.WHITE;paint.colorFilter=PorterDuffColorFilter(0xfff4efdf.toInt(),PorterDuff.Mode.SRC_IN)
        c.drawBitmap(image(context),src,dst,paint);paint.colorFilter=null
        // The licensed sheet remains untouched; the neutral mouth and blinks are tiny runtime gestures.
        val pixel=size/44f
        if(!mouthOpen())rect(c,dst.left+32*pixel,dst.top+13*pixel,6*pixel,2*pixel,0xfff4efdf.toInt())
        if(blinking&&frame in 2..3)rect(c,dst.left+26*pixel,dst.top+5*pixel,2*pixel,2*pixel,0xfff4efdf.toInt())
        c.restore()
    }
    override fun onDraw(canvas:Canvas){
        super.onDraw(canvas)
        if(width<=0||height<=0)return
        val now=SystemClock.uptimeMillis()
        val dt=if(lastFrame==0L)0f else ((now-lastFrame).coerceAtMost(100L))/1000f
        lastFrame=now
        if(!still&&isShown&&windowVisibility==VISIBLE){
            visualTime+=dt
            if(visualTime>=nextBlink){blinkUntil=visualTime+.10f+kotlin.random.Random.nextFloat()*.14f;nextBlink=blinkUntil+1.5f+kotlin.random.Random.nextFloat()*5.6f}
            blinking=visualTime<blinkUntil
            if(celestial)world.step(dt)
        }else blinking=false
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
            val walkBob=if(!still&&world.moving)abs(sin(world.distanceWalked*46f))*.7f else 0f
            drawDino(canvas,p.x,p.y-jump+eat-walkBob,19f,world.facingRight,frame())
            if(world.carried)crystal(canvas,p.x+if(world.facingRight)8f else -8f,p.y-7,crystalColors[0])
            if(world.intent==TerrariumWorld.Intent.DRINK){rect(canvas,p.x+if(world.facingRight)4f else -5f,p.y-6,1f,2f,0xff9ed4da.toInt())}
            if(world.intent==TerrariumWorld.Intent.SLEEP){rect(canvas,p.x+6,p.y-23,2f,1f,highlight);rect(canvas,p.x+8,p.y-26,3f,1f,highlight)}
            canvas.restore()
        }else{
            drawDino(canvas,w/2,h*.90f,min(w,h)*.74f,true,frame())
        }
        if(!still&&isShown&&windowVisibility==VISIBLE)postInvalidateDelayed(if(celestial)50 else 120)
    }
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);lastFrame=0L;if(visibility==VISIBLE)invalidate()}
}
