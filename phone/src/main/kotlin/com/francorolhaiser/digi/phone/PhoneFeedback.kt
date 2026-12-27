package com.francorolhaiser.digi.phone

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator

/** Small built-in system tones, no audio assets, never a sound per animation frame. */
internal class PhoneFeedback(private val c:Context){
    private var tone:ToneGenerator?=null
    private val p get()=PhoneEngine.prefs(c)
    fun click(){vibrate(18);play(ToneGenerator.TONE_PROP_BEEP,35)}
    fun reaction(positive:Boolean=true){vibrate(if(positive)37 else 25);play(if(positive)ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP2,120)}
    private fun vibrate(ms:Long){
        if(!p.getBoolean("vibration",true))return
        runCatching{c.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(ms,VibrationEffect.DEFAULT_AMPLITUDE))}
    }
    private fun play(id:Int,ms:Int){
        if(!p.getBoolean("sound",true))return
        if(c.getSystemService(AudioManager::class.java).ringerMode!=AudioManager.RINGER_MODE_NORMAL)return
        runCatching{val t=tone?:ToneGenerator(AudioManager.STREAM_MUSIC,24).also{tone=it};t.startTone(id,ms)}
    }
    fun release(){runCatching{tone?.release()};tone=null}
}
