package com.francorolhaiser.digipomodoro

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings

object TimerStore {
    private fun prefs(c: Context) = c.getSharedPreferences("pomodoro", Context.MODE_PRIVATE)
    fun clock(c: Context) = Clock(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
        Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1))
    fun load(c: Context): TimerState {
        val p = prefs(c)
        val focus = p.getInt("focus", 25).coerceIn(1, 90)
        val rest = p.getInt("rest", 5).coerceIn(1, 30)
        val phase = runCatching { Phase.valueOf(p.getString("phase", "FOCUS")!!) }.getOrDefault(Phase.FOCUS)
        val mode = runCatching { Mode.valueOf(p.getString("mode", "READY")!!) }.getOrDefault(Mode.READY)
        val duration = (if (phase == Phase.FOCUS) focus else rest) * 60_000L
        return TimerState(phase, mode, focus, rest, p.getLong("remaining", duration).coerceIn(0, duration),
            p.getLong("endWall", 0), p.getLong("endElapsed", 0), p.getInt("boot", -1), p.getLong("generation", 0))
    }
    fun exactAllowed(c: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun createChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel("timer_end", "Fin del Pomodoro", NotificationManager.IMPORTANCE_HIGH)
        channel.enableVibration(true)
        channel.vibrationPattern = longArrayOf(0, 250, 130, 250)
        channel.setSound(null, null)
        nm.createNotificationChannel(channel)
    }
    fun clearNotification(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(7)
}
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching { WearEngine.handleAlarm(context, intent.getStringExtra("sessionId")) }
            .onFailure { android.util.Log.e("Digi", "Timer alarm reconciliation failed", it) }
    }
}
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) {
            runCatching { WearEngine.reconcile(context, reschedule = true) }
                .onFailure { android.util.Log.e("Digi", "Timer recovery failed", it) }
        }
    }
}
