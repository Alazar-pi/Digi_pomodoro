package com.francorolhaiser.digi.phone

import android.app.*
import android.content.*
import android.graphics.*
import android.os.*
import android.view.*
import android.provider.Settings
import android.content.pm.ServiceInfo
import kotlin.math.*
import com.francorolhaiser.digi.phone.agent.*
import com.francorolhaiser.digi.phone.agent.Trace
import com.francorolhaiser.digi.phone.body.FloatingDigiModel
import com.francorolhaiser.digi.phone.body.TapSeries
import com.francorolhaiser.digi.phone.body.ShakePath
import com.francorolhaiser.digi.phone.brain.CognitiveBodyPolicy
import com.francorolhaiser.digi.phone.brain.LocalBrain
import com.francorolhaiser.digi.phone.memory.DigiMemory
import com.francorolhaiser.digi.phone.perception.DigiUsage
import com.francorolhaiser.digi.phone.perception.Environment
import com.francorolhaiser.digi.phone.resources.DeviceResources
import com.francorolhaiser.digi.phone.skills.bodyRegistry

/** User-started, visible foreground service with a small touchable overlay only. */
class FloatingDigiService:Service(){
    companion object{
        const val STOP="com.francorolhaiser.digi.STOP_FLOATING"
        private const val CHANNEL="digi_floating"
        private const val ID=730
        @Volatile var running=false;private set
        @Volatile internal var bodyState="Stopped";private set
        @Volatile internal var foregroundApp:String?=null;private set
        @Volatile internal var lastInteraction:Long=0;private set
        @Volatile internal var lastDecision:Trace?=null;private set
    }
    private val handler=Handler(Looper.getMainLooper())
    private val worker=java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var wm:WindowManager
    private lateinit var model:FloatingDigiModel
    private lateinit var core:AgentCore
    private lateinit var chat:FloatingChat
    private lateinit var greeting:Greeting
    private var pet:PetView?=null
    private var params:WindowManager.LayoutParams?=null
    private var attached=false;private var lastTick=0L
    private var lastUsage=0L;private var previousWall=0L
    @Volatile private var latestApp:String?=null
    @Volatile private var sampleGeneration=0
    private var sampling=false
    private var lastResourceAt=0L
    private var cachedResources:com.francorolhaiser.digi.phone.resources.ResourceSnapshot?=null
    private var touchActive=false
    private var size=88
    private var moveStamp=0L
    private var marker=Signal.READY
    private var signals=true
    private var nextSignal=0L
    private var cognitiveCheck=0L
    private var backgroundWake:PowerManager.WakeLock?=null
    private var wakeRenewAt=0L
    private fun backgroundEnabled()=LocalBrain.store(this).flag("background",true)
    private fun updateWake(r:com.francorolhaiser.digi.phone.resources.ResourceSnapshot){
        val pm=getSystemService(PowerManager::class.java)
        val allowed=backgroundEnabled()&&LocalBrain.store(this).flag("enabled")&&
            !pm.isPowerSaveMode&&(r.charging==true||(r.battery?:0)>15)&&
            (Build.VERSION.SDK_INT<29||pm.currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE)
        val now=SystemClock.elapsedRealtime()
        if(allowed){
            val lock=backgroundWake?:pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Digi:CognitiveService").apply{setReferenceCounted(false);backgroundWake=this}
            if(!lock.isHeld||now-wakeRenewAt>=5*60_000L){lock.acquire(10*60_000L);wakeRenewAt=now}
        }else releaseWake()
    }
    private fun releaseWake(){runCatching{backgroundWake?.takeIf{it.isHeld}?.release()};wakeRenewAt=0L}

