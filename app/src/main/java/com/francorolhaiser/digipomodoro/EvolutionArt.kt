package com.francorolhaiser.digipomodoro

import android.graphics.*
import com.francorolhaiser.digi.core.PetForm

/** Original small-grid interpretations of the three approved celestial silhouettes.
 * 48×48 frame generator: six feather wings, crossed eye rings, and winged guardian. */
internal object EvolutionArt {
    private val ivory=Color.rgb(255,237,211)
    private val light=Color.rgb(255,249,231)
    private val shade=Color.rgb(190,166,176)
    private val deep=Color.rgb(108,93,130)
    private val dark=Color.rgb(24,20,38)
    private val gold=Color.rgb(241,187,78)
    private val gleam=Color.rgb(255,229,151)
    private val blue=Color.rgb(116,198,255)
    private val purple=Color.rgb(191,137,255)

    fun frame(form:PetForm,frame:Int,mood:DigiSprite.Mood,inward:Int,resting:Boolean,focused:Boolean):Bitmap {
        val bitmap=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888)
        val c=Canvas(bitmap);val p=Paint().apply{isAntiAlias=false}
        fun rect(x:Int,y:Int,w:Int,h:Int,color:Int){p.color=color;c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)}
        fun oval(l:Int,t:Int,r:Int,b:Int,color:Int){p.color=color;c.drawOval(l.toFloat(),t.toFloat(),r.toFloat(),b.toFloat(),p)}
        fun poly(color:Int,vararg xy:Int){p.color=color;val path=Path();path.moveTo(xy[0].toFloat(),xy[1].toFloat());for(i in 2 until xy.size step 2)path.lineTo(xy[i].toFloat(),xy[i+1].toFloat());path.close();c.drawPath(path,p)}
        fun ring(l:Int,t:Int,r:Int,b:Int,color:Int,width:Float){p.color=color;p.style=Paint.Style.STROKE;p.strokeWidth=width;c.drawOval(l.toFloat(),t.toFloat(),r.toFloat(),b.toFloat(),p);p.style=Paint.Style.FILL}
        fun diamond(x:Int,y:Int,r:Int,color:Int){poly(color,x,y-r,x+r/2,y,x,y+r,x-r/2,y)}
        fun star(x:Int,y:Int,r:Int){rect(x-r,y,2*r+1,1,gold);rect(x,y-r,1,2*r+1,gold);diamond(x,y,r,gleam)}
        fun eye(x:Int,y:Int,col:Int,big:Boolean=false){
            val w=if(big) 5 else 3;val h=if(big) 4 else 2
            oval(x-w,y-h,x+w+1,y+h+1,dark)
            if(resting || frame==3 && mood==DigiSprite.Mood.NORMAL)rect(x-w/2,y,w,1,col)
            else {oval(x-w/2+inward,y-h+1,x+w/2+1+inward,y+h,col);rect(x+inward,y-h+1,1,2*h-1,dark);rect(x-1+inward,y-h+1,1,1,light)}
        }
        val energetic=mood==DigiSprite.Mood.CELEBRATE || mood==DigiSprite.Mood.HAPPY
        val rise=if(energetic && frame in 1..2) 2 else if(!resting && !focused && frame==1)1 else 0
        c.save();c.translate(0f,-rise.toFloat())
        when(form){
            PetForm.SERAPH -> {
                ring(17,6,31,11,gold,1.5f);star(24,3,2)
                fun wings(){
                    // Three wing fans per half, with a light edge and shaded primary feathers.
                    poly(deep,22,21,15,14,9,4,5,1,5,11,8,19,13,24,18,25)
                    poly(shade,21,22,13,12,8,2,7,10,9,17,14,22,19,24)
                    poly(ivory,18,19,12,10,8,2,9,11,13,17,17,21)
                    poly(light,11,9,8,2,9,12,14,17)
                    poly(deep,21,23,13,21,7,23,2,28,1,34,8,30,7,35,12,32,17,28)
                    poly(shade,21,23,13,22,6,26,2,31,8,28,9,31,15,27)
                    poly(ivory,19,23,13,23,7,26,4,29,11,26,10,29,16,26)
                    poly(deep,21,27,15,29,10,35,8,42,11,47,11,40,16,35,15,42,20,39,23,32)
                    poly(shade,20,28,15,31,11,37,10,43,13,39,17,34,17,39,22,32)
                    poly(ivory,21,28,16,31,12,36,14,40,16,35,20,33)
                }
                c.save();c.rotate((if(energetic) frame*2 else frame%2).toFloat(),24f,24f);wings();c.restore()
                c.save();c.translate(48f,0f);c.scale(-1f,1f);c.rotate((if(energetic) frame*2 else frame%2).toFloat(),24f,24f);wings();c.restore()
                poly(deep,24,12,35,24,24,43,13,24)
                poly(ivory,24,13,32,22,24,39,16,22)
                poly(dark,24,19,31,25,24,32,17,25);eye(24,25,blue,true)
                diamond(24,34,3,gold)
            }
            PetForm.OPHANIM -> {
                // Two slanted crossed annuli, each with eyes; a violet star nucleus.
                oval(13,13,35,35,deep);oval(14,14,34,34,dark)
                val tilt=if(energetic) frame*6f else frame*2f
                c.save();c.rotate(-38f+tilt,24f,24f);ring(6,13,42,35,deep,5f);ring(6,12,42,34,gold,3f);ring(6,11,42,33,ivory,2f)
                for((x,y) in listOf(8 to 23,15 to 13,32 to 13,40 to 23,32 to 33,15 to 33))eye(x,y,purple)
                c.restore()
                c.save();c.rotate(55f+tilt,24f,24f);ring(6,15,42,33,deep,5f);ring(6,14,42,32,ivory,4f);ring(6,12,42,30,gold,1f)
                for((x,y) in listOf(8 to 23,18 to 14,30 to 14,40 to 23,30 to 32,18 to 32))eye(x,y,purple)
                c.restore()
                diamond(24,24,8,purple);diamond(24,24,5,light)
                rect(20,24,9,1,purple);rect(24,20,1,9,light)
                star(12,6,2);star(36,42,2)
            }
            PetForm.CHERUB -> {
                ring(16,3,32,8,gold,1.5f);star(24,5,3)
                fun wing(){
                    poly(deep,20,19,12,8,4,6,1,15,1,30,5,35,5,27,9,31,11,24,14,26,18,21)
                    poly(shade,19,19,11,8,5,7,3,15,3,29,6,26,8,29,11,22,14,24)
                    poly(ivory,17,18,10,9,5,8,4,16,6,23,7,17,10,23,11,17,14,21)
                    poly(light,12,14,7,9,5,12,5,17,8,15,10,18)
                }
                wing();c.save();c.translate(48f,0f);c.scale(-1f,1f);wing();c.restore()
                oval(13,23,35,43,deep);oval(14,23,34,41,shade);oval(16,23,32,40,ivory)
                for(x in listOf(13,20,27,34)){rect(x,36,5,8,deep);rect(x+1,36,4,7,ivory);rect(x+1,41,4,1,gold);rect(x+1,43,4,1,light)}
                // Front lion-like face, side ox and eagle silhouettes, compact winged body.
                oval(7,16,19,28,shade);oval(8,17,18,25,ivory);poly(gold,9,18,6,14,6,19,9,21)
                oval(29,16,41,28,shade);oval(30,17,40,25,ivory);poly(gold,39,20,44,23,40,25,38,23)
                eye(12,21,gold);eye(35,21,blue)
                poly(deep,24,10,33,15,34,25,31,32,24,36,17,32,14,25,15,15)
                poly(ivory,24,10,30,14,32,23,29,30,24,33,19,30,16,23,18,14)
                poly(gold,18,15,14,13,13,8,18,12,20,14)
                poly(gold,30,15,34,13,35,8,30,12,28,14)
                oval(18,17,30,28,light);eye(21,21,gold);eye(27,21,gold)
                poly(dark,22,25,26,25,24,27);rect(23,27,3,1,dark);diamond(24,34,3,gold)
            }
            PetForm.COCOON -> Unit
        }
        c.restore()
        if(mood==DigiSprite.Mood.CELEBRATE){star(4,5+frame,2);star(43,39-frame,2)}
        if(mood==DigiSprite.Mood.APPROVE || mood==DigiSprite.Mood.HAPPY)star(43,9+frame,2)
        if(mood==DigiSprite.Mood.ENCOURAGE)star(5,40,1)
        return bitmap
    }
}
