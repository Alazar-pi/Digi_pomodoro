package com.francorolhaiser.digi.phone

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.util.Base64
import android.view.View
import android.widget.EditText
import android.widget.Toast
import com.francorolhaiser.digi.phone.brain.Lab
import com.francorolhaiser.digi.phone.brain.PublicLab
import org.json.JSONObject
import com.francorolhaiser.digi.phone.brain.Parts85
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

internal object LabShare {
    private const val repo="Alazar-pi/Digi_pomodoro"
    private const val alias="digi.lab.issues"
    private val busy=AtomicBoolean()
    private fun prefs(c:Context)=c.getSharedPreferences(alias,0)
    private fun message(a:Activity,text:String)=Toast.makeText(a,text,Toast.LENGTH_LONG).show()
    private fun browser(a:Activity,url:String){
        runCatching{a.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
            .onFailure{message(a,"No se pudo abrir GitHub. Guarda una copia local.")}
    }
    private fun keys()=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
    private fun save(c:Context,token:String){
        val k=(keys().getKey(alias,null) as? SecretKey)?:KeyGenerator.getInstance("AES","AndroidKeyStore").run{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,k)
        val enc=cipher.doFinal(token.toByteArray())
        check(prefs(c).edit().putString("data",Base64.encodeToString(enc,Base64.NO_WRAP))
            .putString("iv",Base64.encodeToString(cipher.iv,Base64.NO_WRAP)).commit())
    }
    private fun token(c:Context):String{
        fun bytes(name:String)=Base64.decode(requireNotNull(prefs(c).getString(name,null)),Base64.NO_WRAP)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,keys().getKey(alias,null),GCMParameterSpec(128,bytes("iv")))
        return String(cipher.doFinal(bytes("data")),Charsets.UTF_8)
    }
    fun configure(a:Activity){
        val field=EditText(a).apply{
            hint="github_pat_…"
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled=false
            importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        val has=prefs(a).contains("data")
        val dialog=AlertDialog.Builder(a).setTitle(if(has)"Envío directo configurado" else "Envío directo opcional")
            .setMessage("Para publicar desde la app crea un token de acceso detallado solo para $repo con Issues en lectura y escritura. No concedas acceso al código. Pégalo aquí. Se guarda cifrado en este teléfono. También puedes exportar usando el navegador sin token.")
            .setView(field).setPositiveButton("Guardar"){_,_->
                val value=field.text.toString().trim()
                field.text.clear()
                if(!value.matches(Regex("github_pat_[A-Za-z0-9_]{20,250}")))message(a,"Se requiere un token detallado de GitHub.")
                else runCatching{save(a,value)}.fold({message(a,"Envío directo configurado.")},{message(a,"No se pudo guardar la autorización.")})
            }.setNeutralButton("Crear token"){_,_->browser(a,"https://github.com/settings/personal-access-tokens/new")}
        if(has)dialog.setNegativeButton("Desvincular"){_,_->
            prefs(a).edit().clear().apply()
            runCatching{keys().deleteEntry(alias)}
            message(a,"Se eliminó del teléfono. Puedes revocarlo en GitHub.")
        }else dialog.setNegativeButton("Cancelar",null)
        dialog.show()
    }
    fun preview(a:Activity,report:PublicLab?=null,review:String=""){
        if(busy.get()){message(a,"Envío en curso.");return}
        val data=report?:runCatching{PublicLab.from(JSONObject(Lab.file(a).readText()))}.getOrElse{
            message(a,"No se puede publicar este informe. Puedes guardar el JSON local.");return
        }
        val direct=prefs(a).contains("data")
        val parts=Parts85.split(data.body)
        var page=0
        val withAnswers=android.widget.CheckBox(a).apply{
            text="Incluir respuestas de matemáticas para revisión"
            isChecked=review.isNotBlank()
        }
        fun selected()=if(withAnswers.isChecked&&review.isNotBlank())
            PublicLab(data.title,review+"\n\n"+data.body) else data
        val column=android.widget.LinearLayout(a).apply{
            orientation=android.widget.LinearLayout.VERTICAL
            val pad=(18*resources.displayMetrics.density).toInt()
            setPadding(pad,pad,pad,pad)
        }
        column.addView(android.widget.TextView(a).apply{
            text="La publicación será pública en $repo con tu usuario de GitHub. No incluye conversaciones privadas ni preferencias.\n"
        })
        if(review.isNotBlank())column.addView(withAnswers)
        val preview=android.widget.TextView(a).apply{text=if(parts.size>1)parts.first() else selected().body;setTextIsSelectable(true)}
        if(parts.size>1){
            preview.text=parts.first()
            val label=android.widget.TextView(a).apply{text="Parte 1 de "+parts.size+" · Se publicarán todas como incidencia y comentarios."}
            column.addView(label)
            column.addView(android.widget.Button(a).apply{
                text="Siguiente parte"
                setOnClickListener{
                    page=(page+1)%parts.size
                    label.text="Parte "+(page+1)+" de "+parts.size
                    preview.text=parts[page]
                }
            })
        }
        column.addView(preview)
        withAnswers.setOnCheckedChangeListener{_,_->preview.text=selected().body}
        val dialog=AlertDialog.Builder(a).setTitle("Informe público · GitHub")
            .setView(android.widget.ScrollView(a).apply{addView(column)})
            .setNegativeButton("Cancelar",null)
            .setPositiveButton(if(direct)"Publicar" else "Abrir en GitHub"){_,_->
                if(direct)send(a,selected()) else draft(a,selected())
            }
        if(direct)dialog.setNeutralButton("Usar navegador"){_,_->draft(a,selected())}
        else dialog.setNeutralButton("Configurar"){_,_->configure(a)}
        dialog.show()
    }
    private fun draft(a:Activity,data:PublicLab){
        if(data.body.length>7800){message(a,"Configura el envío directo para informes largos.");return}
        val url=Uri.parse("https://github.com/$repo/issues/new").buildUpon()
            .appendQueryParameter("title",data.title).appendQueryParameter("body",data.body).build().toString()
        if(url.length>7800){
            message(a,"El informe es demasiado largo para el navegador. Usa el envío directo o guarda el JSON.")
            return
        }
        browser(a,url)
    }
    private fun send(a:Activity,data:PublicLab){
        if(!busy.compareAndSet(false,true))return
        message(a,"Enviando el informe. Mantén abierta la aplicación.")
        val c=a.applicationContext
        Thread{
            val result=runCatching{
                val auth=token(c)
                val parts=Parts85.split(data.body)
                val hash=java.security.MessageDigest.getInstance("SHA-256").digest((data.title+data.body).toByteArray()).joinToString(""){"%02x".format(it)}
                val state=prefs(c)
                var issue=state.getInt("issue_$hash",0)
                val first=if(issue>0)state.getInt("next_$hash",1) else 0
                for(i in first until parts.size){
                    if(i>first)Thread.sleep(1200)
                    val doc=JSONObject().put("body",if(parts.size==1)data.body else "### Parte "+(i+1)+" / "+parts.size+"\n\n"+parts[i])
                    if(i==0)doc.put("title",data.title)
                    val request=doc.toString().toByteArray()
                    val url="https://api.github.com/repos/$repo/issues"+if(i==0)"" else "/$issue/comments"
                    val conn=URL(url).openConnection() as HttpsURLConnection
                    try{
                        conn.instanceFollowRedirects=false
                        conn.connectTimeout=15000;conn.readTimeout=30000
                        conn.requestMethod="POST";conn.doOutput=true
                        conn.setRequestProperty("Authorization","Bearer $auth")
                        conn.setRequestProperty("User-Agent","Digi-Android")
                        conn.setRequestProperty("Accept","application/vnd.github+json")
                        conn.setRequestProperty("Content-Type","application/json; charset=utf-8")
                        conn.setFixedLengthStreamingMode(request.size)
                        conn.outputStream.use{it.write(request)}
                        if(conn.responseCode!=201)return@runCatching -conn.responseCode
                        val response=JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
                        if(i==0)issue=response.getInt("number")
                        check(state.edit().putInt("issue_$hash",issue).putInt("next_$hash",i+1).commit())
                    }finally{conn.disconnect()}
                }
                issue
            }.getOrDefault(0)
            busy.set(false)
            a.runOnUiThread{
                if(a.isDestroyed||a.isFinishing)return@runOnUiThread
                if(result>0)AlertDialog.Builder(a).setTitle("Publicado en GitHub · #$result")
                    .setMessage("Ya puedes consultar el informe en el repositorio.")
                    .setPositiveButton("Ver informe"){_,_->browser(a,"https://github.com/$repo/issues/$result")}
                    .setNegativeButton("Cerrar",null).show()
                else message(a,when(result){
                    -401->"401 · GitHub rechazó la llave. Revisa si está completa y vigente."
                    -403->"403 · Revisa Issues → Read and write o espera si GitHub limitó los envíos."
                    -404->"404 · Comprueba que la llave tenga acceso a Alazar-pi/Digi_pomodoro."
                    -410->"410 · Las incidencias están desactivadas."
                    -422->"422 · GitHub rechazó el informe. Guarda una copia local."
                    else->"Envío incompleto. Revisa GitHub y vuelve a exportar para continuar."
                })
            }
        }.start()
    }
}
