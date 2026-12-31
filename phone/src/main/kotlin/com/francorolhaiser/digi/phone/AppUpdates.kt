package com.francorolhaiser.digi.phone

import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

private fun apk(c:Context)=File(c.cacheDir,"Digi.apk")
private fun uri(c:Context)=Uri.parse("content://"+c.packageName+".updates/Digi.apk")

// Only a temporary read grant for the staged APK, never a filesystem path from the caller.
class UpdateProvider:ContentProvider(){
    override fun onCreate()=true
    override fun getType(u:Uri)="application/vnd.android.package-archive"
    override fun openFile(u:Uri,mode:String):ParcelFileDescriptor{
        val c=requireNotNull(context)
        require(u==uri(c)&&mode=="r")
        return ParcelFileDescriptor.open(apk(c),ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(u:Uri,p:Array<out String>?,s:String?,a:Array<out String>?,sort:String?):MatrixCursor{
        val c=requireNotNull(context)
        require(u==uri(c))
        val names=p?.toList()?:listOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        return MatrixCursor(names.toTypedArray()).apply{
            addRow(names.map{when(it){
                OpenableColumns.DISPLAY_NAME->"Digi.apk"
                OpenableColumns.SIZE->apk(c).length()
                else->null
            }})
        }
    }
    override fun insert(u:Uri,v:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun delete(u:Uri,s:String?,a:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun update(u:Uri,v:ContentValues?,s:String?,a:Array<out String>?):Int=throw UnsupportedOperationException()
}

internal object AppUpdates{
    private val worker=Executors.newSingleThreadExecutor()
    @Volatile private var busy=false
    @Volatile private var downloading=false
    @Volatile private var cancel=false
    @Volatile private var ready=false
    @Volatile private var waiting=false
    @Volatile var status=""
        private set
    fun enabled()=!busy||downloading
    fun button()=when{
        downloading->"Cancelar"
        busy->"Consultando…"
        ready->"Instalar"
        else->"Actualizar"
    }
    private fun <T> read(address:String,block:(InputStream)->T):T{
        var u=URL(address)
        repeat(5){
            require(Release.trusted(u))
            val connection=u.openConnection() as HttpsURLConnection
            try{
                connection.instanceFollowRedirects=false
                connection.connectTimeout=15000
                connection.readTimeout=30000
                connection.useCaches=false
                connection.setRequestProperty("User-Agent","Digi-Android")
                connection.setRequestProperty("Accept-Encoding","identity")
                when(connection.responseCode){
                    200->return connection.inputStream.use(block)
                    301,302,303,307,308->u=URL(u,requireNotNull(connection.getHeaderField("Location")))
                    else->error("HTTP "+connection.responseCode)
                }
            }finally{connection.disconnect()}
        }
        error("Demasiadas redirecciones")
    }
    private fun verify(c:Context,f:File,r:Release){
        val pm=c.packageManager
        val info=requireNotNull(pm.getPackageArchiveInfo(f.path,PackageManager.GET_SIGNING_CERTIFICATES))
        val current=pm.getPackageInfo(c.packageName,PackageManager.GET_SIGNING_CERTIFICATES)
        require(info.packageName==c.packageName && info.versionName==r.version && info.longVersionCode>current.longVersionCode)
        val original=requireNotNull(current.signingInfo).apkContentsSigners.single()
        require(requireNotNull(info.signingInfo).apkContentsSigners.single()==original)
    }
    private fun stage(c:Context,r:Release){
        val part=File(c.cacheDir,"Digi-staged.apk")
        try{
            val hash=MessageDigest.getInstance("SHA-256")
            var received=0L
            read(r.url){input->
                part.outputStream().use{out->
                    val buf=ByteArray(65536)
                    while(true){
                        check(!cancel)
                        val n=input.read(buf)
                        if(n<0)break
                        received+=n;require(received<=r.bytes)
                        hash.update(buf,0,n);out.write(buf,0,n)
                        status="Digi "+r.version+" · "+(100*received/r.bytes)+" %"
                    }
                }
            }
            status="Verificando actualización…"
            require(received==r.bytes && hash.digest().joinToString(""){"%02x".format(it)}==r.hash)
            verify(c,part,r)
            check(!cancel && part.renameTo(apk(c)))
        }finally{part.delete()}
    }
    fun checkLatest(c:Context){
        if(busy||ready)return
        val prefs=c.getSharedPreferences("updates_"+c.packageManager.getPackageInfo(c.packageName,0).longVersionCode,0)
        if(System.currentTimeMillis()-prefs.getLong("checked",0) in 0L..21600000L){
            if(status.isBlank())status=prefs.getString("notice","").orEmpty()
            return
        }
        start(c,null)
    }
    fun tap(a:Activity){
        if(downloading){cancel=true;status="Cancelando…";return}
        if(busy)return
        if(ready&&apk(a).exists())install(a) else start(a.applicationContext,a)
    }
    private fun start(c:Context,a:Activity?){
        busy=true;cancel=false;ready=false
        status="Consultando GitHub…"
        worker.execute{
            try{
                val current=requireNotNull(c.packageManager.getPackageInfo(c.packageName,0).versionName)
                val release=read(Release.endpoint){input->
                    val raw=input.bufferedReader().use{it.readText()}
                    Release.parse(JSONObject(raw),current)
                }
                val note=if(release==null)"" else "Disponible · Digi "+release.version
                c.getSharedPreferences("updates_"+c.packageManager.getPackageInfo(c.packageName,0).longVersionCode,0).edit().putLong("checked",System.currentTimeMillis()).putString("notice",note).apply()
                if(release==null){
                    apk(c).delete()
                    status=if(a==null)"" else "Digi $current está al día."
                }else if(a==null)status=note
                else{
                    downloading=true
                    stage(c,release)
                    ready=true
                    status="Digi "+release.version+" verificada. Lista para instalar."
                }
            }catch(e:Exception){
                status=when{
                    cancel->"Descarga cancelada."
                    e is IllegalArgumentException->"No se pudo verificar la actualización. Instalación bloqueada."
                    else->"No se pudo actualizar desde GitHub. Toca Actualizar para reintentar."
                }
            }finally{
                downloading=false;busy=false
                if(a!=null&&ready)a.runOnUiThread{
                    if(!a.isFinishing&&!a.isDestroyed&&a.hasWindowFocus()&&!cancel)install(a)
                }
            }
        }
    }
    fun resume(a:Activity){
        if(!waiting)return
        waiting=false
        if(a.packageManager.canRequestPackageInstalls())install(a)
        else status="Autoriza a Digi para instalar actualizaciones y toca Instalar."
    }
    private fun install(a:Activity){
        try{
            if(!a.packageManager.canRequestPackageInstalls()){
                waiting=true
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.packageName)))
                return
            }
            a.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri(a),"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }catch(e:Exception){waiting=false;status="Android no pudo abrir el instalador. Revisa los permisos."}
    }
}
