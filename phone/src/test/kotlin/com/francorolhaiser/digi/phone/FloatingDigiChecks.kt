package com.francorolhaiser.digi.phone

import com.francorolhaiser.digi.phone.agent.*
import com.francorolhaiser.digi.phone.body.FloatingDigiModel
import com.francorolhaiser.digi.phone.brain.RulePolicy
import com.francorolhaiser.digi.phone.skills.*
import com.francorolhaiser.digi.phone.communication.*

fun main(){runAgentChecks()}
fun runAgentChecks(){
    fun checkNamed(label:String,action:()->Unit){action();println("OK: $label")}
    fun obs(m:FloatingDigiModel,event:Event=Event.READY)=Observation(event,0L,m.mood.name,m.readyForDecision,m.attentionDue,m.restDue,m.playDue)
    checkNamed("20 vidas simuladas, movimiento acotado, reposo, juego y atención mediante el núcleo"){
        repeat(20){seed->
            val m=FloatingDigiModel(seed);val traces=mutableListOf<Trace>()
            val c=AgentCore(RulePolicy(),bodyRegistry(m),object:TraceSink{override fun record(trace:Trace){traces+=trace}})
            var walked=false;var slept=false;var attention=false;var played=false
            repeat(12000){
                val before=m.walking;m.step(.1f,false)
                if(before&&!m.walking)c.finish(Outcome.SUCCESS,"movimiento finalizado")
                if(m.readyForDecision)c.dispatch(obs(m))
                check(m.x in 0f..1f&&m.y in 0f..1f)
                walked=walked||m.walking;slept=slept||m.mood==FloatingDigiModel.Mood.SLEEP
                attention=attention||m.mood==FloatingDigiModel.Mood.ATTENTION;played=played||m.mood==FloatingDigiModel.Mood.PLAY
            }
            check(walked&&slept&&attention&&played);check(traces.any{it.result.outcome==Outcome.SUCCESS})
        }
    }
    checkNamed("toque, objetivo, habilidad y resultado; rechazo de herramienta desconocida; pausa"){
        val m=FloatingDigiModel(3);val logs=mutableListOf<Trace>()
        val c=AgentCore(RulePolicy(),bodyRegistry(m),object:TraceSink{override fun record(trace:Trace){logs+=trace}})
        val r=c.dispatch(obs(m,Event.TOUCH));check(r?.result?.outcome==Outcome.SUCCESS&&m.mood==FloatingDigiModel.Mood.JOY)
        c.replacePolicy(Policy{Decision("test","unknown")});check(c.dispatch(obs(m))?.result?.outcome==Outcome.REJECTED)
        c.pause();check(c.dispatch(obs(m))==null);c.resume();check(c.dispatch(obs(m).copy(interactive=false))==null)
        c.replacePolicy(RulePolicy());check(c.dispatch(obs(m,Event.TOUCH))?.action=="pat")
    }
    checkNamed("movimiento en curso bloquea decisiones; toque cancela y recupera el control"){
        val m=FloatingDigiModel(3);repeat(50){m.step(.1f,false)}
        val c=AgentCore(Policy{Decision("explorar","explore")},bodyRegistry(m),object:TraceSink{override fun record(trace:Trace){}})
        check(c.dispatch(obs(m))?.result?.outcome==Outcome.ACCEPTED);check(c.dispatch(obs(m))==null)
        check(c.finish(Outcome.CANCELLED,"cancelar")?.result?.outcome==Outcome.CANCELLED)
        c.replacePolicy(RulePolicy());check(c.dispatch(obs(m,Event.TOUCH))?.result?.outcome==Outcome.SUCCESS)
    }
    checkNamed("sobrecarga táctil, huida, escondite temporal y recuperación"){
        repeat(20){seed->
            val m=FloatingDigiModel(seed);var taps=0
            while(!m.upset&&taps<12){m.pat();taps++};check(m.upset&&taps in 5..8)
            var hid=false;repeat(450){m.step(.1f,false);hid=hid||m.hiding}
            check(hid&&!m.upset);m.pat();check(m.mood==FloatingDigiModel.Mood.JOY)
        }
    }
    checkNamed("memoria espacial aprendida y restaurada; posturas manuales"){
        val m=FloatingDigiModel(12)
        repeat(10){m.moveTo(.85f,.83f);check(m.grab(1f));m.moveTo(.3f,.2f);m.recordDisplacement(.85f,.83f);m.release()}
        check(m.avoidanceAt(.85f,.83f)>m.avoidanceAt(.3f,.2f))
        val target=m.safeDestination(.85f,.83f);check(m.avoidanceAt(target.first,target.second)<m.avoidanceAt(.85f,.83f))
        check(FloatingDigiModel(12,m.avoidanceSnapshot()).avoidanceAt(.85f,.83f)==m.avoidanceAt(.85f,.83f))
        m.cycleManualPose();check(m.manualPose==FloatingDigiModel.Pose.SIT)
        val x=m.x;repeat(1000){m.step(.1f,false)};check(m.x==x&&m.mood==FloatingDigiModel.Mood.SIT&&!m.readyForDecision)
        m.cycleManualPose();check(m.manualPose==FloatingDigiModel.Pose.LIE);m.cycleManualPose();check(m.manualPose==FloatingDigiModel.Pose.AUTO)
    }
    checkNamed("canal de prueba, límites y sustitución del proveedor"){
        val channel=MessageChannel(TestResponder());check(channel.send(" ")==null)
        check(channel.send("hola")?.text?.contains("prueba")==true)
        val alt=MessageChannel(MessageResponder{Message(it.text,false)})
        check(alt.send("x".repeat(600))?.text?.length==500)
    }
}
