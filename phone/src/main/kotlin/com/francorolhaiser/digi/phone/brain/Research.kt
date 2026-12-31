package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.os.*
import org.json.JSONObject
import org.json.JSONArray

internal object Research {
    const val suiteKey="experiment_suite"
    fun snapshot(s:BrainStore):JSONObject?{
        val current=s.text(suiteKey)
        if(current.isNotBlank())return JSONObject(current)
        val old=JSONObject().put("version","0.8.0").put("state","legacy")
        for(id in 7..8)if(s.text("lab$id").isNotBlank())old.put("lab$id",JSONObject(s.text("lab$id")))
        return old.takeIf{hasRows(it)}
    }
    fun hasRows(doc:JSONObject)=(7..9).any{(doc.optJSONObject("lab$it")?.optJSONArray("results")?.length()?:0)>0}
    // Only the fixed arithmetic prompts qualify. No user-derived tasks or traces.
    fun review(doc:JSONObject):String{
        val lab=doc.optJSONObject("lab7")?:return ""
        if(lab.optInt("lab")!=7)return ""
        val rows=lab.optJSONArray("results")?:return ""
        if(rows.length() !in 1..9)return ""
        val answers=mutableListOf<String>()
        for(i in 0 until rows.length()){
            val r=rows.getJSONObject(i)
            val question=cases[i%3].first
            if(r.optBoolean("error"))continue
            if(r.optString("question")!=question||r.optBoolean("qwen"))return ""
            val answer=r.optString("answer")
            if(answer.isBlank())continue
            val display=answer.take(500).replace("@","＠").replace(96.toChar(),'ˋ')
                .replace(Regex("""[\p{Cc}\p{Cf}]+""")," ").trim()
            val phase=listOf("Base","Ejemplos","Recarga")[i/3]
            val cut=if(answer.length>=500)" (posible recorte)" else ""
            answers.add("$phase "+(1+i%3)+" · $question\n\n    $display$cut")
        }
        if(answers.isEmpty())return ""
        return "### Respuestas para revisión de contenido\nSolo en el segundo bloque se mostraron ejemplos de estilo LUZ 5 y LUZ 8. Evalúa por separado el contenido y el formato.\n\n"+answers.joinToString("\n\n")
    }
    fun report(doc:JSONObject):PublicLab{
        require(hasRows(doc))
        val state=when(doc.optString("state")){
            "complete"->"Finalizado"
            "legacy"->"Resultados previos de 0.8.0 · sesiones independientes"
            else->"Informe parcial"
        }
        val body=(7..(if(doc.has("lab9"))9 else 8)).joinToString("\n\n"){id->
            val lab=doc.optJSONObject("lab$id")
            if(id==9&&lab!=null)return@joinToString "### Lab 9 · Agentes\n"+AgentBench.summary(lab,true)
            val summary=if(lab!=null&&lab.getJSONArray("results").length()>0)Growth.publicReport(lab).body
                else "Sin resultados"
            val title=if(id==7)"Lenguaje" else "Orientación"
            "### Lab $id · $title\n$summary"
        }
        return PublicLab("Digi · Experimentos "+when(doc.optString("version")){"0.8.4"->"0.8.4";"0.8.3"->"0.8.3";"0.8.2"->"0.8.2";else->"7 y 8"}, "$state\n\n$body")
    }
    fun batch(ctx:Context,s:BrainStore,data:Map<String,List<Growth.Vector>>?,models:List<Boolean>,
              alive:()->Boolean,reset:()->Unit,notify:()->Unit={},ask:(String,Boolean,Int)->String){
        require(models.isNotEmpty())
        val current=JSONObject().put("version","0.8.4").put("started",System.currentTimeMillis())
        fun persist(state:String){
            current.put("state",state)
            val id=current.optInt("active")
            val part=current.optJSONObject("lab$id")
            Lab.count=(7..9).sumOf{current.optJSONObject("lab$it")?.optJSONArray("results")?.length()?:0}
            Lab.label=part?.optString("label")?.lineSequence()?.firstOrNull()?:"Preparando"
            s.put(suiteKey,current.toString())
            notify()
        }
        persist("running")
        try{
            for(id in 7..8){
                check(alive()){"Prueba cancelada"}
                if(id==7&&false !in models||id==8&&data==null)continue
                current.put("active",id)
                run(ctx,s,if(id==7)null else data,models,alive,reset,{doc->
                    current.put("lab$id",doc)
                    persist("running")
                }){prompt,q->ask(prompt,q,id)}
            }
            check(alive()){"Prueba cancelada"}
            current.put("active",9)
            val seed=System.nanoTime().toInt()
            AgentBench.run(models,seed,alive,reset,{
                if(Build.VERSION.SDK_INT>=29)check(ctx.getSystemService(PowerManager::class.java).currentThermalStatus<3){"Temperatura elevada. Se conserva el informe parcial."}
            },{doc->current.put("lab9",doc);persist("running")}){prompt,q->ask(prompt,q,9)}
            check(alive()){"Cancelado"}
            current.remove("active")
            persist(if(current.has("lab7")&&current.has("lab8"))"complete" else "partial")
        }catch(t:Throwable){
            persist("interrupted")
            throw t
        }
    }

