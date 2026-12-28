package com.francorolhaiser.digi.phone

import android.app.Activity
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
    private var draft=""
    private var pending=false
    private var listening=false
    private var last=0L
    private var generation=0
    val open get()=panel!=null
    private fun dp(n:Int)=(n*c.resources.displayMetrics.density+.5f).toInt()
    private fun shape(fill:Int,r:Int)=GradientDrawable().apply{setColor(fill);cornerRadius=dp(r).toFloat();setStroke(dp(2),Color.BLACK)}
    private fun label(text:String,size:Float)=TextView(c).apply{this.text=text;textSize=size;setTextColor(Color.BLACK)}
    private fun button(text:String,action:()->Unit)=Button(c).apply{this.text=text;setTextColor(Color.BLACK);textSize=12f;isAllCaps=false;minHeight=dp(40);setOnClickListener{last=SystemClock.elapsedRealtime();action()}}
    fun show(x:Int,y:Int){
        if(open){close();return}
        val bounds=if(android.os.Build.VERSION.SDK_INT>=30)wm.currentWindowMetrics.bounds else android.graphics.Rect(0,0,c.resources.displayMetrics.widthPixels,c.resources.displayMetrics.heightPixels)
        val width=dp(310).coerceAtMost((bounds.width()-dp(16)).coerceAtLeast(dp(160)))
        val root=LinearLayout(c).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(10),dp(8),dp(10),dp(8));background=shape(Color.WHITE,18);elevation=dp(6).toFloat()}
        val header=LinearLayout(c).apply{gravity=Gravity.CENTER_VERTICAL}
        header.addView(label("Digi",16f).apply{setTypeface(null,android.graphics.Typeface.BOLD)},LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("Cerrar"){close()});root.addView(header)
        val text=label("",15f)
        val memory=LocalBrain.store(c)
        text.text=memory.text("invite").ifBlank{memory.rows("chat",1).lastOrNull()?.optString("text")?:"¡Hola! Puedes escribirme o hablarme."}
        val area=ScrollView(c).apply{addView(text);isFillViewport=false}
        root.addView(area,LinearLayout.LayoutParams(-1,dp(92)))
        response=text;scroll=area
        val edit=EditText(c).apply{
            hint="Escribe aquí";setHintTextColor(0xff666666.toInt());setTextColor(Color.BLACK);textSize=15f
            setSingleLine(false);maxLines=3;setText(draft);setSelection(length());background=shape(0xfff7f7f7.toInt(),9);setPadding(dp(8),dp(6),dp(8),dp(6))
            addTextChangedListener(object:android.text.TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){draft=s?.toString().orEmpty();last=SystemClock.elapsedRealtime()}
                override fun afterTextChanged(s:android.text.Editable?){}
            })
        }
        input=edit;root.addView(edit,LinearLayout.LayoutParams(-1,-2))
        val controls=LinearLayout(c)
        controls.addView(button("Micrófono"){voice()},LinearLayout.LayoutParams(0,-2,1f))
        val submit=button("Enviar"){submit()}.apply{isEnabled=!pending}
        send=submit;controls.addView(submit,LinearLayout.LayoutParams(0,-2,1f));root.addView(controls)
        root.addView(label("Voz: usa el reconocimiento del teléfono (puede requerir Internet).",11f))
        val above=y>bounds.top+dp(310)
        // Tail points toward the sprite, while the bubble remains inside the display.
        val left=(x+dp(28)-width/2).coerceIn(bounds.left+dp(8), (bounds.right-width-dp(8)).coerceAtLeast(bounds.left+dp(8)))
        val tail=object:View(c){
            override fun onDraw(canvas:android.graphics.Canvas){
                val cx=(x+dp(28)-left).coerceIn(dp(18),width-dp(18)).toFloat()
                val path=android.graphics.Path().apply{
                    moveTo(cx-dp(12),if(above)0f else height.toFloat())
                    lineTo(cx,if(above)height.toFloat() else 0f)
                    lineTo(cx+dp(12),if(above)0f else height.toFloat());close()
                }
                val paint=android.graphics.Paint(3).apply{color=Color.BLACK;style=android.graphics.Paint.Style.FILL}
                canvas.drawPath(path,paint)
            }
        }
        val wrapper=LinearLayout(c).apply{orientation=LinearLayout.VERTICAL;isFocusableInTouchMode=true
            if(!above)addView(tail,LinearLayout.LayoutParams(-1,dp(11)))
            addView(root)
            if(above)addView(tail,LinearLayout.LayoutParams(-1,dp(11)))
        }
        val p=WindowManager.LayoutParams(width,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT).apply{
            gravity=if(above)Gravity.BOTTOM or Gravity.LEFT else Gravity.TOP or Gravity.LEFT
            this.x=left-bounds.left;this.y=if(above)(bounds.bottom-y).coerceAtLeast(0) else (y-bounds.top+dp(56)).coerceAtLeast(0)
            softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
        }
        try{wm.addView(wrapper,p);panel=wrapper;wrapper.requestFocus();last=SystemClock.elapsedRealtime();generation++}
        catch(e:Exception){input=null;response=null;send=null;scroll=null}
    }
    private fun setResponse(s:String){response?.text=s;scroll?.post{scroll?.fullScroll(View.FOCUS_DOWN)}}
    private fun submit(){
        val message=input?.text?.toString()?.trim().orEmpty();if(message.isBlank()||pending)return
        val token=generation
        if(!LocalBrain.chat(c,message){reply->h.post{
            pending=false;last=SystemClock.elapsedRealtime();send?.isEnabled=true
            if(generation==token&&open)setResponse(reply)
        }}){
            setResponse(if(LocalBrain.hasModel(c))"Estoy ocupado. Intenta nuevamente." else "Necesito que instales mi modelo desde Cerebro.");return
        }
        pending=true;send?.isEnabled=false;input?.setText("");setResponse("Pensando…")
        input?.let{c.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken,0)}
    }
    private fun voice(){
        if(listening)return
        val token=generation;listening=true
        VoiceInputActivity.callback={result->
            h.post{
                listening=false;last=SystemClock.elapsedRealtime()
                if(token==generation&&open){panel?.visibility=View.VISIBLE
                    if(result!=null){input?.setText(result);input?.setSelection(input?.length()?:0)}
                    else setResponse("No se recibió voz. Puedes usar el teclado.")
                }
            }
        }
        try{panel?.visibility=View.GONE;c.startActivity(Intent(c,VoiceInputActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
        catch(e:Exception){VoiceInputActivity.callback?.invoke(null);VoiceInputActivity.callback=null}
    }
    fun expire(){if(open&&!pending&&!listening&&draft.isBlank()&&SystemClock.elapsedRealtime()-last>60_000)close()}
    fun close(){
        if(!open)return
        generation++;listening=false;VoiceInputActivity.callback=null
        input?.let{c.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken,0)}
        runCatching{wm.removeViewImmediate(panel)}
        panel=null;input=null;response=null;scroll=null;send=null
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
