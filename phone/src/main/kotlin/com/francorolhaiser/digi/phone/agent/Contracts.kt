package com.francorolhaiser.digi.phone.agent

import com.francorolhaiser.digi.phone.perception.Environment

enum class Event { TOUCH, READY, APP_CHANGED, MANUAL_POSE, DISPLACED, MESSAGE, START, STOP }
data class Observation(val event:Event, val atMillis:Long, val body:String, val ready:Boolean=false,
    val attentionDue:Boolean=false, val restDue:Boolean=false, val playDue:Boolean=false, val interactive:Boolean=true, val environment:Environment?=null)
data class Decision(val goal:String,val action:String)
enum class Outcome { ACCEPTED, SUCCESS, REJECTED, FAILED, CANCELLED }
data class ActionResult(val outcome:Outcome,val detail:String)
data class Trace(val atMillis:Long,val event:Event,val goal:String,val action:String,val result:ActionResult)
fun interface Policy { fun decide(observation:Observation):Decision? }
interface Skill { val id:String; val description:String; fun allowed(observation:Observation):Boolean; fun execute():ActionResult }
interface TraceSink { fun record(trace:Trace) }
