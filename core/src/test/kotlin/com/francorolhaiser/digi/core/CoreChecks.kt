package com.francorolhaiser.digi.core

import java.io.IOException
import java.util.UUID

/** Deliberately independent of JUnit: also executable with a plain Kotlin compiler. */
fun main() {
    val at = Sample(1_798_121_600_000L, 100_000L, "boot-a", "America/Argentina/Buenos_Aires")
    fun time(minutes: Long, base: Sample = at) = base.copy(
        wallMs = base.wallMs + minutes * MINUTE, elapsedMs = base.elapsedMs + minutes * MINUTE)
    var seq = 0L
    fun event(s: State, action: Action) = Event(UUID(0, ++seq), s.revision, action)
    fun apply(s: State, action: Action, now: Sample = at) = Reducer.apply(s, event(s, action), now).state
    var passed = 0
    fun test(name: String, run: () -> Unit) {
        run(); passed++; println("OK: $name")
    }
    fun started() = apply(State(), Action.Start)
    fun focusDone(initial: State = started()) = apply(initial, Action.Refresh, time(25))

    test("default settings and allowed boundaries") {
        check(State().remaining(at) == 25 * MINUTE)
        check(runCatching { Settings(9, 5) }.isFailure)
        check(runCatching { Settings(90, 31) }.isFailure)
        check(Settings(10, 1).duration(Phase.REST) == MINUTE)
        check(apply(State(), Action.Configure(Settings(90, 30))).settings.focusMinutes == 90)
    }
    test("pause and resume exclude inactive minutes") {
        val running = started()
        val paused = apply(running, Action.Pause, time(7))
        check(paused.stage == Stage.PAUSED_FOCUS && paused.remaining(time(50)) == 18 * MINUTE)
        val resumed = apply(paused, Action.Resume, time(50))
        val done = apply(resumed, Action.Refresh, time(68))
        check(done.stage == Stage.EVALUATION && done.records.single().activeMs == 25 * MINUTE)
    }
    test("clock edit within same boot uses monotonic clock") {
        val running = started()
        val later = time(5).copy(wallMs = at.wallMs - 10 * MINUTE)
        check(running.remaining(later) == 20 * MINUTE)
        val reanchored = apply(running, Action.Refresh, later)
        check(reanchored.active!!.remainingMs == 20 * MINUTE)
        val reboot = later.copy(bootId = "boot-b", elapsedMs = 1, wallMs = later.wallMs - MINUTE)
        check(reanchored.remaining(reboot) == 20 * MINUTE)
    }
    test("reboot before and after deadline; checkpoints do not extend") {
        val running = started()
        val persisted = apply(running, Action.Refresh, time(10))
        check(persisted.active!!.remainingMs == 15 * MINUTE)
        val reboot = time(12).copy(bootId = "boot-b", elapsedMs = 1_000)
        val restored = apply(persisted, Action.Refresh, reboot)
        check(restored.remaining(reboot) == 13 * MINUTE)
        val done = apply(restored, Action.Refresh, time(14, reboot))
        check(done.stage == Stage.EVALUATION && done.records.size == 1)
        val back = time(9).copy(bootId = "boot-b", elapsedMs = 500)
        check(persisted.remaining(back) == 15 * MINUTE)
    }
    test("expiry wins over stale user action; no automatic rest") {
        val running = started()
        val transition = Reducer.apply(running, event(running, Action.Pause), time(25))
        check(transition.completed == running.active!!.id)
        check(transition.state.stage == Stage.EVALUATION && transition.state.active == null)
        check(apply(transition.state, Action.Start, time(25)) == transition.state)
    }
    test("duplicate event does not duplicate record or start") {
        val old = State(); val e = event(old, Action.Start)
        val first = Reducer.apply(old, e, at).state
        check(Reducer.apply(first, e, at).state == first)
        val expire = event(first, Action.Refresh)
        val done = Reducer.apply(first, expire, time(25))
        check(Reducer.apply(done.state, expire, time(26)).state == done.state)
        check(apply(done.state, Action.Refresh, time(40)).records.size == 1)
    }
    test("settings protected during active and pending evaluation") {
        val s = started()
        check(apply(s, Action.Configure(Settings(50, 9))) == s)
        val done = focusDone(s)
        check(apply(done, Action.Configure(Settings(50, 9))) == done)
    }
    test("cancelled focus and ended early preserve active minutes without fake evaluations") {
        val s = started()
        val cancelled = apply(s, Action.Finish(false), time(4))
        check(cancelled.readyPhase == Phase.FOCUS && cancelled.records.single().status == Status.CANCELLED)
        check(cancelled.records.single().activeMs == 4 * MINUTE && cancelled.records.single().evaluation == null)
        val early = apply(s, Action.Finish(true), time(3))
        check(early.readyPhase == Phase.REST && early.records.single().status == Status.EARLY)
        check(!early.records.single().validFocus)
    }
    test("improductive focus never has zero score; skip rest is distinct") {
        val done = focusDone()
        val rated = apply(done, Action.Evaluate(Evaluation(Worked.NO)), time(25))
        check(rated.canSkipRest && rated.records.single().evaluation?.score == null)
        val skipped = apply(rated, Action.SkipRest, time(25))
        check(skipped.readyPhase == Phase.FOCUS && skipped.records.last().status == Status.SKIPPED)
        check(skipped.records.last().activeMs == 0L && skipped.records.last().previousFocus == done.pending)
        check(runCatching { Evaluation(Worked.NO, 0, false) }.isFailure)
    }
    test("focus omission, completed rest and next-focus link") {
        val done = focusDone()
        val rated = apply(done, Action.Evaluate(Evaluation(Worked.OMITTED)), time(25))
        check(!rated.canSkipRest)
        val rest = apply(rated, Action.Start, time(25))
        val completed = apply(rest, Action.Refresh, time(30))
        check(completed.stage == Stage.REST_EVALUATION && completed.records.last().previousFocus == done.pending)
        val ready = apply(completed, Action.RestActivity(null), time(30))
        check(ready.records.last().restAnswered && ready.records.last().activity == null)
        val next = apply(ready, Action.Start, time(30))
        check(next.records.last().nextFocus == next.active!!.id)
        check(next.records.last().revision == 2L)
    }
    test("new journey and local date information") {
        val s = started()
        val cancelled = apply(s, Action.Finish(false), time(5))
        val next = apply(cancelled, Action.Start, time(65))
        check(s.journey != next.journey)
        check(s.active!!.localDate == at.localDate && s.active.zone == at.zone)
    }
    test("partial draft survives encoding and decoding") {
        val s = focusDone()
        val draft = apply(s, Action.SaveDraft(EvaluationDraft(Worked.YES, 8)), time(25))
        check(SnapshotCodec.decode(SnapshotCodec.encode(draft)) == draft)
        val rated = apply(draft, Action.Evaluate(Evaluation(Worked.YES, 8, true)), time(25))
        check(rated.draft == null && rated.records.single().validFocus)
        check(SnapshotCodec.decode(SnapshotCodec.encode(rated)) == rated)
    }
    test("repository fails atomically and retries completion exactly once") {
        class Storage : SnapshotStorage {
            var bytes: ByteArray? = null; var fail = false
            override fun read() = bytes?.copyOf()
            override fun replace(bytes: ByteArray) {
                if (fail) throw IOException("simulated write failure")
                this.bytes = bytes.copyOf()
            }
        }
        val storage = Storage()
        val repo = TimerRepository(storage)
        val start = event(repo.state.value, Action.Start)
        repo.dispatch(start, at)
        val prior = repo.state.value
        val expire = event(prior, Action.Refresh)
        storage.fail = true
        check(runCatching { repo.dispatch(expire, time(25)) }.isFailure)
        check(repo.state.value == prior && TimerRepository(storage).state.value == prior)
        storage.fail = false
        check(repo.dispatch(expire, time(25)).completed == prior.active!!.id)
        check(repo.dispatch(expire, time(25)).completed == null)
        val reloaded = TimerRepository(storage)
        check(reloaded.state.value.stage == Stage.EVALUATION && reloaded.state.value.records.size == 1)
        check(reloaded.state.value == repo.state.value)
    }
    test("unknown schema or corrupt state fails closed") {
        val wrong = SnapshotCodec.encode(State()).also { it[7] = 99 }
        check(runCatching { SnapshotCodec.decode(wrong) }.isFailure)
        check(runCatching { SnapshotCodec.decode(byteArrayOf(1,2,3)) }.isFailure)
    }
    test("legacy import preserves timer without manufacturing statistical history") {
        val old = LegacyTimer(Phase.FOCUS, true, false, 5, 5, 3 * MINUTE)
        val migrated = importLegacyTimer(old, at, UUID(1, 1))
        check(migrated.settings.focusMinutes == 10 && migrated.active!!.plannedMs == 5 * MINUTE)
        check(migrated.remaining(at) == 3 * MINUTE && migrated.records.isEmpty())
        val done = apply(migrated, Action.Refresh, time(3))
        check(done.records.single().legacyImported)
        val rated = apply(done, Action.Evaluate(Evaluation(Worked.YES, 9, true)), time(3))
        check(!rated.records.single().validFocus)
        check(SnapshotCodec.decode(SnapshotCodec.encode(rated)) == rated)
        check(importLegacyTimer(old.copy(running = false, paused = true), at, UUID(1, 2)).remaining(time(90)) == 3 * MINUTE)
    }
    test("rest pause and stale revision cannot modify the next phase") {
        val focus = focusDone()
        val ready = apply(focus, Action.Evaluate(Evaluation(Worked.YES, 8, true)), time(25))
        val rest = apply(ready, Action.Start, time(25))
        val paused = apply(rest, Action.Pause, time(27))
        check(paused.stage == Stage.PAUSED_REST && paused.remaining(time(50)) == 3 * MINUTE)
        val stale = Event(UUID(2, 0), rest.revision, Action.Finish(false))
        check(Reducer.apply(paused, stale, time(50)).state == paused)
        val resumed = apply(paused, Action.Resume, time(50))
        val done = apply(resumed, Action.Refresh, time(53))
        check(done.stage == Stage.REST_EVALUATION && done.records.last().activeMs == 5 * MINUTE)
    }
    println("PASSED: $passed core scenarios")
}
