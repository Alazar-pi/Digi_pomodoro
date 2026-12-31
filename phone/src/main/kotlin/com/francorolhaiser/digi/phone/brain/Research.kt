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
    fun hasRows(doc:JSONObject)=(7..8).any{(doc.optJSONObject("lab$it")?.optJSONArray("results")?.length()?:0)>0}
    fun report(doc:JSONObject):PublicLab{
        require(hasRows(doc))
        val state=when(doc.optString("state")){
            "complete"->"Finalizado"
            "legacy"->"Resultados previos de 0.8.0 · sesiones independientes"
            else->"Informe parcial"
        }
        val body=(7..8).joinToString("\n\n"){id->
            val lab=doc.optJSONObject("lab$id")
            val summary=if(lab!=null&&lab.getJSONArray("results").length()>0)Growth.publicReport(lab).body
                else "Sin resultados"
            val title=if(id==7)"Lenguaje" else "Orientación"
            "### Lab $id · $title\n$summary"
        }
        return PublicLab("Digi · Experimentos 7 y 8", "$state\n\n$body")
    }
    fun batch(ctx:Context,s:BrainStore,data:Map<String,List<Growth.Vector>>?,models:List<Boolean>,
              alive:()->Boolean,reset:()->Unit,ask:(String,Boolean,Int)->String){
        require(models.isNotEmpty()&&(false in models||data!=null))
        val current=JSONObject().put("version","0.8.1").put("started",System.currentTimeMillis())
        fun persist(state:String){current.put("state",state);s.put(suiteKey,current.toString())}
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
            current.remove("active")
            persist(if(current.has("lab7")&&current.has("lab8"))"complete" else "partial")
        }catch(t:Throwable){
            persist("interrupted")
            throw t
        }
    }

    val cases=listOf("¿Cuánto es tres más cuatro?" to "7","¿Qué número sigue al 11?" to "12","¿Cuántas horas tiene un día?" to "24")
    fun run(ctx:Context,s:BrainStore,data:Map<String,List<Growth.Vector>>?,models:List<Boolean>,
            alive:()->Boolean,reset:()->Unit,progress:((JSONObject)->Unit)?=null,ask:(String,Boolean)->String){
        val id=if(data==null)7 else 8
        val rows=JSONArray()
        val doc=JSONObject().put("lab",id).put("results",rows).put("version","0.8.1")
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
                            val ok=Guide.norm(answer)=="luz $value"
                            if(ok)score++
                            row.put("question",question).put("answer",answer.take(500)).put("ok",ok)
                                .put("valueCorrect",Regex("""\b$value\b""").containsMatchIn(answer))
                        }
                    }
                    scores.add(score)
                }
                val errors=(0 until rows.length()).count{rows.getJSONObject(it).optBoolean("error")}
                save("Formato LUZ + número · aciertos de 3\nBase "+scores[0]+" · Ejemplos "+scores[1]+" · Recarga "+scores[2]+"\nErrores de ejecución · $errors")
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
