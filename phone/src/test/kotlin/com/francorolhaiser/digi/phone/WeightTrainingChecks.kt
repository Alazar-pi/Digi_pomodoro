package com.francorolhaiser.digi.phone

import com.francorolhaiser.digi.phone.brain.*
import java.io.File
import kotlin.math.abs

object WeightTrainingChecks {
    @JvmStatic fun main(args:Array<String>){
        val root=File(args[0])
        val model=TinyDecoder(File(root,"stories15M.bin").inputStream(),File(root,"tokenizer.bin").inputStream())
        val f=model.context("Task: trim lowercase remove empty duplicates sort. Steps:"){true}.second
        check(f.hidden.all{it.isFinite()}&&f.base.all{it.isFinite()})
        println("base logits: "+f.base.toList())
        val adapter=ExplorerAdapter()
        val target=Target(f,0)
        val analytic=adapter.gradient(target)
        val j=ExplorerAdapter.R*ExplorerAdapter.D
        val plus=ExplorerAdapter(adapter.values.copyOf().also{it[j]+=.001f})
        val minus=ExplorerAdapter(adapter.values.copyOf().also{it[j]-=.001f})
        val numerical=(plus.loss(target)-minus.loss(target))/.002f
        check(abs(analytic[j]-numerical)<.002f){"gradient mismatch ${analytic[j]} $numerical"}
        val recipes=RecipeLab.challenges.map{ch->
            val proposed=ExplorerTask.generate(model,adapter,ch,0,{true},kotlin.random.Random(37))
            BoundedDiscovery.improve(ch,proposed){true}.also{println("Discovered "+it.id+" · "+RecipeLab.verify(it).passed+" cases")}
        }
        check(recipes.all{RecipeLab.verify(it).accepted})
        val r=SleepLearning.train(model,adapter,recipes){true}
        println("weights changed=${r.changed}/${ExplorerAdapter.COUNT}; holdout loss ${r.lossBefore} -> ${r.lossAfter}; functional ${r.functionalBefore} -> ${r.functionalAfter}/${r.total}; accepted=${r.accepted}")
        check(r.accepted&&r.changed>0&&r.lossAfter<r.lossBefore)
        check(adapter.values.contentEquals(ExplorerAdapter().values)){"base adapter mutated"}
        check(r.functionalAfter>r.functionalBefore){"no functional improvement"}
        check(ExplorerAdapter(r.candidate.values.copyOf()).values.contentEquals(r.candidate.values))
        check(runCatching{SleepLearning.train(model,adapter,recipes){false}}.isFailure)
        var live=ExplorerAdapter()
        for(n in 1..recipes.size){
            val beforeWeights=live.values.copyOf()
            val step=SleepLearning.train(model,live,recipes.take(n)){true}
            check(live.values.contentEquals(beforeWeights))
            println("Incremental sleep $n: loss ${step.lossBefore} -> ${step.lossAfter}; functional ${step.functionalBefore} -> ${step.functionalAfter}/${step.total}; accepted=${step.accepted}")
            if(step.accepted)live=ExplorerAdapter(step.candidate.values.copyOf())
        }
        check(!live.values.contentEquals(adapter.values))
        println("WEIGHT TRAINING CHECKS PASSED")
    }
}
