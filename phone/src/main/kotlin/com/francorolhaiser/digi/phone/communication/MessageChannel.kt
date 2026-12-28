package com.francorolhaiser.digi.phone.communication
data class Message(val text:String,val fromUser:Boolean)
fun interface MessageResponder { fun reply(message:Message):Message }
class MessageChannel(private val responder:MessageResponder){
    fun send(text:String):Message?=text.trim().take(500).takeIf{it.isNotBlank()}?.let{responder.reply(Message(it,true))}
}
class TestResponder:MessageResponder{
    override fun reply(message:Message)=Message("Mensaje recibido. Canal de prueba: Digi aún no tiene un modelo de lenguaje.",false)
}
