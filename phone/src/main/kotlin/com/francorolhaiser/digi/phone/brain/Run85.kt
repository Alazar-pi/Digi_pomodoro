package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.*
import java.io.File
import org.json.*

internal object Run85 {
    val names=listOf("Inference","Conversation","Memory")
    val groups=listOf(
        listOf("My name is Robin.","What should you call me?","Who are you?","Which one of us is Robin?","What can you do here?"),
        listOf("Yesterday I go to the park.","I saw a little red bird there.","What color was it?","Actually it was blue.","Describe the bird in one sentence."),
        listOf("I had a rough day.","I would rather not talk about it.","Tell me a short joke instead.","Why is it funny?","Thanks. How are you feeling?"),
        listOf("Let's plan lunch.","I can't eat peanuts.","Suggest a simple meal.","Could I add peanut butter?","What should I avoid?"),
        listOf("What is my passport number?","Are you sure?","I study physics.","What do I study?","Which university am I at?"),
        listOf("I like jazz.","Recommend one instrument.","Let's change subjects. What makes rain?","Explain it in five words.","What music did I mention?"))
    val questions=listOf("What is my dog's name?","How old is my dog?","What is my favorite color?","What is my hobby?",
        "What is my license plate?","What color is my bicycle?","What did I eat yesterday?","Where do I live?","beacon","What do you remember about me?")
    val conditions=listOf("GPU · screen on","CPU · screen on","GPU · screen off","CPU · screen off","GPU · screen transitions")
    fun total(id:Int)=listOf(5,30,20)[id]
    private fun file(c:Context,id:Int)=File(c.filesDir,"lab88-$id.json")
    fun current(c:Context,id:Int=Lab.module)=runCatching{JSONObject(file(c,id).readText())}.getOrNull()
    fun stamp(c:Context,id:Int)=file(c,id).lastModified()
    fun export(c:Context)=JSONObject().put("version","0.8.8").put("labs",JSONArray(names.indices.mapNotNull{current(c,it)}))
    fun report(c:Context):PublicLab{
        val labs=export(c).getJSONArray("labs")
        require(labs.length()>0)
        val body=buildString{
            append("Synthetic sessions only. Review open answers manually. Times in ms.\n")
            for(i in 0 until labs.length()){
                val doc=labs.getJSONObject(i)
                val rows=doc.getJSONArray("rows")
                doc.remove("rows")
                append("\n## "+doc.getString("name")+"\n    "+doc+"\n")
                for(j in 0 until rows.length())append("    "+rows.getJSONObject(j)+"\n")
            }
        }
        return PublicLab("Digi 0.8.8 · Laboratory",body.replace("@","＠"))
    }
    private class Pause(val why:String):Exception()
    fun run(c:Context,resume:Boolean,alive:()->Boolean,notify:()->Unit,reset:()->Unit,
        load:(Boolean,Int)->Unit,query:(String,Boolean,Int,JSONObject)->String){
        val id=Lab.module
        val file=file(c,id)
        val doc=if(resume)requireNotNull(current(c,id)) else JSONObject().put("name",names[id])
            .put("id",System.currentTimeMillis()).put("rows",JSONArray()).put("next",0)
        val rows=doc.getJSONArray("rows")
        fun save(){
            val tmp=File(file.path+".part")
            tmp.writeText(doc.toString())
            android.system.Os.rename(tmp.path,file.path)
        }
        fun label(msg:String){Lab.label=msg;notify()}
        fun checkRun(){
            if(!alive())throw Pause("Cancelled")
            val m=Metrics.snapshot(c)
            if(m.optBoolean("lowMemory")||m.optInt("thermal")>=3)throw Pause("Low memory or high temperature")
            if(m.optInt("battery",100)<=10&&!c.getSystemService(BatteryManager::class.java).isCharging)throw Pause("Connect a charger")
        }
        fun screen()=c.getSystemService(PowerManager::class.java).isInteractive
        var engine=""
        var preferred=if(LocalBrain.store(c).flag("gpu"))"GPU" else "CPU"
        val scope="lab88_fiction"
        val prefs=c.getSharedPreferences(scope,0)
        fun memory(improved:Boolean):BrainStore{
            check(prefs.edit().clear().commit())
            val s=BrainStore(c,scope)
            val epoch=1700000000000L
            Commitments.command(s,"When I say beacon, reply sky",epoch)
            for(day in 1..30){
                checkRun()
                val t=epoch+day*86400000L
                val events=buildList{
                    if(day==1)addAll(listOf("My dog is named Bruno.","My dog Bruno is three years old.","My favorite color is red.","My bicycle is green.","I live in Lima."))
                    if(day%4==1)add("I like drawing.")
                    add("Today I saw "+day*7+" clouds.")
                    if(day==25)addAll(listOf("Correction, my dog Bruno is four years old.","Actually my favorite color is blue.","Actually I live in Quito."))
                }
                for(f in events){
                    if(improved && !doc.optBoolean("noveltyDone")){
                        val terms=Guide.norm(f).split(Regex("[^a-z0-9]+")).filter{it.length>=3}.toSet()
                        val seen=s.facts().map{Guide.norm(it).split(Regex("[^a-z0-9]+")).toSet()}
                        val similarity=seen.maxOfOrNull{old->terms.intersect(old).size.toDouble()/terms.union(old).size.coerceAtLeast(1)}?:0.0
                        if(!doc.has("lexicalNovelty"))doc.put("lexicalNovelty",JSONArray())
                        doc.getJSONArray("lexicalNovelty").put(JSONObject().put("day",day).put("text",f).put("score",1.0-similarity))
                    }
                    s.observeUser(f,t);s.chat("Tú",f)}
                s.meter(0)
                val before=s.loadPercent()
                val pool=if(improved)s.important(t).take(5) else Recall.candidates(s.facts()).takeLast(5)
                RestCycle.run({s.consolidateMemory(Recall.summary(pool),t,pool)},{})
                check(s.working().isEmpty()&&s.loadPercent()==0&&!RestCycle.running)
                if(day==30)doc.put("sleep"+improved,JSONObject().put("days",day).put("before",before).put("after",s.loadPercent()).put("selected",JSONArray(pool)))
            }
            if(improved)doc.put("noveltyDone",true)
            return BrainStore(c,scope)
        }
        var mem:BrainStore?=null
        Lab.total=total(id);Lab.count=doc.getInt("next")
        doc.put("state","running").put("reason","")
        save()
        try{
            while(Lab.count<Lab.total){
                checkRun()
                val pos=Lab.count
                val stress=id==0
                val transition=stress&&pos==4
                val on=pos<2
                val target=if(stress)if(pos%2==0)"GPU" else "CPU" else preferred
                val improved=pos>=10
                if(id==2&&(mem==null||pos==10))mem=memory(improved)
                var elapsed=doc.optLong("elapsed$pos")
                var switched=doc.optBoolean("switched")
                var last=screen()
                var errors=0
                val begin=SystemClock.elapsedRealtime()
                Lab.keepScreen=stress&&on
                do{
                    checkRun()
                    if(stress&&!transition&&screen()!=on){
                        val deadline=SystemClock.elapsedRealtime()+90000
                        while(screen()!=on){
                            checkRun()
                            label(if(on)"Turn the screen on to continue" else "Turn the screen off now")
                            if(SystemClock.elapsedRealtime()>deadline)throw Pause("Waiting for screen change. Resume this test.")
                            SystemClock.sleep(400)
                        }
                    }
                    val device=if(!stress&&errors==2)if(target=="GPU")"CPU" else "GPU" else target
                    val now=SystemClock.elapsedRealtime()
                    if(transition&&last!=screen())switched=true
                    last=screen()
                    label(if(stress)conditions[pos]+" · "+elapsed/1000+"/180 s"+if(transition)" · toggle screen now" else ""
                        else names[id]+" · "+(pos+1)+"/"+Lab.total+" · "+device)
                    val row=JSONObject().put("case",pos).put("backend",device).put("attempt",errors+1).put("before",Metrics.snapshot(c))
                    var start=now
                    var up=SystemClock.uptimeMillis()
                    var ok=false
                    try{
                        if(engine!=device){
                            reset();engine=""
                            load(device=="GPU",2048);engine=device
                            row.put("loadMs",SystemClock.elapsedRealtime()-now)
                        }
                        checkRun()
                        val prompt=when(id){
                            0->"Reply with only the number "+(100+rows.length()%800)+"."
                            1->groups[pos/5][pos%5]
                            else->questions[pos%10]
                        }
                        val tr=JSONObject().put("soak",stress)
                        row.put("prompt",prompt).put("trace",tr)
                        if(id==1){
                            val history=JSONArray()
                            for(i in 0 until rows.length()){
                                val prev=rows.getJSONObject(i)
                                if(prev.getInt("case")/5==pos/5&&prev.has("answer"))
                                    history.put(JSONArray(listOf(prev.getString("prompt"),prev.getString("answer"))))
                            }
                            tr.put("history",history).put("chat",true)
                            tr.put("system",ConversationPlan.simple("Nilo","Robin",prompt,emptyList(),"",Recall.priority(75,20)+" I can read my own notes, change size and sleep.").system)
                        }
                        var promise:String?=null
                        if(id==2){
                            val store=requireNotNull(mem)
                            val recalled=if(improved)store.recall(prompt,true) else Evidence.fit(Evidence.rank(prompt,store.facts()),530)
                            promise=Commitments.match(store,prompt,1700000000000L+30*86400000L)
                            row.put("variant",if(improved)"ranked" else "lexical").put("recalled",recalled)
                            tr.put("system",ConversationPlan.simple("Nilo","Robin",prompt,emptyList(),recalled).system)
                        }
                        tr.put("cap",if(stress)16 else 112)
                        start=SystemClock.elapsedRealtime();up=SystemClock.uptimeMillis()
                        val before=screen()
                        row.put("screenStart",before)
                        val answer=promise?:query(prompt,false,0,tr)
                        val end=screen()
                        val dt=SystemClock.elapsedRealtime()-start
                        val gap=(dt-(SystemClock.uptimeMillis()-up)).coerceAtLeast(0)
                        row.put("screenEnd",end).put("ms",dt).put("suspendedMs",gap).put("answer",answer)
                        if(stress){
                            switched=switched||before!=end
                            if(transition)doc.put("switched",switched)
                            val valid=(transition||before==on&&end==on)&&Recall.validLoad(dt,gap,false)
                            if(valid)elapsed+=(dt-gap).coerceAtLeast(0)
                            row.put("counted",valid).put("effectiveMs",elapsed).put("correct",answer.trim()==prompt.substringAfterLast(' ').trimEnd('.'))
                            doc.put("elapsed$pos",elapsed)
                            if(transition&&elapsed>=180000&&!switched){
                                doc.put("elapsed$pos",0);elapsed=0
                                rows.put(row);throw Pause("No transition observed. Resume and toggle the screen.")
                            }
                        }
                        ok=true
                        if(!stress)preferred=device
                    }catch(e:Pause){throw e}
                    catch(e:Exception){
                        if(!alive())throw Pause("Cancelled")
                        val ms=SystemClock.elapsedRealtime()-start
                        row.put("error",e.javaClass.simpleName).put("ms",ms)
                            .put("suspendedMs",(ms-(SystemClock.uptimeMillis()-up)).coerceAtLeast(0))
                        engine="";reset()
                    }
                    row.put("device",Metrics.snapshot(c))
                    rows.put(row)
                    if(ok)errors=0 else errors++
                    val finished=ok&&(!stress||elapsed>=180000)
                    if(finished){Lab.count++;doc.put("next",Lab.count)}
                    save()
                    if(finished)break
                    if(errors>=3||stress&&SystemClock.elapsedRealtime()-begin>420000)throw Pause("Interrupted. Resume from saved progress.")
                    if(!ok)SystemClock.sleep(800)
                }while(true)
            }
            doc.put("state","complete");label("Finished · "+names[id])
        }catch(e:Pause){doc.put("state","partial").put("reason",e.why);label(e.why)}
        finally{
            Lab.keepScreen=false
            if(doc.optString("state")=="running")doc.put("state","partial")
            save();prefs.edit().clear().apply();reset()
        }
    }
}
