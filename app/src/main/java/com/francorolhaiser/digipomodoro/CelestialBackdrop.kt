package com.francorolhaiser.digipomodoro

import android.graphics.*

/** Original 96×96 black sanctuary, subordinate to the sprite. No network or transparency over OLED black. */
internal object CelestialBackdrop {
    fun create(): Bitmap {
        val bitmap=Bitmap.createBitmap(96,96,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap);val p=Paint().apply{ isAntiAlias=false }
        fun rect(x:Int,y:Int,w:Int,h:Int,color:Int){p.color=color;canvas.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)}
        fun oval(l:Int,t:Int,r:Int,b:Int,color:Int){p.color=color;canvas.drawOval(l.toFloat(),t.toFloat(),r.toFloat(),b.toFloat(),p)}
        fun star(x:Int,y:Int,large:Boolean=false){
            val gold=Color.rgb(220,183,124);rect(x,y,1,1,Color.rgb(255,235,189))
            if(large){rect(x-1,y,3,1,gold);rect(x,y-1,1,3,gold);rect(x,y,1,1,Color.WHITE)}
        }
        listOf(48 to 12,24 to 19,71 to 20,12 to 42,81 to 43,17 to 64,78 to 63,30 to 62,66 to 65).forEachIndexed{i,(x,y)->star(x,y,i%2==0)}
        val cloudDark=Color.rgb(42,31,59);val cloudMid=Color.rgb(75,56,104);val cloudLight=Color.rgb(118,91,143)
        for (side in 0..1) {
            canvas.save();if(side==1){canvas.translate(96f,0f);canvas.scale(-1f,1f)}
            oval(11,71,33,80,cloudDark);oval(12,70,22,75,cloudMid)
            oval(17,72,27,77,cloudMid);oval(11,70,17,73,cloudLight)
            rect(17,77,16,2,cloudDark);canvas.restore()
        }
        val shadow=Color.rgb(54,42,69);val stone=Color.rgb(155,126,146);val cream=Color.rgb(215,183,159)
        // Narrow shrine base, steps, columns, and the star inside the arch.
        rect(30,87,36,2,shadow);rect(34,85,28,2,stone);rect(38,83,20,2,shadow)
        for(x in listOf(35,59)){rect(x,73,3,11,stone);rect(x,73,1,11,cream);rect(x-1,72,5,2,cream);rect(x-1,83,5,1,cream)}
        // Pixelated arch, not a second main subject.
        rect(43,71,10,2,stone);rect(41,73,3,3,stone);rect(52,73,3,3,stone)
        rect(40,76,2,7,stone);rect(54,76,2,7,stone);rect(44,71,8,1,cream)
        star(48,78,true)
        return bitmap
    }
}
