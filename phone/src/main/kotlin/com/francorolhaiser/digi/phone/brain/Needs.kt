package com.francorolhaiser.digi.phone.brain

internal data class Needs(val social:Int,val exploration:Int,val rest:Int){
    fun choose(canChat:Boolean,canExplore:Boolean,canRest:Boolean,force:Boolean=false):Instinct?=when{
        canRest&&rest>=100->Instinct.CONSERVACION
        canChat&&social>=80->Instinct.SOCIABILIDAD
        else->null
    }
    companion object{
        const val MINUTE=60000L
        fun levels(now:Long,contact:Long,experiment:Long,rested:Long,turns:Int,quiet:Boolean,sleeping:Boolean):Needs{
            fun elapsed(since:Long,minutes:Int)=((now-since).coerceIn(0,minutes*MINUTE)*100/(minutes*MINUTE)).toInt()
            return Needs(elapsed(contact,60),50,
                if(sleeping)0 else if(quiet)100 else maxOf(elapsed(rested,480),(turns.coerceIn(0,24)*100)/24))
        }
        val greetings=listOf("Hola, ¿cómo estás?", "¿Qué estás haciendo?", "¿Tienes un minuto para hablar?", "¿Cómo va tu día?", "¿Me cuentas algo de hoy?")
        fun greeting(index:Int)=greetings[Math.floorMod(index,greetings.size)]
    }
}

/** Conservative byte budget for a fresh LiteRT conversation. Keep the latest user message intact. */
internal object ContextWindow {
    fun size(s:String)=s.toByteArray(Charsets.UTF_8).size
    fun clip(s:String,max:Int,tail:Boolean=false):String{
        if(max<=0)return ""
        if(size(s)<=max)return s
        var i=if(tail)s.length else 0
        var used=0
        while(if(tail)i>0 else i<s.length){
            val cp=if(tail)s.codePointBefore(i)else s.codePointAt(i)
            val width=when{cp<=127->1;cp<=2047->2;cp<=65535->3;else->4}
            if(used+width>max)break
            used+=width;i+=if(tail)-Character.charCount(cp)else Character.charCount(cp)
        }
        return if(tail)s.substring(i)else s.substring(0,i)
    }
    fun chat(who:String,user:String,message:String,history:String,recall:String,abilities:String,summary:String):String{
        val header="Eres ${who.take(32)}. Contesta el último mensaje en español. Evita repetir saludos. No simules acciones. Interlocutor: ${user.take(48)}."
        val current="\nMensaje actual: $message"
        val full=header+current
        if(size(full)>1160)return "Responde en español."+current
        var left=1160-size(full)
        fun add(label:String,content:String,limit:Int,tail:Boolean=false):String{
            val tag="\n$label: "
            val data=clip(content,minOf(limit,left-size(tag)),tail).trim()
            if(data.isEmpty())return ""
            val line=tag+data
            left-=size(line)
            return line
        }
        val recent=add("Diálogo",history,420,true)
        val related=add("Recuerdos",recall,230)
        val past=add("Resumen",summary,150)
        val self=add("Capacidades",abilities,190)
        return header+self+related+past+recent+current
    }
    fun pressure(lines:List<String>)=lines.size>=8||size(lines.joinToString("\n"))>=1500
}

