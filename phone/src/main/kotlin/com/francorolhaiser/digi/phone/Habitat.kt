package com.francorolhaiser.digi.phone

import android.app.*
import android.appwidget.*
import android.content.*
import android.graphics.*
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import com.francorolhaiser.digi.phone.brain.LocalBrain
import com.francorolhaiser.digi.phone.memory.DigiMemory
import kotlin.math.*

/** Pixel editing takes place in source coordinates, before scaling or mirroring. */
internal class Portrait(private val context:Context){
    fun mask(name:String):Bitmap=context.assets.open("digi/chromium-trex$name.png").use{
        val b=BitmapFactory.decodeStream(it)
        val pixels=IntArray(b.width*b.height)
        b.getPixels(pixels,0,b.width,0,0,b.width,b.height)
        for(i in pixels.indices){
            val p=pixels[i]
            pixels[i]=if(Color.alpha(p)>0&&Color.red(p)<160)Color.WHITE else Color.TRANSPARENT
        }
        Bitmap.createBitmap(pixels,b.width,b.height,Bitmap.Config.ARGB_8888).also{b.recycle()}
    }
    val sheet=mask("")
    private val low=mask("-duck")
    private fun rest(closed:Boolean,inhale:Boolean):Bitmap{
        val b=Bitmap.createBitmap(118,44,Bitmap.Config.ARGB_8888)
        val c=Canvas(b)
        val p=Paint().apply{color=Color.WHITE;isAntiAlias=false;isFilterBitmap=false}
        fun block(x:Int,y:Int,w:Int,h:Int){c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)}
        c.drawBitmap(low,Rect(0,36,118,72),Rect(0,0,118,36),p)
        // Fold the legs under the torso. Both frames share one ground line.
        block(28,34,42,4);block(32,38,24,4);block(60,38,14,4)
        if(inhale)block(34,4,30,4)
        if(closed){
            block(80,8,10,8)
            for(x in 80..89)for(y in 13..15)b.setPixel(x,y,Color.TRANSPARENT)
        }
        return b
    }
    private fun sit(frame:Int):Bitmap{
        val b=Bitmap.createBitmap(88,82,Bitmap.Config.ARGB_8888)
        val c=Canvas(b)
        val p=Paint().apply{color=Color.WHITE;isAntiAlias=false;isFilterBitmap=false}
        c.drawBitmap(sheet,Rect(frame*88,0,frame*88+88,74),Rect(0,0,88,74),p)
        c.drawRect(22f,74f,36f,78f,p)
        c.drawRect(40f,74f,50f,78f,p)
        c.drawRect(22f,78f,38f,82f,p)
        c.drawRect(42f,78f,56f,82f,p)
        return b
    }
    private val sitting by lazy {listOf(sit(0),sit(1),sit(4))}
    fun seatedFrame(frame:Int)=sitting[when(frame){1->1;4->2;else->0}]
    private val lying=rest(false,false)
    private val asleep=rest(true,false)
    private val breath=rest(true,true)
    fun resting(sleep:Boolean,time:Double)=if(!sleep)lying else if(sin(time*1.85)>.18)breath else asleep
    fun draw(c:Canvas,w:Int,h:Int,state:Signal,time:Double,night:Boolean){
        val p=Paint().apply{isAntiAlias=false;isFilterBitmap=false}
        val step=(w/180f).coerceAtLeast(1f).roundToInt().toFloat()
        val ground=(h*.79f).roundToInt().toFloat()
        fun pixel(x:Float,y:Float,a:Float,b:Float,color:Long){
            p.color=color.toInt();c.drawRect(x,y,x+a*step,y+b*step,p)
        }
        c.drawColor(if(night)0xff101523.toInt() else 0xff142525.toInt())
        for(i in 1..27){
            val x=(i*71%179)/180f*w;val y=(i*17%47)/85f*h
            pixel(x,y,1f,1f,if(night&&i%4==0)0xffc4d3ff else 0xff384c55)
        }
        val moon=w*.79f
        pixel(moon,h*.18f,8f,10f,if(night)0xffbdc9fc else 0xffffcf86)
        pixel(moon-step,h*.18f+2*step,10f,6f,if(night)0xffbdc9fc else 0xffffcf86)
        if(night)pixel(moon+3*step,h*.18f,6f,7f,0xff101523)
        for(i in 0..45){
            val ht=(3+abs(cos(i*.32))*6+sin(i*.88)*2).toFloat()
            pixel(i*w/45f,ground-ht*step,w/45f/step+1,ht+1,if(night)0xff202d40 else 0xff27403a)
        }
        pixel(0f,ground,w/step,1f,0xff42625d)
        pixel(w*.33f,ground,w*.34f/step,2f,0xff0a1117)
        for(i in 1..12)pixel((i*53%99)*w/100f,ground+step*(3+i%6),2f,1f,0xff39534e)
        val sleep=state==Signal.REST
        val b=if(sleep)resting(true,time)else sheet
        val frame=when{sleep->0;state==Signal.DISCOVER->2+(time*6).toInt()%2;time%5.5>5.35->1;else->0}
        val src=if(sleep)Rect(0,0,118,44)else Rect(frame*88,0,frame*88+88,94)
        val scale=min(h*.61f/94,w*.51f/118)
        val dw=(src.width()*scale).roundToInt();val dh=(src.height()*scale).roundToInt()
        val x=(w-dw)/2;val y=ground.toInt()+if(sleep)0 else (scale*4).roundToInt()
        p.colorFilter=PorterDuffColorFilter(0xfff4f4f0.toInt(),PorterDuff.Mode.SRC_IN)
        c.drawBitmap(b,src,Rect(x,y-dh,x+dw,y),p);p.colorFilter=null
        p.typeface=Typeface.MONOSPACE;p.textSize=h*.13f
        p.color=when(state){Signal.LEARN->0xffb59aff;Signal.INVITE->0xffffc66d;Signal.THINK->0xff79a8ff;else->0xff99e9d0}.toInt()
        if(state.mark.isNotBlank())c.drawText(state.mark.trim(),x+dw*.12f,h*.29f+step*sin(time*2).toFloat(),p)
    }
}
internal class Habitat(c:Context):View(c){
    private val art=Portrait(c)
    var state=Signal.READY
    override fun onDraw(canvas:Canvas){
        val animate=DigiMemory.prefs(context).getBoolean("animation",true)
        val hour=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        art.draw(canvas,width,height,state,if(animate)SystemClock.elapsedRealtime()/1000.0 else 0.0,hour !in 7..18)
        if(animate&&isShown)postInvalidateDelayed(140)
    }
}
class DigiWidget:AppWidgetProvider(){
    override fun onUpdate(c:Context,m:AppWidgetManager,ids:IntArray){
        val v=RemoteViews(c.packageName,R.layout.digi_home)
        val art=Portrait(c)
        val bitmap=Bitmap.createBitmap(480,206,Bitmap.Config.ARGB_8888)
        val hour=java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        art.draw(Canvas(bitmap),480,206,LocalBrain.presence(c),0.0,hour !in 7..18)
        v.setImageViewBitmap(R.id.habitat,bitmap)
        v.setTextViewText(R.id.caption,DigiMemory.identity(c).name+"   ·   Abrir chat")
        v.setOnClickPendingIntent(R.id.widget_root,PendingIntent.getActivity(c,406,
            Intent(c,PhoneActivity::class.java).putExtra("panel",if(LocalBrain.hasModel(c))1 else 2),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        for(id in ids)m.updateAppWidget(id,v)
    }
}
