package com.francorolhaiser.digi.core

import java.io.*
import java.time.LocalDate
import kotlin.math.pow
import kotlin.random.Random

data class SpokenFinding(val key:String,val text:String,val unlocked:String,val validThrough:String){
    init{
        require(key.length in 1..180 && text.length in 1..300)
        require(LocalDate.parse(unlocked)<=LocalDate.parse(validThrough))
    }
}
object CommentSelector {
    /** One draw to decide whether to speak, then a normalized recency-weighted draw.
     * No history is consumed; repeats are allowed. While stale, a finding is never eligible. */
    fun choose(pool:List<SpokenFinding>,today:LocalDate,random:Random=Random.Default):String? {
        if(random.nextDouble()>=.5)return null
        val valid=pool.distinctBy{it.key}.filter{today in LocalDate.parse(it.unlocked)..LocalDate.parse(it.validThrough)}
        if(valid.isEmpty())return "Todavía no observé nada curioso."
        val weights=valid.map{1+3*2.0.pow(-java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(it.unlocked),today)/7.0)}
        var pick=random.nextDouble()*weights.sum()
        for(i in valid.indices){pick-=weights[i];if(pick<0)return valid[i].text}
        return valid.last().text
    }
}
object PoolCodec {
    fun encode(pool:List<SpokenFinding>):ByteArray {
        require(pool.size<=32 && pool.distinctBy{it.key}.size==pool.size)
        val bytes=ByteArrayOutputStream()
        DataOutputStream(bytes).use{out->
            out.writeInt(0x44475031);out.writeInt(1);out.writeInt(pool.size)
            pool.forEach{f->out.writeUTF(f.key);out.writeUTF(f.text);out.writeUTF(f.unlocked);out.writeUTF(f.validThrough)}
        }
        return bytes.toByteArray().also{require(it.size<=65_536)}
    }
    fun decode(bytes:ByteArray):List<SpokenFinding>{
        require(bytes.size in 12..65_536)
        DataInputStream(ByteArrayInputStream(bytes)).use{input->
            require(input.readInt()==0x44475031 && input.readInt()==1)
            val n=input.readInt();require(n in 0..32)
            val result=List(n){SpokenFinding(input.readUTF(),input.readUTF(),input.readUTF(),input.readUTF())}
            require(input.read()==-1 && result.distinctBy{it.key}.size==result.size)
            return result
        }
    }
}
