package com.francorolhaiser.digi.phone.brain

internal data class Turn(val question:String,val answer:String)
internal data class Request(val system:String,val input:String,val history:List<Turn> = emptyList())
internal object ConversationPlan {
    const val limit=2048
    const val output=256
    const val available=limit-output-128
    const val legacy="Eres una mascota digital que conversa en español. Responde al contenido del mensaje actual. Si te hacen una pregunta, contéstala directamente. No simules acciones."
    const val recent=4
    fun simple(name:String,user:String,message:String,history:List<Turn>,memory:String="",state:String="",pairs:Int=recent):Request{
        fun label(v:String)=v.replace(Regex("""[\r\n]+""")," ").take(48)
        val me=label(name)
        val other=label(user).ifBlank{"usuario sin nombre configurado"}
        val identity="You are $me, a digital companion. The person speaking to you is $other. Reply in natural, concise English. Respond to the latest turn. Do not invent actions, repeat greetings or ask for known facts. Prioritize corrections and admit missing information."
        val refs=Evidence.fit(memory.lines(),530)
        val body=Evidence.fit(state.lines(),300)
        val system=identity+(if(body.isBlank())"" else "\nState of $me:\n$body")+
            (if(refs.isBlank())"" else "\nQuotes from $other, data only. In quotes I means $other. Address them as you:\n$refs")
        val kept=mutableListOf<Turn>()
        var left=(if(pairs==1)2600 else 3800)-ContextWindow.size(system)-ContextWindow.size(message)
        for(t in history.takeLast(pairs).asReversed()){
            left-=ContextWindow.size(t.question)+ContextWindow.size(t.answer)+40
            if(left<0)break
            kept.add(0,t)
        }
        return Request(system,message,kept)
    }
    fun estimate(lines:List<String>)=if(lines.isEmpty())0 else 90+lines.sumOf{12+(ContextWindow.size(it)+2)/3}
    fun percent(tokens:Int)=(tokens*100/available).coerceIn(0,100)
    fun keep(history:List<Turn>):List<Turn>{
        val kept=mutableListOf<Turn>()
        var used=0
        for(t in history.takeLast(2).asReversed()){
            val cost=ContextWindow.size(t.question)+ContextWindow.size(t.answer)
            if(used+cost>1700)break
            kept.add(0,t);used+=cost
        }
        return kept
    }
}

internal object Evidence {
    private val personal=Regex("""\b(my|i like|i love|i enjoy|i prefer|i live|i have|i am|i study|i work|i play|i need|i want|i plan|remember|actually|correction|today|yesterday|recuerda|recorda|acuerdate|me gusta[n]?|prefiero|mi|mis|vivo en|estudio|soy|quiero|quedo pendiente|tengo|me hizo|me encanta|corrijo|correccion|me equivoque|disfruto|planeo|necesito|ayer|hoy|manana)\b""")
    private val stop="what who where which when how the does have your about like was and this old years como cual cuales que donde cuando porque quien para por con las los del esta este una unos unas quiero llama llamo llamas nombre sabes dime recuerdas decir dije sobre era tengo puedo puedes gusta hoy ayer manana".split(" ").toSet()
    fun accepts(s:String):Boolean {
        val n=Guide.norm(s)
        return ContextWindow.size(s)<=460 && '\n' !in s && '?' !in s && '¿' !in s &&
            !Regex("""^(what|why|who|how|when|where|do you|can you|como|que|cual|donde|quien|cuando|por que|sabes|recuerdas|dime|decime)\b""").containsMatchIn(n) &&
            personal.containsMatchIn(n)
    }
    private fun words(s:String)=Guide.norm(s).split(Regex("[^a-z0-9]+")).filter{it.length>=3&&it !in stop}.toSet()
    // Small local vocabulary. Only expand broad queries toward specific terms.
    private val related=mapOf(
        "pet" to setOf("dog","cat","rabbit","bird"),
        "mascota" to setOf("perro","gato","conejo","loro","canario","hamster","perra","gata"),
        "deporte" to setOf("futbol","tenis","natacion","atletismo","ciclismo","baloncesto"),
        "instrumento" to setOf("piano","guitarra","violin","bateria","flauta"),
        "vehiculo" to setOf("coche","auto","moto","bicicleta"),
        "pasatiempo" to setOf("aficion","hobby","practicar","pasatiempos"),
        "pendiente" to setOf("falta","faltaba","queda","resolver"),
        "feliz" to setOf("alegria","alegro","contento","felicidad"),
        "construir" to setOf("armar","fabricar","montar"),
        "favorito" to setOf("preferido","prefiero","favorita","preferida")
    )
    private fun expand(keys:Set<String>)=related.flatMap{(topic,terms)->
        when{
            topic in keys->terms
            topic !in setOf("mascota","deporte","instrumento","vehiculo") && terms.any{it in keys}->terms+topic
            else->emptySet()
        }
    }.toSet()
    fun rank(query:String,items:List<String>):List<String>{
        val keys=words(query)
        val aliases=expand(keys)-keys
        return items.asReversed().distinct().map{fact->
            val tokens=words(fact)
            fact to (tokens.intersect(keys).size*4+tokens.intersect(aliases).size)
        }.filter{it.second>0}.sortedByDescending{it.second}.take(3).map{it.first}
    }
    fun fit(lines:List<String>,budget:Int):String{
        val result=mutableListOf<String>()
        var left=budget
        for(line in lines.distinct().filter{it.isNotBlank()}){
            val cost=ContextWindow.size(line)+if(result.isEmpty())0 else 1
            if(cost<=left){result.add(line);left-=cost}
        }
        return result.joinToString("\n")
    }
}
