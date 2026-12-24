package com.francorolhaiser.digi.core

import java.io.*
import java.util.UUID

/** RFCOMM stream framing, versioned independently of the database.
 * First the phone sends its local store generation. Then watch sends bounded record frames
 * and waits for transaction receipts. Zero length terminates the session. No live timer data. */
object LocalSyncProtocol {
    val SERVICE_UUID:UUID=UUID.fromString("84b1f57e-87b4-4ce8-862d-e5f763ac2abc")
    private const val MAGIC=0x44474931
    fun hello(out:DataOutputStream,store:UUID){
        out.writeInt(MAGIC);out.writeInt(1);out.writeLong(store.mostSignificantBits);out.writeLong(store.leastSignificantBits);out.flush()
    }
    fun readHello(input:DataInputStream):UUID{
        require(input.readInt()==MAGIC && input.readInt()==1)
        return UUID(input.readLong(),input.readLong())
    }
    fun send(out:DataOutputStream,bytes:ByteArray){
        require(bytes.size<=65_536);out.writeInt(bytes.size);out.write(bytes);out.flush()
    }
    fun read(input:DataInputStream):ByteArray{
        val size=input.readInt();require(size in 0..65_536)
        return ByteArray(size).also{input.readFully(it)}
    }
}
