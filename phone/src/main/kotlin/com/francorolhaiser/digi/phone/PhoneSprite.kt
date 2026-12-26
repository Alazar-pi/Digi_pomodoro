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
    private var scenery:Bitmap?=null
    private fun pos(p:TerrariumWorld.Point)=PointF(round(80+(p.u-p.v)*59),round(36+(p.u+p.v)*26-world.elevation(p)))
    private fun tile(c:Canvas,color:Int,vararg points:TerrariumWorld.Point){
        val xy=points.flatMap{val q=pos(it);listOf(q.x,q.y)}.toFloatArray()
        poly(c,color,*xy)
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
    private fun tuft(c:Canvas,x:Float,y:Float,front:Boolean=false){
        for(i in -3..3 step 2){
            val ht=(if(front)6 else 5)+abs(i%3)
            rect(c,x+i,y-ht,1f,ht.toFloat(),0xff819b66.toInt())
            rect(c,x+i-1,y-ht+1,1f,2f,0xff536e49.toInt())
        }
    }
    private fun tree(c:Canvas,x:Float,y:Float,h:Float){
        rect(c,x-1,y-h*.54f,3f,h*.54f,0xff77634e.toInt())
        poly(c,0xff203d32.toInt(),x,y-h,x+6,y-h*.65f,x+7,y-h*.35f,x-6,y-h*.35f,x-7,y-h*.65f)
        poly(c,0xff496c4d.toInt(),x,y-h,x+1,y-h*.36f,x-6,y-h*.35f,x-7,y-h*.65f)
        rect(c,x-3,y-h*.55f,2f,1f,0xffa0aa71.toInt())
    }
    private fun makeScenery():Bitmap{
        val bitmap=Bitmap.createBitmap(160,112,Bitmap.Config.ARGB_8888)
        val c=Canvas(bitmap)
        fun P(u:Float,v:Float)=TerrariumWorld.Point(u,v)
        val left=pos(P(0f,1f));val right=pos(P(1f,0f));val tip=pos(P(1f,1f))
        poly(c,0xff253a31.toInt(),left.x,left.y,tip.x,tip.y,tip.x,tip.y+7,left.x,left.y+7)
        poly(c,0xff172d29.toInt(),right.x,right.y,tip.x,tip.y,tip.x,tip.y+7,right.x,right.y+7)
        // Continuous ground mesh with rear ridge, flat center and a low foreground.
        for(k in 0..18)for(i in 0..9){
            val j=k-i;if(j !in 0..9)continue
            val u=i/10f;val v=j/10f
            val e=world.elevation(P(u+.05f,v+.05f))
            val shade=(e.coerceIn(0f,11f)*.7f).toInt()
            tile(c,Color.rgb(53+shade,76+shade,53+shade),P(u,v),P(u+.1f,v),P(u+.1f,v+.1f),P(u,v+.1f))
        }
        // Rocky back wall: visible face, broken skyline and ledges.
        for(i in 0..7){
            val a=pos(P(i*.125f,0f));val b=pos(P((i+1)*.125f,0f))
            val ha=listOf(12f,18f,16f,21f,15f,17f,12f,9f,7f)
            poly(c,if(i%2==0)0xff647064.toInt() else 0xff505f54.toInt(),a.x,a.y,b.x,b.y,b.x,b.y-ha[i+1],a.x,a.y-ha[i])
            poly(c,0xff82907b.toInt(),a.x,a.y-ha[i],b.x,b.y-ha[i+1],b.x,b.y-ha[i+1]+3,a.x,a.y-ha[i]+3)
            rect(c,a.x+2,a.y-5,3f,1f,0xff3c5148.toInt())
        }
        // The other back wall is woodland. Tree trunks are placed above the walkable edge.
        for((u,v,h) in listOf(Triple(.035f,.13f,18f),Triple(.045f,.29f,21f),Triple(.04f,.43f,17f),Triple(.06f,.56f,23f),Triple(.04f,.73f,20f),Triple(.06f,.87f,16f),Triple(.14f,.49f,14f),Triple(.13f,.77f,15f))){
            val q=pos(P(u,v));tree(c,q.x,q.y,h)
        }
        // Low river with an exposed near bank.
        tile(c,0xff819077.toInt(),P(.45f,1f),P(1f,.45f),P(1f,.56f),P(.56f,1f))
        tile(c,0xff395c5f.toInt(),P(.54f,1f),P(1f,.54f),P(1f,1f))
        tile(c,0xff527c80.toInt(),P(.65f,1f),P(1f,.65f),P(1f,.91f),P(.91f,1f))
        for((u,v) in listOf(.63f to .95f,.79f to .82f,.94f to .72f,.94f to .93f)){
            val q=pos(P(u,v));rect(c,q.x-2,q.y,5f,1f,0xff86a5a1.toInt())
        }
        // Pond with shore and a darker center.
        tile(c,0xff899578.toInt(),P(.36f,.14f),P(.58f,.14f),P(.58f,.34f),P(.36f,.34f))
        tile(c,0xff42686c.toInt(),P(.38f,.16f),P(.56f,.16f),P(.56f,.32f),P(.38f,.32f))
        val p=pos(world.pond);rect(c,p.x-4,p.y-1,5f,1f,0xff98b7b4.toInt())
        // Shelter, on the rear shelf with the doorway facing the clearing.
        val h=pos(world.home);val x=h.x-2;val y=h.y-2
        poly(c,0xff796954.toInt(),x-8,y-4,x,y,x,y-10,x-8,y-14)
        poly(c,0xffa38b70.toInt(),x,y,x+9,y-4,x+9,y-14,x,y-10)
        poly(c,0xffb18a67.toInt(),x-10,y-13,x,y-8,x+11,y-13,x+1,y-21)
        poly(c,0xff80624d.toInt(),x+1,y-21,x+11,y-13,x,y-8)
        rect(c,x+3,y-7,4f,6f,0xff292b25.toInt())
        for((u,v) in listOf(.58f to .22f,.59f to .30f,.64f to .37f,.58f to .43f,.67f to .42f,.71f to .49f,.55f to .52f,.63f to .53f,.74f to .36f,.35f to .31f)){
            val q=pos(P(u,v));tuft(c,q.x,q.y)
        }
        for((u,v) in listOf(.31f to .65f,.43f to .78f,.76f to .19f,.28f to .32f)){
            val q=pos(P(u,v));grass(c,q.x,q.y)
        }
        val r=pos(P(.36f,.50f));pebble(c,r.x,r.y)
        return bitmap
    }
    private fun foodIcon(c:Canvas,x:Float,y:Float,type:TerrariumWorld.FoodType){
        when(type){
            TerrariumWorld.FoodType.FOREST->{rect(c,x-1,y-1,3f,3f,0xffdf8670.toInt());rect(c,x+1,y-2,1f,1f,0xff91c78a.toInt())}
            TerrariumWorld.FoodType.GRASS->{rect(c,x-2,y,4f,2f,0xffceb88e.toInt());rect(c,x+1,y-1,2f,2f,0xffceb88e.toInt());rect(c,x-3,y+1,1f,1f,0xffceb88e.toInt())}
            TerrariumWorld.FoodType.FISH->{rect(c,x-2,y,4f,2f,0xffb7e0da.toInt());rect(c,x+2,y-1,1f,4f,0xffb7e0da.toInt());rect(c,x-1,y,1f,1f,0xff395c5f.toInt())}
        }
    }
    private fun drawScene(c:Canvas){
        val bg=scenery?:makeScenery().also{scenery=it}
        paint.color=Color.WHITE;c.drawBitmap(bg,0f,0f,paint)
        // Collected pearls still exchange at a 9:1 rate.
        val h=pos(world.home)
        val counts=CrystalCollection.tiers(world.collected)
        var row=0
        for(i in counts.indices){
            val k=counts[i].coerceAtMost(8L).toInt()
            if(k==0)continue
            for(j in 0 until k)crystal(c,h.x-11-j*4,h.y+4+row*5,crystalColors[i])
            row++
        }
        for(o in world.opportunities){
            val f=pos(o.point)
            if(o.site.type==TerrariumWorld.FoodType.FOREST)foodIcon(c,f.x,f.y-3,o.site.type)
            if(o.site.type==TerrariumWorld.FoodType.GRASS&&world.activeFood==o&&world.intent==TerrariumWorld.Intent.SEARCH)
                foodIcon(c,f.x+3,f.y-2,o.site.type)
        }
        if(world.fishJump>0f){
            val spot=if(world.jumpedSite==TerrariumWorld.FoodSite.POND)world.pond else world.river
            val q=pos(spot);val arc=sin((world.fishJump/.7f)*PI).toFloat()*8f
            foodIcon(c,q.x,q.y-arc,TerrariumWorld.FoodType.FISH)
            rect(c,q.x-4,q.y+1,2f,1f,0xffb7e0da.toInt())
            rect(c,q.x+3,q.y+1,2f,1f,0xffb7e0da.toInt())
        }
        world.relic?.let{val r=pos(it);crystal(c,r.x,r.y-2,crystalColors[0])}
        paint.color=0xffa4b6ac.toInt();paint.textSize=5f;paint.typeface=Typeface.MONOSPACE
        paint.textAlign=Paint.Align.LEFT;c.drawText("Cristales: ${world.collected}",8f,109f,paint)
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
        if(celestial&&world.intent in listOf(TerrariumWorld.Intent.DRINK,TerrariumWorld.Intent.DIP))return (visualTime*3.1f).toInt()%2==0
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
            if(celestial&&world.intent==TerrariumWorld.Intent.DIP)c.rotate(28f,x,y-size*.18f)
            if(celestial&&world.intent==TerrariumWorld.Intent.SEARCH)c.scale(1f,.86f,x,y)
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
            val scale=min(w/160f,h/112f)
            canvas.save();canvas.translate((w-160*scale)/2,(h-112*scale)/2);canvas.scale(scale,scale)
            drawScene(canvas)
            val p=pos(world.position)
            val sinceSec=(now-since)/1000f
            val jump=if(!still&&(mood==SpriteAnimation.CELEBRATE||mood==SpriteAnimation.HAPPY))abs(sin(sinceSec*6f))*4f else 0f
            val eat=if(!still&&world.intent==TerrariumWorld.Intent.EAT)sin(world.elapsed*9f)*.8f else 0f
            paint.color=0x66334238;canvas.drawOval(p.x-6,p.y-2,p.x+6,p.y+2,paint)
            val walkBob=if(!still&&world.moving)abs(sin(world.distanceWalked*46f))*.7f else 0f
            val fishing=world.intent in listOf(TerrariumWorld.Intent.FISH_WAIT,TerrariumWorld.Intent.DIP)
            val right=if(fishing){val q=pos(world.activeFood?.point?:world.pond);q.x>=p.x}else world.facingRight
            drawDino(canvas,p.x,p.y-jump+eat-walkBob,19f,right,frame())
            world.carriedFood?.let{foodIcon(canvas,p.x+if(right)8f else -8f,p.y-10,it)}
            if(world.intent==TerrariumWorld.Intent.DIP){rect(canvas,p.x+if(right)8f else -9f,p.y-6,2f,1f,0xffb7e0da.toInt())}
            if(world.hiddenByGrass){tuft(canvas,p.x-2,p.y+1,true);tuft(canvas,p.x+4,p.y+2,true)}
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
