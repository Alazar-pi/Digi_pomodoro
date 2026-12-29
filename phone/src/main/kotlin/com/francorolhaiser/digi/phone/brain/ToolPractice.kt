package com.francorolhaiser.digi.phone.brain

/** Only actions confirmed by the host advance a task. */
class ToolPractice(val expected:List<String>,val limit:Int=5){
    var step=0;private set
    var attempts=0;private set
    val complete get()=step==expected.size
    val running get()=!complete&&attempts<limit
    fun accept(id:String,valid:Boolean):Boolean{
        if(!running)return false
        attempts++
        if(!valid||expected[step]!=id)return false
        step++
        return true
    }
    companion object{
        val tasks=listOf(
            "Consulta tus capacidades y después tu estado actual." to listOf("capacidades","estado"),
            "Enumera tus archivos y luego lee el archivo de ayuda." to listOf("archivos","leer_ayuda"),
            "Consulta el entorno y después tus habilidades verificadas." to listOf("entorno","habilidades"),
            "Consulta tu estado y luego busca recuerdos sobre exploración." to listOf("estado","recuerdos")
        )
    }
}

object PracticeChecks{
    @JvmStatic fun main(args:Array<String>){
        for((_,expected) in ToolPractice.tasks){
            val t=ToolPractice(expected)
            check(!t.accept(expected.last(),true))
            check(!t.accept(expected.first(),false))
            check(t.accept(expected.first(),true))
            check(t.accept(expected.last(),true))
            check(t.complete&&!t.running&&!t.accept(expected.last(),true))
            val failure=ToolPractice(expected)
            repeat(6){check(!failure.accept("unknown",false))}
            check(!failure.running&&!failure.complete&&failure.attempts==5)
        }
        println("PracticeChecks: 4 sequences, ordering, invalid calls and retry limits passed")
    }
}