internal object Dialogue {
    private fun words(text:String)=java.text.Normalizer.normalize(text.lowercase(),java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"),"").replace(Regex("[^a-z0-9]+")," ").trim()
    private val hello=Regex("(?:hola+|holi|buenas|buenos dias|buenas tardes|buenas noches|hey|hello|hi|saludos|buen dia)(?: de nuevo)?")
    private fun question(text:String)=words(text).replaceFirst(Regex("^(?:hola+|buenas|hey) "),"")
    fun identity(text:String)=question(text) in setOf("como te llamas","como te llamas vos","cual es tu nombre","tu nombre","quien sos","quien eres","quien sos vos","como te llamabas")
    fun topic(text:String)=question(text) in setOf("de que te gustaria hablar","de que quieres hablar","de que queres hablar","de que hablamos")
    fun reject(message:String,answer:String):Boolean{
        val output=words(answer)
        return answer.isBlank() || (hello.matches(output)&&!hello.matches(words(message))&&
            !words(message).matches(Regex("(?:di|deci|escribe|repite|decime) hola")))
    }
    fun clean(text:String)=text.split(Regex("\\n| · ")).filterNot{
        it.contains(": ")&&it.substringBefore(": ")!="Tú"&&hello.matches(words(it.substringAfter(": ")))
    }.joinToString("\n")
    fun fallback(message:String)=if(topic(message)) "Me gustaría hablar de lo que te da curiosidad. ¿Qué fue lo último que te sorprendió?"
        else "No entendí bien tu mensaje. ¿Puedes explicármelo de otra forma?"
}

internal object MindChecks{
    @JvmStatic fun main(args:Array<String>){
        check(Evidence.accepts("Mi mascota se llama Coco."))
        check(!Evidence.accepts("¿Cómo se llama mi hermano?"))
        check(Evidence.rank("¿Mi hermano?",listOf("Mi mascota se llama Coco.")).isEmpty())
        check(Evidence.fit(listOf("demasiado largo","sí"),3)=="sí")
        check(Evidence.rank("¿Cómo se llama mi mascota?",listOf("Mi gato es Leo.")).size==1)
        check(Evidence.rank("¿Cómo se llama mi perro?",listOf("Mi gato es Leo.")).isEmpty())
        val sample=List(16){Turn("Pregunta $it","Respuesta $it")}
        check(ConversationPlan.simple("Sol","Ana","Hola",sample).history==sample.takeLast(4))
        check(ConversationPlan.simple("Sol","Ana","Hola",sample,pairs=8).history==sample.takeLast(8))
        check(Guide.children("").size==5)
        check(Guide.manual().keys.none{it.contains("identity")})
        check(Guide.parse("agranda tu widget")==Action("size","+"))
        check(Guide.parse("no agrandes tu widget")==null)
        check(Guide.parse("no me molestes durante dos horas")==Action("quiet","120"))
        check(Guide.steps("Hazte más pequeño y ve a dormir").map{Guide.parse(it)?.id}==listOf("size","sleep"))
        check(Guide.parse("muévete a la izquierda")==Action("move","izquierda"))
        check(Guide.parse("¿Dónde estás guardado?")?.id=="storage")
        check(Guide.parse("Guarda nota ideas/radio: antena")==Action("write","ideas/radio","antena"))
        for(key in listOf("../identity","/secret","lab/x","carpeta/../ruta","workplace","experimentos","identidad"))check(runCatching{Guide.path(key)}.isFailure)
        val choices=listOf("mente","modelo","ubicación").iterator()
        check(Guide.browse("consulta"){choices.next()}?.id=="storage")
        check(Social.grow(0.0,7200000,7200000.0)==.5)
        check(kotlin.math.abs((1..6).fold(1.0){n,_->Social.satisfy(n,6.0)}-.5)<0.00001)
        println("Digi: guides, access boundaries, actions, social adaptation checked")
        val now=1000*Needs.MINUTE
        fun levels(min:Int,turns:Int=0,sleep:Boolean=false)=Needs.levels(now,now-min*Needs.MINUTE,now-min*Needs.MINUTE,now-min*Needs.MINUTE,turns,false,sleep)
        check(levels(0).choose(true,true,true)==null)
        for(m in 0..1440){
            check(levels(m).exploration==50 && levels(m,sleep=true).exploration==50)
            check(levels(m).choose(false,true,false,true)==null)
        }
        check(levels(3).choose(true,true,true)==null)
        check(levels(47).social<80&&levels(48).choose(true,true,true)==Instinct.SOCIABILIDAD)
        check(levels(48).choose(false,true,true)==null)
        check(levels(48,24).choose(true,true,true)==Instinct.CONSERVACION)
        check(levels(480).rest==100&&levels(481,24,true).rest==0)
        check(Needs.greeting(0)!=Needs.greeting(1))
        val long="Hola 🌙".repeat(400)
        for(i in 0..200)for(tail in listOf(true,false)){
            val s=ContextWindow.clip(long,i,tail)
            check(ContextWindow.size(s)<=i&&s.toByteArray().decodeToString()==s)
        }
        val msg="¿Me recuerdas?"
        val chat=ContextWindow.chat("Digi","Franco",msg,long+"reciente",long,long,long)
        check(chat.endsWith(msg)&&chat.contains("reciente")&&ContextWindow.size(chat)<=1160)
        check(ContextWindow.pressure(listOf(long))&&ContextWindow.pressure(List(8){"a"}))
        check(!ContextWindow.pressure(listOf("hola")))
        for(m in listOf("quien sos","hola cómo te llamas?", "¿Cómo te llamas?", "cómo te llamas")){
            check(Dialogue.identity(m)&&Dialogue.reject(m,"¡Hola!"))
        }
        check(!Dialogue.identity("¿Cómo te llamas y qué puedes hacer?"))
        check(Dialogue.topic("de que te gustaría hablar?"))
        check(Dialogue.reject("de que te gustaría hablar?", "Hola."))
        check(!Dialogue.reject("hola", "¡Hola!"))
        check(!Dialogue.reject("qué es Fourier", "Hola. Es una transformación matemática."))
        check(Dialogue.clean("Digi: Hola. · Roko: Hola.\nTú: Hola\nRoko: Hablemos")=="Tú: Hola\nRoko: Hablemos")
        println("Dialogue: identity, topic, greeting loop, mixed prompts and history passed")
        println("MindChecks: needs, cooldown, rest priority, recent context, pressure and 402 UTF-8 cuts passed")
    }
}
