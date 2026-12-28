package com.francorolhaiser.digi.phone.agent

import com.francorolhaiser.digi.phone.skills.SkillRegistry

/** Synchronous bounded controller. The policy is replaceable; it never executes tools itself. */
class AgentCore(private var policy:Policy, private val skills:SkillRegistry, private val sink:TraceSink){
    var paused=false
        private set
    private var busy=false
    var last:Trace?=null
        private set
    private var pending:Trace?=null
    fun pause(){paused=true;finish(Outcome.CANCELLED,"Agente detenido")}
    fun finish(outcome:Outcome,detail:String):Trace?{
        require(outcome!=Outcome.ACCEPTED)
        val previous=pending?:return null
        pending=null
        val result=previous.copy(atMillis=System.currentTimeMillis(),result=ActionResult(outcome,detail))
        last=result;sink.record(result);return result
    }
    fun resume(){paused=false}
    fun replacePolicy(next:Policy){check(!busy);policy=next}
    fun dispatch(o:Observation):Trace?{
        if(paused||busy||!o.interactive)return null
        if(pending!=null){if(o.event==Event.TOUCH||o.event==Event.MANUAL_POSE||o.event==Event.DISPLACED)finish(Outcome.CANCELLED,"Interacción del usuario") else return null}
        busy=true
        try{
            val d=try{policy.decide(o)}catch(_:Exception){
                return record(o,Decision("decidir","none"),ActionResult(Outcome.FAILED,"Error de política"))
            }?:return null
            val result=try{skills.run(d.action,o)}catch(_:Exception){ActionResult(Outcome.FAILED,"Error de habilidad")}
            return record(o,d,result)
        }finally{busy=false}
    }
    private fun record(o:Observation,d:Decision,r:ActionResult):Trace{
        val trace=Trace(o.atMillis,o.event,d.goal,d.action,r)
        last=trace
        if(r.outcome==Outcome.ACCEPTED)pending=trace
        sink.record(trace)
        return trace
    }
}
