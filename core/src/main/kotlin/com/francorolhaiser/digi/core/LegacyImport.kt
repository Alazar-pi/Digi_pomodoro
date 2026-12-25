package com.francorolhaiser.digi.core

import java.util.UUID

/** v0.2 stored only a timer, without a history or reliable start date.
 * Preserve its remaining time, do not manufacture prior sessions. Its one imported active
 * interval is marked legacy and excluded from statistical/evolution input. */
data class LegacyTimer(
    val phase: Phase, val running: Boolean, val paused: Boolean,
    val focusMinutes: Int, val restMinutes: Int, val remainingMs: Long
) {
    init { require(!(running && paused)) }
}

fun importLegacyTimer(old: LegacyTimer, now: Sample, id: UUID): State {
    val settings = Settings(old.focusMinutes.coerceIn(10, 90), old.restMinutes.coerceIn(1, 30))
    if (!old.running && !old.paused) return State(readyPhase = old.phase, settings = settings)
    val planned = (if (old.phase == Phase.FOCUS) old.focusMinutes.coerceIn(1, 90)
        else old.restMinutes.coerceIn(1, 30)) * MINUTE
    val session = Session(id, id, old.phase, planned, now.wallMs, now.zone, now.localDate, null,
        old.remainingMs.coerceIn(0, planned), now, legacyImported = true)
    val stage = when {
        old.running && old.phase == Phase.FOCUS -> Stage.FOCUS
        old.running -> Stage.REST
        old.phase == Phase.FOCUS -> Stage.PAUSED_FOCUS
        else -> Stage.PAUSED_REST
    }
    return State(stage, old.phase, settings, session, journey = id, processed = setOf(id))
}
