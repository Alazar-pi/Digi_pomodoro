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
    test("phone-only long rest preserves normal settings and persists origin") {
        val phone=State(origin=Origin.PHONE,pet=Pet(PetForm.SERAPH,at.wallMs))
        val running=apply(phone,Action.Start)
        val complete=apply(running,Action.Refresh,time(25))
        val evaluated=apply(complete,Action.Evaluate(Evaluation(Worked.YES,8,true)),time(25))
        val rest=apply(evaluated,Action.StartRest(15),time(25))
        check(rest.active!!.plannedMs==15*MINUTE && rest.settings.restMinutes==5)
        check(rest.active!!.origin==Origin.PHONE)
        val restore=SnapshotCodec.decode(SnapshotCodec.encode(rest))
        check(restore==rest)
        val finished=apply(restore,Action.Refresh,time(40))
        val answered=apply(finished,Action.RestActivity(Activity.WALK),time(40))
        val next=apply(answered,Action.Start,time(40))
        check(next.records.all{it.origin==Origin.PHONE})
        check(next.records.last().nextFocus==next.active!!.id && next.settings.restMinutes==5)
        check(next.pet.form==PetForm.SERAPH)
        check(apply(phone,Action.StartRest(15))==phone)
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
        check(s.active!!.localDate == at.localDate && s.active!!.zone == at.zone)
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
    // Exercise the exact user flow with a deterministic clock; no fabricated data enters real storage.
    fun runBlock(initial: State, startMinute: Long, evaluation: Evaluation): State {
        val s = if (initial.readyPhase == Phase.REST) {
            val ready = if (initial.canSkipRest) apply(initial, Action.KeepRest, time(startMinute - 10)) else initial
            val r = apply(ready, Action.Start, time(startMinute - 10))
            val end = apply(r, Action.Refresh, time(startMinute))
            apply(end, Action.RestActivity(Activity.WALK), time(startMinute))
        } else initial
        val f = apply(s, Action.Start, time(startMinute))
        check(f.stage == Stage.FOCUS)
        val end = apply(f, Action.Refresh, time(startMinute + s.settings.focusMinutes))
        return apply(end, Action.Evaluate(evaluation), time(startMinute + s.settings.focusMinutes))
    }
    fun blocks(scores: List<Pair<Int, Boolean>>, initial: State = State()): State =
        scores.foldIndexed(initial) { i, s, (score, more) ->
            runBlock(s, 120L * i, Evaluation(Worked.YES, score, more))
        }
    test("three high scores and willingness propose +5; no silent changes") {
        val first = blocks(listOf(8 to true, 9 to true))
        check(first.adaptation.proposal == null)
        val third = runBlock(first, 240, Evaluation(Worked.YES, 10, true))
        val p = third.adaptation.proposal!!
        check(p.fromMinutes == 25 && p.toMinutes == 30 && p.evidence.size == 3)
        check(third.settings.focusMinutes == 25)
        check(apply(third, Action.Start, time(266)) == third)
        check(apply(third, Action.Configure(Settings(40, 5)), time(266)) == third)
        val stored = SnapshotCodec.decode(SnapshotCodec.encode(third))
        check(stored == third)
        val yes = apply(stored, Action.ResolveProposal(true), time(266))
        check(yes.settings.focusMinutes == 30 && yes.adaptation.proposal == null)
        check(yes.adaptation.afterRecordCount == yes.records.size)
    }
    test("two low scores propose -5 regardless of continuation answer") {
        val state = blocks(listOf(5 to true, 6 to false, 4 to true))
        check(state.adaptation.proposal!!.toMinutes == 20)
    }
    test("mixed scores and one no continuation do not propose increase") {
        check(blocks(listOf(10 to true, 8 to false, 9 to true)).adaptation.proposal == null)
        check(blocks(listOf(5 to false, 6 to true, 9 to true)).adaptation.proposal == null)
    }
    test("rejected proposal consumes samples, duplicate event is harmless") {
        val p = blocks(List(3) { 9 to true })
        val e = event(p, Action.ResolveProposal(false))
        val rejected = Reducer.apply(p, e, time(266)).state
        check(rejected.settings.focusMinutes == 25)
        check(Reducer.apply(rejected, e, time(266)).state == rejected)
        val first = runBlock(rejected, 360, Evaluation(Worked.YES, 9, true))
        val second = runBlock(first, 480, Evaluation(Worked.YES, 9, true))
        check(first.adaptation.proposal == null && second.adaptation.proposal == null)
        val third = runBlock(second, 600, Evaluation(Worked.YES, 9, true))
        check(third.adaptation.proposal!!.evidence.none { it in p.adaptation.proposal!!.evidence })
    }
    test("duration bounds clamp; at boundary no useless proposal") {
        check(blocks(List(3) { 9 to true }, State(settings = Settings(87, 5))).adaptation.proposal!!.toMinutes == 90)
        check(blocks(List(3) { 9 to true }, State(settings = Settings(90, 5))).adaptation.proposal == null)
        check(blocks(List(3) { 4 to false }, State(settings = Settings(12, 5))).adaptation.proposal!!.toMinutes == 10)
        check(blocks(List(3) { 4 to false }, State(settings = Settings(10, 5))).adaptation.proposal == null)
    }
    test("manual change resets window and legacy or incomplete records are excluded") {
        val before = blocks(List(2) { 9 to true })
        val changed = apply(before, Action.Configure(Settings(25, 6)), time(146))
        check(changed.adaptation.afterRecordCount == before.records.size)
        val next = runBlock(changed, 240, Evaluation(Worked.YES, 9, true))
        check(next.adaptation.proposal == null)
        val two = blocks(List(2) { 9 to true })
        val omitted = runBlock(two, 240, Evaluation(Worked.OMITTED))
        val no = runBlock(omitted, 360, Evaluation(Worked.NO))
        check(omitted.adaptation.proposal == null && no.adaptation.proposal == null)
        val last = runBlock(no, 480, Evaluation(Worked.YES, 9, true))
        check(last.adaptation.proposal!!.evidence.size == 3)
    }
    test("improductive support requires a durable choice before next phase") {
        val rated = runBlock(State(), 0, Evaluation(Worked.NO))
        check(rated.canSkipRest)
        check(apply(rated, Action.Start, time(25)) == rated)
        val recovered = SnapshotCodec.decode(SnapshotCodec.encode(rated))
        val keep = apply(recovered, Action.KeepRest, time(25))
        check(!keep.canSkipRest && keep.readyPhase == Phase.REST)
        check(apply(keep, Action.Start, time(25)).stage == Stage.REST)
    }
    test("v1 snapshot migration preserves records and resets adaptation window") {
        val old = blocks(List(2) { 9 to true })
        val v3 = SnapshotCodec.encode(old)
        // v2 has identical prefix, without the default pet (UTF length, COCOON, absent timestamp).
        val v2 = v3.copyOf(v3.size - 9).also { it[7] = 2 }
        check(SnapshotCodec.decode(v2) == old)
        // v1 lacks the empty adaptation count and presence flag as well.
        val v1 = v2.copyOf(v2.size - 5).also { it[7] = 1 }
        val migrated = SnapshotCodec.decode(v1)
        check(migrated == old.copy(adaptation = Adaptation(old.records.size)))
        check(SnapshotCodec.decode(SnapshotCodec.encode(migrated)) == migrated)
    }
    test("delay of 60 minutes starts new journey without linking unrelated rest") {
        val focus = runBlock(State(), 0, Evaluation(Worked.YES, 6, false))
        val rest = apply(focus, Action.Start, time(85))
        check(rest.active!!.journey != focus.journey && rest.active!!.previousFocus == null)
    }
    fun dayRecords(day: Int, minutes: Int = 240, worked: Boolean = true): List<Record> {
        // Purposely nonconsecutive dates, all synthetic.
        val date = java.time.LocalDate.of(2026, 1, 1).plusDays(day * 2L).toString()
        var left = minutes
        return buildList {
            while (left > 0) {
                val duration = minOf(left, 60)
                val id = UUID(day.toLong()+1, size.toLong()+1)
                add(Record(id,id,Phase.FOCUS,duration*MINUTE,duration*MINUTE,
                    at.wallMs,at.wallMs+duration*MINUTE,at.zone,date,null,Status.COMPLETE,
                    Evaluation(if(worked) Worked.YES else Worked.NO,
                        if(worked) 7 else null, if(worked) false else null)))
                left -= duration
            }
        }
    }
    test("productive days use four effective hours, distinct nonconsecutive local dates") {
        val below = dayRecords(0,239)
        val exact = dayRecords(1,240)
        val above = dayRecords(2,250)
        val improductive = dayRecords(3,300,false)
        val incomplete = dayRecords(4,300).map { it.copy(status=Status.EARLY,evaluation=null) }
        val imported = dayRecords(5,300).map { it.copy(legacyImported=true) }
        val phone = dayRecords(6,300).map { it.copy(origin=Origin.PHONE) }
        val duplicate = below + below
        check(PetEvolution.productiveDays(duplicate+exact+above+improductive+incomplete+imported+phone).size == 2)
    }
    test("evolution unlocks on seventh productive day, never resamples after persistence") {
        val six=(0..5).flatMap { dayRecords(it) }
        val seven=six+dayRecords(6)
        check(PetEvolution.consider(Pet(),six,UUID(0,1),at.wallMs).form == PetForm.COCOON)
        val evolved = PetEvolution.consider(Pet(),seven,UUID(0,2),at.wallMs)
        check(evolved.form != PetForm.COCOON)
        val restored=SnapshotCodec.decode(SnapshotCodec.encode(State(records=seven,pet=evolved)))
        check(restored.pet == evolved)
        check(PetEvolution.consider(restored.pet,seven+dayRecords(7),UUID(0,3),at.wallMs+MINUTE)==evolved)
        check(PetEvolution.consider(Pet(),seven,UUID(0,2),at.wallMs)==evolved)
    }
    test("evolution has three equiprobable outcomes, no preference classifier") {
        val random=kotlin.random.Random(24)
        val counts=(1..30_000).groupingBy { PetEvolution.choose(UUID(random.nextLong(),random.nextLong())) }.eachCount()
        check(counts.size==3 && counts.values.all { it in 9500..10500 })
    }
    test("reducer persists evolution in same transaction as seventh day evaluation") {
        val records=(0..5).flatMap { dayRecords(it) }
        val seventh=dayRecords(6,180)
        val day=seventh.first().localDate
        val startWall=java.time.LocalDate.parse(day).atStartOfDay(java.time.ZoneId.of(at.zone)).toInstant().toEpochMilli()
        val start=at.copy(wallMs=startWall)
        val state=State(records=records+seventh,settings=Settings(60,5))
        val running=apply(state,Action.Start,start)
        val done=apply(running,Action.Refresh,time(60,start))
        check(done.pet.form==PetForm.COCOON)
        val e=event(done,Action.Evaluate(Evaluation(Worked.YES,7,false)))
        val evaluated=Reducer.apply(done,e,time(60,start)).state
        check(evaluated.pet.form!=PetForm.COCOON && evaluated.records.last().validFocus)
        check(Reducer.apply(evaluated,e,time(60,start)).state==evaluated)
        check(SnapshotCodec.decode(SnapshotCodec.encode(evaluated))==evaluated)
    }
    test("sync record wire round trip excludes timer and rejects malformed batches") {
        val rated=runBlock(State(),0,Evaluation(Worked.YES,7,false))
        val records=rated.records
        val bytes=SnapshotCodec.encodeRecordBatch(records)
        check(SnapshotCodec.decodeRecordBatch(bytes)==records)
        check(runCatching{SnapshotCodec.decodeRecordBatch(bytes+byteArrayOf(0))}.isFailure)
        check(runCatching{SnapshotCodec.decodeRecordBatch(bytes.copyOf(5))}.isFailure)
        check(runCatching{SnapshotCodec.encodeRecordBatch(List(65){records.first().copy(id=UUID(5,it.toLong()))})}.isFailure)
    }
    test("sync idempotence, order, wearable authority and outdated updates") {
        val original=runBlock(State(),0,Evaluation(Worked.YES,7,false)).records.single()
        val phone=original.copy(origin=Origin.PHONE,revision=99)
        val newer=original.copy(revision=original.revision+1)
        val distinct=original.copy(id=UUID(9,9))
        val m=HistorySync.merge(listOf(phone),listOf(original,distinct))
        check(m.records==listOf(original,distinct))
        check(HistorySync.merge(m.records,listOf(original,distinct)).records==m.records)
        val changed=HistorySync.merge(m.records,listOf(newer))
        check(changed.records==listOf(newer,distinct))
        check(HistorySync.merge(changed.records,listOf(original)).records==changed.records)
        check(HistorySync.merge(changed.records,listOf(phone)).records==changed.records)
        val conflict=HistorySync.merge(changed.records,listOf(newer.copy(activeMs=0)))
        check(conflict.conflicts==setOf(original.id) && conflict.acknowledged.isEmpty())
    }
    test("offline outbox waits for finalized evaluation and retries until ack covers revision") {
        val pending=focusDone().records.single()
        check(HistorySync.nextBatch(listOf(pending),emptyList()).isEmpty())
        val final=pending.copy(evaluation=Evaluation(Worked.YES,8,true),revision=1)
        check(HistorySync.nextBatch(listOf(final),emptyList())==listOf(final))
        check(HistorySync.nextBatch(listOf(final),listOf(RecordAck(final.id,final.origin,0)))==listOf(final))
        check(HistorySync.nextBatch(listOf(final),listOf(RecordAck(final.id,Origin.PHONE,2)))==listOf(final))
        val receipts=listOf(RecordAck(final.id,final.origin,1))
        check(HistorySync.nextBatch(listOf(final),receipts).isEmpty())
        check(AckCodec.decode(AckCodec.encode(receipts))==receipts)
        check(runCatching{AckCodec.decode(AckCodec.encode(receipts)+byteArrayOf(0))}.isFailure)
        check(runCatching{SnapshotCodec.decodeRecordBatch(SnapshotCodec.encodeRecordBatch(listOf(final.copy(localDate="not-a-date"))))}.isFailure)
    }
    test("local Bluetooth protocol hello, frame boundaries and malformed length") {
        val bytes=java.io.ByteArrayOutputStream()
        val out=java.io.DataOutputStream(bytes)
        val generation=UUID(1,42)
        LocalSyncProtocol.hello(out,generation)
        LocalSyncProtocol.send(out,byteArrayOf(1,2,3))
        LocalSyncProtocol.send(out,byteArrayOf())
        val input=java.io.DataInputStream(java.io.ByteArrayInputStream(bytes.toByteArray()))
        check(LocalSyncProtocol.readHello(input)==generation)
        check(LocalSyncProtocol.read(input).contentEquals(byteArrayOf(1,2,3)))
        check(LocalSyncProtocol.read(input).isEmpty())
        check(runCatching{LocalSyncProtocol.read(java.io.DataInputStream(java.io.ByteArrayInputStream(byteArrayOf(-1,-1,-1,-1))))}.isFailure)
        check(runCatching{LocalSyncProtocol.read(java.io.DataInputStream(java.io.ByteArrayInputStream(byteArrayOf(0,0,0,3,1))))}.isFailure)
    }
    test("insights omit insufficient groups, records, and invalid focus") {
        val records=dayRecords(0,240)
        check(Insights.calculate(records,java.time.LocalDate.of(2026,1,1)).isEmpty())
    }
    test("date-cluster contrast identifies focus pattern and stores variance") {
        val zone=java.time.ZoneId.of(at.zone)
        val today=java.time.LocalDate.of(2026,2,25)
        val records=(0..19).flatMap { i ->
            val date=today.minusDays(i.toLong())
            listOf(8 to (3+i%2),15 to (8+i%2)).mapIndexed{j,(hour,score)->
                val id=UUID(600+i.toLong(),j.toLong())
                val start=date.atTime(hour,0).atZone(zone).toInstant().toEpochMilli()
                Record(id,id,Phase.FOCUS,25*MINUTE,25*MINUTE,start,start+25*MINUTE,zone.id,date.toString(),null,Status.COMPLETE,Evaluation(Worked.YES,score,true))
            }
        }
        val results=Insights.calculate(records,today)
        val f1=results.first{it.function==1}
        check(f1.key.contains("14–18") && f1.evidence.first.variance>0 && f1.evidence.adjustedP!!<=.10)
        check(Insights.calculate(records,today)==results)
        val tie=records.map{it.copy(evaluation=Evaluation(Worked.YES,6,true))}
        check(Insights.calculate(tie,today).none{it.function==1})
    }
    test("personal record is observational and persists after a shorter high-focus block") {
        val today=java.time.LocalDate.of(2026,2,25)
        val zone=java.time.ZoneId.of(at.zone)
        val records=(0..6).map{i->
            val date=today.minusDays((6-i).toLong())
            val start=date.atStartOfDay(zone).toInstant().toEpochMilli()
            val id=UUID(700,i.toLong());val minutes=if(i==5)35 else 25
            Record(id,id,Phase.FOCUS,minutes*MINUTE,minutes*MINUTE,start,start+minutes*MINUTE,zone.id,date.toString(),null,Status.COMPLETE,Evaluation(Worked.YES,9,true))
        }
        val f=Insights.calculate(records,today).single{it.function==9}
        check(f.evidence.certainty==Certainty.OBSERVED && f.evidence.adjustedP==null && f.key.endsWith(records[5].id.toString()))
    }
    test("comment choice is roughly 50 percent; stale pool uses fallback and repeats") {
        val today=java.time.LocalDate.of(2026,2,25)
        val fresh=SpokenFinding("a","Nuevo",today.toString(),today.toString())
        val older=SpokenFinding("b","Viejo",today.minusDays(7).toString(),today.toString())
        val r=kotlin.random.Random(54);val selected=(1..20000).map{CommentSelector.choose(listOf(fresh,older),today,r)}
        check(selected.count{it!=null} in 9700..10300)
        check(selected.count{it=="Nuevo"}>selected.count{it=="Viejo"})
        check(PoolCodec.decode(PoolCodec.encode(listOf(fresh,older)))==listOf(fresh,older))
        val stale=(1..100).map{CommentSelector.choose(listOf(fresh,older),today.plusDays(1),r)}.filterNotNull()
        check(stale.isNotEmpty() && stale.all{it=="Todavía no observé nada curioso."})
    }
    test("F2 F3 F4 compare valid day and duration groups") {
        val today=java.time.LocalDate.of(2026,2,28)
        val zone=java.time.ZoneId.of(at.zone)
        val dataset=(0..27).flatMap{i->
            val date=today.minusDays(i.toLong())
            listOf(20,50).mapIndexed{j,m->
                val id=UUID(800+i.toLong(),j.toLong())
                val start=date.atTime(10+j*2,0).atZone(zone).toInstant().toEpochMilli()
                val dayAdjust=when(date.dayOfWeek.value){1->2;2->-2;else->0}
                val score=(if(j==0)4 else 8)+dayAdjust
                Record(id,id,Phase.FOCUS,m*MINUTE,m*MINUTE,start,start+m*MINUTE,zone.id,date.toString(),null,Status.COMPLETE,Evaluation(Worked.YES,score,true))
            }
        }
        val results=Insights.calculate(dataset,today)
        check(results.any{it.function==4})
        // Use a purely day-dependent dataset so duration mixing cannot dominate comparison.
        val days=dataset.map{r->r.copy(evaluation=Evaluation(Worked.YES,when(java.time.LocalDate.parse(r.localDate).dayOfWeek.value){1->9;2->3;else->6},true))}
        val dayResults=Insights.calculate(days,today)
        check(dayResults.any{it.function==2 && it.key.contains("lunes")})
        check(dayResults.any{it.function==3 && it.key.contains("martes")})
    }
    test("F5 paired fatigue, F6 activity and F8 duration use linked same-journey rests") {
        val today=java.time.LocalDate.of(2026,2,28);val zone=java.time.ZoneId.of(at.zone)
        val dataset=(0..19).flatMap{i->
            val d=today.minusDays(i.toLong());val start=d.atTime(9,0).atZone(zone).toInstant().toEpochMilli()
            val journey=UUID(900+i.toLong(),0);val first=UUID(900+i.toLong(),1);val rest=UUID(900+i.toLong(),2);val next=UUID(900+i.toLong(),3)
            val good=i%2==0;val length=if(good)10 else 3
            listOf(Record(first,journey,Phase.FOCUS,25*MINUTE,25*MINUTE,start,start+25*MINUTE,zone.id,d.toString(),null,Status.COMPLETE,Evaluation(Worked.YES,5,true)),
                Record(rest,journey,Phase.REST,length*MINUTE,length*MINUTE,start+25*MINUTE,start+(25+length)*MINUTE,zone.id,d.toString(),first,Status.COMPLETE,
                    activity=if(good)Activity.WALK else Activity.TIKTOK,restAnswered=true,nextFocus=next),
                Record(next,journey,Phase.FOCUS,25*MINUTE,25*MINUTE,start+(25+length)*MINUTE,start+(50+length)*MINUTE,zone.id,d.toString(),null,Status.COMPLETE,Evaluation(Worked.YES,if(good)9 else 2,true)))
        }
        val result=Insights.calculate(dataset,today)
        check(result.any{it.function==6 && it.key.contains("caminar")})
        check(result.any{it.function==8 && it.key.contains("10–14")})
        val broken=dataset.map{if(it.phase==Phase.REST)it.copy(nextFocus=null) else it}
        check(Insights.calculate(broken,today).none{it.function==6 || it.function==8})
        val tired=dataset.map{r->if(r.phase==Phase.FOCUS)r.copy(evaluation=Evaluation(Worked.YES,if(r.id.leastSignificantBits==1L)9 else 4,true)) else r}
        check(Insights.calculate(tired,today).any{it.function==5})
    }
    test("F7 compares months rather than the 28-day window") {
        val today=java.time.LocalDate.of(2026,2,25);val zone=java.time.ZoneId.of(at.zone)
        val records=listOf(java.time.LocalDate.of(2026,1,1),java.time.LocalDate.of(2026,2,1)).flatMapIndexed{j,base->
            (0..11).map{i->
                val date=base.plusDays(i.toLong());val start=date.atStartOfDay(zone).toInstant().toEpochMilli()
                val id=UUID(1000+j.toLong(),i.toLong())
                Record(id,id,Phase.FOCUS,25*MINUTE,25*MINUTE,start,start+25*MINUTE,zone.id,date.toString(),null,Status.COMPLETE,Evaluation(Worked.YES,if(j==0)4 else 8,true))
            }
        }
        check(Insights.calculate(records,today).any{it.function==7 && it.evidence.difference>0})
    }
    test("sprite timing matches the approved 64px idles") {
        val a=SpriteAnimation.IDLE
        check(a.at(0,PetForm.COCOON).column==0)
        check(a.at(719,PetForm.COCOON).remainingMs==1L)
        check(a.at(720,PetForm.COCOON).column==1)
        check(a.at(1170,PetForm.COCOON).column==2)
        check(a.at(1890,PetForm.COCOON).column==1)
        check(a.at(2340,PetForm.COCOON).column==0)
        check(a.at(1890,PetForm.OPHANIM).column==0)
    }
    test("all 36 sprite sequences always reference a valid atlas cell") {
        for (form in PetForm.values()) for (anim in SpriteAnimation.values()) {
            val seen=(0L..10_000L step 10).map { elapsed ->
                anim.at(elapsed,form).also { check(it.remainingMs>0 && it.column in 0..2) }.column
            }.toSet()
            check(seen==setOf(0,1,2))
        }
        check(SpriteAnimation.CELEBRATE.at(230,PetForm.COCOON).column==1)
        check(SpriteAnimation.TALK.at(520,PetForm.SERAPH).column==2)
    }
    println("PASSED: $passed core scenarios")
}
