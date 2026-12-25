package com.francorolhaiser.digi.phone

import android.bluetooth.*
import android.content.Context
import com.francorolhaiser.digi.core.*
import java.io.*
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Secure, direct Bluetooth only; the selected bonded watch is the only accepted peer.
 * Foreground lifecycle in this cut. No internet, scanning, or general remote commands. */
internal class PhoneSyncServer(private val context:Context,private val history:PhoneHistoryStore,private val notify:(String)->Unit){
    @Volatile private var generation=0
    @Volatile private var listener:BluetoothServerSocket?=null
    @Volatile private var connection:BluetoothSocket?=null
    private val watchdog=Executors.newSingleThreadScheduledExecutor()
    private val prefs=context.getSharedPreferences("local_sync",Context.MODE_PRIVATE)
    private fun installation():UUID {
        val old=prefs.getString("store_id",null)
        if(old!=null)return UUID.fromString(old)
        return UUID.randomUUID().also{check(prefs.edit().putString("store_id",it.toString()).commit())}
    }
    @Synchronized fun stop(){generation++;runCatching{listener?.close()};runCatching{connection?.close()};listener=null;connection=null}
    fun dispose(){stop();watchdog.shutdownNow()}
    fun resetGeneration(){stop();check(prefs.edit().remove("store_id").commit())}
    @Synchronized fun start(address:String){
        stop();val token=generation
        Thread({
            try{
                val adapter=context.getSystemService(BluetoothManager::class.java).adapter
                if(adapter==null || !adapter.isEnabled || adapter.bondedDevices.none{it.address==address}) {
                    notify("Bluetooth no disponible o reloj no vinculado");return@Thread
                }
                val server=adapter.listenUsingRfcommWithServiceRecord("Digi sync",LocalSyncProtocol.SERVICE_UUID)
                synchronized(this){if(token!=generation){server.close();return@Thread};listener=server}
                server.use{
                    notify("Esperando al reloj…")
                    while(token==generation){
                        val socket=server.accept()
                        if(socket.remoteDevice.address!=address){socket.close();continue}
                        synchronized(this){if(token!=generation){socket.close();return@Thread};connection=socket}
                        socket.use connectionUse@{
                            val timeout=watchdog.schedule({runCatching{socket.close()}},45,TimeUnit.SECONDS)
                            try{
                                val input=DataInputStream(socket.inputStream)
                                val output=DataOutputStream(socket.outputStream)
                                LocalSyncProtocol.hello(output,installation())
                                var count=0
                                repeat(256){
                                    val bytes=LocalSyncProtocol.read(input)
                                    if(bytes.isEmpty()){
                                        val pool=history.refreshFindings()
                                        LocalSyncProtocol.send(output,PoolCodec.encode(pool))
                                        if(token==generation)notify("Sincronizado · $count registros recibidos")
                                        return@connectionUse
                                    }
                                    val batch=SnapshotCodec.decodeRecordBatch(bytes)
                                    if(token!=generation)return@connectionUse
                                    val result=history.ingest(batch)
                                    LocalSyncProtocol.send(output,AckCodec.encode(result.acknowledged))
                                    count+=result.acknowledged.size
                                }
                                notify("Sincronización parcial; continuará al reconectar")
                            }catch(_:Exception){if(token==generation)notify("Conexión interrumpida; se reintentará")}
                            finally{timeout.cancel(false);synchronized(this){if(connection===socket)connection=null}}
                        }
                    }
                }
            }catch(_:Exception){if(token==generation)notify("No se pudo abrir Bluetooth")}
        },"Digi-phone-sync").start()
    }
}