    private fun prefs()=DigiMemory.prefs(this)
    private fun saveAvoidance(){DigiMemory.saveAvoidance(this,model.avoidanceSnapshot());saveBody()}
    private fun saveBody(){DigiMemory.saveBody(this,DigiMemory.BodyState(model.x,model.y,model.manualPose.name))}
    private val density get()=resources.displayMetrics.density
    private fun px(dp:Float)=(dp*density+.5f).toInt()
    private val screenOn get()=getSystemService(PowerManager::class.java).isInteractive&&!getSystemService(KeyguardManager::class.java).isKeyguardLocked
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){
        super.onCreate();wm=getSystemService(WindowManager::class.java)
        DigiMemory.identity(this)
        chat=FloatingChat(this,wm);greeting=Greeting(this,wm)
        model=FloatingDigiModel(initialAvoid=DigiMemory.avoidance(this))
        val stored=DigiMemory.body(this);model.moveTo(stored.x,stored.y)
        model.restorePose(runCatching{FloatingDigiModel.Pose.valueOf(stored.pose)}.getOrDefault(FloatingDigiModel.Pose.AUTO))
        val registry=bodyRegistry(model);DigiMemory.storeSkillCatalog(this,registry.descriptions().map{it.first})
        core=AgentCore(CognitiveBodyPolicy({LocalBrain.instinct},{LocalBrain.store(this).text("invite").isNotBlank()}),registry,object:TraceSink{
            override fun record(trace:Trace){lastDecision=trace;DigiMemory.record(this@FloatingDigiService,trace)}
        })
        lastInteraction=SystemClock.elapsedRealtime()
        bodyState=model.mood.name
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==STOP){stopSelf();return START_NOT_STICKY}
        if(running)return START_STICKY
        val nm=getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL,"Digi widget",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,730,Intent(this,PhoneActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop=PendingIntent.getService(this,731,Intent(this,FloatingDigiService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_digi_notification)
            .setContentTitle("Digi is here").setContentText("Tap to open. Hold the widget to change pose.")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null,"Stop Digi",stop).build()).build()
        try{
            if(Build.VERSION.SDK_INT>=34)startForeground(ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID,notification)
            if(!Settings.canDrawOverlays(this)&&!backgroundEnabled()){stopSelf();return START_NOT_STICKY}
            running=true;LocalBrain.start();updateWake(DeviceResources.read(this));handler.post(loop)
        }catch(e:Exception){stopSelf()}
        return START_STICKY
    }
    private fun bounds():Rect{
        val full=if(Build.VERSION.SDK_INT>=30)wm.currentWindowMetrics.bounds else {
            val size=Point();@Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(size);Rect(0,0,size.x,size.y)
        }
        val margins=px(8f);val top=px(38f);val bottom=px(76f)
        return Rect(full.left+margins,full.top+top,max(full.left+margins,full.right-margins-px(size.toFloat())),max(full.top+top,full.bottom-bottom-px(size.toFloat())))
    }
    private fun show(){
        if(attached)return
        val view=PetView(this)
        val p=WindowManager.LayoutParams(px(size.toFloat()),px(size.toFloat()),WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.LEFT}
        pet=view;params=p;position(false)
        try{wm.addView(view,p);attached=true}catch(e:Exception){pet=null;params=null;stopSelf()}
    }
    private fun hide(){
        greeting.close()
        pet?.cancelGesture()
        chat.close()
        if(attached)runCatching{wm.removeViewImmediate(pet)}
        attached=false;pet=null;params=null;touchActive=false
        model.release()
    }
    private fun position(update:Boolean=true){
        val p=params?:return;val b=bounds()
        val nx=(b.left+model.x*b.width()).roundToInt();val ny=(b.top+model.y*b.height()).roundToInt()
        val safeFlags=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val flags=safeFlags or (if(model.hiding)WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0)
        val alpha=if(model.hiding).45f else if(prefs().getBoolean("discreet",true)&&!touchActive&&!chat.open).72f else 1f
        val dimension=px(size.toFloat())
        val changed=p.width!=dimension||nx!=p.x||ny!=p.y||p.flags!=flags||p.alpha!=alpha
        p.width=dimension;p.height=dimension;p.x=nx;p.y=ny;p.flags=flags;p.alpha=alpha
        if(changed&&update&&attached)runCatching{wm.updateViewLayout(pet,p)}
    }
    private fun decide(event:Event){
        val now=SystemClock.elapsedRealtime()
        if(cachedResources==null||now-lastResourceAt>=15000L){cachedResources=DeviceResources.read(this);lastResourceAt=now}
        val resources=cachedResources
        val app=if(DigiUsage.optedIn(this))foregroundApp else null
        val env=Environment(System.currentTimeMillis(),screenOn,(now-lastInteraction).coerceAtLeast(0),app,
            app?.let{key->DigiUsage.today(this).firstOrNull{it.first==key}?.second},resources?.battery,resources?.charging,
            resources?.ramAvailable,resources?.diskAvailable)
        core.dispatch(Observation(event,env.wallMillis,model.mood.name,model.readyForDecision,model.attentionDue,model.restDue,model.playDue,screenOn,env))
    }
    private var lastPermissionCheck=0L
    private var usageAllowed=false
    private fun sample(now:Long,on:Boolean){
        if(now-lastPermissionCheck>=1000L||lastPermissionCheck==0L){usageAllowed=DigiUsage.optedIn(this);lastPermissionCheck=now}
        if(!on||!usageAllowed){
            if(lastUsage!=0L||latestApp!=null){sampleGeneration++;latestApp=null;foregroundApp=null;lastUsage=0L;previousWall=0L}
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
                if(gen==sampleGeneration&&DigiUsage.optedIn(this)){
                    if(app!=prev&&!DigiUsage.excluded(this,app)&&!touchActive&&attached)decide(Event.APP_CHANGED)
                    latestApp=app;foregroundApp=app?.takeUnless{DigiUsage.excluded(this,it)}
                }
            }
        }
    }
    private val loop=object:Runnable{
        override fun run(){
            if(!running)return
            if(!Settings.canDrawOverlays(this@FloatingDigiService)&&!backgroundEnabled()){stopSelf();return}
            val now=SystemClock.elapsedRealtime()
            val screen=screenOn
            sample(now,screen)
            if(now-cognitiveCheck>=30_000L||cognitiveCheck==0L){
                cognitiveCheck=now;val r=DeviceResources.read(this@FloatingDigiService)
                updateWake(r)
                if(!chat.open&&!touchActive&&!model.upset)LocalBrain.tick(this@FloatingDigiService,screen,r.battery,r.charging)
                LocalBrain.refreshDownload(this@FloatingDigiService)
                if(!screen&&!backgroundEnabled())LocalBrain.releaseIdle()
            }
            val sensitive=latestApp?.let{it=="com.android.settings"||it=="com.android.systemui"||it.contains("permissioncontroller")||it.contains("packageinstaller")}==true
            val filtered=latestApp?.let{prefs().getStringSet("hiddenApps",emptySet())?.contains(it)}==true
            val shouldShow=screen&&!sensitive&&!filtered&&Settings.canDrawOverlays(this@FloatingDigiService)
            val dt=if(lastTick==0L)0f else ((now-lastTick)/1000f).coerceIn(0f,.15f);lastTick=now
            if(shouldShow){
                if(now>=nextSignal){
                    nextSignal=now+500
                    val n=overlaySize(prefs().getInt("pet_size",88))
                    if(n!=size)size=n
                    val stamp=prefs().getLong("agent_move",0)
                    if(stamp!=moveStamp&&!touchActive){
                        moveStamp=stamp
                        val b=DigiMemory.body(this@FloatingDigiService)
                        model.moveTo(b.x,b.y)
                    }
                    signals=prefs().getBoolean("signals",true)
                    marker=LocalBrain.presence(this@FloatingDigiService)
                    params?.let{p->
                        greeting.update(!chat.open&&!touchActive&&!model.upset&&!model.walking&&now-lastInteraction>3000L,
                            p.x,p.y,p.width){pet?.performClick()}
                    }
                    val title=DigiMemory.identity(this@FloatingDigiService).name+", "+(if(model.upset)bodyLabel(model.mood.name) else marker.title+". Tap to chat.")
                    if(pet?.contentDescription!=title)pet?.contentDescription=title
                }
                show()
                chat.expire()
                val sleeping=LocalBrain.sleeping(this@FloatingDigiService)
                if(!touchActive){
                    if(model.reflectSleep(sleeping))core.finish(Outcome.CANCELLED,"Need changed")
                }
                if(!touchActive&&!chat.open){
                    val wasWalking=model.walking
                    if(!sleeping||model.upset)model.step(dt,false,LocalBrain.instinct=="SOCIABILIDAD")
                    if(wasWalking&&!model.walking){core.finish(Outcome.SUCCESS,"Finished moving");saveBody()}
                    if(!sleeping&&model.readyForDecision)decide(Event.READY)
                }
                bodyState=model.mood.name
                position();pet?.invalidate()
            }else if(attached)hide()
            handler.postDelayed(this,if(shouldShow)if(model.walking||model.mood!=FloatingDigiModel.Mood.SLEEP)80L else 250L else 1000L)
        }
    }
    override fun onConfigurationChanged(config:android.content.res.Configuration){
        super.onConfigurationChanged(config)
        if(::chat.isInitialized)chat.close()
        if(::greeting.isInitialized)greeting.close()
        if(attached)position()
    }
    override fun onDestroy(){
        running=false;releaseWake();LocalBrain.stop();core.pause();bodyState="Stopped";foregroundApp=null;sampleGeneration++;handler.removeCallbacksAndMessages(null)
        saveAvoidance();hide();worker.shutdownNow();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()
    }
    private inner class PetView(context:Context):View(context){
        private val paint=Paint().apply{isAntiAlias=false;isFilterBitmap=false;isDither=false}
        private val portrait=Portrait(context)
        private val sheet=portrait.sheet
        private var poseNoticeUntil=0L
        private var downX=0f;private var downY=0f;private var initialX=0f;private var initialY=0f
        private val taps=TapSeries()
        private val shakes=ShakePath()
        private var detached=false
        private fun resetTaps(){
            this@FloatingDigiService.handler.removeCallbacks(finishTaps)
            taps.reset()
        }
        fun cancelGesture(){
            resetTaps();touchActive=false;dragging=false;detached=true
            model.release()
        }
        private fun breakFree(){
            resetTaps();chat.close()
            dragging=false;touchActive=false;detached=true;poseNoticeUntil=0L
            core.finish(Outcome.CANCELLED,"Digi broke free")
            model.escape();saveBody();invalidate()
            if(prefs().getBoolean("haptic",true))performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        private fun track(e:MotionEvent):Boolean{
            val ox=e.rawX-e.x;val oy=e.rawY-e.y
            for(i in 0 until e.historySize){
                if(shakes.sample((e.getHistoricalX(i)+ox)/density,(e.getHistoricalY(i)+oy)/density,e.getHistoricalEventTime(i)))return true
            }
            return shakes.sample(e.rawX/density,e.rawY/density,e.eventTime)
        }
        private val singleTap=Runnable{
            if(attached&&!chat.open){
                if(prefs().getBoolean("haptic",true))performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if(prefs().getBoolean("sound",false))runCatching{
                    val tone=android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC,18)
                    android.os.Handler(Looper.getMainLooper()).postDelayed({tone.release()},220)
                    tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP,80)
                }
                com.francorolhaiser.digi.phone.brain.Social.event(LocalBrain.store(this@FloatingDigiService),"pat")
                decide(Event.TOUCH)
            }
        }
        private val finishTaps=Runnable{
            if(attached&&!touchActive&&!model.upset)when(taps.finish()){
                TapSeries.Action.CHAT->performClick()
                TapSeries.Action.PAT->{com.francorolhaiser.digi.phone.brain.Usage.hit(this@FloatingDigiService,"Widget · pat");singleTap.run()}
                else->Unit
            }
        }
        private var downAt=0L;private var moved=false;private var dragging=false
        init{contentDescription="Double-tap to chat";isClickable=true}
        override fun onTouchEvent(e:MotionEvent):Boolean{
            if(e.actionMasked==MotionEvent.ACTION_DOWN){
                if(model.upset){detached=true;return true}
                this@FloatingDigiService.handler.removeCallbacks(finishTaps)
                if(taps.expired(e.eventTime))finishTaps.run()
                if(model.upset){detached=true;return true}
                greeting.close();detached=false;lastInteraction=SystemClock.elapsedRealtime();touchActive=true
                downX=e.rawX;downY=e.rawY;initialX=model.x;initialY=model.y
                downAt=e.eventTime;moved=false;dragging=false
                shakes.reset(downX/density,downY/density,downAt)
                return true
            }
            if(detached||!touchActive)return true
            if(e.actionMasked==MotionEvent.ACTION_CANCEL||e.pointerCount!=1){
                cancelGesture();return true
            }
            if(e.actionMasked!=MotionEvent.ACTION_MOVE&&e.actionMasked!=MotionEvent.ACTION_UP)return true
            val dx=e.rawX-downX;val dy=e.rawY-downY
            val held=(e.eventTime-downAt).coerceAtLeast(0L)
            if(!moved&&hypot(dx,dy)>ViewConfiguration.get(context).scaledTouchSlop){
                moved=true;resetTaps();if(chat.open)chat.close()
            }
            if(moved&&!dragging){
                dragging=model.grab(held/1000f)
                if(dragging)core.finish(Outcome.CANCELLED,"Moved manually")
            }
            if(dragging){
                if(track(e)){com.francorolhaiser.digi.phone.brain.Usage.hit(context,"Widget · shake");breakFree();return true}
                val b=bounds()
                model.moveTo(initialX+dx/b.width().coerceAtLeast(1),initialY+dy/b.height().coerceAtLeast(1))
                position();invalidate()
            }
            if(e.actionMasked==MotionEvent.ACTION_UP){
                touchActive=false;lastInteraction=SystemClock.elapsedRealtime()
                when{
                    dragging->{
                        com.francorolhaiser.digi.phone.brain.Usage.hit(context,"Widget · move");dragging=false;model.recordDisplacement(initialX,initialY);saveAvoidance()
                        if(prefs().getBoolean("dock",false))model.moveTo(if(model.x<.5f)0f else 1f,model.y)
                        model.release();saveBody()
                    }
                    moved->Unit
                    held>=650L->{
                        resetTaps();decide(Event.MANUAL_POSE);saveBody()
                        com.francorolhaiser.digi.phone.brain.Usage.hit(context,"Widget · pose");poseNoticeUntil=SystemClock.elapsedRealtime()+1700L
                    }
                    taps.tap(e.eventTime)==TapSeries.Action.ESCAPE->{com.francorolhaiser.digi.phone.brain.Usage.hit(context,"Widget · burst");breakFree()}
                    else->this@FloatingDigiService.handler.postDelayed(finishTaps,taps.delay)
                }
                invalidate()
            }
            return true
        }
        override fun performClick():Boolean{
            if(model.upset)return false
            com.francorolhaiser.digi.phone.brain.Usage.hit(context,"Widget · open");greeting.close();resetTaps();super.performClick()
            params?.let{chat.show(it.x,it.y,it.width)}
            return true
        }
        private fun r(c:Canvas,x:Float,y:Float,w:Float,h:Float,color:Int){paint.color=color;c.drawRect(x,y,x+w,y+h,paint)}
        override fun onDraw(c:Canvas){
            c.save();c.scale(width/68f,height/66f)
            
            val animate=DigiMemory.prefs(context).getBoolean("animation",true)
            val time=if(animate)SystemClock.elapsedRealtime()/1000.0 else 0.0
            val mood=model.mood
            val sleep=!model.upset&&(mood==FloatingDigiModel.Mood.SLEEP||marker==Signal.REST&&mood!=FloatingDigiModel.Mood.DRAG)
            val lying=sleep||mood==FloatingDigiModel.Mood.LIE||model.manualPose==FloatingDigiModel.Pose.LIE
            val seated=mood==FloatingDigiModel.Mood.SIT||model.manualPose==FloatingDigiModel.Pose.SIT
            val laugh=mood==FloatingDigiModel.Mood.LAUGH
            val drag=mood==FloatingDigiModel.Mood.DRAG
            val joy=mood==FloatingDigiModel.Mood.JOY
            val curious=mood==FloatingDigiModel.Mood.CURIOUS
            val annoyed=mood==FloatingDigiModel.Mood.ANNOYED
            val hidden=model.hiding
            val running=model.fleeing
            val play=mood==FloatingDigiModel.Mood.PLAY
            val trick=mood==FloatingDigiModel.Mood.MISCHIEF
            val frame=if(!animate)0 else if(drag||curious||annoyed||laugh)4 else if(sleep||hidden)1 else if(model.walking)2+((time*(if(running)14 else 8)).toInt() and 1) else if(time%6.2>6.04)1 else 0
            val bob=if(animate&&(joy||drag||play||running||laugh))abs(sin(time*(if(drag)19 else if(running)13 else 8))).toFloat()*(if(play)6f else 4f) else 0f
            if(!hidden){paint.color=0x48101722; c.drawOval(if(lying)13f else 20f,44f,if(lying)55f else 48f,48f,paint)}
            c.save();c.translate(if(hidden)if(model.x<.5f)18f else 50f else 34f,if(hidden)53f else 46f-bob)
            if(hidden){c.translate(if(model.x<.5f)-12f else 12f,0f);c.scale(.68f,.68f)}
            if(!model.facingRight)c.scale(-1f,1f)
            if(curious&&animate)c.rotate(-5f,0f,-10f)
            if(drag&&animate)c.rotate(sin(time*17).toFloat()*13f,0f,-10f)
            if(annoyed&&animate)c.rotate(sin(time*24).toFloat()*5f,0f,-10f)
            if(trick&&animate)c.rotate(sin(time*6).toFloat()*5f,0f,-10f)
            val src=Rect(frame*88,0,(frame+1)*88,94)
            val dst=RectF(-17f,-36.3f,17f,0f)
            fun drawPose(){
                when{
                    lying||hidden->c.drawBitmap(portrait.resting(sleep,time),Rect(0,0,118,44),RectF(-23f,-17f,23f,0f),paint)
                    seated->c.drawBitmap(portrait.seatedFrame(frame),Rect(0,0,88,82),RectF(-17f,-32f,17f,0f),paint)
                    else->c.drawBitmap(sheet,src,dst,paint)
                }
            }
            paint.color=Color.WHITE;paint.colorFilter=PorterDuffColorFilter(0xff17241d.toInt(),PorterDuff.Mode.SRC_IN)
            for((dx,dy) in listOf(-1.3f to 0f,1.3f to 0f,0f to -1.3f,0f to 1.3f)){c.save();c.translate(dx,dy);drawPose();c.restore()}
            paint.colorFilter=PorterDuffColorFilter(0xfff5f0df.toInt(),PorterDuff.Mode.SRC_IN);drawPose();paint.colorFilter=null
            c.restore()
            val ink=0xffe7efbc.toInt()
            when{
                sleep&&!signals->Unit
                hidden->{
                    // A small shaded nook at the screen edge. Non-touchable while hiding.
                    val x=if(model.x<.5f)3f else 49f
                    r(c,x,46f,16f,6f,0xff26352f.toInt())
                    r(c,x+1,43f,12f,4f,0xff40574a.toInt())
                    r(c,x+3,42f,8f,1f,0xff829b73.toInt())
                }
                laugh->{
                    paint.typeface=Typeface.MONOSPACE;paint.textSize=11f;paint.color=0xff17241d.toInt()
                    paint.color=ink;c.drawText("♪",if(model.facingRight)13f else 45f,14f,paint)
                }
                annoyed||drag&&shakes.warning->{
                    val red=0xfff1a087.toInt()
                    val ax=if(model.facingRight)18f else 50f
                    r(c,ax,7f,2f,6f,red);r(c,ax-5,8f,3f,2f,red)
                    r(c,ax+3,8f,4f,2f,red);r(c,ax,15f,2f,2f,red)
                }
                running->{
                    val side=if(model.facingRight)12f else 49f
                    for(i in 0..2)r(c,side+(if(model.facingRight)-i*3f else i*3f),44f+i,3f,1f,0xffc4d1bd.toInt())
                }
                play->{
                    // Self-contained pixel firefly; no injected taps or UI manipulation.
                    val sx=34f+cos(time*3).toFloat()*19f
                    val sy=14f+sin(time*4).toFloat()*6f
                    r(c,sx-1,sy,3f,1f,ink);r(c,sx,sy-1,1f,3f,ink)
                    if(animate)r(c,sx-3,sy+3,1f,1f,0xff96ab87.toInt())
                }
                sleep&&signals->{
                    for(i in 0..1){
                        val x=if(model.facingRight)21f-i*8 else 41f+i*8
                        val y=18f-i*8+(sin(time*1.85+i)*1.6).roundToInt()
                        for(k in 0..4){
                            val a=if(k==0||k==4)x else x+4-k
                            val w=if(k==0||k==4)6f else 2f
                            r(c,a-1,y+k-1,w+2,3f,0xff111621.toInt())
                        }
                        for(k in 0..4)r(c,if(k==0||k==4)x else x+4-k,y+k,if(k==0||k==4)6f else 2f,1f,0xffbdc9fc.toInt())
                    }
                }
                model.wantsPats||joy->{
                    if(trick){
                        val sx=if(model.facingRight)51f else 12f
                        val sy=38f+(if(animate)sin(time*7).toFloat()*2f else 0f)
                        r(c,sx,sy,5f,1f,ink);r(c,sx+2,sy-2,1f,5f,ink)
                    }
                    val hearts=if(model.patsLeft>0)model.patsLeft else 1
                    for(i in 0 until hearts){val x=if(model.facingRight)18f-i*9 else 43f+i*9;val y=7f-(if(animate&&joy)sin(time*5).toFloat()*2 else 0f)
                        r(c,x,y,3f,3f,0xfff3a4ae.toInt());r(c,x+4,y,3f,3f,0xfff3a4ae.toInt());r(c,x+1,y+2,5f,3f,0xfff3a4ae.toInt());r(c,x+3,y+5,1f,1f,0xfff3a4ae.toInt())}
                }
            }
            val gripping=drag&&!shakes.warning
            val mark=when{
                gripping||curious->"!"
                !signals||model.upset||sleep||hidden||drag||laugh||joy||model.wantsPats||play->""
                animate&&marker==Signal.THINK->".".repeat(1+(time*3).toInt()%3)
                else->marker.mark.trim()
            }
            if(mark.isNotBlank()){
                val tint=when{
                    gripping||curious->ink
                    marker==Signal.INVITE->0xffffcf78.toInt()
                    marker==Signal.LEARN->0xffb59aff.toInt()
                    marker==Signal.THINK||marker==Signal.TALK->0xff79a8ff.toInt()
                    else->0xff79e2b3.toInt()
                }
                // Upper rear quadrant, mirrored with the sprite. Outline only the glyph.
                val center=if(model.facingRight)18f else 50f
                paint.typeface=Typeface.DEFAULT_BOLD;paint.textSize=13f
                val x=center-paint.measureText(mark)/2
                val y=if(mark=="…"||mark.startsWith("."))14f else 18f
                paint.style=Paint.Style.STROKE;paint.strokeWidth=2.3f;paint.strokeJoin=Paint.Join.ROUND
                paint.color=0xff10151c.toInt();c.drawText(mark,x,y,paint)
                paint.style=Paint.Style.FILL;paint.color=tint;c.drawText(mark,x,y,paint)
            }
            if(SystemClock.elapsedRealtime()<poseNoticeUntil){
                val label=when(model.manualPose){FloatingDigiModel.Pose.SIT->"sentado";FloatingDigiModel.Pose.LIE->"acostado";else->"libre"}
                paint.typeface=Typeface.MONOSPACE;paint.textSize=8f;paint.color=0xff17241d.toInt()
                val w=paint.measureText(label)+6f;c.drawRect(34f-w/2,53f,34f+w/2,65f,paint)
                paint.color=ink;c.drawText(label,34f-(w-6f)/2,62f,paint)
            }
            c.restore()
        }
    }
}
