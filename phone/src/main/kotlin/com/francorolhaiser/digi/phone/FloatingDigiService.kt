package com.francorolhaiser.digi.phone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.provider.Settings
import android.content.pm.ServiceInfo
import kotlin.math.*

/** User-started, visible foreground service with a small touchable overlay only. */
class FloatingDigiService:Service(){
    companion object{
        const val STOP="com.francorolhaiser.digi.STOP_FLOATING"
        private const val CHANNEL="digi_floating"
        private const val ID=730
        @Volatile var running=false;private set
    }
    private val handler=Handler(Looper.getMainLooper())
    private val worker=java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var wm:WindowManager
    private lateinit var model:FloatingDigiModel
    private var pet:PetView?=null
    private var params:WindowManager.LayoutParams?=null
    private var attached=false;private var lastTick=0L
    private var lastUsage=0L;private var previousWall=0L
    @Volatile private var latestApp:String?=null
    @Volatile private var sampleGeneration=0
    private var sampling=false
    private var lastScreen=false
    private var touchActive=false
    private val density get()=resources.displayMetrics.density
    private fun px(dp:Float)=(dp*density+.5f).toInt()
    private val screenOn get()=getSystemService(PowerManager::class.java).isInteractive&&!getSystemService(KeyguardManager::class.java).isKeyguardLocked
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){
        super.onCreate();wm=getSystemService(WindowManager::class.java);model=FloatingDigiModel()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==STOP){stopSelf();return START_NOT_STICKY}
        if(running)return START_NOT_STICKY
        val nm=getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"Digi flotante",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,730,Intent(this,PhoneActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop=PendingIntent.getService(this,731,Intent(this,FloatingDigiService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_app)
            .setContentTitle("Digi está contigo").setContentText("Toca para abrir. Puedes detener a Digi aquí.")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null,"Detener Digi",stop).build()).build()
        try{
            if(Build.VERSION.SDK_INT>=34)startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID,notification)
            if(!Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY}
            running=true;handler.post(loop)
        }catch(e:Exception){stopSelf()}
        return START_NOT_STICKY
    }
    private fun bounds():Rect{
        val full=if(Build.VERSION.SDK_INT>=30)wm.currentWindowMetrics.bounds else {
            val size=Point();@Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(size);Rect(0,0,size.x,size.y)
        }
        val margins=px(8f);val top=px(38f);val bottom=px(76f)
        return Rect(full.left+margins,full.top+top,max(full.left+margins,full.right-margins-px(56f)),max(full.top+top,full.bottom-bottom-px(56f)))
    }
    private fun show(){
        if(attached)return
        val view=PetView(this)
        val p=WindowManager.LayoutParams(px(56f),px(56f),WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.LEFT}
        pet=view;params=p;position(false)
        try{wm.addView(view,p);attached=true}catch(e:Exception){pet=null;params=null;stopSelf()}
    }
    private fun hide(){
        if(attached)runCatching{wm.removeViewImmediate(pet)}
        attached=false;pet=null;params=null;touchActive=false
        model.release()
    }
    private fun position(update:Boolean=true){
        val p=params?:return;val b=bounds()
        val nx=(b.left+model.x*b.width()).roundToInt();val ny=(b.top+model.y*b.height()).roundToInt()
        val changed=nx!=p.x||ny!=p.y
        p.x=nx;p.y=ny
        if(changed&&update&&attached)runCatching{wm.updateViewLayout(pet,p)}
    }
    private fun sample(now:Long,on:Boolean){
        if(!on||!DigiUsage.optedIn(this)){
            if(lastUsage!=0L||latestApp!=null){sampleGeneration++;latestApp=null;lastUsage=0L;previousWall=0L}
            return
        }
        if(sampling||now-lastUsage<5000L&&lastUsage!=0L)return
        val start=lastUsage;lastUsage=now
        val wall=System.currentTimeMillis();val from=if(previousWall==0L)wall-6*60*60*1000L else previousWall
        previousWall=wall
        val prev=latestApp;val gen=sampleGeneration
        sampling=true
        worker.execute{
            val app=DigiUsage.latest(this,from.coerceAtMost(wall),wall,prev)
            // Count only intervals with the same known foreground app on both ends.
            if(gen==sampleGeneration&&screenOn&&DigiUsage.optedIn(this)&&app!=null&&app==prev&&start>0L)
                DigiUsage.add(this,app,(now-start).coerceAtMost(6500L))
            handler.post{
                sampling=false
                if(gen==sampleGeneration){
                    if(app!=prev&&!DigiUsage.excluded(this,app))model.noticeApp()
                    latestApp=app
                }
            }
        }
    }
    private val loop=object:Runnable{
        override fun run(){
            if(!running)return
            if(!Settings.canDrawOverlays(this@FloatingDigiService)){stopSelf();return}
            val now=SystemClock.elapsedRealtime()
            val screen=screenOn
            sample(now,screen);lastScreen=screen
            val own=PhoneEngine.visible
            val sensitive=latestApp?.let{it=="com.android.settings"||it=="com.android.systemui"||it.contains("permissioncontroller")||it.contains("packageinstaller")}==true
            val shouldShow=screen&&!own&&!sensitive
            val dt=if(lastTick==0L)0f else ((now-lastTick)/1000f).coerceIn(0f,.15f);lastTick=now
            if(shouldShow){
                show()
                if(!touchActive)model.step(dt,PhoneEngine.prefs(this@FloatingDigiService).getBoolean("floating_pranks",true))
                position();pet?.invalidate()
            }else hide()
            handler.postDelayed(this,if(shouldShow)80L else 500L)
        }
    }
    override fun onDestroy(){
        running=false;sampleGeneration++;handler.removeCallbacksAndMessages(null)
        hide();worker.shutdownNow();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()
    }
    private inner class PetView(context:Context):View(context){
        private val paint=Paint().apply{isAntiAlias=false;isFilterBitmap=false;isDither=false}
        private val sheet=assets.open("digi/chromium-trex.png").use{input->
            val b=BitmapFactory.decodeStream(input);val pixels=IntArray(b.width*b.height)
            b.getPixels(pixels,0,b.width,0,0,b.width,b.height)
            for(i in pixels.indices){val p=pixels[i];pixels[i]=if(Color.alpha(p)>0&&Color.red(p)<160)Color.WHITE else Color.TRANSPARENT}
            Bitmap.createBitmap(pixels,b.width,b.height,Bitmap.Config.ARGB_8888).also{b.recycle()}
        }
        private var downX=0f;private var downY=0f;private var initialX=0f;private var initialY=0f
        private var downAt=0L;private var moved=false;private var dragging=false
        init{contentDescription="Digi flotante. Toca para mimarlo o arrástralo. Mantén el arrastre para pasar una travesura.";isClickable=true}
        override fun onTouchEvent(e:MotionEvent):Boolean{
            when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{touchActive=true;downX=e.rawX;downY=e.rawY;initialX=model.x;initialY=model.y;downAt=SystemClock.elapsedRealtime();moved=false;dragging=false;return true}
                MotionEvent.ACTION_MOVE->{
                    val dx=e.rawX-downX;val dy=e.rawY-downY
                    if(hypot(dx,dy)>px(6f))moved=true
                    if(moved&&!dragging)dragging=model.grab((SystemClock.elapsedRealtime()-downAt)/1000f)
                    if(dragging){val b=bounds();model.moveTo(initialX+dx/b.width().coerceAtLeast(1),initialY+dy/b.height().coerceAtLeast(1));position();invalidate()}
                    return true
                }
                MotionEvent.ACTION_UP->{
                    if(dragging)model.release() else if(!moved){performClick();model.pat()}
                    touchActive=false;invalidate();return true
                }
                MotionEvent.ACTION_CANCEL->{touchActive=false;model.release();return true}
            }
            return true
        }
        override fun performClick():Boolean{super.performClick();return true}
        private fun r(c:Canvas,x:Float,y:Float,w:Float,h:Float,color:Int){paint.color=color;c.drawRect(x,y,x+w,y+h,paint)}
        override fun onDraw(c:Canvas){
            c.save();c.scale(width/68f,height/66f)
            val time=SystemClock.elapsedRealtime()/1000.0
            val animate=PhoneEngine.prefs(context).getBoolean("animation",true)
            val mood=model.mood
            val sleep=mood==FloatingDigiModel.Mood.SLEEP
            val drag=mood==FloatingDigiModel.Mood.DRAG
            val joy=mood==FloatingDigiModel.Mood.JOY
            val curious=mood==FloatingDigiModel.Mood.CURIOUS
            val frame=if(!animate)0 else if(drag||curious)4 else if(sleep)1 else if(model.walking)2+((time*8).toInt() and 1) else if((time.toInt()%7)==0)1 else 0
            val bob=if(animate&&(joy||drag))abs(sin(time*(if(drag)19 else 8))).toFloat()*4f else 0f
            c.save();c.translate(34f,46f-bob)
            if(!model.facingRight)c.scale(-1f,1f)
            if(sleep){c.scale(1.05f,.68f);if(animate)c.scale(1f,.97f+sin(time*2).toFloat()*.04f)}
            if(drag&&animate)c.rotate(sin(time*17).toFloat()*13f,0f,-10f)
            val src=Rect(frame*88,0,(frame+1)*88,94);val dst=RectF(-17f,-36.3f,17f,0f)
            // High contrast outline, so it is readable over both light and dark apps.
            paint.color=Color.WHITE;paint.colorFilter=PorterDuffColorFilter(0xff17241d.toInt(),PorterDuff.Mode.SRC_IN)
            for((dx,dy) in listOf(-1.3f to 0f,1.3f to 0f,0f to -1.3f,0f to 1.3f)){c.save();c.translate(dx,dy);c.drawBitmap(sheet,src,dst,paint);c.restore()}
            paint.colorFilter=PorterDuffColorFilter(0xfff5f0df.toInt(),PorterDuff.Mode.SRC_IN);c.drawBitmap(sheet,src,dst,paint);paint.colorFilter=null
            c.restore()
            val ink=0xffe7efbc.toInt()
            when{
                sleep->{r(c,44f,17f,6f,1f,ink);r(c,47f,17f,1f,5f,ink);r(c,44f,22f,6f,1f,ink)}
                model.wantsPats||joy->{
                    val hearts=if(model.patsLeft>0)model.patsLeft else 1
                    for(i in 0 until hearts){val x=26f+i*10;val y=7f-(if(animate&&joy)sin(time*5).toFloat()*2 else 0f)
                        r(c,x,y,3f,3f,0xfff3a4ae.toInt());r(c,x+4,y,3f,3f,0xfff3a4ae.toInt());r(c,x+1,y+2,5f,3f,0xfff3a4ae.toInt());r(c,x+3,y+5,1f,1f,0xfff3a4ae.toInt())}
                }
                drag||curious->{r(c,48f,7f,2f,6f,ink);r(c,48f,15f,2f,2f,ink)}
            }
            c.restore()
        }
    }
}
