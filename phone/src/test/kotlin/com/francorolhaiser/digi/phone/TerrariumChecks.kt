package com.francorolhaiser.digi.phone

/** JVM-only test for autonomous life; no Android simulator required. */
fun main(){
    var totalFood=0;var totalRelics=0L;var totalDrinks=0
    repeat(20){seed->
        var saved=8L
        val w=TerrariumWorld(seed,8L){saved=it}
        val initial=w.position
        check(w.worldLength>=2f&&w.explorationSiteCount>=24)
        check(w.elevation(TerrariumWorld.Point(.5f,.08f))>w.elevation(TerrariumWorld.Point(.08f,.5f))+12f)
        check(!w.isLand(w.pond)&&w.isLand(w.pondBank)&&!w.isGrass(w.pondBank))
        check(w.isGrass(w.grassland)&&w.grassland.u-w.pond.u>.4f)
        var slept=false;var climbed=false;var hid=false;var stoodInGrass=false;var pondFished=false;var riverFished=false
        repeat(24000){
            w.step(.05f)
            check(w.isLand(w.position)){"Position outside land: seed $seed, ${w.position}"}
            check(w.opportunities.size<=2)
            check(w.opportunities.map{it.site.type}.distinct().size==w.opportunities.size)
            check(w.energy in 0f..1f&&w.hunger in 0f..1f&&w.thirst in 0f..1f)
            if(w.intent==TerrariumWorld.Intent.SLEEP)slept=true
            if(w.hiddenByGrass){if(w.crouching)hid=true else stoodInGrass=true}
            if(w.intent==TerrariumWorld.Intent.DIP||w.intent==TerrariumWorld.Intent.FISH_WAIT){
                check(w.crouching)
                if(w.activeFood?.site==TerrariumWorld.FoodSite.POND)pondFished=true
                if(w.activeFood?.site==TerrariumWorld.FoodSite.RIVER)riverFished=true
            }
            if(w.elevation(w.position)>8f)climbed=true
        }
        check(w.position!=initial&&w.distanceWalked>0)
        check(TerrariumWorld.FoodType.entries.all{w.mealsOf(it)>0}){"Missing food type for seed $seed: ${TerrariumWorld.FoodType.entries.map{w.mealsOf(it)}}"}
        check(w.eaten>0){"No food for seed $seed"}
        check(w.drinks>0){"No water for seed $seed"}
        check(w.collected>8){"No relic for seed $seed"}
        check(saved==w.collected){"Collection wasn't saved"}
        check(hid&&stoodInGrass&&pondFished&&riverFished){"No hiding or fishing at both sites for seed $seed"}
        check(slept&&climbed){"No sleep or ascent for seed $seed"}
        totalFood+=w.eaten;totalRelics+=w.collected-8;totalDrinks+=w.drinks
        val time=w.elapsed;w.step(-1f);w.step(Float.NaN);check(w.elapsed==time)
        w.step(1000f);check(w.elapsed-time<.101f)
    }
    check(CrystalCollection.tiers(8)[0]==8L)
    check(CrystalCollection.tiers(9).take(2)==listOf(0L,1L))
    check(CrystalCollection.tiers(81).take(3)==listOf(0L,0L,1L))
    val black=CrystalCollection.tiers(CrystalCollection.BLACK_VALUE)
    check(black.last()==1L&&black.dropLast(1).all{it==0L})
    val max=CrystalCollection.tiers(Long.MAX_VALUE)
    check(max.dropLast(1).all{it in 0..8}&&max.last()>0)
    check(TerrariumWorld(1,99).collected==99L)
    println("PASSED: 20 habitats; $totalFood food / $totalDrinks drinks / $totalRelics relics; all hid, fished at both sites, slept and climbed; base-nine and collection restore")
}
