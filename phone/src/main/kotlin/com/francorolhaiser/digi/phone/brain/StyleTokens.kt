package com.francorolhaiser.digi.phone.brain

import java.io.DataInputStream
import java.io.InputStream
import java.text.Normalizer

internal class StyleTokens(stream:InputStream){
    private val bytes=IntArray(256)
    private val merges=HashMap<Long,Long>()
    private fun key(a:Int,b:Int)=(a.toLong() shl 32) or b.toLong()
    init{
        DataInputStream(stream.buffered()).use{f->
            for(i in bytes.indices)bytes[i]=f.readInt()
            var rank=0
            while(true){
                val left=try{f.readInt()}catch(e:java.io.EOFException){break}
                merges[key(left,f.readInt())]=key(rank++,f.readInt())
            }
            check(rank>100000)
        }
    }
    private val pattern=Regex("""(?i:'s|'t|'re|'ve|'m|'ll|'d)|[^\r\n\p{L}\p{N}]?\p{L}+|\p{N}| ?[^\s\p{L}\p{N}]+[\r\n]*|\s*[\r\n]+|\s+(?!\S)|\s+""")
    fun encode(text:String):List<Int>{
        val result=mutableListOf<Int>()
        for(match in pattern.findAll(Normalizer.normalize(text,Normalizer.Form.NFC))){
            val parts=match.value.toByteArray().map{bytes[it.toInt() and 255]}.toMutableList()
            while(parts.size>1){
                var best=Long.MAX_VALUE
                var at=0
                for(i in 0 until parts.lastIndex){
                    val pair=merges[key(parts[i],parts[i+1])]?:continue
                    if(pair<best){best=pair;at=i}
                }
                if(best==Long.MAX_VALUE)break
                parts[at]=best.toInt();parts.removeAt(at+1)
            }
            result.addAll(parts)
        }
        return result
    }
    fun pack(question:String,answer:String,other:String):List<Int>{
        val q=listOf(151644,872,198)+encode(question.take(500)).takeLast(48)+listOf(151645,198,151644,77091,198)
        fun completion(t:String):List<Int>{
            val tokens=encode(t.take(500))
            return if(tokens.isEmpty()||tokens.size>=64)tokens.take(64) else tokens+151645
        }
        val a=completion(answer);val b=completion(other)
        require(a.isNotEmpty()&&a!=b){"Las opciones deben diferir en los primeros 64 tokens"}
        return listOf(q.size)+q+a.size+a+b.size+b
    }
}
internal object StyleChecks{
    @JvmStatic fun main(args:Array<String>){
        val t=StyleTokens(java.io.File(args[0]).inputStream())
        check(t.encode("user\nassistant")==listOf(872,198,77091))
        check(t.encode("¡Qué tal?")==t.encode("¡Que\u0301 tal?"))
        check(t.pack("hola","sí","").last()==0)
        check(runCatching{t.pack("hola","sí","sí")}.isFailure)
        check(t.pack("a ".repeat(120),"b ".repeat(120),"c ".repeat(120)).size<=195)
        if(args.size>1){
            val data=t.pack("Estoy cansado","Descansa un rato.","Debes descansar.")+
                t.pack("Estoy agotado","Descansa un poco.","Debes dormir.")+
                t.pack("Estoy triste","Te escucho.","")
            java.io.File(args[1]).writeText(data.joinToString(" "))
        }
        println("Style tokenizer and masking boundaries OK")
    }
}
