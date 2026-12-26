package com.francorolhaiser.digi.core

import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

const val MINUTE = 60_000L
enum class Phase { FOCUS, REST }
enum class Stage { READY, FOCUS, PAUSED_FOCUS, EVALUATION, REST, PAUSED_REST, REST_EVALUATION }
enum class Status { COMPLETE, EARLY, CANCELLED, SKIPPED }
enum class Worked { YES, NO, OMITTED }
enum class Activity { SWEEP, TIDY, SLEEP, PHONE, WHATSAPP, TIKTOK, WALK, OTHER, MUSIC, NOTHING }
enum class Origin { WEAR, PHONE }
data class Settings(val focusMinutes: Int = 25, val restMinutes: Int = 5) {
    init { require(focusMinutes in 10..90 && restMinutes in 1..30) }
    fun duration(phase: Phase) = (if (phase == Phase.FOCUS) focusMinutes else restMinutes) * MINUTE
}
/** A fresh sample from platform clocks. bootId identifies a boot, not a process. */
data class Sample(val wallMs: Long, val elapsedMs: Long, val bootId: String?, val zone: String) {
    init { require(wallMs >= 0 && elapsedMs >= 0); ZoneId.of(zone) }
    val localDate: String get() = Instant.ofEpochMilli(wallMs).atZone(ZoneId.of(zone)).toLocalDate().toString()
}
data class Session(
    val id: UUID, val journey: UUID, val phase: Phase, val plannedMs: Long,
    val startedWallMs: Long, val zone: String, val localDate: String, val previousFocus: UUID?,
    val remainingMs: Long, val checkpoint: Sample, val origin: Origin = Origin.WEAR, val legacyImported: Boolean = false
) {
    init { require(plannedMs > 0 && remainingMs in 0..plannedMs) }
    val activeMs get() = plannedMs - remainingMs
    fun remaining(now: Sample): Long {
        val sameBoot = checkpoint.bootId != null && now.bootId == checkpoint.bootId &&
            now.elapsedMs >= checkpoint.elapsedMs
        val elapsed = if (sameBoot) now.elapsedMs - checkpoint.elapsedMs
                      else (now.wallMs - checkpoint.wallMs).coerceAtLeast(0L)
        return (remainingMs - elapsed.coerceAtMost(remainingMs)).coerceAtLeast(0)
    }
}
data class Evaluation(val worked: Worked, val score: Int? = null, val canContinue: Boolean? = null) {
    init {
        if (worked == Worked.YES) require(score != null && score in 1..10 && canContinue != null)
        else require(score == null && canContinue == null)
    }
}
data class Record(
    val id: UUID, val journey: UUID, val phase: Phase, val plannedMs: Long, val activeMs: Long,
    val startedWallMs: Long, val endedWallMs: Long, val zone: String, val localDate: String,
    val previousFocus: UUID?, val status: Status, val evaluation: Evaluation? = null,
    val activity: Activity? = null, val restAnswered: Boolean = false,
    val nextFocus: UUID? = null, val origin: Origin = Origin.WEAR, val revision: Long = 0,
    val legacyImported: Boolean = false
) {
    init {
        require(activeMs in 0..plannedMs)
        require(evaluation == null || (phase == Phase.FOCUS && status == Status.COMPLETE))
        require(!restAnswered || (phase == Phase.REST && status == Status.COMPLETE))
        require(activity == null || restAnswered)
        require(nextFocus == null || phase == Phase.REST)
        require(revision >= 0)
    }
    val validFocus get() = phase == Phase.FOCUS && status == Status.COMPLETE && evaluation?.worked == Worked.YES && !legacyImported
}
/** Single immutable aggregate; snapshot and history are committed together. */
data class State(
    val stage: Stage = Stage.READY, val readyPhase: Phase = Phase.FOCUS, val settings: Settings = Settings(),
    val active: Session? = null, val pending: UUID? = null, val journey: UUID? = null,
    val previousFocus: UUID? = null, val canSkipRest: Boolean = false, val closedWallMs: Long? = null,
    val records: List<Record> = emptyList(), val processed: Set<UUID> = emptySet(), val revision: Long = 0,
    val draft: EvaluationDraft? = null, val origin: Origin = Origin.WEAR,
    val adaptation: Adaptation = Adaptation(), val pet: Pet = Pet()
) {
    init {
        require(revision >= 0)
        require(adaptation.afterRecordCount in 0..records.size)
        require(adaptation.proposal == null || (stage == Stage.READY && readyPhase == Phase.REST && !canSkipRest))
        require((stage in setOf(Stage.FOCUS, Stage.REST, Stage.PAUSED_FOCUS, Stage.PAUSED_REST)) == (active != null))
        require((stage in setOf(Stage.EVALUATION, Stage.REST_EVALUATION)) == (pending != null))
        require(draft == null || stage == Stage.EVALUATION)
        require(active == null || active.phase == if (stage == Stage.FOCUS || stage == Stage.PAUSED_FOCUS) Phase.FOCUS else Phase.REST)
        require(pending == null || records.any { it.id == pending && it.status == Status.COMPLETE })
    }
    val running get() = stage == Stage.FOCUS || stage == Stage.REST
    val paused get() = stage == Stage.PAUSED_FOCUS || stage == Stage.PAUSED_REST
    fun remaining(now: Sample): Long = active?.let { if (running) it.remaining(now) else it.remainingMs }
        ?: if (stage == Stage.READY) settings.duration(readyPhase) else 0
}
/** Unanswered fields remain null; an unfinished evaluation must not create a score. */
data class EvaluationDraft(val worked: Worked? = null, val score: Int? = null, val canContinue: Boolean? = null) {
    init {
        require(score == null || (worked == Worked.YES && score in 1..10))
        require(canContinue == null || worked == Worked.YES)
    }
}

