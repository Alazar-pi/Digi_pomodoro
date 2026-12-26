package com.francorolhaiser.digi.phone

/** JVM-only test for autonomous life; no Android simulator required. */
fun main(){
    var totalFood=0;var totalRelics=0
    repeat(20){seed->
        val w=TerrariumWorld(seed)
        val initial=w.position
        var slept=false
        repeat(3600){
            w.step(.05f)
            check(w.position.u in 0f..1f&&w.position.v in 0f..1f)
            check(w.energy in 0f..1f&&w.hunger in 0f..1f)
            if(w.intent==TerrariumWorld.Intent.SLEEP)slept=true
        }
        check(w.position!=initial)
        check(w.eaten>0){"No food for seed $seed"}
        check(w.collected>0){"No relic for seed $seed"}
        check(slept){"No sleep for seed $seed"}
        totalFood+=w.eaten;totalRelics+=w.collected
        val time=w.elapsed;w.step(-1f);w.step(Float.NaN);check(w.elapsed==time)
        w.step(1000f);check(w.elapsed-time<.101f)
    }
    println("PASSED: 20 simulated habitats; $totalFood food / $totalRelics relics; all slept; bounds and delta clamp")
}
