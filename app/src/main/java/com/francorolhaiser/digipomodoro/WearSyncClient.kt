package com.francorolhaiser.digipomodoro

import android.bluetooth.*
import android.content.*
import android.database.sqlite.*
import com.francorolhaiser.digi.core.*
import java.io.*
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private class SyncReceipts(context:Context):SQLiteOpenHelper(context,"digi_sync_acks.db",null,1){
    override fun onCreate(db:SQLiteDatabase){db.execSQL("CREATE TABLE receipts (peer TEXT NOT NULL, id TEXT NOT NULL, origin TEXT NOT NULL, revision INTEGER NOT NULL, PRIMARY KEY(peer,id,origin))")}
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){throw IOException("Receipt schema incompatible")}
    fun read(peer:UUID):List<RecordAck> = readableDatabase.query("receipts",arrayOf("id","origin","revision"),"peer=?",arrayOf(peer.toString()),null,null,null).use{c->
        buildList{while(c.moveToNext())add(RecordAck(UUID.fromString(c.getString(0)),Origin.valueOf(c.getString(1)),c.getLong(2)))}
    }
    fun store(peer:UUID,acks:List<RecordAck>){
        val db=writableDatabase
        db.beginTransaction()
        try{
            acks.forEach{a->
                db.execSQL("INSERT OR IGNORE INTO receipts(peer,id,origin,revision) VALUES(?,?,?,?)",arrayOf<Any>(peer.toString(),a.id.toString(),a.origin.name,a.revision))
                db.execSQL("UPDATE receipts SET revision=? WHERE peer=? AND id=? AND origin=? AND revision<?",arrayOf<Any>(a.revision,peer.toString(),a.id.toString(),a.origin.name,a.revision))
            }
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }
}
/** Wear is authoritative. A successful receipt advances only the matching record revision.
 * No transport runs while Activity is paused in this first cut. */
internal class WearSyncClient(private val context:Context,private val notify:(String)->Unit){
    @Volatile private var generation=0
    companion object { private val globalActive=AtomicBoolean(false) }
    @Volatile private var socket:BluetoothSocket?=null
    private val watchdog=Executors.newSingleThreadScheduledExecutor()
    @Synchronized fun stop(){generation++;runCatching{socket?.close()};socket=null}
    fun dispose(){stop();watchdog.shutdownNow()}
    @Synchronized fun trySync(address:String,onFinished:()->Unit={}):Boolean{
        if(!globalActive.compareAndSet(false,true))return false
        val token=generation
        Thread({
            try{
                val adapter=context.getSystemService(BluetoothManager::class.java).adapter
                val device=adapter?.bondedDevices?.firstOrNull{it.address==address}
                if(adapter==null || !adapter.isEnabled || device==null){
                    if(token==generation)notify("Bluetooth no disponible")
                    return@Thread
                }
                val s=device.createRfcommSocketToServiceRecord(LocalSyncProtocol.SERVICE_UUID)
                synchronized(this){if(token!=generation){s.close();return@Thread};socket=s}
                s.use{
                    val timeout=watchdog.schedule({runCatching{s.close()}},40,TimeUnit.SECONDS)
                    try{
                        s.connect()
                        val input=DataInputStream(s.inputStream);val output=DataOutputStream(s.outputStream)
                        val peer=LocalSyncProtocol.readHello(input)
                        val db=SyncReceipts(context)
                        try{
                            repeat(256){
                                if(token!=generation)return@use
                                val batch=HistorySync.nextBatch(WearEngine.snapshot(context).records,db.read(peer))
                                if(batch.isEmpty()){
                                    LocalSyncProtocol.send(output,byteArrayOf())
                                    val pool=PoolCodec.decode(LocalSyncProtocol.read(input))
                                    synchronized(this){
                                        // Stop or change of peer may occur while the response was in flight.
                                        if(token!=generation)return@use
                                        check(context.getSharedPreferences("digi_comments",Context.MODE_PRIVATE).edit()
                                            .putString("pool",android.util.Base64.encodeToString(PoolCodec.encode(pool),android.util.Base64.NO_WRAP)).commit())
                                        notify("Historial y hallazgos sincronizados")
                                    }
                                    return@use
                                }
                                LocalSyncProtocol.send(output,SnapshotCodec.encodeRecordBatch(batch))
                                val acks=AckCodec.decode(LocalSyncProtocol.read(input))
                                require(acks.all{a->batch.any{r->a.id==r.id && a.origin==r.origin && a.revision==r.revision}})
                                db.store(peer,acks)
                                if(acks.size!=batch.size){
                                    LocalSyncProtocol.send(output,byteArrayOf())
                                    PoolCodec.decode(LocalSyncProtocol.read(input))
                                    notify("Hay un conflicto de registros");return@use
                                }
                            }
                        }finally{db.close()}
                    }finally{timeout.cancel(false)}
                }
            }catch(_:Exception){
                if(token==generation)notify("Sin conexión; se reintentará")
            }
            finally{synchronized(this){socket=null;globalActive.set(false)};onFinished()}
        },"Digi-wear-sync").start()
        return true
    }
}
