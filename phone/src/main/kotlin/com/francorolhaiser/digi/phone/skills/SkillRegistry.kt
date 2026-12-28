package com.francorolhaiser.digi.phone.skills
import com.francorolhaiser.digi.phone.agent.*

class SkillRegistry(skills:List<Skill>){
    private val registered=skills.associateBy{it.id}
    init{require(registered.size==skills.size)}
    fun descriptions()=registered.values.map{it.id to it.description}
    fun run(id:String,o:Observation):ActionResult{
        val skill=registered[id]?:return ActionResult(Outcome.REJECTED,"Habilidad desconocida")
        if(!skill.allowed(o))return ActionResult(Outcome.REJECTED,"Estado o permiso no válido")
        return skill.execute()
    }
}
