package com.francorolhaiser.digi.phone

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import com.francorolhaiser.digi.phone.brain.LocalBrain
import com.francorolhaiser.digi.phone.brain.Needs

/** A single, short-lived invitation. It never requests focus or shows past messages. */
internal class Greeting(private val c:Context,private val wm:WindowManager){
    private var prompt:TextView?=null
    private var deadline=0L
    private var shown=0L
    private fun dp(n:Int)=(c.resources.displayMetrics.density*n+.5f).toInt()
    fun close(){
        prompt?.let{runCatching{wm.removeViewImmediate(it)}}
        prompt=null
    }
    fun update(allowed:Boolean,x:Int,y:Int,pet:Int,open:()->Unit){
        val s=LocalBrain.store(c)
        val reply=LocalBrain.readyAt>0 && System.currentTimeMillis()-LocalBrain.readyAt in 0L..300000L
        val at=if(reply)LocalBrain.readyAt else s.long("invite_at")
        val message=if(reply)"Your reply is ready" else s.text("invite")
        val age=System.currentTimeMillis()-at
        if(System.currentTimeMillis()<s.long("quiet_until")||!allowed||!s.flag("enabled")||(!reply&&(!s.flag("social")||message !in Needs.greetings))||
            age !in 0L..(15*Needs.MINUTE)||LocalBrain.sleeping(c)){
            close();return
        }
        if(prompt!=null&&at==shown){
            if(SystemClock.elapsedRealtime()>=deadline){if(reply)LocalBrain.readyAt=0;close()}
            return
        }
        if(at==s.long("invite_shown")||LocalBrain.isBusy())return
        close()
        val dm=c.resources.displayMetrics
        val width=minOf(dp(212),dm.widthPixels-dp(20))
        if(width<dp(100))return
        val above=y>dm.heightPixels/2
        val text=TextView(c).apply{
            this.text=message;textSize=15f;setTextColor(0xffeef9f5.toInt())
            minHeight=dp(48);gravity=Gravity.CENTER;setPadding(dp(12),dp(8),dp(12),dp(8))
            background=GradientDrawable().apply{setColor(0xff151c22.toInt());cornerRadius=dp(18).toFloat();setStroke(dp(1),0xff79e2b3.toInt())}
            contentDescription="$message Tap to chat."
            setOnClickListener{if(reply)LocalBrain.readyAt=0;close();open()}
        }
        val params=WindowManager.LayoutParams(width,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT)
        params.gravity=Gravity.LEFT or (if(above)Gravity.BOTTOM else Gravity.TOP)
        params.x=panelLeft(x,pet,width,dm.widthPixels,dp(10))
        params.y=if(above)(dm.heightPixels-y).coerceAtLeast(0) else y+pet
        if(runCatching{wm.addView(text,params)}.isSuccess){
            prompt=text;shown=at;deadline=SystemClock.elapsedRealtime()+12000L
            if(reply)return
            s.putLong("invite_shown",at)
            com.francorolhaiser.digi.phone.brain.Usage.hit(c,"Automatic greeting")
            com.francorolhaiser.digi.phone.brain.Social.shown(s)
        }
    }
}
