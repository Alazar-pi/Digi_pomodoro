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
        private var duckSheet:Bitmap?=null
        @Synchronized private fun duckImage(c:Context):Bitmap=duckSheet?:c.assets.open("digi/chromium-trex-duck.png").use{
            val b=requireNotNull(BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inScaled=false}))
            require(b.width==236&&b.height==94)
            val px=IntArray(b.width*b.height);b.getPixels(px,0,b.width,0,0,b.width,b.height)
            for(i in px.indices){val p=px[i];px[i]=if(Color.alpha(p)>0&&Color.red(p)<160)Color.WHITE else Color.TRANSPARENT}
            Bitmap.createBitmap(px,b.width,b.height,Bitmap.Config.ARGB_8888).also{b.recycle();duckSheet=it}
        }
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
    private var cameraX=Float.NaN
    private data class GrassClump(val x:Float,val y:Float,val variant:Int)
    private val grassClumps=mutableListOf<GrassClump>()
    private val grassTiles=arrayOfNulls<Bitmap>(4)
    private val sceneW=416f
    private val sceneH=366f
    private fun P(u:Float,v:Float)=TerrariumWorld.Point(u,v)
    private fun pos(p:TerrariumWorld.Point)=PointF(round(208+(p.u-p.v)*197),round(112+(p.u+p.v)*112-world.elevation(p)*1.5f))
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
    private fun tuft(c:Canvas,x:Float,y:Float,variant:Int){
        val bm=grassTiles[variant]?:Bitmap.createBitmap(16,19,Bitmap.Config.ARGB_8888).also{b->
            val cc=Canvas(b);val rng=kotlin.random.Random(522+variant)
            for(i in 0..9){
                val bx=1+rng.nextInt(14);val len=8+rng.nextInt(5)
                val tip=(bx+rng.nextInt(-4,5)).coerceIn(0,15)
                val color=if(i%3==0)0xffa7ba77.toInt() else if(i%3==1)0xff789456.toInt() else 0xff4f7045.toInt()
                poly(cc,color,bx.toFloat(),18f,tip.toFloat(),(18-len).toFloat(),(bx+2).toFloat(),18f)
                if(i%4==0)rect(cc,tip.toFloat(),(17-len).toFloat(),1f,2f,0xffd2c58a.toInt())
            }
            grassTiles[variant]=b
        }
        paint.color=Color.WHITE;c.drawBitmap(bm,x-8,y-18,paint)
    }
    private fun tree(c:Canvas,x:Float,y:Float,h:Float,variant:Int){
        val w=h*.34f
        paint.color=0x48334731;c.drawOval(x-w,y-2,x+w,y+3,paint)
        rect(c,x-2,y-h*.55f,4f,h*.55f,0xff574c37.toInt())
        rect(c,x-1,y-h*.55f,1f,h*.54f,0xffa28a59.toInt())
        if(variant%3==0){
            // Pine-like silhouette: offset tiers, dark underside and warm-lit left edge.
            for(j in 0..2){
                val top=y-h+j*h*.21f;val wide=w*(.60f+j*.20f)
                poly(c,0xff294936.toInt(),x,top,x+wide,top+h*.49f,x+2,top+h*.44f,x-wide,top+h*.48f)
                poly(c,0xff507849.toInt(),x,top,x-1,top+h*.43f,x-wide,top+h*.48f)
                rect(c,x-2,top+h*.19f,2f,1f,0xffa7b879.toInt())
            }
        }else{
            val top=y-h
            poly(c,0xff264936.toInt(),x-w,top+h*.30f,x-w*.50f,top+2,x+w*.34f,top,x+w,top+h*.28f,x+w*.92f,top+h*.53f,x+w*.38f,top+h*.65f,x-w*.65f,top+h*.60f)
            poly(c,0xff5d864f.toInt(),x-w,top+h*.30f,x-w*.50f,top+2,x+w*.34f,top,x+w*.55f,top+h*.24f,x,top+h*.44f,x-w*.70f,top+h*.46f)
            rect(c,x-w*.48f,top+h*.22f,3f,2f,0xff8ea763.toInt())
            rect(c,x+w*.45f,top+h*.42f,2f,2f,0xffb78d62.toInt())
        }
    }
    private fun stone(c:Canvas,x:Float,y:Float,s:Float){
        poly(c,0xff293c35.toInt(),x-s,y,x-s*.64f,y-s*.55f,x+s*.45f,y-s*.68f,x+s,y-.5f,x+s*.3f,y+1)
        poly(c,0xff829083.toInt(),x-s*.64f,y-s*.55f,x+s*.45f,y-s*.68f,x+s*.65f,y-s*.27f,x-s*.56f,y-s*.17f)
    }
    private fun makeScenery():Bitmap{
        val bitmap=Bitmap.createBitmap(sceneW.toInt(),sceneH.toInt(),Bitmap.Config.ARGB_8888)
        val c=Canvas(bitmap);val rng=kotlin.random.Random(713)
        val left=pos(P(0f,1f));val right=pos(P(1f,0f));val tip=pos(P(1f,1f))
        // Visible soil cutaway, with mineral layers and a dark wet bank at the very front.
        poly(c,0xff473e33.toInt(),left.x,left.y,tip.x,tip.y,tip.x,tip.y+12,left.x,left.y+12)
        poly(c,0xff302f2d.toInt(),right.x,right.y,tip.x,tip.y,tip.x,tip.y+12,right.x,right.y+12)
        for(i in 0..17){
            val t=i/18f;val x=left.x+(tip.x-left.x)*t;val y=left.y+(tip.y-left.y)*t
            rect(c,x,y+4+(i%3),4f,1f,0xff6d5740.toInt())
            val xr=right.x+(tip.x-right.x)*t;val yr=right.y+(tip.y-right.y)*t
            rect(c,xr-3,yr+6+(i%3),3f,1f,0xff665746.toInt())
        }
        // A larger continuous ground mesh; no visible grid. Deliberate patches, not random rainbow noise.
        for(k in 0..62)for(i in 0..31){
            val j=k-i;if(j !in 0..31)continue
            val u=i/32f;val v=j/32f
            val e=world.elevation(P(u+.015625f,v+.015625f))
            val shade=(e.coerceIn(0f,11f)*.75f).toInt()
            val patch=(sin(u*15+v*4)*2+cos(v*17-u*3)*2).toInt()
            tile(c,Color.rgb(62+shade+patch,86+shade+patch,57+shade+patch),P(u,v),P(u+.03125f,v),P(u+.03125f,v+.03125f),P(u,v+.03125f))
        }
        // Worn stepping path below the cabin, with irregular pale patches.
        val trail=listOf(P(.24f,.22f),P(.34f,.28f),P(.43f,.31f),P(.49f,.44f),P(.55f,.54f),P(.64f,.64f),P(.76f,.65f))
        for(i in 0 until trail.lastIndex){
            val a=pos(trail[i]);val b=pos(trail[i+1])
            poly(c,0xff7e8060.toInt(),a.x-4,a.y-2,a.x+3,a.y-2,b.x+4,b.y+2,b.x-3,b.y+2)
        }
        for(i in 0..850){
            val p=P(rng.nextFloat(),rng.nextFloat())
            if(!world.isLand(p)||world.isGrass(p)||p.u+p.v>1.43f)continue
            val q=pos(p)
            rect(c,q.x,q.y,if(i%4==0)2f else 1f,1f,if(i%4==0)0xff91a16a.toInt() else if(i%3==0)0xff496e43.toInt() else 0xff526c47.toInt())
            if(i%23==0)grass(c,q.x,q.y)
            if(i%31==0)stone(c,q.x,q.y,2f+rng.nextInt(3))
        }
        // Separate flowering meadow along the center-left, and stony clearing near the ridge.
        for(i in 0..36){
            val u=.35f+rng.nextFloat()*.19f;val v=.62f+rng.nextFloat()*.20f
            val pt=P(u,v);if(!world.isLand(pt))continue
            val q=pos(pt);grass(c,q.x,q.y)
            rect(c,q.x,q.y-3,2f,1f,if(i%3==0)0xffd5b578.toInt() else 0xffb69ac7.toInt())
        }
        for(i in 0..20){
            val q=pos(P(.52f+rng.nextFloat()*.24f,.16f+rng.nextFloat()*.13f))
            stone(c,q.x,q.y,2f+rng.nextInt(5))
        }
        // Rear cliff: a tall continuous face with broken ledges, strata, cracks and moss.
        val heights=listOf(39f,48f,57f,66f,73f,67f,59f,63f,53f,46f,39f,30f,23f)
        for(i in 0..11){
            val a=pos(P(i/12f,0f));val b=pos(P((i+1)/12f,0f))
            val ha=heights[i];val hb=heights[i+1]
            poly(c,if(i%2==0)0xff657369.toInt() else 0xff535f5a.toInt(),a.x,a.y,b.x,b.y,b.x,b.y-hb,a.x,a.y-ha)
            poly(c,0xff899487.toInt(),a.x,a.y-ha,b.x,b.y-hb,b.x,b.y-hb+4,a.x,a.y-ha+4)
            poly(c,0xff3d504a.toInt(),a.x,a.y-4,b.x,b.y-6,b.x,b.y-10,a.x,a.y-8)
            poly(c,0xffa2a594.toInt(),a.x,a.y-ha+8,b.x,b.y-hb+9,b.x,b.y-hb+10,a.x,a.y-ha+10)
            rect(c,a.x+3,a.y-ha*.54f,1f,ha*.25f,0xff394b45.toInt())
            rect(c,a.x+4,a.y-4,4f,2f,0xff78924f.toInt())
            stone(c,a.x+5,a.y+3,4f)
        }
        // Dense forest on the other rear edge. Individual canopies and exposed roots.
        val forestTrees=mutableListOf<Triple<Float,Float,Float>>()
        for(i in 0..17){
            forestTrees.add(Triple(.025f,.08f+i*.051f,22f+rng.nextInt(13)))
            if(i%2==1)forestTrees.add(Triple(.09f,.08f+i*.051f,17f+rng.nextInt(9)))
        }
        forestTrees.addAll(listOf(Triple(.15f,.47f,19f),Triple(.13f,.76f,18f),Triple(.18f,.84f,17f)))
        forestTrees.sortedBy{it.first+it.second}.forEachIndexed{i,(u,v,h)->val q=pos(P(u,v));tree(c,q.x,q.y,h,i)}
        // River is lower than the meadow, with a gravel beach and reeds.
        tile(c,0xffa5a184.toInt(),P(.43f,1f),P(1f,.43f),P(1f,.55f),P(.55f,1f))
        tile(c,0xff3e6a70.toInt(),P(.53f,1f),P(1f,.53f),P(1f,1f))
        tile(c,0xff54898e.toInt(),P(.65f,1f),P(1f,.65f),P(1f,.91f),P(.91f,1f))
        tile(c,0xff6c9c9a.toInt(),P(.74f,1f),P(1f,.74f),P(1f,.83f),P(.83f,1f))
        for(i in 0..19){
            val u=.59f+rng.nextFloat()*.40f;val v=(1.56f+rng.nextFloat()*.26f-u).coerceAtMost(.98f)
            val q=pos(P(u,v));rect(c,q.x-rng.nextInt(2,5),q.y,3f+rng.nextInt(7),1f,0xffa4c7bc.toInt())
        }
        for(i in 0..10){
            val u=.48f+i*.046f;val q=pos(P(u,1.46f-u));stone(c,q.x,q.y,2f+(i%3))
        }
        // Pond with gravel outline, submerged shallows and a few floating original lily pads.
        tile(c,0xffa0a788.toInt(),P(.19f,.33f),P(.39f,.33f),P(.39f,.53f),P(.19f,.53f))
        tile(c,0xff497c7b.toInt(),P(.21f,.35f),P(.37f,.35f),P(.37f,.51f),P(.21f,.51f))
        tile(c,0xff305f6a.toInt(),P(.23f,.37f),P(.35f,.37f),P(.35f,.49f),P(.23f,.49f))
        for((u,v) in listOf(.24f to .38f,.34f to .44f,.26f to .49f)){
            val q=pos(P(u,v));paint.color=0xff729d59.toInt();c.drawOval(q.x-3,q.y-1.5f,q.x+3,q.y+1.5f,paint)
            rect(c,q.x,q.y-2,2f,1f,0xffcdb78e.toInt())
        }
        // Timber cabin: stone footing, roof shingles, doorway, window, entry steps.
        val h=pos(world.home);val x=h.x-3;val y=h.y-3
        poly(c,0xff535d50.toInt(),x-13,y-4,x,y+3,x+15,y-4,x+1,y-10)
        poly(c,0xff796c54.toInt(),x-13,y-5,x,y,x,y-17,x-13,y-22)
        poly(c,0xffb69a71.toInt(),x,y,x+15,y-5,x+15,y-22,x,y-17)
        for(i in 1..4){poly(c,0xff806c4e.toInt(),x,y-i*4,x+15,y-i*4-5,x+15,y-i*4-4,x,y-i*4+1)}
        poly(c,0xffc0966b.toInt(),x-16,y-20,x,y-12,x+18,y-20,x+1,y-32)
        poly(c,0xff86654d.toInt(),x+1,y-32,x+18,y-20,x,y-12)
        for(i in 0..3){rect(c,x-11+i*3,y-21-i*2,4f,1f,0xff9e7858.toInt())}
        rect(c,x+5,y-11,6f,9f,0xff302e28.toInt())
        rect(c,x-10,y-15,5f,4f,0xffe1bf7c.toInt());rect(c,x-8,y-15,1f,4f,0xff80694c.toInt())
        poly(c,0xffb3aa86.toInt(),x+5,y-2,x+12,y-4,x+15,y-2,x+8,y)
        rect(c,x+6,y-33,4f,8f,0xff5f6257.toInt())
        // Tall grass is a fixed spatial field and gets independently depth sorted with Digi.
        grassClumps.clear()
        for(i in 0..10)for(j in 0..11){
            val u=.68f+i*.018f+(rng.nextFloat()-.5f)*.006f
            val v=.35f+j*.019f+(rng.nextFloat()-.5f)*.006f
            val q=pos(P(u,v));grassClumps.add(GrassClump(q.x,q.y,i%4))
        }
        for((u,v) in listOf(.66f to .34f,.67f to .44f,.87f to .44f,.70f to .57f,.81f to .57f)){
            val q=pos(P(u,v));grassClumps.add(GrassClump(q.x,q.y,rng.nextInt(4)))
        }
        grassClumps.sortBy{it.y}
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
        for(i in 0..4){
            val q=pos(if(i<2)P(.25f+i*.06f,.43f) else P(.66f+(i-2)*.09f,.95f-(i-2)*.09f))
            val shift=sin(visualTime*.8f+i*1.7f)*2f
            rect(c,round(q.x+shift),q.y,4f,1f,0xffc0d7cd.toInt())
        }
        val h=pos(world.home)
        val counts=CrystalCollection.tiers(world.collected)
        var row=0
        for(i in counts.indices){
            val k=counts[i].coerceAtMost(8L).toInt()
            if(k==0)continue
            for(j in 0 until k)crystal(c,h.x-12-j*4,h.y+7+row*5,crystalColors[i])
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
        val offset=frame*88
        val dst=RectF(x-size*.5f,y-size*94/88,x+size*.5f,y)
        c.save()
        if(!right)c.scale(-1f,1f,x,y)
        val tint=0xfff4efdf.toInt()
        paint.color=Color.WHITE;paint.colorFilter=PorterDuffColorFilter(tint,PorterDuff.Mode.SRC_IN)
        if(celestial&&world.crouching){
            // Two untouched upstream duck frames, feet placed on the same baseline.
            val f=if(!still&&world.moving)((world.distanceWalked*20).toInt() and 1) else 0
            val duckWidth=size*118/88
            c.drawBitmap(duckImage(context),Rect(f*118,0,(f+1)*118,94),RectF(x-size*.5f,y-size*94/88,x-size*.5f+duckWidth,y),paint)
            paint.colorFilter=null
        }else{
            if(!still&&celestial&&world.intent==TerrariumWorld.Intent.SLEEP)c.scale(1f,.91f,x,y)
            if(!still&&celestial&&world.intent==TerrariumWorld.Intent.EAT)c.rotate(sin(visualTime*7f)*3f,x,y-size*.18f)
            c.drawBitmap(image(context),Rect(offset,0,offset+88,94),dst,paint)
            paint.colorFilter=null
            val pixel=size/44f
            if(!mouthOpen())rect(c,dst.left+32*pixel,dst.top+13*pixel,6*pixel,2*pixel,tint)
            if(blinking&&frame in 2..3)rect(c,dst.left+26*pixel,dst.top+5*pixel,2*pixel,2*pixel,tint)
        }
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
            val p=pos(world.position)
            // Height-first viewport; on narrow phones the camera travels with the creature.
            val scale=h/sceneH
            val centered=(w-sceneW*scale)/2
            val minX=min(centered*2,centered);val maxX=max(0f,centered)
            val desired=if(centered>=0)centered else (w*.5f-p.x*scale).coerceIn(minX,maxX)
            cameraX=if(cameraX.isNaN()||still)desired else
                (cameraX+(desired-cameraX)*(dt*4f).coerceIn(0f,1f)).coerceIn(minX,maxX)
            canvas.save();canvas.translate(cameraX,(h-sceneH*scale)/2);canvas.scale(scale,scale)
            drawScene(canvas)
            for(g in grassClumps)if(g.y<=p.y)tuft(canvas,g.x,g.y,g.variant)
            val sinceSec=(now-since)/1000f
            val jump=if(!still&&!world.crouching&&(mood==SpriteAnimation.CELEBRATE||mood==SpriteAnimation.HAPPY))abs(sin(sinceSec*6f))*4f else 0f
            val eat=if(!still&&world.intent==TerrariumWorld.Intent.EAT)sin(world.elapsed*9f)*.8f else 0f
            paint.color=0x66334238;canvas.drawOval(p.x-6,p.y-2,p.x+6,p.y+2,paint)
            val walkBob=if(!still&&world.moving)abs(sin(world.distanceWalked*46f))*.7f else 0f
            val fishing=world.intent in listOf(TerrariumWorld.Intent.FISH_WAIT,TerrariumWorld.Intent.DIP)
            val right=if(fishing){val q=pos(world.activeFood?.point?:world.pond);q.x>=p.x}else world.facingRight
            val dinoSize=min(25f,28f*resources.displayMetrics.density/scale)
            drawDino(canvas,p.x,p.y-jump+eat-walkBob,dinoSize,right,frame())
            world.carriedFood?.let{foodIcon(canvas,p.x+if(right)12f else -12f,p.y-13,it)}
            if(world.intent==TerrariumWorld.Intent.DIP){
                val splashX=p.x+if(right)17f else -17f
                val pulse=sin(visualTime*22f)*2f
                rect(canvas,splashX-3,p.y-3+pulse,2f,1f,0xffb7e0da.toInt())
                rect(canvas,splashX+3,p.y-1-pulse,2f,1f,0xffb7e0da.toInt())
            }
            // Draw plants whose roots are closer to the camera *after* Dino.
            // Dense foreground blades conceal the lower half of his body.
            for(g in grassClumps)if(g.y>p.y)tuft(canvas,g.x,g.y,g.variant)
            if(world.carried)crystal(canvas,p.x+if(world.facingRight)8f else -8f,p.y-7,crystalColors[0])
            if(world.intent==TerrariumWorld.Intent.DRINK){rect(canvas,p.x+if(world.facingRight)4f else -5f,p.y-6,1f,2f,0xff9ed4da.toInt())}
            if(world.intent==TerrariumWorld.Intent.SLEEP){rect(canvas,p.x+6,p.y-23,2f,1f,highlight);rect(canvas,p.x+8,p.y-26,3f,1f,highlight)}
            canvas.restore()
            paint.color=0xffa4b6ac.toInt();paint.textSize=11f*resources.displayMetrics.scaledDensity
            paint.typeface=Typeface.MONOSPACE;paint.textAlign=Paint.Align.LEFT
            canvas.drawText("Cristales: ${world.collected}",8f*resources.displayMetrics.density,h-5f*resources.displayMetrics.density,paint)
            paint.typeface=Typeface.DEFAULT
        }else{
            drawDino(canvas,w/2,h*.90f,min(w,h)*.74f,true,frame())
        }
        if(!still&&isShown&&windowVisibility==VISIBLE)postInvalidateDelayed(if(celestial)50 else 120)
    }
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);lastFrame=0L;if(visibility==VISIBLE)invalidate()}
}
