package com.francorolhaiser.digi.phone

fun main(){
    repeat(20){seed->
        val m=FloatingDigiModel(seed)
        var walked=false;var slept=false;var attention=false;var pranked=false;var played=false
        repeat(12000){
            m.step(.1f,true)
            check(m.x in 0f..1f&&m.y in 0f..1f)
            walked=walked||m.walking
            played=played||m.mood==FloatingDigiModel.Mood.PLAY
            slept=slept||m.mood==FloatingDigiModel.Mood.SLEEP
            attention=attention||m.mood==FloatingDigiModel.Mood.ATTENTION
            if(m.mood==FloatingDigiModel.Mood.MISCHIEF&&!pranked){
                pranked=true
                check(m.patsLeft==2);check(!m.grab(.2f))
                m.pat();check(m.patsLeft==1);check(!m.grab(.4f))
                check(m.grab(.8f));check(m.mood==FloatingDigiModel.Mood.DRAG)
                m.moveTo(-10f,5f);check(m.x==0f&&m.y==1f)
                m.release();check(m.mood==FloatingDigiModel.Mood.JOY)
            }
        }
        check(walked&&slept&&attention&&pranked&&played)
    }
    val m=FloatingDigiModel(7)
    repeat(10000){m.step(.1f,false);check(m.mood!=FloatingDigiModel.Mood.MISCHIEF)}
    val k=FloatingDigiModel(3)
    repeat(5000){
        k.step(.1f,true)
        if(k.mood==FloatingDigiModel.Mood.MISCHIEF){
            k.step(.1f,false);check(k.mood!=FloatingDigiModel.Mood.MISCHIEF)
        }
    }
    repeat(20){seed->
        val p=FloatingDigiModel(seed)
        p.pat();check(p.mood==FloatingDigiModel.Mood.JOY)
        var taps=1
        while(!p.upset&&taps<12){p.pat();taps++}
        check(p.mood==FloatingDigiModel.Mood.ANNOYED&&taps in 5..8)
        var ran=false;var hid=false
        repeat(450){
            p.step(.1f,true)
            if(p.fleeing&&p.upset)ran=true
            if(p.hiding)hid=true
        }
        check(ran&&hid&&!p.upset)
        p.pat();check(p.mood==FloatingDigiModel.Mood.JOY)
        val calm=FloatingDigiModel(seed)
        repeat(12){calm.pat();check(!calm.upset);repeat(25){calm.step(.1f,false)}}
    }
    val learned=FloatingDigiModel(12)
    repeat(12){
        learned.moveTo(.85f,.83f);check(learned.grab(1f));learned.moveTo(.3f,.2f)
        learned.recordDisplacement(.85f,.83f);learned.release()
    }
    check(learned.avoidanceAt(.85f,.83f)>learned.avoidanceAt(.3f,.2f))
    val target=learned.safeDestination(.85f,.83f)
    check(learned.avoidanceAt(target.first,target.second)<learned.avoidanceAt(.85f,.83f))
    check(FloatingDigiModel(12,learned.avoidanceSnapshot()).avoidanceAt(.85f,.83f)==learned.avoidanceAt(.85f,.83f))
    learned.cycleManualPose();check(learned.manualPose==FloatingDigiModel.Pose.SIT)
    val sitX=learned.x;val sitY=learned.y
    repeat(1000){learned.step(.1f,true)}
    check(learned.x==sitX&&learned.y==sitY&&learned.mood==FloatingDigiModel.Mood.SIT&&!learned.canRealPrank)
    learned.cycleManualPose();check(learned.mood==FloatingDigiModel.Mood.LIE)
    learned.cycleManualPose();check(learned.manualPose==FloatingDigiModel.Pose.AUTO)
    val prank=FloatingDigiModel(5);check(prank.canRealPrank);prank.realPrankSucceeded()
    check(prank.mood==FloatingDigiModel.Mood.LAUGH)
    repeat(16){prank.step(.1f,true)}
    check(prank.fleeing);val before=prank.x;repeat(5){prank.step(.1f,true)}
    check(prank.x!=before)
    println("PASSED: 20 floating pet lives; bounded movement, sleep, attention, prank, drag escape, play, tolerance, retreat and recovery; displacement avoidance, restored learning, manual poses, laugh and flee")
}
