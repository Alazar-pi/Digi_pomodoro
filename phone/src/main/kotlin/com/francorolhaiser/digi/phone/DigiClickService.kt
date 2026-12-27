package com.francorolhaiser.digi.phone

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Optional calculator-only interaction. No raw coordinate injection, no click on
 * operators, equals, deletion, confirmation, settings, or any other app.
 * The user must explicitly opt in within Digi AND enable the Android service.
 */
class DigiClickService:AccessibilityService(){
    companion object{
        private val CALCULATORS=setOf("com.sec.android.app.popupcalculator","com.google.android.calculator","com.android.calculator2")
        @Volatile private var active:DigiClickService?=null
        fun connected()=active!=null
        fun tryDigit(c:Context):Boolean{
            if(!FloatingDigiService.running||!PhoneEngine.prefs(c).getBoolean("floating_real_pranks",false))return false
            return active?.clickDigit()?:false
        }
    }
    private var calculator:String?=null
    private var lastInteraction=0L
    private var lastSuccess=Long.MIN_VALUE/2
    override fun onServiceConnected(){super.onServiceConnected();active=this;lastInteraction=SystemClock.elapsedRealtime()}
    override fun onAccessibilityEvent(event:AccessibilityEvent?){
        val pkg=event?.packageName?.toString()?:return
        if(pkg !in CALCULATORS){calculator=null;return}
        calculator=pkg
        // No event text, coordinates, or content are retained.
        lastInteraction=SystemClock.elapsedRealtime()
    }
    override fun onInterrupt(){calculator=null}
    override fun onDestroy(){if(active===this)active=null;super.onDestroy()}
    private fun clickDigit():Boolean{
        val now=SystemClock.elapsedRealtime()
        if(now-lastSuccess<240_000L||now-lastInteraction<8_000L)return false
        val pkg=calculator?:return false
        if(pkg !in CALCULATORS||PhoneEngine.visible||!getSystemService(PowerManager::class.java).isInteractive||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked)return false
        val root=rootInActiveWindow?:return false
        if(root.packageName?.toString()!=pkg||!root.isVisibleToUser)return false
        // Known keypad node identifiers only. Never use a fallback arbitrary gesture.
        val digit=kotlin.random.Random.nextInt(10)
        val ids=when(pkg){
            "com.sec.android.app.popupcalculator"->listOf("calc_keypad_btn_$digit","keypad_btn_$digit","digit_$digit")
            else->listOf("digit_$digit")
        }
        val candidates=ids.flatMap{root.findAccessibilityNodeInfosByViewId("$pkg:id/$it").orEmpty()}
        // If resource ids vary by calculator release, only an exact numeral on
        // a real enabled, visible Button in the calculator package is eligible.
        val matches=if(candidates.isNotEmpty())candidates else root.findAccessibilityNodeInfosByText(digit.toString()).orEmpty()
        val target=matches.firstOrNull{n->validDigit(n,pkg,digit)}?:return false
        if(rootInActiveWindow?.packageName?.toString()!=pkg||now-lastInteraction<8_000L)return false
        val ok=runCatching{target.performAction(AccessibilityNodeInfo.ACTION_CLICK)}.getOrDefault(false)
        if(ok){lastSuccess=now;lastInteraction=now}
        return ok
    }
    private fun validDigit(n:AccessibilityNodeInfo,pkg:String,digit:Int):Boolean{
        if(n.packageName?.toString()!=pkg||!n.isClickable||!n.isEnabled||!n.isVisibleToUser)return false
        val id=n.viewIdResourceName.orEmpty().substringAfterLast('/')
        val exact=n.text?.toString()==digit.toString()||n.contentDescription?.toString()==digit.toString()
        val known=id in setOf("digit_$digit","calc_keypad_btn_$digit","keypad_btn_$digit")
        return known&&exact||exact&&n.className?.toString()=="android.widget.Button"
    }
}
