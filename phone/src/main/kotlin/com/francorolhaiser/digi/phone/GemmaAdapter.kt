package com.francorolhaiser.digi.phone

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection

internal object GemmaAdapter {
    const val name="Gemma4-E2B-Digi-r4.safetensors"
    const val bytes=2688952L
    private const val digest="407ae3a5138caceb5e72f65dec53ad4f6d449fa81f2970cb7a674399d87a3cd3"
    private val busy=AtomicBoolean()
    @Volatile var status="Sin descargar"
        private set
    fun file(c:Context)=File(c.filesDir,name)
    fun ready(c:Context)=file(c).length()==bytes
    fun downloading()=busy.get()
    fun download(c:Context,wifiOnly:Boolean){
        if(!busy.compareAndSet(false,true))return
        val ctx=c.applicationContext
        status="Conectando…"
        Thread{
            val tmp=File(ctx.filesDir,name+".part")
            try{
                val net=ctx.getSystemService(ConnectivityManager::class.java)
                fun checkNetwork(){
                    if(wifiOnly)check(net.getNetworkCapabilities(net.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true){"Conecta el teléfono a Wi-Fi."}
                }
                var url=URL("https://github.com/Alazar-pi/Digi_pomodoro/releases/download/v0.8.3/"+name)
                for(i in 0..4){
                    checkNetwork()
                    check(Release.trusted(url)){"Servidor no autorizado."}
                    val conn=url.openConnection() as HttpsURLConnection
                    try{
                        conn.instanceFollowRedirects=false
                        conn.connectTimeout=15000;conn.readTimeout=20000
                        if(conn.responseCode in listOf(301,302,303,307,308)){
                            url=URL(url,requireNotNull(conn.getHeaderField("Location")))
                            continue
                        }
                        check(conn.responseCode==200){"GitHub · HTTP "+conn.responseCode}
                        val sha=MessageDigest.getInstance("SHA-256")
                        var total=0L
                        conn.inputStream.use{src->
                            tmp.outputStream().use{out->
                                val buf=ByteArray(65536)
                                while(true){
                                    val n=src.read(buf);if(n<0)break
                                    total+=n
                                    check(total<=bytes){"Tamaño inesperado"}
                                    checkNetwork()
                                    sha.update(buf,0,n);out.write(buf,0,n)
                                    status="Descargando · "+(100*total/bytes)+" %"
                                }
                            }
                        }
                        check(total==bytes&&sha.digest().joinToString(""){"%02x".format(it)}==digest){"No pasó la verificación. Vuelve a descargar."}
                        check(tmp.renameTo(file(ctx))){"No se pudo guardar"}
                        status="Descargado y verificado"
                        return@Thread
                    }finally{conn.disconnect()}
                }
                status="Demasiadas redirecciones"
            }catch(e:Exception){status=if(e is IllegalStateException)e.message?:"Error" else "No se pudo descargar. Comprueba la conexión."}
            finally{tmp.delete();busy.set(false)}
        }.start()
    }
}
