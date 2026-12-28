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
