package com.francorolhaiser.digi.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Implementations must replace the entire snapshot atomically, or throw without changing it.
 * No Java object deserialization or reset-on-corruption. */
interface SnapshotStorage {
    fun read(): ByteArray?
    @Throws(IOException::class)
    fun replace(bytes: ByteArray)
}

/** Storage writes precede publication and completion effects. One repository per local database. */
class TimerRepository(private val storage: SnapshotStorage, initial: () -> State = { State() }) {
    private val stored = storage.read()
    private val current = MutableStateFlow(stored?.let(SnapshotCodec::decode) ?: initial())
    val state: StateFlow<State> = current.asStateFlow()

    init {
        // A migration/default state is committed before exposing a usable repository.
        if (stored == null) storage.replace(SnapshotCodec.encode(current.value))
    }

    @Synchronized
    fun dispatch(event: Event, sample: Sample): Transition {
        val result = Reducer.apply(current.value, event, sample)
        if (result.state != current.value) {
            storage.replace(SnapshotCodec.encode(result.state))
            current.value = result.state
        }
        return result
    }
}

/** Versioned representation of the aggregate; enum names rather than ordinal values.
 * A storage adapter can use a single transactional row for the prototype, then migrate to tables. */
object SnapshotCodec {
    private const val MAGIC = 0x44494749 // DIGI
    private const val VERSION = 3
    private const val MAX_ITEMS = 1_000_000