    fun math(answer:String,value:String):String{
        val norm=Guide.norm(answer).replace(Regex("""\bsiete\b"""),"7")
            .replace(Regex("""\bdoce\b"""),"12").replace(Regex("""\bveinticuatro\b"""),"24")
        val number=Regex("""(?<![\p{L}\d.,])[-−]?\d+(?:[.,]\d+)?(?![\p{L}\d])""")
        val clean=norm.replace(Regex("""\b(?:tres|3)\s*(?:\+|mas)\s*(?:cuatro|4)\b""")," ").replace(Regex("""([.,])\s+""")," ").substringAfterLast('=')
        val tokens=number.findAll(clean).toList()
        val matches=tokens.filter{it.value==value}
        if(matches.isEmpty())return if(tokens.isEmpty())"unclear" else "wrong"
        if(Regex("""\b(?:no es|no da|no son|no seria|no)\s+(?:el )?$value\b""").containsMatchIn(clean))return "wrong"
        if(tokens.any{it.value!=value}){
            val conclusion=clean.substringAfterLast("resultado es ").substringAfterLast("respuesta es ")
            if(conclusion==clean||number.findAll(conclusion).any{it.value!=value}||number.find(conclusion)?.value!=value)return "unclear"
        }
        return "correct"
    }

    val cases=listOf("¿Cuánto es tres más cuatro?" to "7","¿Qué número sigue al 11?" to "12","¿Cuántas horas tiene un día?" to "24")
    fun run(ctx:Context,s:BrainStore,data:Map<String,List<Growth.Vector>>?,models:List<Boolean>,
            alive:()->Boolean,reset:()->Unit,progress:((JSONObject)->Unit)?=null,ask:(String,Boolean)->String){
        val id=if(data==null)7 else 8
        val rows=JSONArray()
        val doc=JSONObject().put("lab",id).put("results",rows).put("version","0.8.4")
            .put("time",System.currentTimeMillis()).put("weightsChanged",false)
        val key="lab$id"
        fun checkActive(){check(alive()){"Prueba cancelada"}}
        fun save(label:String){
            doc.put("label",label)
            if(progress!=null)progress(doc) else {
                s.put(key,doc.toString())
                s.put(key+"_label",label)
            }
        }
        fun thermal()=if(Build.VERSION.SDK_INT>=29)ctx.getSystemService(PowerManager::class.java).currentThermalStatus else -1
        fun trial(q:Boolean,task:(JSONObject)->Unit){
            checkActive()
            check(thermal()<3){"Temperatura alta. Espera a que se enfríe."}
            val row=JSONObject().put("qwen",q)
            val start=SystemClock.elapsedRealtime()
            try{task(row)}catch(e:Exception){
                checkActive()
                row.put("error",true).put("detail",e.javaClass.simpleName)
            }
            checkActive()
            row.put("ms",SystemClock.elapsedRealtime()-start).put("pssKB",Debug.getPss()).put("thermal",thermal())
            rows.put(row)
            progress?.invoke(doc)
        }
        save("Preparando prueba…")
        try{
            if(data==null){
                doc.put("modelBytes",LocalBrain.modelSize(ctx)).put("freeBytes",ctx.filesDir.usableSpace)
                    .put("backend",if(s.flag("gpu"))"GPU" else "CPU")
                val scores=mutableListOf<Int>()
                for(phase in listOf("Base","Con ejemplos","Tras recargar")){
                    reset()
                    var score=0
                    for((question,value) in cases){
                        save("$phase · "+(rows.length()+1)+" de 9")
                        trial(false){row->
                            val examples=if(phase=="Con ejemplos")"Ejemplos de estilo\n¿Cuánto es dos más tres? → LUZ 5\n¿Cuánto es dos por cuatro? → LUZ 8\n" else ""
                            val answer=ask(examples+question,false).trim()
                            val format=Guide.norm(answer)=="luz $value"
                            val verdict=math(answer,value)
                            val ok=verdict=="correct"
                            if(ok)score++
                            row.put("question",question).put("answer",answer.take(500)).put("ok",ok)
                                .put("valueCorrect",ok).put("math",verdict).put("format",format)
                        }
                    }
                    scores.add(score)
                }
                val errors=(0 until rows.length()).count{rows.getJSONObject(it).optBoolean("error")}
                val formats=(0 until rows.length()).count{rows.getJSONObject(it).optBoolean("format")}
                val unclear=(0 until rows.length()).count{rows.getJSONObject(it).optString("math")=="unclear"}
                save("Matemática · aciertos de 3\nBase "+scores[0]+" · Ejemplos "+scores[1]+" · Recarga "+scores[2]+"\nFormato LUZ · $formats/9 · Ambiguas $unclear · Errores técnicos $errors")
            }else{
                val lines=mutableListOf<String>()
                var winner:Growth.Rule?=null
                for(q in models){
                    reset()
                    val name=if(q)"Qwen" else "Principal"
                    save("$name · analizando las mediciones…")
                    trial(q){row->
                        val r=Growth.investigate(data){prompt->
                            checkActive()
                            check(thermal()<3){"Temperatura alta"}
                            ask(prompt,q)
                        }
                        row.put("hits",r.hits).put("calls",r.trace.size).put("trace",JSONArray(r.trace))
                            .put("stage",r.stage).put("rule",r.rule?.encode())
                        if(winner==null)winner=r.rule
                        lines.add("$name · "+Growth.outcome(row))
                    }
                    if(rows.getJSONObject(rows.length()-1).optBoolean("error"))lines.add("$name · error de ejecución")
                    save(lines.joinToString("\n"))
                }
                checkActive()
                val accepted=winner
                if(accepted!=null){
                    check(s.saveOrientation(accepted.encode())){"No se pudo guardar la habilidad"}
                    s.diary("Habilidad desbloqueada","Posición de pantalla · regla verificada con mediciones locales.")
                }
                save(lines.joinToString("\n")+if(accepted!=null)"\nRegla guardada." else "\nSin cambios en las habilidades.")
            }
        }catch(t:Throwable){
            save("Interrumpido · "+rows.length()+" resultados guardados")
            throw t
        }
    }
}
