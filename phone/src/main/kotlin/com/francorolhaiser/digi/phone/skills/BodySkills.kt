package com.francorolhaiser.digi.phone.skills
import com.francorolhaiser.digi.phone.agent.*
import com.francorolhaiser.digi.phone.body.FloatingDigiModel

internal fun bodyRegistry(m:FloatingDigiModel):SkillRegistry{
    fun skill(key:String,label:String,ready:Boolean,action:()->Boolean)=object:Skill{
        override val id=key
        override val description=label
        override fun allowed(observation:Observation)=observation.interactive&&(!ready||m.readyForDecision)
        override fun execute()=if(action())if(m.walking&&ready)ActionResult(Outcome.ACCEPTED,"Movimiento iniciado") else ActionResult(Outcome.SUCCESS,"Acción aplicada al cuerpo") else ActionResult(Outcome.REJECTED,"Cuerpo ocupado")
    }
    return SkillRegistry(listOf(
        skill("pat","Reaccionar al tacto",false){if(m.upset)false else {m.pat();true}},
        skill("notice","Orientarse ante cambio de aplicación",false,m::noticeApp),
        skill("pose","Cambiar postura manual",false){if(m.upset)false else {m.cycleManualPose();true}},
        skill("explore","Caminar a una zona segura",true,m::explore),
        skill("rest","Descansar",true,m::rest),
        skill("attention","Solicitar interacción",true,m::seekAttention),
        skill("play","Jugar con partículas",true,m::play)
    ))
}
