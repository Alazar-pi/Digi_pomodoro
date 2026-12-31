package com.francorolhaiser.digi.phone.brain

import org.json.JSONObject

internal object LabText {
    fun title(id:String)=when(id){
        "orden_limpio"->"Limpiar y ordenar de A a Z"
        "orden_inverso"->"Ordenar de Z a A"
        "limpiar_preservando"->"Limpiar sin cambiar el orden"
        else->"Lista de texto"
    }
    fun purpose(id:String)=when(id){
        "orden_limpio"->"Quita espacios de los extremos, convierte a minúsculas y elimina vacíos y repeticiones."
        "orden_inverso"->"Elimina duplicados exactos y ordena en sentido descendente. Conserva espacios y distingue mayúsculas."
        "limpiar_preservando"->"Quita espacios de los extremos, vacíos y duplicados exactos. Conserva el orden original y las mayúsculas."
        else->"Procedimiento de prueba."
    }
    fun show(values:List<String>)=values.joinToString(", "){ "«$it»" }.ifEmpty{"Lista vacía"}
    fun practice(work:String):String{
        val lines=work.lines()
        val plan=lines.firstOrNull{it.startsWith("Plan:")}.orEmpty()
        val match=Regex("""(\d+)/(\d+) pasos · (\d+)/(\d+) intentos""").find(plan)
            ?:return if(work.isBlank())"Todavía no hiciste pruebas." else "Hay una prueba anterior en el registro técnico."
        val (step,total,attempts,limit)=match.destructured
        val goal=lines.firstOrNull{it.startsWith("Objetivo:")}?.removePrefix("Objetivo: ").orEmpty()
        val pending=when{
            step==total->"Completó la tarea."
            step=="1"&&goal.contains("archivo de ayuda")->"Encontró la lista de archivos. Faltó leer la ayuda."
            step=="1"->"Completó la primera acción. Falta la segunda."
            else->"Todavía no completó la primera acción."
        }
        return lines.first()+"\n\n"+goal+"\n"+pending+"\nIntentos utilizados: $attempts de $limit."
    }
    fun technical(row:JSONObject)=row.optString("kind") in setOf("Exploración verificada","Herramientas","Exploración")
    fun events(s:BrainStore,n:Int)=s.rows("diary").asReversed().filterNot{technical(it)}.take(n)
    fun event(row:JSONObject):String{
        val kind=row.optString("kind")
        val text=row.optString("text")
        val id=text.substringBefore(":")
        return when(kind){
            "Habilidad desbloqueada"->"Aprendió a procesar listas · "+title(id)
            "Reutilización"->title(id)+" · "+text.substringAfter(": ")
            else->"$kind · $text"
        }
    }
    fun test(row:JSONObject):String{
        val text=row.optString("text")
        if(row.optString("kind")!="Exploración verificada")return event(row)
        val id=text.substringAfter(" · ").substringBefore(":")
        val score=Regex("""\d+/\d+ casos""").find(text)?.value.orEmpty()
        val info=when{
            !text.contains("Caso fallido")->"Superó las pruebas."
            id=="orden_inverso" && text.contains("[trim,")->"Quitó espacios que debía conservar. Se descartó este intento."
            else->"Una lista de prueba dio un resultado incorrecto. Se descartó este intento."
        }
        return title(id)+" · $score\n"+info
    }
}

// Export only the fixed, fictitious representation experiment. Never serialize device snapshots or chat.
internal data class PublicLab(val title:String,val body:String){
    companion object{
        fun from(doc:JSONObject):PublicLab{
            val v=doc.getString("version")
            require(v in setOf("0.7.8","0.7.9","0.7.10") && doc.getString("mode")=="representation")
            val rows=doc.getJSONArray("turns")
            require(rows.length() in 1..30)
            val names=setOf("Leo","Luz","Sol","Nilo")
            val lines=mutableListOf<String>()
            val seen=mutableMapOf<String,Int>()
            for(i in 0 until rows.length()){
                val t=rows.getJSONObject(i)
                val me=t.getString("assistant")
                val user=t.getString("user")
                require(me in names&&user in names&&me!=user)
                val format=listOf("Cita","JSON","Relato")[t.getInt("format")]
                val q=t.getString("question")
                val memory=t.getString("memory")
                val key=q+" | "+memory
                val id=seen.getOrPut(key){seen.size+1}
                if(i%5==0)lines.add("\n$format · asistente $me · usuario $user")
                val answer=t.getString("answer").replace(Regex("""[\r\n|]+""")," ").replace("@","＠").replace("~","～")
                val ms=t.getLong("ms")
                val error=if(t.has("error"))" (error)" else ""
                lines.add("$id | $q | $memory | $answer$error | $ms")
            }
            val text="Pregunta y recuerdo ficticios, respuesta y tiempo en ms. "+rows.length()+" de 30 consultas.\n\n~~~text\n"+lines.joinToString("\n")+"\n~~~"
            require(text.length<60000)
            return PublicLab("[Digi Lab 6] v$v · "+rows.length()+" consultas",text)
        }
    }
}
