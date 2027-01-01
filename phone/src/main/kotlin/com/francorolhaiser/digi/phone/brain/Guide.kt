package com.francorolhaiser.digi.phone.brain

import java.text.Normalizer

internal data class Action(val id:String,val arg:String="",val value:String="")
internal object Guide {
    val routes=linkedMapOf(
        "size" to "cuerpo/apariencia/tamaño",
        "animation" to "cuerpo/apariencia/animación",
        "signals" to "cuerpo/apariencia/señales",
        "sprites" to "cuerpo/apariencia/sprites",
        "move" to "cuerpo/movimiento/posición",
        "body" to "cuerpo/comportamiento/postura",
        "model" to "mente/modelo/activo",
        "storage" to "mente/modelo/ubicación",
        "memory" to "mente/recuerdos/buscar",
        "diary" to "mente/recuerdos/diario",
        "skills" to "mente/habilidades/listar",
        "tools" to "mente/habilidades/capacidades",
        "help" to "mente/habilidades/ayuda",
        "device" to "interfaz/entorno",
        "sound" to "interfaz/sonido",
        "haptic" to "interfaz/vibración",
        "undo" to "interfaz/deshacer",
        "state" to "instintos/estado",
        "quiet" to "instintos/social/silencio",
        "sleep" to "instintos/descanso/dormir",
        "wake" to "instintos/descanso/despertar",
        "remember" to "documentos/escribir/anotar",
        "dimensions" to "cuerpo/apariencia/dimensiones",
        "list" to "documentos/consultar/listar",
        "find" to "documentos/consultar/buscar",
        "read" to "documentos/consultar/leer",
        "mkdir" to "documentos/organizar/carpeta",
        "moveDoc" to "documentos/organizar/mover",
        "delete" to "documentos/organizar/eliminar",
        "write" to "documentos/escribir/guardar",
        "append" to "documentos/escribir/añadir"
    )
    val descriptions=mapOf("dimensions" to "Widget size","body" to "Posture","state" to "Current needs","device" to "Phone and battery","storage" to "Model file location","model" to "Active language model","memory" to "Saved memories","diary" to "Recent events","skills" to "Learned skills","tools" to "Available actions","help" to "Command guide","sprites" to "Appearance")
    val readOnly=setOf("dimensions","body","state","device","storage","model","memory","diary","skills","tools","help","sprites")
    private val roots=mapOf("cuerpo" to "apariencia y movimiento","mente" to "modelo, recuerdos y habilidades",
        "interfaz" to "entorno, sonido, vibración y deshacer","instintos" to "estado, sueño y silencio","documentos" to "mis notas")
    fun children(node:String)=routes.values.filter{it.startsWith(node)}.map{it.removePrefix(node).substringBefore("/")}.distinct()
    fun page(node:String)=children(node).joinToString("\n"){it+(roots[it]?.let{d->" · "+d}?:"")}
    val pages by lazy { manual() }
    fun manual()=listOf("",*routes.values.flatMap{r->r.indices.filter{r[it]=='/'}.map{r.substring(0,it+1)}}.distinct().toTypedArray())
        .associate{it+"GUIA.md" to page(it)}+routes.entries.associate{(id,path)->"$path/GUIA.md" to "Función $id · "+when(id){
            "size"->"56, 72 u 88 dp"
            "move"->"izquierda, derecha o centro"
            "quiet"->"minutos de silencio"
            "write","append"->"ruta: texto literal"
            "moveDoc"->"origen a destino"
            else->if(id in readOnly)"Solo consulta" else "Orden explícita"
        }}
    fun norm(s:String)=Normalizer.normalize(s.lowercase(),Normalizer.Form.NFD).replace(Regex("\\p{M}+"),"").trim(' ','¿','?','!','¡','.')
    // Each page replaces the previous one. The model can decline; never give it write authority.
    fun browse(goal:String,choose:(String)->String):Action?{
        var node=""
        while(true){
            val menu=children(node)
            if(menu.isEmpty())return null
            val selection=norm(choose("Petición: $goal\nRuta: /$node\n"+pages.getValue(node+"GUIA.md")+"\nElige un nombre exacto o salir."))
            val key=menu.singleOrNull{norm(it)==selection}?:return null
            val path=node+key
            val id=routes.entries.find{it.value==path}?.key
            if(id!=null)return if(id in readOnly)Action(id) else null
            node="$path/"
        }
    }
    fun path(s:String):String{
        val parts=s.split('/')
        require(s.length in 1..128&&parts.all{it.matches(Regex("""[\p{L}\p{N}_-][\p{L}\p{N} ._-]{0,47}"""))&&
            norm(it.substringBefore('.')) !in setOf("identity","identidad","laboratorio","workspace","workplace","experimentos","lab","brain","guia","digi")}){"Ruta fuera de mis documentos"}
        return s
    }
    fun steps(text:String)=text.split(Regex("""(?i)\s*(?:;|,?\s+(?:and then|then|and)\s+(?=move|go |sleep|show|what |how |turn |make |read |list |save |tell |open |hide )|,?\s+y\s+(?:(?:luego|después|despues)\s+)?(?=consulta|dime|qué |que |cuánto|cuanto|cómo |como |muevete|muévete|movete|agranda|achica|hazte|ve a dormir|duerme|descansa|despierta|activa|desactiva|no me molestes|crea|guarda|lee |borra|muestra|oculta))\s*"""))
    fun parse(raw:String):Action?{
        val english=raw.trim().trimEnd('?','!','.').replace(Regex("(?i)^(?:please |can you |could you )"),"")
        val en=norm(english)
        when(en){
            "sleep","go to sleep","rest"->return Action("sleep")
            "wake up"->return Action("wake")
            "undo","undo last change"->return Action("undo")
            "list notes","list documents"->return Action("list")
            "save that","write that down"->return Action("remember")
            "resume greetings"->return Action("quiet","0")
            "get bigger","grow","make yourself bigger","make your widget bigger"->return Action("size","+")
            "get smaller","shrink","make yourself smaller","make your widget smaller"->return Action("size","-")
            "what do you need","how do you feel","show your needs","what do you need most"->return Action("state")
            "where are you stored","where are you saved"->return Action("storage")
            "what can you do","list tools"->return Action("tools")
            "what do you remember about me","what do you know about me"->return Action("memory","mi")
            "what did you do","show diary"->return Action("diary")
            "what model do you use"->return Action("model")
            "help","show commands"->return Action("help")
        }
        Regex("""move (?:to the )?(left|right|center)""").matchEntire(en)?.let{return Action("move",it.groupValues[1])}
        Regex("""(?:mute|pause greetings)(?: for)? (\d+) (minutes?|hours?)""").matchEntire(en)?.let{return Action("quiet",((it.groupValues[1].toLongOrNull()?.coerceIn(0,525601)?:525601)*(if("hour" in en)60 else 1)).toString())}
        Regex("""(?:turn )?(on|off|enable|disable) (sound|vibration|signals|animations)""").matchEntire(en)?.let{
            return Action(when(val key=it.groupValues[2]){"vibration"->"haptic";"animations"->"animation";else->key},(it.groupValues[1] in listOf("on","enable")).toString())
        }
        Regex("""(?i)^(create|write|save|read|open|append|find|delete|move) (?:a |the )?(folder|note|document) (.+)$""",RegexOption.DOT_MATCHES_ALL).matchEntire(raw.trim().removePrefix("Please ").removePrefix("please "))?.let{
            val (verb,type,tail)=it.destructured
            val path=tail.substringBefore(':').trim()
            val value=tail.substringAfter(':',"").trim()
            return when(verb.lowercase()){
                "open","read"->Action("read",path)
                "move"->Action("moveDoc",path.substringBefore(" to "),path.substringAfter(" to ",""))
                "append"->Action("append",path,value)
                "delete","find"->Action(verb.lowercase(),path)
                else->if(type.lowercase()=="folder")Action("mkdir",path) else Action("write",path,value)
            }
        }
        val original=raw.trim().trimEnd('?','!').replace(Regex("""(?i)^(?:¿|¡)?(?:(?:digi|roko)[, ]+)?(?:(?:por favor|puedes|podés|podrías)[, ]+)?"""),"")
        val s=norm(original).removeSuffix(" por favor").replace("el tamano de tu widget","tu tamano").replace("el tamano del widget","tu tamano")
        fun has(pattern:String)=Regex(pattern).containsMatchIn(s)
        fun match(pattern:String)=s.matches(Regex(pattern))
        if(match("""(?:anotalo|guardalo|anota eso|guarda eso)(?: en (?:un|una) (?:documento|nota))?(?: para .*|$)"""))return Action("remember")
        if(match("que tamano tienes|cuanto mides|que tamano tiene tu widget"))return Action("dimensions")
        val doc=Regex("""(?i)^(crea|creá|crear|guarda|guardá|guardar|escribe|escribí|edita|edita[r]|añade|agrega|lee|leer|abre|elimina|borra|mueve|renombra|busca) (?:el |la |una? |en |en el )?(documento|archivo|nota|carpeta) (.+)$""",RegexOption.DOT_MATCHES_ALL).matchEntire(original)
        if(doc!=null){
            val (verb,kind,arg)=doc.destructured
            val a=arg.substringBefore(':').trim()
            return when(norm(verb)){
                "lee","leer","abre"->Action("read",a)
                "busca"->Action("find",a)
                "borra","elimina"->Action("delete",a)
                "mueve","renombra"->Action("moveDoc",a.substringBefore(" a "),a.substringAfter(" a ",""))
                "agrega","anade"->Action("append",a,arg.substringAfter(':',"").trim())
                else->if(norm(kind)=="carpeta")Action("mkdir",a) else Action("write",a,arg.substringAfter(':',"").trim())
            }
        }
        if(match("""(?:lista|listar|muestra|muestrame|que|ver)(?: mis| tus| los)? (documentos|notas|archivos)(?: tienes)?"""))return Action("list")
        if(match("""(?:deshaz|deshacer|revierte|deshace)(?: lo ultimo| el ultimo cambio| el cambio| la ultima accion)?"""))return Action("undo")
        if(match("(?:vete a dormir|ve a dormir|dormite|duermete|duerme|descansa|a dormir)"))return Action("sleep")
        if(match("despierta|despiertate|despertate"))return Action("wake")
        val mute=Regex("""(?:no me molestes|silencio|silenciate|pausa los saludos)(?: durante| por)? (una?|dos|tres|cuatro|\d+) (horas?|minutos?)""").matchEntire(s)
        if(mute!=null){
            val n=mute.groupValues[1]
            val units=n.toIntOrNull()?:mapOf("un" to 1,"una" to 1,"dos" to 2,"tres" to 3,"cuatro" to 4).get(n)?:return null
            return Action("quiet",(units.toLong()*(if("hora" in s)60 else 1)).toString())
        }
        if(match("reanuda los saludos|fin del silencio"))return Action("quiet","0")
        if(match("""(?:muevete|movete|ve|ponte|anda|desplazate)(?: a la| hacia la| al| a)? (izquierda|derecha|centro)"""))return Action("move",s.substringAfterLast(' '))
        if(match("""(?:activa|desactiva|apaga|enciende|oculta|muestra) (?:el |la |las )?(?:sonido|vibracion|senales|iconos|animaciones|animacion)"""))return Action(when{
            "animacion" in s->"animation";"sonido" in s->"sound";"vibracion" in s->"haptic";else->"signals"
        },has("^(activa|enciende|muestra)").toString())
        if(match("""(?:agrandar|agranda|agrandate|achica|achicate|aumenta|reduce|hazte|ponte|cambia|quiero que seas|haz)(?: (?:tu |el )?(?:tamano|widget|tamano del widget))?(?: a)?(?: un poco)?(?: mas)?(?: grande| pequeno| chico| mediano)?""")){
            val arg=when{
                "mediano" in s->"72"
                "pequeno" in s||"chico" in s||has("^(achica|reduce)")->if(" a pequeno" in s)"56" else "-"
                "grande" in s||has("^(agranda|aumenta)")->if(" a grande" in s)"88" else "+"
                else->return null
            }
            return Action("size",arg)
        }
        return when{
            has("donde (?:estas|te guardas|guardas|estas guardado)|cuanto (?:espacio )?ocupas|tu almacenamiento|tus archivos")->Action("storage")
            has("que modelo (?:usas|utilizas|tienes)|tu modelo activo")->Action("model")
            has("que sabes hacer|tus capacidades|que puedes hacer|tus herramientas")->Action("tools")
            has("tus habilidades|que habilidades")->Action("skills")
            has("que te hace falta|cual es tu necesidad|que te falta|como te sientes|como te sentis|tus instintos|tus necesidades|estas cansado|que necesitas")->Action("state")
            has("tu diario|que (?:hiciste|estuviste haciendo)|mientras no estaba")->Action("diary")
            has("que recuerdas|que recordas")->Action("memory",s.substringAfter(" de ",s.substringAfter(" sobre ","")))
            has("tu entorno|bateria|version de android")->Action("device")
            has("tus sprites|tu sprite")->Action("sprites")
            has("tu postura|tu cuerpo")->Action("body")
            has("lee tu ayuda|tu manual")->Action("help")
            else->null
        }
    }
}
