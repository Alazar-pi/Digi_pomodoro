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
    private fun save(c: Context, s: TimerState) {
        prefs(c).edit().putString("phase", s.phase.name).putString("mode", s.mode.name)
            .putInt("focus", s.focusMinutes).putInt("rest", s.restMinutes).putLong("remaining", s.remainingMs)
            .putLong("endWall", s.endWall).putLong("endElapsed", s.endElapsed)
            .putInt("boot", s.boot).putLong("generation", s.generation).commit()
    }
    private fun alarmIntent(c: Context, generation: Long): PendingIntent =
        PendingIntent.getBroadcast(c, 11, Intent(c, TimerReceiver::class.java).putExtra("generation", generation),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun exactAllowed(c: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    private fun updateAlarm(c: Context, s: TimerState) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(c, s.generation)
        am.cancel(pi)
        if (s.mode != Mode.RUNNING) return
        val now = clock(c)
        val whenElapsed = now.elapsed + s.remaining(now)
        if (exactAllowed(c)) {
            try { am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, whenElapsed, pi); return }
            catch (_: SecurityException) {}
        }
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, whenElapsed, pi)
    }
    fun replace(c: Context, s: TimerState): TimerState {
        save(c, s)
        updateAlarm(c, s)
        return s
    }
    // Activity and receivers run on the main thread of the same app process.
    fun reconcile(c: Context, reschedule: Boolean = false): TimerState {
        val s = load(c)
        if (s.mode != Mode.RUNNING) return s
        val now = clock(c)
        val remaining = s.remaining(now)
        if (remaining == 0L) {
            val next = replace(c, s.complete())
            notifyComplete(c, s.phase)
            return next
        }
        if (now.boot >= 0 && s.boot != now.boot) {
            return replace(c, s.copy(remainingMs = remaining, endWall = now.wall + remaining,
                endElapsed = now.elapsed + remaining, boot = now.boot, generation = s.generation + 1))
        }
        if (reschedule) updateAlarm(c, s)
        return s
    }
    fun handleAlarm(c: Context, generation: Long) {
        val s = load(c)
        if (s.mode != Mode.RUNNING || s.generation != generation) return
        reconcile(c, reschedule = true)
    }
    fun createChannel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel("timer_end", "Fin del Pomodoro", NotificationManager.IMPORTANCE_HIGH)
        channel.enableVibration(true)
        channel.vibrationPattern = longArrayOf(0, 250, 130, 250)
        channel.setSound(null, null)
        nm.createNotificationChannel(channel)
    }
    private fun notifyComplete(c: Context, phase: Phase) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        createChannel(c)
        val next = if (phase == Phase.FOCUS) "Descanso listo para iniciar" else "Foco listo para iniciar"
        val title = if (phase == Phase.FOCUS) "¡Foco terminado!" else "¡Descanso terminado!"
        val intent = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(c, 12, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(c, "timer_end").setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(next).setContentIntent(pi).setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER).build()
        c.getSystemService(NotificationManager::class.java).notify(7, n)
    }
    fun clearNotification(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(7)
}
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = TimerStore.handleAlarm(context, intent.getLongExtra("generation", -1))
}
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
            TimerStore.reconcile(context, reschedule = true)
        }
    }
}
