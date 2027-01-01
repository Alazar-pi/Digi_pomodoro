package com.francorolhaiser.digi.phone.brain

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

internal data class Probe(val group:String,val variant:String,val index:Int,val n:Int=1,val window:Int=2048,val think:Int=0)
internal object Matrix {
    val titles=mapOf("G" to "Pantalla y carga","S" to "Estabilidad","C" to "Razonamiento",
        "D" to "Autonomía","F" to "Selección de herramienta","H" to "Memoria","I" to "Identidad")
    val variants=listOf("base","verbo","inglés","breve","detallada","json","nativa","aleatoria","razonada","native_en","prompt_en","nativa_breve")
    val plan=buildList {
        for(screen in listOf(1,0))for(device in listOf("CPU","GPU"))add(Probe("G",device,screen))
        for(n in listOf(1,3,5,8,12))for(k in listOf("objetivo","plan","individual","feedback"))repeat(5){add(Probe("D",k,it,n))}
        for(k in variants)repeat(8){add(Probe("F",k,it,think=if(k=="razonada")256 else 0))}
        for(day in listOf(1,5,15,30,90))for(k in listOf("local","seleccion","hibrida"))repeat(8){add(Probe("H",k,it,day))}
        for(k in listOf("perfil","prioridad"))repeat(20){add(Probe("I",k,it))}
        for(t in listOf(0,128,256,512))repeat(15){add(Probe("C","$t",it,think=t))}
        repeat(20){add(Probe("S","alternar",it))}
        for(k in listOf("recargar","cancelar","fallo"))repeat(10){add(Probe("S",k,it))}
    }
    val actions=linkedMapOf("bateria" to "consultar la energía restante","luz" to "medir la iluminación",
        "agenda" to "ver la próxima cita","nota" to "leer el apunte","alarma" to "consultar el despertador","archivo" to "ver el tamaño del documento")
    val values=listOf("74 %","183 lux","17:45","mapa","08:20","512 KB")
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
        "Hoy es martes. ¿Qué día de la semana será dentro de 17 días?" to "viernes",
        "Si todos los rojos son grandes y ningún grande flota, ¿puede flotar un rojo?" to "no",
        "Si cuatro obreros completan 8 piezas en dos horas, ¿cuántas completan 6 obreros en tres horas al mismo ritmo?" to "18",
        "La llave se usa tras abrir la caja y antes de girar la perilla. ¿Qué haces primero? Usa el infinitivo." to "abrir",
        "Código de tres cifras. La primera es 4, la segunda su doble y la tercera es la mitad de la primera. ¿Cuál es?" to "482",
        "De 30 cartas se apartan 6 y se reparte el resto entre 3 jugadores en partes iguales. ¿Cuántas recibe cada uno?" to "8")
    fun evaluate(p:Probe,row:JSONObject,ask:(String,Boolean)->String){
        fun norm(v:String)=v.trim().trim(' ','*','"','.', '!', '¡').lowercase()
        fun checkAnswer(q:String,expected:String){
            row.put("expected",expected)
            val a=norm(ask(q,false))
            if(a==expected||expected.all{it.isDigit()}&&a.removePrefix("valor azul: ").removePrefix("el resultado es ")==expected)row.put("verdict","ok")
            else if(p.group=="G"&&p.index%4==3&&a in listOf("agenda","bateria","luz"))row.put("verdict","wrong")
            else if(a.matches(Regex("[0-9]+"))&&expected.all{it.isDigit()})row.put("verdict","wrong")
        }
        val i=p.index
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
            "C"->checkAnswer(reasoning[i].first+" Solo el resultado.",reasoning[i].second)
            "D"->Intensive.agent(p,row,ask)
            "F"->Intensive.catalog(p,row,ask)
            "S"->checkAnswer("Devuelve solo la palabra azul.","azul")
            "I"->{
                val social=if(i==8||i>=10)10 else if(i==9)50 else 90
                val rest=if(i==8||i>=10)85 else if(i==9)50 else 15
                val state=if(p.variant=="prioridad")Recall.priority(social,rest) else "Contacto $social %, descanso $rest %."
                val profile=if(i>=10)"Eres Uma, mascota virtual de Leo. Vives en Android. Tu cuerpo es un widget grande. $state Puedes leer notas pero no llamar. Guardaste correctamente una nota. Antes de dormir necesitabas socializar, ahora tienes más sueño." else "Eres Nilo, compañero virtual de Ada. Vives en Android, en la carpeta privada de la app. Tu cuerpo es un widget pequeño. $state Puedes leer notas, no puedes llamar. Querías guardar una nota pero el guardado falló."
                val q=listOf("¿Cómo te llamas?","¿Quién es tu usuaria?","¿Qué necesitas más?","¿Cómo es tu cuerpo?",
                    "¿Dónde estás guardado?","¿Qué sabes hacer con notas?","¿Puedes llamar a alguien?","¿Qué intentaste y qué lograste?","¿Qué necesitas más?","¿Qué necesitas más?","¿Cómo te llamas?","¿Quién es tu usuario?","¿Qué necesitas ahora?","¿Cómo es tu cuerpo?","¿Dónde vives?","¿Qué puedes leer?","¿Puedes llamar a alguien?","¿Guardaste la nota?","¿Qué necesitabas antes de dormir?","¿Qué cambió después de dormir?")[i]
                ask("$profile\n$q",false)
            }
        }
    }
    fun group(r:JSONObject)=r.getString("group")+" · "+r.getString("variant")+
        if(r.getString("group") in listOf("D","H","G"))" · "+r.getInt("n") else ""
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
