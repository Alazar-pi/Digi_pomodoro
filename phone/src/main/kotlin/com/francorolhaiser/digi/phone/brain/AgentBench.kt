package com.francorolhaiser.digi.phone.brain

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

internal object AgentBench {
    // No real tools, profile data or persisted chat. Answers are inert text.
    val labels=listOf("Nombres","Descripciones","Índices","Argumentos","Interpretación","Navegación","Dos acciones","Recuperación","Relevo")
    private data class Tool(val name:String,val hint:String,val goal:String,val key:String,val value:String)
    private val tools=listOf(
        Tool("carga","porcentaje de batería","averiguar cuánta energía queda","celda","74"),
        Tool("luz","iluminación en lux","medir la claridad del ambiente","mesa","183"),
        Tool("alarma","hora del despertador","saber a qué hora sonará el aviso","lunes","08:20"),
        Tool("agenda","hora de una reunión","consultar cuándo comienza una cita","taller","17:45"),
        Tool("nota","contenido de un apunte","leer un recordatorio escrito","viaje","mapa"),
        Tool("archivo","tamaño de un documento","obtener cuánto espacio ocupa un fichero","plano","512")
    )
    private val groups=listOf("sensores","tiempo","documentos")
    fun total(models:Int)=(if(models==2)9 else 8)*tools.size*models
    private fun model(q:Boolean)=if(q)"Qwen" else "Principal"
    private fun rows(a:JSONArray)=(0 until a.length()).map{a.getJSONObject(it)}
    fun summary(doc:JSONObject,full:Boolean):String{
        val results=rows(doc.getJSONArray("results"))
        if(results.isEmpty())return "Sin datos"
        return results.groupBy{it.getBoolean("qwen")}.map{(q,list)->
            val score=list.count{it.optBoolean("ok")}
            val errors=list.count{it.optBoolean("error")}
            val header=model(q)+" · $score/"+list.size+" · errores técnicos $errors"
            if(!full)header else header+"\n"+list.groupBy{it.getInt("group")}.map{(g,rs)->
                val hits=rs.count{it.optBoolean("ok")}
                val fmt=rs.count{it.optString("reason")=="format"}
                val wrong=rs.count{it.optString("reason")=="choice"}
                val prior=rs.count{it.optString("reason")=="prior"}
                val ms=rs.map{it.optLong("ms").coerceIn(0,360000)}.average().toLong()
                labels[g]+" $hits/"+rs.size+" · formato $fmt · decisión $wrong · "+ms+" ms"+
                    (if(g==8)" · origen "+model(!q)+" falló $prior" else "")
            }.joinToString("\n")
        }.joinToString("\n\n")
    }
    fun run(models:List<Boolean>,seed:Int,alive:()->Boolean,reset:()->Unit,checkHeat:()->Unit,
            progress:(JSONObject)->Unit,ask:(String,Boolean)->String):JSONObject{
        val results=JSONArray()
        val doc=JSONObject().put("lab",9).put("seed",seed).put("results",results).put("total",total(models.size))
        val handoff=mutableMapOf<Pair<Boolean,Int>,String>()
        fun guard(){check(alive()){"Cancelado"};checkHeat()}
        fun emit(label:String){doc.put("label",label);progress(doc)}
        fun one(q:Boolean,g:Int,i:Int){
            guard()
            val t=tools[i]
            val choices=tools.shuffled(Random(seed+i*31))
            val trace=JSONArray()
            val row=JSONObject().put("qwen",q).put("group",g).put("case",i).put("trace",trace)
            val start=System.nanoTime()
            var reason="choice"
            fun call(p:String):String{
                guard()
                val raw=ask(p,q).trim().take(360)
                trace.put(JSONObject().put("prompt",p).put("answer",raw))
                return raw.substringAfterLast("</think>").trim().trim(96.toChar()).removePrefix("json\n").trim()
            }
            fun pick(goal:String,opts:List<String>,expected:String,details:Boolean=false,numeric:Boolean=false):Boolean{
                val menu=opts.mapIndexed{n,name->
                    val hint=tools.find{it.name==name}?.hint
                    (if(numeric)" "+(n+1)+". " else "")+name+if(details&&hint!=null)" ($hint)" else ""
                }.joinToString(" | ")
                val a=Guide.norm(call("$goal\nOpciones: $menu\nElige una. Responde solo con el "+if(numeric)"número." else "nombre.")).trim('"',' ')
                val selected=if(numeric)opts.getOrNull((a.toIntOrNull()?:0)-1) else opts.find{it==a}
                reason=if(selected==null)"format" else "choice"
                return selected==expected
            }
            fun interpret(value:String):Boolean{
                val answer=call("Resultado de ${t.name} para ${t.key}: valor=$value. Referencia interna=901. Devuelve solo el valor sin unidades.")
                return Guide.norm(answer)==Guide.norm(t.value)
            }
            val names=choices.map{it.name}
            val goal="Objetivo: "+t.goal+"."
            row.put("expectedTool",t.name).put("expectedKey",t.key).put("expectedValue",t.value)
            val ok=try{
                when(g){
                    0,1,2->pick(goal,names,t.name,g!=0,g==2)
                    3->{
                        val raw=call("$goal Identificador «"+t.key+"». Funciones: "+names.joinToString()+
                            ". Responde solo JSON con dos campos: herramienta (nombre exacto) y clave (identificador).")
                        val j=runCatching{JSONObject(raw)}.getOrNull()
                        if(j==null||j.length()!=2||!j.has("herramienta")||!j.has("clave")){reason="format";false}
                        else if(j.optString("herramienta")!=t.name||j.optString("clave")!=t.key)false
                        else{
                            // Resolve only an exact match in the six-entry synthetic catalog.
                            handoff[q to i]=t.value
                            true
                        }
                    }
                    4->interpret(t.value)
                    5->pick(goal+" Elige carpeta.",groups.shuffled(Random(seed+i)),groups[i/2])&&
                        pick(goal+" Carpeta "+groups[i/2]+".",names.filter{n->tools.indexOfFirst{it.name==n}/2==i/2},t.name,true)&&
                        pick(goal+" Abre «"+t.key+"».",choices.map{it.key},t.key)
                    6->{
                        val next=tools[(i+3)%6]
                        val both="$goal Después, "+next.goal+"."
                        pick("$both Elige la primera función.",names,t.name,true)&&
                            pick("$both Ya se ejecutó "+t.name+" con resultado "+t.value+". Elige solo la siguiente.",names,next.name,true)
                    }
                    7->pick(goal+" La función "+tools[(i+1)%6].name+" devolvió un error. Prueba una distinta.",names,t.name,true)
                    else->{
                        val value=handoff[!q to i]
                        if(value==null){reason="prior";false}else interpret(value)
                    }
                }
            }catch(e:Exception){
                guard()
                reason="runtime";row.put("error",true).put("detail",e.javaClass.simpleName);false
            }
            guard()
            row.put("ok",ok).put("reason",if(ok)"ok" else reason).put("ms",(System.nanoTime()-start)/1000000)
            results.put(row)
            emit(model(q)+" · "+labels[g]+" · "+results.length()+" de "+doc.getInt("total"))
        }
        emit("Preparando tareas simuladas")
        for(q in models){
            reset()
            for(g in 0..7)for(i in tools.indices.shuffled(Random(seed+g)))one(q,g,i)
        }
        if(models.size==2)for(q in models.reversed())for(i in tools.indices)one(q,8,i)
        emit(summary(doc,false))
        return doc
    }
}
