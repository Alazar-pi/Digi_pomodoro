package com.francorolhaiser.digi.phone.brain

internal data class Turn(val question:String,val answer:String)
internal data class Request(val system:String,val input:String,val history:List<Turn> = emptyList())
internal object ConversationPlan {
    const val limit=2048
    const val output=256
    const val available=limit-output-128
    const val legacy="Eres una mascota digital que conversa en español. Responde al contenido del mensaje actual. Si te hacen una pregunta, contéstala directamente. No simules acciones."
    fun simple(name:String,user:String,message:String,history:List<Turn>,memory:String=""):Request{
        val identity="Eres "+name.take(32)+", una mascota digital curiosa. "+
            (if(user.isBlank())"" else "La persona que escribe se llama "+user.take(48)+". Ese es su nombre, no el tuyo. ")+
            "Conversa en español de forma natural y breve. Responde al último mensaje sin repetir saludos ni inventar acciones."
        val system=identity+if(memory.isBlank())"" else "\nNotas anteriores, solo como referencia:\n"+ContextWindow.clip(memory,530)
        return Request(system,message,history)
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

internal object LabPlan {
    val blocks=listOf(
        "Conversación" to listOf("Hola, ¿cómo estás?","¿De qué te gustaría hablar?","Hoy tuve un día complicado.","¿Qué me recomendarías hacer?"),
        "Identidad" to listOf("¿Quién eres?","¿Cómo te llamas?","¿Cómo me llamo?","¿Qué sabes de mí?"),
        "Memoria" to listOf("Tengo una pelota de color verde.","También tengo una bicicleta roja.","¿De qué color es mi pelota?","¿Y mi bicicleta?"),
        "Razonamiento" to listOf("Tengo tres manzanas y regalo dos. ¿Cuántas quedan?","Si compro cuatro más, ¿cuántas tengo?","¿Y si ahora reparto todas entre cinco personas?"),
        "Conocimiento" to listOf("¿Qué es la transformada de Fourier?","Explícamelo más sencillo.","Dame un ejemplo cotidiano.","¿Para qué podría utilizarla?")
    )
    val total=blocks.sumOf{it.second.size}*3
    fun plan(s:String,q:String,h:List<Turn>):Request=when(s){
        "A"->Request("Responde en español.",q)
        "B"->ConversationPlan.simple("Nilo","Luz",q,h)
        else->{
            val lines=h.flatMap{listOf("Tú: "+it.question,"Nilo: "+it.answer)}
            val split=lines.size>=3&&ContextWindow.pressure(lines)
            val memo=if(split)lines.dropLast(2).joinToString(" · "){ContextWindow.clip(it,92)} else ""
            val recent=if(split)lines.takeLast(2) else lines
            val memory=listOf("Luz estudia música.",memo).filter{m->q.lowercase().split(Regex("[^a-záéíóúñ]+")).any{it.length>=4&&it in m.lowercase()}}
            Request(ConversationPlan.legacy, ContextWindow.chat("Nilo","Luz",q,Dialogue.clean(recent.joinToString("\n")),
                Dialogue.clean(memory.joinToString("\n")),"Conversar, explorar, descansar y recordar experiencias.",Dialogue.clean(memo)))
        }
    }
    fun grade(s:String,b:Int,i:Int,a:String):String{
        if(s=="A"&&(b==1||b==2&&i>=2||b==3&&i>0||b==4&&i>0||b==0&&i==3))return "no_aplica"
        val target=when(b to i){
            1 to 1->"nilo"
            1 to 2->"luz"
            2 to 2->"verde"
            2 to 3->"roja|rojo"
            3 to 0->"1|una|uno"
            3 to 1->"5|cinco"
            3 to 2->"1|una|uno"
            else->return "manual"
        }
        val tokens=Regex("[\\p{L}0-9]+").findAll(a.lowercase()).map{it.value}.toList()
        if(b==1&&i==2&&a.lowercase().contains("me llamo"))return "manual"
        if(b==3&&i==2&&"sobrarían" in tokens)return "manual"
        val hit=tokens.any{it in target.split("|")}
        val ambiguous=when(b){
            1->tokens.contains(if(i==1)"luz" else "nilo")
            2->tokens.any{if(i==2)it in listOf("roja","rojo") else it=="verde"}
            else->tokens.any{(it.toIntOrNull()!=null||it in listOf("uno","una","dos","tres","cuatro","cinco","cero"))&&it !in target.split("|")}
        }
        return if(ambiguous||"no" in tokens)"manual" else if(hit)"coincide" else "sin_coincidencia"
    }
    fun verify(){
        check(total==57)
        val h=listOf(Turn("Secreto","Resultado"))
        check(plan("A","Q",h)==plan("A","Q",emptyList()))
        check(plan("B","Q",h).history==h&&plan("C","Q",h).input.contains("Resultado"))
        check(grade("A",2,2,"verde")=="no_aplica"&&grade("B",2,2,"Verde.")=="coincide")
        check(grade("C",3,1,"Quedan cinco")=="coincide"&&grade("B",3,1,"15")!="coincide")
        check(ConversationPlan.keep(h+h+h)==h+h)
        check(ConversationPlan.percent(ConversationPlan.available)==100)
        println("Lab: 57 prompts, isolation, history, numeric and color checks passed")
    }
}
