package com.francorolhaiser.digi.phone.brain
import com.francorolhaiser.digi.phone.agent.*

/** v0.55 fixed decisions; no model, learning or generated code. */
class RulePolicy:Policy{
    override fun decide(observation:Observation):Decision?=when(observation.event){
        Event.TOUCH -> Decision("Reaccionar al contacto","pat")
        Event.APP_CHANGED -> Decision("Orientarse","notice")
        Event.MANUAL_POSE -> Decision("Aceptar postura","pose")
        Event.READY -> if(!observation.ready)null else when {
            observation.restDue -> Decision("Descansar","rest")
            observation.attentionDue -> Decision("Buscar compañía","attention")
            observation.playDue -> Decision("Jugar","play")
            else -> Decision("Explorar","explore")
        }
        else -> null
    }
}

/** One central instinct; touch and manual pose are physical reflexes, not competing needs. */
class CognitiveBodyPolicy(private val instinct:()->String,private val invitation:()->Boolean):Policy{
    override fun decide(observation:Observation):Decision?=when(observation.event){
        Event.TOUCH->Decision("Responder al contacto","pat")
        Event.MANUAL_POSE->Decision("Aceptar postura","pose")
        Event.APP_CHANGED->if(instinct()=="EXPLORACION")Decision("Observar el entorno","notice") else null
        Event.READY->if(!observation.ready)null else when(instinct()){
            "EXPLORACION"->Decision("Explorar el entorno","explore")
            "SOCIABILIDAD"->if(invitation())Decision("Invitar al usuario","attention") else null
            else->null
        }
        else->null
    }
}
