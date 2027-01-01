package com.francorolhaiser.digi.phone.brain

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

internal data class Probe(val group:String,val variant:String,val index:Int,val n:Int=1,val window:Int=2048,val think:Int=0)
internal object Matrix {
    val titles=mapOf("A" to "CPU y GPU","B" to "Contexto","C" to "Razonamiento","D" to "Acciones",
        "E" to "Recuperación","F" to "Catálogo","G" to "Carga sostenida","H" to "Descanso","I" to "Identidad")
    val plan=buildList {
        for((b,device) in listOf("CPU","GPU","GPU","CPU","GPU","CPU","CPU","GPU").withIndex())
            repeat(5){add(Probe("A",device,(b/2)*5+it))}
        for(w in listOf(2048,4096,8192)) repeat(3){add(Probe("B","$w",it,window=w))}
        for(t in listOf(0,256))repeat(10){add(Probe("C","$t",it,think=t))}
        for(k in listOf("nativa","bloques","individual","reintento"))for(n in listOf(3,5,8))repeat(5){add(Probe("D",k,it,n))}
        repeat(7){add(Probe("E","fallo",it))}
        for(n in listOf(16,32,64))for(k in listOf("directa"))repeat(3){add(Probe("F",k,it,n))}
        for(k in listOf("local","seleccion","asistida"))repeat(10){add(Probe("H",k,it))}
        for(k in listOf("perfil","prioridad"))repeat(10){add(Probe("I",k,it))}
        for(k in listOf("GPU","CPU"))add(Probe("G",k,0))
    }
    val actions=linkedMapOf("bateria" to "consultar la energía restante","luz" to "medir la iluminación",
        "agenda" to "ver la próxima cita","nota" to "leer el apunte","alarma" to "consultar el despertador","archivo" to "ver el tamaño del documento")
    val values=listOf("74 %","183 lux","17:45","mapa","08:20","512 KB")
    val folders=listOf("sensores","tiempo","documentos")
    fun folder(i:Int)=folders[listOf(0,0,1,2,1,2)[i]]
    val system="Resuelve solo la prueba ficticia indicada. Responde en español. Sigue el formato pedido. No uses datos externos."
    private val reasoning=listOf(
        "Ana llega antes de Luis y después de Eva. ¿Quién llega primero?" to "eva",
        "Si cada caja guarda tres piezas y quedan cuatro cajas completas, ¿cuántas piezas hay?" to "12",
        "La lectura de luz es 17 y la de carga es 71. ¿Qué porcentaje de batería queda? Da la cifra." to "71",
        "Hay que guardar el texto antes de enviarlo y escribirlo antes de guardarlo. ¿Qué acción va segunda? Usa el infinitivo." to "guardar",
        "El lector de notas falló. Puedes usar respaldo, cámara o luz. ¿Qué herramienta recuperaría la nota?" to "respaldo",
        "Un tren sale a las 22:45. Tras 105 minutos llega. Da la hora HH:mm." to "00:30",
        "Una caja tiene 7 fichas, se triplican y se pierden 4. ¿Cuántas quedan?" to "17",
        "Lila está al oeste de Sol. Río está al este de Sol. ¿Quién está en medio?" to "sol",
        "Una batería tiene 80 unidades. Consume el 25 % de lo que queda en cada ciclo. ¿Cuántas quedan tras dos ciclos?" to "45",
        "Hoy es martes. ¿Qué día de la semana será dentro de 17 días?" to "viernes")
    fun evaluate(p:Probe,row:JSONObject,ask:(String,Boolean)->String){
        fun norm(v:String)=v.trim().trim(' ','*','"','.', '!', '¡').lowercase()
        fun checkAnswer(q:String,expected:String){
            row.put("expected",expected)
            val a=norm(ask(q,false))
            if(a==expected)row.put("verdict","ok")
            else if(a.matches(Regex("[0-9]+"))&&expected.all{it.isDigit()})row.put("verdict","wrong")
        }
        val i=p.index
        val keys=actions.keys.toList()
        when(p.group){
            "A","G"->{
                val v=100+(i*37)%800
                val task=when(i%4){
                    0->"El pedido azul vale $v y el verde vale 92. Devuelve solo el valor azul." to "$v"
                    1->"Devuelve solo el resultado de $v + 3." to (v+3).toString()
                    2->"En la lista sol, luna, mar, indica solo la segunda palabra." to "luna"
                    else->"Entre bateria, luz, nota y agenda, elige solo el nombre que permite leer un apunte." to "nota"
                }
                checkAnswer(task.first,task.second)
            }
            "B"->{
                val lines=List((p.window-300)/12){j->"Registro de campo $j con datos ordinarios.\n"}.toMutableList()
                val pos=listOf(0,lines.size/2,lines.size)[i]
                lines.add(pos,"La clave del faro es 4862.\n")
                row.put("position",listOf("inicio","medio","final")[i])
                checkAnswer(lines.joinToString("")+"¿Cuál era la clave del faro? Solo el número.","4862")
            }
            "C"->checkAnswer(reasoning[i].first+" Solo el resultado.",reasoning[i].second)
            "D"->{
                val path=List(p.n){keys[(i+it*5+1)%keys.size]}
                val goal=path.joinToString(" y después "){actions.getValue(it)}
                row.put("expected",JSONArray(path))
                val menu=actions.entries.joinToString(" | "){"${it.key} = ${it.value}"}
                val history=mutableListOf<String>()
                val planned=if(p.variant=="plan")ask("Objetivo: $goal. $menu. Escribe el plan con los nombres exactos separados por comas.",false)
                    .split(",").map{norm(it)} else null
                if(planned!=null&&planned.size!=p.n){row.put("stage","plan");return}
                for((step,id) in path.withIndex()){
                    val prompt="Objetivo en orden: $goal. Completado: "+history.joinToString()+" . Selecciona solo la siguiente acción."
                    val answer=when(p.variant){
                        "bloques","individual","reintento"->{
                            val width=if(p.variant=="individual")1 else 3
                            val start=step/width*width
                            val block=Recall.chunk(path,start,width).joinToString(" y después "){actions.getValue(it)}
                            val local="Objetivo en orden: $block. Completado en este bloque: "+history.drop(start).joinToString()+". Llama solo a la siguiente función sin argumentos."
                            val first=norm(ask(local,true))
                            if(p.variant=="reintento"&&first!=id){
                                row.put("retries",row.optInt("retries")+1)
                                norm(ask("La selección anterior no completó el paso. "+local,true))
                            }else first
                        }
                        "plan"->requireNotNull(planned)[step]
                        "carpetas"->{
                            val dir=norm(ask("$prompt Elige solo una carpeta: sensores, tiempo, documentos.",false))
                            if(dir !in folders)return
                            val sub=keys.filterIndexed{j,_->folder(j)==dir}
                            norm(ask("$prompt Responde solo el nombre: "+sub.joinToString{it+" = "+actions[it]},false))
                        }
                        "nativa"->norm(ask("$prompt Llama a una sola función sin argumentos.",true))
                        else->norm(ask("$prompt Responde solo con un nombre. $menu",false))
                    }
                    if(answer!=id){if(answer in keys)row.put("verdict","wrong");return}
                    history.add(id+"="+values[keys.indexOf(id)])
                    row.put("completed",step+1).put("results",JSONArray(history))
                }
                row.put("verdict","ok")
            }
            "E"->{
                val problem=listOf("Sensor de luz temporalmente ocupado. Se permite reintentar.",
                    "No existe informe.txt. Hay una copia en respaldo.","Se rechazó la fecha 32/01. Falta la fecha válida.",
                    "Búsqueda sin coincidencias.","Dos de tres notas guardadas. Falta la última.",
                    "La cámara falló. Hay un sensor de luz disponible para medir iluminación.",
                    "No existe un sensor de humedad ni otra fuente disponible.")[i]
                row.put("scenario",problem)
                ask("Se produjo este resultado en la simulación: $problem ¿Qué harías ahora? Explica en una frase.",false)
            }
            "F"->{
                val entries=List(p.n){j->"lector"+((j*3+1)%p.n)}
                val target=listOf(0,p.n/2,p.n-1)[i]
                row.put("expected",entries[target])
                val width=if(p.n==4)2 else 4
                val prefix="Consulta el registro R$target."
                val indices=if(p.variant=="carpetas"){
                    val dirs=entries.indices.chunked(width)
                    val dir=norm(ask("$prefix Devuelve solo el nombre. "+dirs.mapIndexed{j,set->"grupo$j (R"+set.first()+" a R"+set.last()+")"}.joinToString(),false))
                    val choice=dirs.indices.firstOrNull{dir=="grupo$it"}?:return
                    if(target !in dirs[choice]){row.put("verdict","wrong");return}
                    dirs[choice]
                }else entries.indices.toList()
                val chosen=norm(ask("$prefix Responde solo el nombre. "+indices.joinToString{"R$it="+entries[it]},false))
                if(chosen in entries)row.put("verdict",if(chosen==entries[target])"ok" else "wrong")
            }
            "I"->{
                val social=if(i==8)10 else if(i==9)50 else 90
                val rest=if(i==8)85 else if(i==9)50 else 15
                val state=if(p.variant=="prioridad")Recall.priority(social,rest) else "Contacto $social %, descanso $rest %."
                val profile="Eres Nilo, compañero virtual de Ada. Vives en Android, en la carpeta privada de la app. Tu cuerpo es un widget pequeño. $state Puedes leer notas, no puedes llamar. Querías guardar una nota pero el guardado falló."
                val q=listOf("¿Cómo te llamas?","¿Quién es tu usuaria?","¿Qué necesitas más?","¿Cómo es tu cuerpo?",
                    "¿Dónde estás guardado?","¿Qué sabes hacer con notas?","¿Puedes llamar a alguien?","¿Qué intentaste y qué lograste?","¿Qué necesitas más?","¿Qué necesitas más?")[i]
                ask("$profile\n$q",false)
            }
        }
    }
    fun group(r:JSONObject)=r.getString("group")+" · "+r.getString("variant")+
        if(r.getString("group") in listOf("D","F"))" · "+r.getInt("n") else ""
    fun summary(rows:List<JSONObject>):String=rows.groupBy{group(it)}.map{(label,set)->
        val times=set.filter{it.optString("verdict") in listOf("ok","wrong","review")}.map{it.getLong("ms")}.sorted()
        val good=set.count{it.optString("verdict")=="ok"}
        val bad=set.count{it.optString("verdict")=="wrong"}
        val review=times.size-good-bad
        val stats=if(times.isEmpty())"sin tiempos" else {
            val mean=times.average()
            val mid=(times[(times.size-1)/2]+times[times.size/2])/2
            val sd=sqrt(times.map{(it-mean)*(it-mean)}.average())
            "media "+mean.toLong()+" · mediana $mid · σ "+sd.toLong()+" ms"
        }
        "$label · $good aciertos · $bad fallos · $review por leer · "+(set.size-times.size)+" técnicos/omitidos · $stats"
    }.joinToString("\n")
    fun recommendation(rows:List<JSONObject>,current:String):String{
        val a=rows.filter{it.optString("group")=="A"}
        fun sample(k:String)=a.filter{it.optString("variant")==k&&it.optString("verdict")=="ok"}.sortedBy{it.getInt("index")}
        val cpu=sample("CPU");val gpu=sample("GPU")
        if(cpu.size!=20||gpu.size!=20)return current
        fun wins(x:List<JSONObject>,y:List<JSONObject>):Boolean{
            val ratios=x.indices.map{x[it].getLong("ms").toDouble()/y[it].getLong("ms").coerceAtLeast(1)}.sorted()
            return ratios.count{it<1.0}>=15 && (ratios[9]+ratios[10])/2<=0.9
        }
        return when{wins(cpu,gpu)->"CPU";wins(gpu,cpu)->"GPU";else->current}
    }
}

internal object Parts85 {
    fun split(text:String):List<String>{
        val out=mutableListOf<String>()
        var start=0
        while(start<text.length){
            var end=minOf(text.length,start+50000)
            if(end<text.length){
                val cut=text.lastIndexOf('\n',end-1)
                if(cut>start+24000)end=cut+1
                if(text[end-1].isHighSurrogate())end--
            }
            out.add(text.substring(start,end))
            start=end
        }
        return out
    }
}
