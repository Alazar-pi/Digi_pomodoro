package com.francorolhaiser.digi.phone

import android.content.Context
import android.graphics.*
import android.view.View
import com.francorolhaiser.digi.phone.brain.LocalBrain
import java.util.Calendar

internal class ActivityChart(c:Context):View(c){
    private val colors=intArrayOf(0xff79a8ff.toInt(),0xff79e2b3.toInt(),0xffb59aff.toInt(),0xff8391a2.toInt())
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val counts=Array(7){IntArray(4)}
    private val days=Array(7){""}
    fun update(){
        val events=LocalBrain.store(context).rows("diary",64)
        val day=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);add(Calendar.DATE,-6)}
        for(i in days.indices){
            val start=day.timeInMillis;days[i]=day.get(Calendar.DAY_OF_MONTH).toString()
            day.add(Calendar.DATE,1);counts[i].fill(0)
            for(row in events)if(row.optLong("time") in start until day.timeInMillis){
                val k=row.optString("kind")
                counts[i][when{
                    k.startsWith("Explora")||k=="Herramientas"->0
                    k=="Sociabilidad"||k=="Actividad compartida"->1
                    k=="Conservación"||k.contains("descanso")->2
                    else->3
                }]++
            }
        }
        contentDescription=days.indices.joinToString{days[it]+": "+counts[it].sum()+" eventos"}
        invalidate()
    }
    override fun onDraw(c:Canvas){
        val d=resources.displayMetrics.density
        val light=com.francorolhaiser.digi.phone.memory.DigiMemory.prefs(context).getInt("theme",0)==1
        val unit=(height-36*d)/counts.maxOf{it.sum()}.coerceAtLeast(1)
        val col=width/7f
        p.textSize=12*d;p.textAlign=Paint.Align.CENTER
        for(i in days.indices){
            var y=height-22*d;val x=col*(i+.5f)
            p.color=if(light)Color.DKGRAY else 0xffaebbc9.toInt();c.drawText(days[i],x,height-3*d,p)
            c.drawRect(x-col*.29f,y,x+col*.29f,y+d,p)
            for(j in colors.indices){
                p.color=colors[j];val next=y-counts[i][j]*unit
                c.drawRect(x-col*.29f,next,x+col*.29f,y,p);y=next
            }
            if(counts[i].sum()>0){p.color=if(light)Color.DKGRAY else Color.WHITE;c.drawText(counts[i].sum().toString(),x,y-3*d,p)}
        }
    }
}
