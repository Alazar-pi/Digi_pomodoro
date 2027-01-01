package com.francorolhaiser.digi.phone.brain

import org.json.*

/** A closed world. Only names and synthetic observations cross the model boundary. */
internal object Intensive {
    fun catalog(p:Probe,row:JSONObject,ask:(String,Boolean)->String){
        val k=p.variant
        val en=k in listOf("inglés","native_en","prompt_en")
        val native=k in listOf("nativa","native_en","nativa_breve")
        val ids=when(k){
            "verbo"->listOf("leer_bateria","medir_luz","leer_agenda","leer_nota")
            "inglés","native_en"->listOf("battery","light","calendar","read_note")
            else->listOf("bateria","luz","agenda","nota")
        }
        val descriptions=when(k){
            "breve","nativa_breve"->listOf("Carga","Iluminación","Citas","Apuntes")
            "detallada"->listOf("Consulta la carga restante del teléfono","Mide iluminación con el sensor","Busca eventos y citas por fecha","Lee el texto guardado de un apunte")
            "native_en"->listOf("Remaining charge","Ambient light","Calendar events","Read a saved note")
            else->List(4){""}
        }
        val order=List(4){(it+p.index)%4}
        val target=if(p.index<4)3 else 2
        val task=if(en)if(target==3)"Read a saved note." else "Check the next appointment."
            else if(target==3)"Lee un apunte." else "Consulta la próxima cita."
        val menu=order.joinToString(", "){ids[it]+if(descriptions[it].isEmpty())"" else " ("+descriptions[it]+")"}
        val prompt=when{
            native->if(en)"$task Call exactly one function." else "$task Llama a una sola función."
            k=="json"->"$task Elige entre $menu. Devuelve JSON con una clave llamada herramienta."
            en->"$task Choose from $menu. Return only the name."
            else->"$task Elige entre $menu. Devuelve solo el nombre."
        }
        if(native)row.put("menu",JSONObject().apply{order.forEach{put(ids[it],descriptions[it])}})
        row.put("expected",ids[target]).put("position",order.indexOf(target)).put("order",JSONArray(order.map{ids[it]}))
        val raw=ask(prompt,native)
        val id=if(k=="json")runCatching{JSONObject(raw).getString("herramienta")}.getOrNull() else Guide.norm(raw)
        if(id in ids)row.put("verdict",if(id==ids[target])"ok" else "wrong")
    }

    fun agent(p:Probe,row:JSONObject,ask:(String,Boolean)->String){
        val keys=Matrix.actions.keys.toList()
        val path=MutableList(p.n){keys[(p.index+it*5+1)%keys.size]}
        val tools=Matrix.actions+mapOf("respaldo" to "leer una copia de la nota","pedir" to "pedir el dato faltante",
            "imposible" to "informar que la tarea es imposible","fin" to "terminar sin repetir una tarea completa")
        val goals=path.map{Matrix.actions.getValue(it)}.toMutableList()
        val last=p.n-1
        when(p.index){
            1->{path[last]="respaldo";goals[last]="leer el apunte (el lector falló, hay una copia disponible)"}
            2->{path[last]="pedir";goals[last]="pedir la fecha que falta para una cita"}
            3->{path[last]="imposible";goals[last]="medir humedad sin sensor ni datos, o indicar que es imposible"}
            4->if(last>0){
                path[last-1]="bateria";goals[last-1]="consultar la carga"
                path[last]=if(p.n%2==0)"luz" else "nota"
                goals[last]="si la carga supera 50 % medir luz y si no leer la nota"
            }else goals[0]="leer el apunte usando el lector o su copia"
        }
        val goal=goals.joinToString(" y después ")
        row.put("menu",JSONObject(tools)).put("expected",JSONArray(path)).put("goal",goal)
        val history=mutableListOf<String>()
        val plan=if(p.variant=="plan"){
            val raw=ask("Planifica en orden: $goal. Herramientas: $tools. Devuelve solo los nombres separados por comas.",false)
            raw.split(",").map{Guide.norm(it)}.also{row.put("plan",JSONArray(it))}
        }else null
        for(step in path.indices){
            val prior=history.joinToString()
            val prompt=when(p.variant){
                "individual"->"Paso actual: "+goals[step]+". Último resultado: "+history.lastOrNull().orEmpty()
                "feedback"->"Objetivo: $goal. Resultados verificados: $prior. Quedan "+(p.n-step)+" pasos. Usa los resultados."
                else->"Objetivo: $goal. Ejecutados: "+history.map{it.substringBefore("=")}+". Último dato: "+history.lastOrNull().orEmpty()
            }
            val answer=if(plan!=null)plan.getOrNull(step).orEmpty() else ask("$prompt Llama solo a la siguiente función.",true)
            val id=Guide.norm(answer)
            if(id!=path[step]&&!(p.index==4&&last==0&&id=="respaldo")){
                row.put("failedAt",step+1)
                if(id in tools)row.put("verdict","wrong")
                return
            }
            val value=if(id=="bateria"&&p.index==4&&p.n%2==1)"25 %" else Matrix.values.getOrNull(keys.indexOf(id))?:"confirmado"
            history.add("$id=$value")
            row.put("completed",step+1).put("results",JSONArray(history))
        }
        if(plan!=null&&plan.size!=p.n){row.put("extra",true);return}
        if(p.variant=="feedback"){
            val end=ask("Objetivo: $goal. Ejecutado: "+history.joinToString()+". Elige la siguiente función o fin si ya terminaste.",true)
            row.put("stopped",end=="fin")
            if(end!="fin"){if(end in tools)row.put("verdict","wrong");return}
        }
        row.put("verdict","ok")
    }
}