sealed interface Action {
    data object Start : Action
    /** An optional longer break without modifying the ordinary rest setting. */
    data class StartRest(val minutes: Int) : Action { init { require(minutes in 1..30) } }
    data object Pause : Action
    data object Resume : Action
    data object Refresh : Action
    data class Finish(val early: Boolean) : Action
    data class SaveDraft(val value: EvaluationDraft) : Action
    data class Evaluate(val value: Evaluation) : Action
    data class RestActivity(val value: Activity?) : Action
    data object SkipRest : Action
    data object KeepRest : Action
    data class ResolveProposal(val accept: Boolean) : Action
    data class Configure(val value: Settings) : Action
}
/** Revision applies to UI commands, while Refresh can be replayed by alarms on any revision. */
data class Event(val id: UUID, val expectedRevision: Long?, val action: Action)
data class Transition(val state: State, val completed: UUID? = null)
object Reducer {
    fun apply(old: State, event: Event, now: Sample): Transition {
        if (event.id in old.processed) return Transition(old)
        val expired = old.running && old.active!!.remaining(now) == 0L
        var s = if (expired) close(old, now, Status.COMPLETE) else old
        val completed = if (expired) old.active!!.id else null
        // Expiry takes priority. Never apply a stale gesture to another phase.
        if (!expired && (event.expectedRevision == old.revision || event.action == Action.Refresh)) {
            s = when (val a = event.action) {
                Action.Start -> if (s.stage == Stage.READY && s.adaptation.proposal == null && !s.canSkipRest) start(s, event.id, now) else s
                is Action.StartRest -> if (s.stage == Stage.READY && s.readyPhase == Phase.REST && s.adaptation.proposal == null && !s.canSkipRest) start(s, event.id, now, a.minutes * MINUTE) else s
                Action.Pause -> if (s.running) {
                    val x = s.active!!
                    s.copy(stage = if (x.phase == Phase.FOCUS) Stage.PAUSED_FOCUS else Stage.PAUSED_REST,
                        active = x.copy(remainingMs = x.remaining(now), checkpoint = now))
                } else s
                Action.Resume -> if (s.paused) {
                    val x = s.active!!
                    s.copy(stage = if (x.phase == Phase.FOCUS) Stage.FOCUS else Stage.REST,
                        active = x.copy(checkpoint = now))
                } else s
                Action.Refresh -> if (s.running) {
                    // Re-anchor after reboot/clock discontinuity, not for ordinary UI ticks.
                    val x = s.active!!
                    val bootChanged = x.checkpoint.bootId != now.bootId ||
                        now.elapsedMs < x.checkpoint.elapsedMs
                    val elapsedDelta = now.elapsedMs - x.checkpoint.elapsedMs
                    val wallDelta = now.wallMs - x.checkpoint.wallMs
                    val drifted = abs(wallDelta - elapsedDelta) > 1_000
                    val time = x.remaining(now)
                    // Keep a bounded persisted checkpoint; never extend the last durable remaining time.
                    if (bootChanged || drifted || x.remainingMs - time >= MINUTE)
                        s.copy(active = x.copy(remainingMs = time, checkpoint = now)) else s
                } else s
                is Action.Finish -> if (s.running || s.paused) close(s, now,
                    if (a.early) Status.EARLY else Status.CANCELLED) else s
                is Action.SaveDraft -> if (s.stage == Stage.EVALUATION) s.copy(draft = a.value) else s
                is Action.Evaluate -> if (s.stage == Stage.EVALUATION) {
                    val id = s.pending!!
                    val evaluated = s.copy(stage = Stage.READY, readyPhase = Phase.REST, pending = null,
                        previousFocus = id, canSkipRest = a.value.worked == Worked.NO, draft = null,
                        records = s.records.map { if (it.id == id) it.copy(evaluation = a.value, revision = it.revision + 1) else it })
                    if (evaluated.records.lastOrNull { it.id == id }?.validFocus == true)
                        evaluated.copy(adaptation = AdaptivePomodoro.consider(evaluated),
                            pet = PetEvolution.consider(evaluated.pet, evaluated.records, event.id, now.wallMs)) else evaluated
                } else s
                is Action.RestActivity -> if (s.stage == Stage.REST_EVALUATION) {
                    val id = s.pending!!
                    s.copy(stage = Stage.READY, readyPhase = Phase.FOCUS, pending = null, previousFocus = null,
                        records = s.records.map { if (it.id == id) it.copy(activity = a.value, restAnswered = true, revision = it.revision + 1) else it })
                } else s
                Action.SkipRest -> if (s.stage == Stage.READY && s.readyPhase == Phase.REST && s.canSkipRest) {
                    val x = session(s, event.id, now, Phase.REST)
                    s.copy(readyPhase = Phase.FOCUS, canSkipRest = false, previousFocus = null,
                        closedWallMs = now.wallMs, journey = x.journey, records = s.records + record(x, now, Status.SKIPPED, 0))
                } else s
                Action.KeepRest -> if (s.stage == Stage.READY && s.canSkipRest) s.copy(canSkipRest = false) else s
                is Action.ResolveProposal -> if (s.stage == Stage.READY && s.adaptation.proposal != null) {
                    val proposal = s.adaptation.proposal
                    s.copy(settings = if (a.accept) s.settings.copy(focusMinutes = proposal.toMinutes) else s.settings,
                        adaptation = Adaptation(s.records.size))
                } else s
                is Action.Configure -> if (s.stage == Stage.READY && s.adaptation.proposal == null && !s.canSkipRest && s.settings != a.value)
                    s.copy(settings = a.value, adaptation = Adaptation(s.records.size)) else s
            }
        }
        // No-op refresh is not journaled: avoids one disk write per display tick.
        if (s == old && event.action == Action.Refresh) return Transition(old)
        if (s == old) return Transition(old)
        return Transition(s.copy(revision = old.revision + 1, processed = old.processed + event.id), completed)
    }
    private fun session(s: State, id: UUID, now: Sample, phase: Phase, overrideMs: Long? = null): Session {
        val newJourney = s.journey == null || (s.closedWallMs != null &&
            now.wallMs - s.closedWallMs >= 60 * MINUTE)
        val journey = if (newJourney) id else s.journey!!
        val duration = overrideMs ?: s.settings.duration(phase)
        return Session(id, journey, phase, duration, now.wallMs, now.zone, now.localDate,
            if (phase == Phase.REST && !newJourney) s.previousFocus else null, duration, now, s.origin)
    }
    private fun start(s: State, id: UUID, now: Sample, overrideMs: Long? = null): State {
        val x = session(s, id, now, s.readyPhase, overrideMs)
        val priorRest = if (x.phase == Phase.FOCUS) s.records.lastOrNull()?.takeIf {
            it.phase == Phase.REST && it.journey == x.journey && it.nextFocus == null
        } else null
        val records = if (priorRest != null) s.records.map {
            if (it.id == priorRest.id) it.copy(nextFocus = x.id, revision = it.revision + 1) else it
        } else s.records
        return s.copy(stage = if (x.phase == Phase.FOCUS) Stage.FOCUS else Stage.REST,
            active = x, journey = x.journey, canSkipRest = false, records = records)
    }
    private fun record(x: Session, now: Sample, status: Status, active: Long) = Record(
        x.id, x.journey, x.phase, x.plannedMs, active, x.startedWallMs, now.wallMs,
        x.zone, x.localDate, x.previousFocus, status, origin = x.origin, legacyImported = x.legacyImported)
    private fun close(s: State, now: Sample, status: Status): State {
        val x = s.active!!
        val remaining = if (s.running) x.remaining(now) else x.remainingMs
        val active = if (status == Status.COMPLETE) x.plannedMs else x.plannedMs - remaining
        val complete = status == Status.COMPLETE
        val stage = if (!complete) Stage.READY else if (x.phase == Phase.FOCUS) Stage.EVALUATION else Stage.REST_EVALUATION
        val next = if (x.phase == Phase.FOCUS && status != Status.CANCELLED) Phase.REST else Phase.FOCUS
        return s.copy(stage = stage, readyPhase = next, active = null,
            pending = if (complete) x.id else null, draft = if (complete && x.phase == Phase.FOCUS) EvaluationDraft() else null,
            previousFocus = if (x.phase == Phase.FOCUS && next == Phase.REST) x.id else null,
            canSkipRest = false, closedWallMs = now.wallMs,
            records = s.records + record(x, now, status, active))
    }
}
