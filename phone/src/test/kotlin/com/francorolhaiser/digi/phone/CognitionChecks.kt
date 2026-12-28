package com.francorolhaiser.digi.phone
import com.francorolhaiser.digi.phone.brain.*

/** Can also run without Android or the model to validate the external evaluator. */
object CognitionChecks {
    @JvmStatic fun main(args:Array<String>){runAll();println("CognitionChecks: 22 assertions passed")}
    fun runAll(){
        val clean=Recipe("orden_limpio",listOf("trim","lower","nonempty","distinct","sort"))
        val inverse=Recipe("orden_inverso",listOf("distinct","sort","reverse"))
        val preserve=Recipe("limpiar_preservando",listOf("trim","nonempty","distinct"))
        check(RecipeLab.verify(clean).accepted)
        check(RecipeLab.verify(inverse).accepted)
        check(RecipeLab.verify(preserve).accepted)
        check(!RecipeLab.verify(Recipe(clean.challenge,listOf("sort"))).accepted)
        check(!RecipeLab.verify(Recipe("unknown",listOf("sort"))).accepted)
        check(!RecipeLab.verify(Recipe(clean.challenge,listOf("exec"))).accepted)
        check(!RecipeLab.verify(Recipe(clean.challenge,List(7){"trim"})).accepted)
        check(RecipeLab.apply(clean.steps,listOf(" C ","a","A","b","b"))==listOf("a","b","c"))
        check(RecipeLab.isImprovement(clean,null))
        check(!RecipeLab.isImprovement(clean,clean))
        check(RecipeLab.isImprovement(clean,clean.copy(steps=clean.steps+"sort")))
        check(!RecipeLab.isImprovement(inverse,clean))
        val base=DriveInput(12,50,false,true,true,false,0,"","today")
        check(DriveSelector.choose(base)==Instinct.EXPLORACION)
        check(DriveSelector.choose(base.copy(turnsSinceSocial=3))==Instinct.SOCIABILIDAD)
        check(DriveSelector.choose(base.copy(turnsSinceSocial=3,invitationPending=true))==Instinct.EXPLORACION)
        check(DriveSelector.choose(base.copy(battery=10))==Instinct.CONSERVACION)
        check(DriveSelector.choose(base.copy(hour=1,lastSleepDay="today"))==null)
        check(DriveSelector.choose(base.copy(screen=false))==null)
        check(DriveSelector.choose(base.copy(screen=false,backgroundAllowed=true))==Instinct.EXPLORACION)
        check(DriveSelector.choose(base.copy(screen=false,backgroundAllowed=true,turnsSinceSocial=3))==Instinct.EXPLORACION)
        check(DriveSelector.choose(base.copy(screen=false,backgroundAllowed=true,battery=10))==Instinct.CONSERVACION)
        check(DriveSelector.choose(base.copy(screen=false,backgroundAllowed=true,hour=2))==Instinct.CONSERVACION)
    }
}
