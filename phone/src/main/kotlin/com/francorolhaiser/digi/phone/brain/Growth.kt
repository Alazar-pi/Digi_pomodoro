package com.francorolhaiser.digi.phone.brain

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.sqrt
import java.util.Locale

/** Only data and closed-form comparisons cross the inference boundary. */
internal object Growth {
    data class Vector(val x:Double,val y:Double,val z:Double){
        fun at(i:Int)=listOf(x,y,z)[i]
        fun norm()=sqrt(x*x+y*y+z*z)
        fun text()=String.format(Locale.US,"X %.2f Y %.2f Z %.2f",x,y,z)
    }
    fun stable(points:List<Vector>):Vector? {
        if(points.size<8)return null
        val v=Vector(points.map{it.x}.average(),points.map{it.y}.average(),points.map{it.z}.average())
        return v.takeIf{v.norm() in 8.0..11.0 && points.all{p->(0..2).all{abs(p.at(it)-v.at(it))<0.85}}}
    }
    data class Rule(val sensor:String,val axis:Int,val sign:Int,val threshold:Double){
        fun decide(v:Vector):Boolean? {
            val margin=(v.at(axis)-threshold)*sign
            return if(abs(margin)<2.0)null else margin>0
        }
        fun encode()=JSONObject().put("sensor",sensor).put("axis","XYZ"[axis].toString())
            .put("op",if(sign>0)">" else "<").put("threshold",threshold).toString()
    }
    fun decode(raw:String,selected:String?=null):Rule?=runCatching {
        val j=JSONObject(raw.trim().removePrefix("~~~").removePrefix(fence+"json").removePrefix(fence).removeSuffix(fence).trim())
        val sensor=selected?:j.getString("sensor")
        require(sensor in setOf("acelerometro","gravedad"))
        val axis="XYZ".indexOf(j.getString("axis").uppercase().single())
        val op=j.getString("op")
        val value=j.getDouble("threshold")
        require(axis>=0&&op in listOf(">","<")&&value in -6.0..6.0)
        Rule(sensor,axis,if(op==">")1 else -1,value)
    }.getOrNull()
    private val fence=96.toChar().toString().repeat(3)
    data class Result(val rule:Rule?,val hits:Int,val stage:String,val trace:List<String>)
    fun investigate(data:Map<String,List<Vector>>,ask:(String)->String):Result {
        require(data.isNotEmpty()&&data.values.all{it.size==4})
        val log=mutableListOf<String>()
        val goal="Averigua si la pantalla mira hacia arriba o abajo con el teléfono en reposo. "
        fun choose(options:List<String>):String? {
            repeat(2){attempt->
                val answer=Guide.norm(ask(goal+"Elige una opción y responde solo su nombre. "+
                    options.joinToString(", ")+if(attempt==1)". Revisa tu selección." else "")).trim('"',' ')
                log.add(answer.take(60))
                if(answer in options)return answer
            }
            return null
        }
        val branch=choose(listOf("memoria","hardware","documentos"))
        if(branch!="hardware")return Result(null,0,"No encontró la sección de hardware",log)
        val sensor=choose(data.keys.toList()+"bateria")
        val v=sensor?.let{data[it]}?:return Result(null,0,"No eligió un sensor de movimiento disponible",log)
        var feedback=""
        repeat(2){
            val raw=ask(goal+"Sensor $sensor, m/s². Arriba "+v[0].text()+". Abajo "+v[1].text()+
                ". Propón una comparación que sea verdadera para arriba. Devuelve solo JSON con axis (X, Y o Z), op (> o <) y threshold (número entre -6 y 6). "+feedback)
            val rule=decode(raw,sensor)
            log.add(raw.take(240))
            if(rule!=null && rule.decide(v[0])==true && rule.decide(v[1])==false){
                // Never send the two independent validation windows to the model.
                val hits=(2..3).count{rule.decide(v[it])==(it==2)}
                return Result(rule.takeIf{hits==2},hits,if(hits==2)"Validada en dos posiciones nuevas" else "Falló en la validación",log)
            }
            feedback=if(rule==null)"Formato inválido. Usa las tres claves exactas." else "La regla no separó las muestras con margen suficiente."
        }
        return Result(null,0,feedback,log)
    }

    fun publicReport(doc:JSONObject):PublicLab {
        val id=doc.getInt("lab")
        require(id==7||id==8)
        val rows=doc.getJSONArray("results")
        require(rows.length() in 1..(if(id==7)9 else 2))
        val lines=(0 until rows.length()).map{i->
            val row=rows.getJSONObject(i)
            val model=if(row.optBoolean("qwen"))"Qwen" else "Principal"
            val seconds=row.getLong("ms").coerceIn(0,3600000)/1000.0
            val score=if(id==7)listOf("Base","Con ejemplos","Recarga")[i/3]+" · caso "+(1+i%3)+
                if(row.optBoolean("ok"))" correcto" else " incorrecto"
            else "Validaciones "+row.optInt("hits").coerceIn(0,2)+"/2 · pasos "+row.optInt("calls").coerceIn(0,6)
            "$model · $score · $seconds s"+if(row.optBoolean("error"))" · error" else ""
        }
        return PublicLab("Digi 0.8.0 · Lab $id",lines.joinToString("\n"))
    }
}
