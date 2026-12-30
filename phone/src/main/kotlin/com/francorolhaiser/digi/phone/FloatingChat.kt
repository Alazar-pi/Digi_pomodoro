package com.francorolhaiser.digi.phone

import android.app.Activity
import com.francorolhaiser.digi.phone.memory.DigiMemory
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import com.francorolhaiser.digi.phone.brain.LocalBrain

/** Explicitly opened, touchable comic panel. The Android keyboard can focus it. */
internal class FloatingChat(private val c:Context,private val wm:WindowManager){
    private val h=Handler(Looper.getMainLooper())
    private var panel:LinearLayout?=null
    private var input:EditText?=null
    private var response:TextView?=null
    private var scroll:ScrollView?=null
    private var send:Button?=null
    private var heading:TextView?=null
    private var inviteRow:LinearLayout?=null
    private var snapshot=""
    private var checkAt=0L
    private var draft=""
    private var pending=false
    private var listening=false
    private var last=0L
    private var generation=0
    val open get()=panel!=null
    private fun dp(n:Int)=(n*c.resources.displayMetrics.density+.5f).toInt()
    private fun shape(fill:Int,r:Int)=GradientDrawable().apply{setColor(fill);cornerRadius=dp(r).toFloat();setStroke(dp(1),0xff39444c.toInt())}
    private fun label(text:String,size:Float)=TextView(c).apply{this.text=text;textSize=size;setTextColor(0xfff4f4f0.toInt())}
    private fun button(text:String,action:()->Unit)=Button(c).apply{this.text=text;setTextColor(0xfff4f4f0.toInt());textSize=12f;isAllCaps=false;minWidth=0;minimumWidth=0;minHeight=dp(48);setPadding(dp(5),dp(6),dp(5),dp(6));background=shape(0xff252b35.toInt(),14);setOnClickListener{last=SystemClock.elapsedRealtime();action()}}
    private fun expand(){
        val target=if(LocalBrain.hasModel(c))1 else 2
        if(draft.isNotBlank())com.francorolhaiser.digi.phone.memory.DigiMemory.prefs(c).edit().putString("handoff",draft).apply()
        try{
            c.startActivity(Intent(c,PhoneActivity::class.java).putExtra("panel",target)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            draft="";close()
        }catch(e:Exception){setResponse("Abre Digi desde la notificación.")}
    }
    private fun refresh(){
        val memory=LocalBrain.store(c)
        val invite=memory.text("invite")
        val busy=LocalBrain.isBusy()
        val state=LocalBrain.presence(c)
        val title=DigiMemory.identity(c).name+"  ·  "+state.title
        if(heading?.text!=title)heading?.text=title
        val row=memory.rows("chat",1).lastOrNull()
        val updated=listOf(invite,row?.toString(),busy,pending,state).joinToString()
        inviteRow?.visibility=if(invite.isBlank()||busy)View.GONE else View.VISIBLE
        send?.text=if(pending)"Cancelar" else "Enviar"
        send?.isEnabled=pending||!busy
        send?.alpha=if(busy&&!pending).5f else 1f
        if(snapshot==updated)return
        snapshot=updated
        setResponse(when{
            pending||state==Signal.TALK->"Pensando…"
            invite.isNotBlank()->invite
            state==Signal.SETUP&&row==null->"Abre Mente para instalar mi modelo local."
            busy->LocalBrain.status
            row?.optString("role")=="Tú"->"Tu mensaje está en el historial."
            else->row?.optString("text")?:"¡Hola! Puedes escribirme o dictar un mensaje."
        })
    }
    fun show(x:Int,y:Int,pet:Int){
        if(open){close();return}
        val bounds=if(android.os.Build.VERSION.SDK_INT>=30)wm.currentWindowMetrics.bounds else android.graphics.Rect(0,0,c.resources.displayMetrics.widthPixels,c.resources.displayMetrics.heightPixels)
        val width=dp(340).coerceAtMost((bounds.width()-dp(16)).coerceAtLeast(dp(160)))
        val root=LinearLayout(c).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(10),dp(8),dp(10),dp(8));background=shape(0xff15171b.toInt(),20);elevation=dp(6).toFloat()}
        val header=LinearLayout(c).apply{gravity=Gravity.CENTER_VERTICAL}
        val name=label("",13f).apply{setTypeface(null,android.graphics.Typeface.BOLD);maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END}
        heading=name
        header.addView(name,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button(if(LocalBrain.hasModel(c))"Historial" else "Mente"){expand()},LinearLayout.LayoutParams(dp(72),-2))
        header.addView(button("×"){close()}.apply{contentDescription="Cerrar viñeta";textSize=19f},LinearLayout.LayoutParams(dp(48),-2).apply{leftMargin=dp(5)})
        root.addView(header)
        val text=label("",16f).apply{setPadding(dp(4),dp(6),dp(5),dp(6));accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE}
        val area=ScrollView(c).apply{addView(text);isVerticalScrollBarEnabled=true;isScrollbarFadingEnabled=false}
        root.addView(area,LinearLayout.LayoutParams(-1,if(bounds.height()<dp(500))dp(62) else dp(112)))
        response=text;scroll=area
        val options=LinearLayout(c)
        fun resolve(yes:Boolean){
            if(LocalBrain.resolveInvitation(c,yes))refresh() else setResponse("Revisa el modelo o espera a que termine la tarea.")
        }
        options.addView(button("Aceptar"){resolve(true)},LinearLayout.LayoutParams(0,-2,1f))
        options.addView(button("Posponer"){resolve(false)},LinearLayout.LayoutParams(0,-2,1f).apply{leftMargin=dp(6)})
        inviteRow=options;root.addView(options)
        val edit=EditText(c).apply{
            hint="Escribe aquí";setHintTextColor(0xffa9b4c2.toInt());setTextColor(0xfff4f4f0.toInt());textSize=15f
            setSingleLine(false);maxLines=2;filters=arrayOf(android.text.InputFilter.LengthFilter(500));setText(draft);setSelection(length());background=shape(0xff0c0f13.toInt(),9);setPadding(dp(8),dp(6),dp(8),dp(6))
            addTextChangedListener(object:android.text.TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){draft=s?.toString().orEmpty();last=SystemClock.elapsedRealtime()}
                override fun afterTextChanged(s:android.text.Editable?){}
            })
        }
        input=edit;root.addView(edit,LinearLayout.LayoutParams(-1,-2))
        val controls=LinearLayout(c)
        controls.addView(button("Micrófono"){voice()},LinearLayout.LayoutParams(0,-2,1f))
        val submit=button("Enviar"){submit()}.apply{isEnabled=!pending;background=shape(0xff79e2b3.toInt(),14);setTextColor(0xff081611.toInt())}
        send=submit;controls.addView(submit,LinearLayout.LayoutParams(0,-2,1f).apply{leftMargin=dp(6)});root.addView(controls,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
        root.addView(label("Voz: usa el reconocimiento del teléfono (puede requerir Internet).",11f))
        snapshot="";refresh()
        val above=y+pet/2>bounds.centerY()
        // Tail points toward the sprite, while the bubble remains inside the display.
        val left=bounds.left+panelLeft(x-bounds.left,pet,width,bounds.width(),dp(8))
        val tail=object:View(c){
            override fun onDraw(canvas:android.graphics.Canvas){
                val cx=(x+pet/2-left).coerceIn(dp(18),width-dp(18)).toFloat()
                val path=android.graphics.Path().apply{
                    moveTo(cx-dp(12),if(above)0f else height.toFloat())
                    lineTo(cx,if(above)height.toFloat() else 0f)
                    lineTo(cx+dp(12),if(above)0f else height.toFloat());close()
                }
                val paint=android.graphics.Paint(3).apply{color=0xff15171b.toInt();style=android.graphics.Paint.Style.FILL}
                canvas.drawPath(path,paint)
            }
        }
        val wrapper=LinearLayout(c).apply{orientation=LinearLayout.VERTICAL;isFocusableInTouchMode=true
            setOnKeyListener{_,key,event->if(key==KeyEvent.KEYCODE_BACK&&event.action==KeyEvent.ACTION_UP){close();true}else false}
            if(!above)addView(tail,LinearLayout.LayoutParams(-1,dp(11)))
            addView(root)
            if(above)addView(tail,LinearLayout.LayoutParams(-1,dp(11)))
        }
        val p=WindowManager.LayoutParams(width,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT).apply{
            gravity=if(above)Gravity.BOTTOM or Gravity.LEFT else Gravity.TOP or Gravity.LEFT
            this.x=left-bounds.left;this.y=if(above)(bounds.bottom-y).coerceAtLeast(0) else (y-bounds.top+pet).coerceAtLeast(0)
            softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        wrapper.viewTreeObserver.addOnScrollChangedListener{last=SystemClock.elapsedRealtime()}
        edit.setOnFocusChangeListener{_,focused->
            p.gravity=when{focused->Gravity.CENTER_VERTICAL or Gravity.LEFT;above->Gravity.BOTTOM or Gravity.LEFT;else->Gravity.TOP or Gravity.LEFT}
            p.y=when{focused->0;above->(bounds.bottom-y).coerceAtLeast(0);else->(y-bounds.top+pet).coerceAtLeast(0)}
            tail.visibility=if(focused)View.GONE else View.VISIBLE
            if(open)runCatching{wm.updateViewLayout(wrapper,p)}
        }
        try{wm.addView(wrapper,p);panel=wrapper
            if(com.francorolhaiser.digi.phone.memory.DigiMemory.prefs(c).getBoolean("animation",true)){
                wrapper.alpha=0f;wrapper.translationY=dp(if(above)6 else -6).toFloat()
                wrapper.animate().alpha(1f).translationY(0f).setDuration(150).start()
            }
            wrapper.requestFocus();last=SystemClock.elapsedRealtime();generation++}
        catch(e:Exception){input=null;response=null;send=null;scroll=null}
    }
    private var writeId=0
    private fun setResponse(s:String,progressive:Boolean=false){
        val ticket=++writeId
        scroll?.scrollTo(0,0)
        if(!progressive||!DigiMemory.prefs(c).getBoolean("animation",true)||s.length<15){
            response?.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
            response?.text=s
            return
        }
        val view=response?:return
        val started=SystemClock.elapsedRealtime()
        val duration=(s.length*12).coerceIn(240,1300)
        view.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_NONE
        val step=object:Runnable{
            override fun run(){
                if(ticket!=writeId||view!==response)return
                var end=((SystemClock.elapsedRealtime()-started)*s.length/duration).toInt().coerceIn(1,s.length)
                if(end<s.length&&s[end-1].isHighSurrogate())end++
                if(end==s.length)view.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
                view.text=s.take(end)
                if(end<s.length)h.postDelayed(this,34)
            }
        }
        step.run()
    }
    private fun submit(){
        if(pending){LocalBrain.cancel();return}
        val message=input?.text?.toString()?.trim().orEmpty();if(message.isBlank()||pending)return
        if(!LocalBrain.chat(c,message){reply->h.post{
            pending=false;last=SystemClock.elapsedRealtime();send?.isEnabled=true
            if(reply.startsWith("No se pudo")&&draft.isBlank()){draft=message;input?.setText(message)}
            if(open){refresh();setResponse(reply,true)}
        }}){
            setResponse(if(LocalBrain.hasModel(c))"Estoy ocupado. Intenta nuevamente." else "Necesito que instales mi modelo desde Mente.");return
        }
        pending=true;send?.text="Cancelar";send?.isEnabled=true;input?.setText("");setResponse("Pensando…")
        panel?.requestFocus()
        input?.let{c.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken,0)}
    }
    private fun voice(){
        if(listening)return
        val token=generation;listening=true
        VoiceInputActivity.callback={result->
            h.post{
                listening=false;last=SystemClock.elapsedRealtime()
                if(token==generation&&open){panel?.visibility=View.VISIBLE
                    if(result!=null){input?.apply{if(length()>0)append(" ");append(result);setSelection(length())}}
                    else setResponse("No se recibió voz. Puedes usar el teclado.")
                }
            }
        }
        try{panel?.visibility=View.GONE;c.startActivity(Intent(c,VoiceInputActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
        catch(e:Exception){VoiceInputActivity.callback?.invoke(null);VoiceInputActivity.callback=null}
    }
    fun expire(){
        if(open&&SystemClock.elapsedRealtime()>=checkAt){checkAt=SystemClock.elapsedRealtime()+550;refresh()}
        if(open&&!pending&&!listening&&draft.isBlank()&&SystemClock.elapsedRealtime()-last>60_000)close()}
    fun close(){
        if(!open)return
        generation++;listening=false;VoiceInputActivity.callback=null
        input?.let{c.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken,0)}
        runCatching{wm.removeViewImmediate(panel)}
        heading=null;inviteRow=null;panel=null;input=null;response=null;scroll=null;send=null
    }
}

/** Only direct mic-button actions open the system speech recognizer. */
class VoiceInputActivity:Activity(){
    companion object{@Volatile internal var callback:((String?)->Unit)?=null}
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(state==null)try{
            val i=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                putExtra(RecognizerIntent.EXTRA_PROMPT,"Habla con Digi")
            }
            startActivityForResult(i,700)
        }catch(e:Exception){complete(null)}
    }
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==700)complete(if(resultCode==RESULT_OK)data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() else null)
    }
    private fun complete(value:String?){val cb=callback;callback=null;cb?.invoke(value);finish()}
}

