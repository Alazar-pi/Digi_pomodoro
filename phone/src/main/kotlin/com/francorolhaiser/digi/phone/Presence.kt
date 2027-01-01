package com.francorolhaiser.digi.phone

internal enum class Signal(val title:String,val mark:String) {
    TIRED("High context","Z"), FULL("Almost full","ZZ"),
    REST("Resting","Z"), LEARN("Learning"," + "), THINK("Thinking","…"),
    DISCOVER("Exploring","?"), INVITE("Wants to talk","!"), READY("Available",""),
    SETUP("Set up chat",""), TALK("Conversando","…")
}

internal fun signal(sleep:Boolean,busy:Boolean,drive:String,phase:String,invite:Boolean,model:Boolean):Signal=when{
    busy&&phase=="Training"->Signal.LEARN
    busy&&phase=="Chatting"->Signal.TALK
    busy&&drive=="EXPLORACION"->Signal.DISCOVER
    busy&&drive=="CONSERVACION"->Signal.REST
    busy->Signal.THINK
    sleep->Signal.REST
    !model->Signal.SETUP
    invite->Signal.INVITE
    else->Signal.READY
}

internal fun bodyLabel(raw:String)=when(raw){
    "SLEEP"->"Asleep"
    "LIE"->"Lying down"
    "SIT"->"Sitting"
    "DRAG"->"Moving"
    "JOY","LAUGH"->"Happy"
    "PLAY","MISCHIEF"->"Playing"
    "CURIOUS"->"Curious"
    "ANNOYED"->"Annoyed"
    "WALK","WALKING"->"Walking"
    "HIDE","HIDING"->"Hiding"
    "ATTENTION"->"Wants attention"
    "FLEE","RUN"->"Running"
    "IDLE"->"Calm"
    "Stopped"->"Inactive"
    else->"Active"
}

internal fun overlaySize(value:Int)=if(value in listOf(56,72,88))value else 88
internal fun panelLeft(x:Int,pet:Int,width:Int,screen:Int,margin:Int)=
    (x+pet/2-width/2).coerceIn(margin,(screen-width-margin).coerceAtLeast(margin))

internal object PresenceChecks{
    @JvmStatic fun main(args:Array<String>){
        check(signal(true,false,"","",true,true)==Signal.REST)
        check(signal(true,true,"CONSERVACION","Training",true,true)==Signal.LEARN)
        check(signal(false,true,"SOCIABILIDAD","Chatting",true,true)==Signal.TALK)
        check(signal(false,true,"EXPLORACION","",false,true)==Signal.DISCOVER)
        check(signal(false,false,"EXPLORACION","",true,true)==Signal.INVITE)
        check(signal(false,false,"","",true,false)==Signal.SETUP)
        check(signal(false,false,"","",false,true)==Signal.READY)
        check(overlaySize(-4)==88&&overlaySize(72)==72)
        for(w in listOf(280,320,360,412,768))for(p in listOf(56,72,88))for(x in 0..w-p){
            val width=minOf(w-16,340)
            val left=panelLeft(x,p,width,w,8)
            check(left>=8&&left+width<=w-8&&x+p/2 in left..left+width)
        }
        println("PresenceChecks: signal priority, sizes and horizontal bubble bounds passed")
    }
}