    fun encode(s: State): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC); out.writeInt(VERSION)
            out.writeUTF(s.stage.name); out.writeUTF(s.readyPhase.name)
            out.writeInt(s.settings.focusMinutes); out.writeInt(s.settings.restMinutes)
            out.optional(s.active) { out.session(it) }
            out.uuidOrNull(s.pending); out.uuidOrNull(s.journey); out.uuidOrNull(s.previousFocus)
            out.writeBoolean(s.canSkipRest)
            out.optional(s.closedWallMs) { out.writeLong(it) }
            out.writeInt(s.records.size); s.records.forEach { out.record(it) }
            out.writeInt(s.processed.size); s.processed.forEach { out.uuid(it) }
            out.writeLong(s.revision)
            out.optional(s.draft) { out.draft(it) }
            out.writeUTF(s.origin.name)
            out.writeInt(s.adaptation.afterRecordCount)
            out.optional(s.adaptation.proposal) {
                out.writeInt(it.fromMinutes); out.writeInt(it.toMinutes)
                it.evidence.forEach { id -> out.uuid(id) }
            }
            out.writeUTF(s.pet.form.name); out.optional(s.pet.evolvedWallMs) { out.writeLong(it) }
        }
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): State {
        try {
            DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                require(input.readInt() == MAGIC) { "Snapshot magic mismatch" }
                val version = input.readInt()
                require(version in 1..VERSION) { "Unsupported snapshot version; migration required" }
                val stage = Stage.valueOf(input.readUTF()); val phase = Phase.valueOf(input.readUTF())
                val settings = Settings(input.readInt(), input.readInt())
                val active = input.optional { input.session() }
                val pending = input.uuidOrNull(); val journey = input.uuidOrNull()
                val previous = input.uuidOrNull(); val skip = input.readBoolean()
                val closed = input.optional { input.readLong() }
                val records = List(input.count()) { input.record() }
                require(records.distinctBy { it.id }.size == records.size) { "Duplicate record UUID" }
                val processed = List(input.count()) { input.uuid() }.toSet()
                val revision = input.readLong()
                val draft = input.optional { input.draft() }
                val origin = Origin.valueOf(input.readUTF())
                val adaptation = if (version >= 2) Adaptation(input.count(), input.optional {
                    FocusProposal(input.readInt(), input.readInt(), List(3) { input.uuid() })
                }) else Adaptation(records.size) // do not retroactively use pre-adaptation samples
                val pet = if (version >= 3) Pet(PetForm.valueOf(input.readUTF()), input.optional { input.readLong() }) else Pet()
                require(input.read() == -1) { "Unexpected snapshot data" }
                return State(stage, phase, settings, active, pending, journey, previous, skip,
                    closed, records, processed, revision, draft, origin, adaptation, pet)
            }
        } catch (error: Exception) {
            // Preserve the original bytes. The UI can show a recovery message rather than discard history.
            throw IOException("No se pudo leer el estado de Digi", error)
        }
    }

    /** Bounded sync payload: no settings, active timers, drafts, or processed event IDs on the wire. */
    fun encodeRecordBatch(records: List<Record>): ByteArray {
        require(records.size in 1..64 && records.distinctBy { it.id }.size == records.size)
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(0x44475231) // DGR1
            out.writeInt(1)
            out.writeInt(records.size)
            records.forEach { out.record(it) }
        }
        return bytes.toByteArray().also { require(it.size <= 65_536) }
    }

    fun decodeRecordBatch(bytes: ByteArray): List<Record> {
        require(bytes.size <= 65_536)
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            require(input.readInt() == 0x44475231 && input.readInt() == 1)
            val count = input.readInt()
            require(count in 1..64)
            val records = List(count) { input.record().also { record ->
                require(record.plannedMs in 1..(if (record.phase == Phase.FOCUS) 90 else 30)*MINUTE)
                require(record.startedWallMs >= 0 && record.endedWallMs >= 0)
                require(record.zone.length <= 128 && record.localDate.length == 10)
                java.time.ZoneId.of(record.zone)
                java.time.LocalDate.parse(record.localDate)
            } }
            require(records.distinctBy { it.id }.size == records.size)
            require(input.read() == -1)
            return records
        }
    }

    private fun DataOutputStream.uuid(id: UUID) { writeLong(id.mostSignificantBits); writeLong(id.leastSignificantBits) }
    private fun DataInputStream.uuid() = UUID(readLong(), readLong())
    private fun DataOutputStream.uuidOrNull(id: UUID?) = optional(id) { uuid(it) }
    private fun DataInputStream.uuidOrNull() = optional { uuid() }
    private fun <T> DataOutputStream.optional(value: T?, write: (T) -> Unit) {
        writeBoolean(value != null)
        if (value != null) write(value)
    }
    private fun <T> DataInputStream.optional(read: () -> T): T? = if (readBoolean()) read.invoke() else null
    private fun DataInputStream.count(): Int = readInt().also { require(it in 0..MAX_ITEMS) }

    private fun DataOutputStream.sample(s: Sample) {
        writeLong(s.wallMs); writeLong(s.elapsedMs); optional(s.bootId) { writeUTF(it) }; writeUTF(s.zone)
    }
    private fun DataInputStream.sample() = Sample(readLong(), readLong(), optional { readUTF() }, readUTF())
    private fun DataOutputStream.session(s: Session) {
        uuid(s.id); uuid(s.journey); writeUTF(s.phase.name); writeLong(s.plannedMs)
        writeLong(s.startedWallMs); writeUTF(s.zone); writeUTF(s.localDate); uuidOrNull(s.previousFocus)
        writeLong(s.remainingMs); sample(s.checkpoint); writeUTF(s.origin.name); writeBoolean(s.legacyImported)
    }
    private fun DataInputStream.session() = Session(uuid(), uuid(), Phase.valueOf(readUTF()), readLong(),
        readLong(), readUTF(), readUTF(), uuidOrNull(), readLong(), sample(), Origin.valueOf(readUTF()), readBoolean())
    private fun DataOutputStream.evaluation(e: Evaluation) {
        writeUTF(e.worked.name); optional(e.score) { writeInt(it) }; optional(e.canContinue) { writeBoolean(it) }
    }
    private fun DataInputStream.evaluation() = Evaluation(Worked.valueOf(readUTF()),
        optional { readInt() }, optional { readBoolean() })
    private fun DataOutputStream.draft(d: EvaluationDraft) {
        optional(d.worked) { writeUTF(it.name) }; optional(d.score) { writeInt(it) }
        optional(d.canContinue) { writeBoolean(it) }
    }
    private fun DataInputStream.draft() = EvaluationDraft(optional { Worked.valueOf(readUTF()) },
        optional { readInt() }, optional { readBoolean() })
    private fun DataOutputStream.record(r: Record) {
        uuid(r.id); uuid(r.journey); writeUTF(r.phase.name); writeLong(r.plannedMs); writeLong(r.activeMs)
        writeLong(r.startedWallMs); writeLong(r.endedWallMs); writeUTF(r.zone); writeUTF(r.localDate)
        uuidOrNull(r.previousFocus); writeUTF(r.status.name); optional(r.evaluation) { evaluation(it) }
        optional(r.activity) { writeUTF(it.name) }; writeBoolean(r.restAnswered); uuidOrNull(r.nextFocus)
        writeUTF(r.origin.name); writeLong(r.revision); writeBoolean(r.legacyImported)
    }
    private fun DataInputStream.record() = Record(uuid(), uuid(), Phase.valueOf(readUTF()), readLong(), readLong(),
        readLong(), readLong(), readUTF(), readUTF(), uuidOrNull(), Status.valueOf(readUTF()),
        optional { evaluation() }, optional { Activity.valueOf(readUTF()) }, readBoolean(), uuidOrNull(),
        Origin.valueOf(readUTF()), readLong(), readBoolean())
}
