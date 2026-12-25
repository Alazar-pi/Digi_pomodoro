package com.francorolhaiser.digipomodoro

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import com.francorolhaiser.digi.core.Action
import com.francorolhaiser.digi.core.Event
import com.francorolhaiser.digi.core.LegacyTimer
import com.francorolhaiser.digi.core.Phase as CorePhase
import com.francorolhaiser.digi.core.Sample
import com.francorolhaiser.digi.core.State
import com.francorolhaiser.digi.core.TimerRepository
import com.francorolhaiser.digi.core.importLegacyTimer
import java.time.ZoneId
import java.util.UUID

/** Single process-local owner of the durable timer; legacy preferences are read-only. */
internal object WearEngine {
    private var repo: TimerRepository? = null
    // If the platform cannot report a boot ID, this marker is monotonic within this process only.
    private val processMarker = UUID.randomUUID().toString()
    fun clock(c: Context): Sample {
        val boot = runCatching { Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1) }
            .getOrDefault(-1)
        return Sample(System.currentTimeMillis(), SystemClock.elapsedRealtime(),
            if (boot >= 0) "boot-$boot" else "process-$processMarker", ZoneId.systemDefault().id)
    }

    @Synchronized
    private fun repository(c: Context): TimerRepository = repo ?: TimerRepository(WearSnapshotStorage(c)) {
        val legacy = TimerStore.load(c)
        importLegacyTimer(
            LegacyTimer(if (legacy.phase == Phase.FOCUS) CorePhase.FOCUS else CorePhase.REST,
                legacy.mode == Mode.RUNNING, legacy.mode == Mode.PAUSED,
                legacy.focusMinutes, legacy.restMinutes, legacy.remaining(TimerStore.clock(c))),
            clock(c), UUID.randomUUID()
        )
    }.also { repo = it }

    @Synchronized
    fun snapshot(c: Context): State = repository(c).state.value

    @Synchronized
    fun dispatch(c: Context, action: Action, expectedRevision: Long? = null, reschedule: Boolean = false): State {
        val repository = repository(c)
        val before = repository.state.value
        val result = repository.dispatch(Event(UUID.randomUUID(),
            expectedRevision ?: before.revision, action), clock(c))
        val state = result.state
        if (reschedule || before.stage != state.stage || before.active?.id != state.active?.id ||
            before.active?.checkpoint?.bootId != state.active?.checkpoint?.bootId) {
            runCatching { updateAlarm(c, state) }.onFailure { android.util.Log.e("Digi", "Alarm schedule failed; timer remains saved", it) }
        }
        // Announce completion only after the database committed the transition.
        result.completed?.let { id ->
            val record = state.records.firstOrNull { it.id == id }
            if (record != null) runCatching { notifyComplete(c, record.phase) }
                .onFailure { android.util.Log.e("Digi", "Completion notification failed", it) }
        }
        return state
    }

    @Synchronized
    fun reconcile(c: Context, reschedule: Boolean = false): State =
        dispatch(c, Action.Refresh, reschedule = reschedule)

    @Synchronized
    fun handleAlarm(c: Context, sessionId: String?) {
        val state = snapshot(c)
        if (!state.running) return
        // An old v0.2 alarm has no sessionId; reconcile without forcing a phase transition.
        if (sessionId != null && sessionId != state.active?.id.toString()) return
        reconcile(c, reschedule = true)
    }

    private fun alarmIntent(c: Context, id: String?): PendingIntent =
        PendingIntent.getBroadcast(c, 11,
            Intent(c, TimerReceiver::class.java).putExtra("sessionId", id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun updateAlarm(c: Context, s: State) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = alarmIntent(c, s.active?.id?.toString())
        am.cancel(pi)
        if (!s.running) return
        val now = clock(c)
        val end = now.elapsedMs + s.remaining(now)
        if (TimerStore.exactAllowed(c)) {
            try { am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, pi); return }
            catch (_: SecurityException) { /* fallback to inexact */ }
        }
        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, pi)
    }

    private fun notifyComplete(c: Context, phase: CorePhase) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        TimerStore.createChannel(c)
        val title = if (phase == CorePhase.FOCUS) "¡Foco terminado!" else "¡Descanso terminado!"
        val text = if (phase == CorePhase.FOCUS) "Digi quiere saber cómo te fue"
            else "Digi quiere saber cómo descansaste"
        val pi = PendingIntent.getActivity(c, 12, Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(NotificationManager::class.java).notify(7,
            Notification.Builder(c, "timer_end").setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title).setContentText(text).setContentIntent(pi).setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER).build())
    }
}
