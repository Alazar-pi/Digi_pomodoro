package com.francorolhaiser.digi.core

import java.util.UUID
import java.io.*

data class RecordAck(val id:UUID, val origin:Origin, val revision:Long) {
    init { require(revision>=0) }
    fun covers(record:Record)=id==record.id && origin==record.origin && revision>=record.revision
}
data class HistoryMerge(val records:List<Record>,val acknowledged:List<RecordAck>,val conflicts:Set<UUID>)
object HistorySync {
    /** Keep local ordering, append new UUIDs; never let incoming records reorder a local timer's history.
     * Same-UUID conflicts prefer ORIGINAL Wear record origin; same origin higher revision wins.
     * Conflicting equal revisions from the same origin are not silently overwritten nor acknowledged. */
    fun merge(local:List<Record>, incoming:List<Record>):HistoryMerge {
        require(local.distinctBy{it.id}.size==local.size)
        require(incoming.distinctBy{it.id}.size==incoming.size)
        val merged=local.associateByTo(linkedMapOf()){it.id}
        val acks=mutableListOf<RecordAck>()
        val conflicts=mutableSetOf<UUID>()
        for(candidate in incoming){
            val old=merged[candidate.id]
            val chosen=when {
                old==null -> candidate
                old==candidate -> old
                old.origin!=candidate.origin -> if(old.origin==Origin.WEAR)old else candidate
                old.revision>candidate.revision -> old
                old.revision<candidate.revision -> candidate
                else -> { conflicts.add(candidate.id); continue }
            }
            merged[candidate.id]=chosen
            // Confirmation is only emitted by the transport after the transaction commits.
            acks.add(RecordAck(candidate.id,candidate.origin,candidate.revision))
        }
        return HistoryMerge(merged.values.toList(),acks,conflicts)
    }
    /** Reconstruct an offline outbox from durable local records plus durable remote receipts.
     * This is deliberately bounded and does not mark anything sent before an exact receipt. */
    fun nextBatch(records:List<Record>,receipts:List<RecordAck>,limit:Int=64):List<Record>{
        require(limit in 1..64)
        val covered=receipts.groupBy{it.id}
        return records.filter { r -> r.status != Status.COMPLETE ||
            (r.phase==Phase.FOCUS && r.evaluation!=null) || (r.phase==Phase.REST && r.restAnswered) }
            .filterNot{r->covered[r.id]?.any{it.covers(r)}==true}.take(limit)
    }
}

/** Versioned, bounded receipt codec. Receipt is sent only after destination transaction commits. */
object AckCodec {
    fun encode(receipts:List<RecordAck>):ByteArray {
        require(receipts.size in 0..64 && receipts.distinctBy{it.id}.size==receipts.size)
        val bytes=ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(0x44474131);out.writeInt(1);out.writeInt(receipts.size)
            receipts.forEach { ack ->
                out.writeLong(ack.id.mostSignificantBits);out.writeLong(ack.id.leastSignificantBits)
                out.writeUTF(ack.origin.name);out.writeLong(ack.revision)
            }
        }
        return bytes.toByteArray()
    }
    fun decode(bytes:ByteArray):List<RecordAck>{
        require(bytes.size in 12..4096)
        DataInputStream(ByteArrayInputStream(bytes)).use{input->
            require(input.readInt()==0x44474131 && input.readInt()==1)
            val size=input.readInt();require(size in 0..64)
            val acks=List(size){RecordAck(UUID(input.readLong(),input.readLong()),Origin.valueOf(input.readUTF()),input.readLong())}
            require(acks.distinctBy{it.id}.size==acks.size && input.read()==-1)
            return acks
        }
    }
}
