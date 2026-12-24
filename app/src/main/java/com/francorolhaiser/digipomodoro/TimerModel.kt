package com.francorolhaiser.digipomodoro

enum class Phase { FOCUS, REST;
    fun next() = if (this == FOCUS) REST else FOCUS
}
enum class Mode { READY, RUNNING, PAUSED }
data class Clock(val wall: Long, val elapsed: Long, val boot: Int)
data class TimerState(
    val phase: Phase = Phase.FOCUS,
    val mode: Mode = Mode.READY,
    val focusMinutes: Int = 25,
    val restMinutes: Int = 5,
    val remainingMs: Long = 25 * 60_000L,
    val endWall: Long = 0,
    val endElapsed: Long = 0,
    val boot: Int = -1,
    val generation: Long = 0
) {
    val durationMs: Long get() = (if (phase == Phase.FOCUS) focusMinutes else restMinutes) * 60_000L
    fun remaining(now: Clock): Long {
        if (mode != Mode.RUNNING) return remainingMs.coerceIn(0L, durationMs)
        val sameBoot = boot >= 0 && now.boot == boot
        val value = if (sameBoot) endElapsed - now.elapsed else endWall - now.wall
        return value.coerceIn(0L, durationMs)
    }
    fun start(now: Clock): TimerState {
        if (mode == Mode.RUNNING) return this
        val time = remaining(now)
        if (time == 0L) return this
        return copy(mode = Mode.RUNNING, remainingMs = time, endWall = now.wall + time,
            endElapsed = now.elapsed + time, boot = now.boot, generation = generation + 1)
    }
    fun pause(now: Clock): TimerState {
        if (mode != Mode.RUNNING || remaining(now) == 0L) return this
        return copy(mode = Mode.PAUSED, remainingMs = remaining(now), endWall = 0,
            endElapsed = 0, generation = generation + 1)
    }
    fun reset(): TimerState = copy(mode = Mode.READY, remainingMs = durationMs,
        endWall = 0, endElapsed = 0, generation = generation + 1)
    fun switchPhase(): TimerState = if (mode == Mode.READY) copy(phase = phase.next()).reset() else this
    fun complete(): TimerState = copy(phase = phase.next()).reset()
    fun withDurations(focus: Int, rest: Int): TimerState {
        if (mode != Mode.READY) return this
        return copy(focusMinutes = focus.coerceIn(1, 90), restMinutes = rest.coerceIn(1, 30)).reset()
    }
}
