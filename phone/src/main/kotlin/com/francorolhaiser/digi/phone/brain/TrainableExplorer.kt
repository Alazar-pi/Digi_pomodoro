package com.francorolhaiser.digi.phone.brain

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

/**
 * Frozen, pretrained TinyStories 15M decoder (llama2.c legacy checkpoint).
 * Restricted autoregressive action vocabulary. The trainable low-rank delta
 * is applied to the actual LM output projection, not to a recipe lookup.
 * Transformer forward layout follows llama2.c (MIT, Andrej Karpathy).
 */
class TinyDecoder(weights:InputStream, tokenizer:InputStream) {
    companion object {
        const val D=288; const val H=768; const val L=6; const val N=6
        const val HS=48; const val V=32000; const val S=256
        val actionTokens=intArrayOf(29896,29906,29941,29946,29945,29953,29955)
    }
    private val w:FloatArray
    private val vocab=HashMap<String,Pair<Int,Float>>()
    init{
        weights.buffered().use { ins ->
            val header=ByteBuffer.wrap(read(ins,28)).order(ByteOrder.LITTLE_ENDIAN)
            require(IntArray(7){header.int}.contentEquals(intArrayOf(D,H,L,N,N,V,S))){"Modelo TinyStories incompatible"}
            w=FloatArray(15_204_000)
            val bytes=ByteArray(65536)
            var i=0
            while(i<w.size){
                val n=min(bytes.size/4,w.size-i)*4
                var off=0
                while(off<n){val k=ins.read(bytes,off,n-off);require(k>0){"Pesos truncados"};off+=k}
                ByteBuffer.wrap(bytes,0,n).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(w,i,n/4)
                i+=n/4
            }
            require(ins.read()==-1){"Tamaño de modelo incorrecto"}
        }
        tokenizer.buffered().use{ins->
            read(ins,4)
            repeat(V){id->
                val b=ByteBuffer.wrap(read(ins,8)).order(ByteOrder.LITTLE_ENDIAN)
                val score=b.float; val len=b.int;require(len in 1..128)
                val piece=String(read(ins,len),Charsets.UTF_8)
                vocab[piece]=id to score
            }
        }
        require(actionTokens.indices.all{vocab[(it+1).toString()]?.first==actionTokens[it]})
    }
    private fun read(ins:InputStream,n:Int):ByteArray{
        val b=ByteArray(n);var i=0
        while(i<n){val k=ins.read(b,i,n-i);require(k>0){"Archivo truncado"};i+=k}
        return b
    }
    // The controlled task prompts are ASCII; merge using checkpoint BPE scores.
    fun encode(text:String):IntArray{
        require(text.all{it.code in 32..126})
        val pieces=(" "+text).map{it.toString()}.toMutableList()
        while(true){
            var best=-1;var score=Float.NEGATIVE_INFINITY
            for(i in 0 until pieces.lastIndex){
                val candidate=vocab[pieces[i]+pieces[i+1]]?:continue
                if(candidate.second>score){score=candidate.second;best=i}
            }
            if(best<0)break
            pieces[best]+=pieces.removeAt(best+1)
        }
        return (listOf(1)+pieces.map{vocab[it]?.first?:error("Token desconocido")}).toIntArray()
    }
    private val attNorm=V*D
    private val qOff=attNorm+L*D
    private val kOff=qOff+L*D*D
    private val vOff=kOff+L*D*D
    private val oOff=vOff+L*D*D
    private val fNorm=oOff+L*D*D
    private val w1=fNorm+L*D
    private val w2=w1+L*H*D
    private val w3=w2+L*D*H
    private val finalNorm=w3+L*H*D
    private fun mat(o:FloatArray,x:FloatArray,off:Int,ins:Int,outs:Int){
        for(i in 0 until outs){
            var sum=0f;val row=off+i*ins
            for(j in 0 until ins)sum+=w[row+j]*x[j]
            o[i]=sum
        }
    }
    private fun norm(out:FloatArray,x:FloatArray,offset:Int){
        var sq=0f;for(i in 0 until D)sq+=x[i]*x[i]
        val inv=1f/sqrt(sq/D+1e-5f)
        for(i in 0 until D)out[i]=x[i]*inv*w[offset+i]
    }
    inner class Session {
        private val x=FloatArray(D);private val xb=FloatArray(D);private val out=FloatArray(D)
        private val q=FloatArray(D);private val k=FloatArray(D);private val v=FloatArray(D)
        private val h1=FloatArray(H);private val h2=FloatArray(H)
        private val kc=FloatArray(L*S*D);private val vc=FloatArray(L*S*D)
        private val att=FloatArray(S)
        private var pos=0
        fun push(token:Int):Features{
            require(token in 0 until V && pos<S)
            System.arraycopy(w,token*D,x,0,D)
            for(l in 0 until L){
                norm(xb,x,attNorm+l*D)
                mat(q,xb,qOff+l*D*D,D,D);mat(k,xb,kOff+l*D*D,D,D);mat(v,xb,vOff+l*D*D,D,D)
                for(i in 0 until D step 2){
                    val theta=pos / 10000.0.pow((i%HS).toDouble()/HS)
                    val c=cos(theta).toFloat();val s=sin(theta).toFloat()
                    for(a in arrayOf(q,k)){val a0=a[i];val a1=a[i+1];a[i]=a0*c-a1*s;a[i+1]=a0*s+a1*c}
                }
                val layer=l*S*D
                System.arraycopy(k,0,kc,layer+pos*D,D);System.arraycopy(v,0,vc,layer+pos*D,D)
                for(head in 0 until N){
                    val hoff=head*HS
                    var max=Float.NEGATIVE_INFINITY
                    for(t in 0..pos){var score=0f;val base=layer+t*D+hoff
                        for(i in 0 until HS)score+=q[hoff+i]*kc[base+i]
                        att[t]=score/sqrt(HS.toFloat());max=maxOf(max,att[t])
                    }
                    var sum=0f;for(t in 0..pos){att[t]=exp(att[t]-max);sum+=att[t]}
                    for(i in 0 until HS){var a=0f;for(t in 0..pos)a+=att[t]/sum*vc[layer+t*D+hoff+i];xb[hoff+i]=a}
                }
                mat(out,xb,oOff+l*D*D,D,D);for(i in 0 until D)x[i]+=out[i]
                norm(xb,x,fNorm+l*D)
                mat(h1,xb,w1+l*H*D,D,H);mat(h2,xb,w3+l*H*D,D,H)
                for(i in 0 until H)h1[i]=h1[i]/(1f+exp(-h1[i]))*h2[i]
                mat(out,h1,w2+l*D*H,H,D);for(i in 0 until D)x[i]+=out[i]
            }
            norm(xb,x,finalNorm);pos++
            val logits=FloatArray(actionTokens.size){i->var z=0f;val off=actionTokens[i]*D;for(j in 0 until D)z+=w[off+j]*xb[j];z}
            return Features(xb.copyOf(),logits)
        }
    }
    fun context(prompt:String,active:()->Boolean):Pair<Session,Features>{
        val session=Session();var f:Features?=null
        for(t in encode(prompt)){check(active()){"Entrenamiento suspendido"};f=session.push(t)}
        return session to f!!
    }
}

data class Features(val hidden:FloatArray,val base:FloatArray)
data class Target(val features:Features,val label:Int)

/** rank-4 delta W=B*A over only the seven allowed LM output rows. */
class ExplorerAdapter(val values:FloatArray=initial()){
    companion object{
        const val R=4;const val D=TinyDecoder.D;const val C=7;const val COUNT=R*D+C*R
        private fun initial():FloatArray{
            val rnd=Random(602)
            return FloatArray(COUNT){if(it<R*D)(rnd.nextFloat()-.5f)*.08f else 0f}
        }
    }
    init{require(values.size==COUNT&&values.all{it.isFinite()&&abs(it)<=20f})}
    private fun proj(f:Features)=FloatArray(R){r->var v=0f;for(i in 0 until D)v+=values[r*D+i]*f.hidden[i]/sqrt(D.toFloat());v}
    fun logits(f:Features):FloatArray{
        val z=proj(f)
        return FloatArray(C){c->var v=f.base[c]; for(r in 0 until R)v+=values[R*D+c*R+r]*z[r];v}
    }
    fun probabilities(f:Features):FloatArray{
        val l=logits(f);val m=l.maxOrNull()!!;val p=FloatArray(C){exp(l[it]-m)};val s=p.sum();return FloatArray(C){p[it]/s}
    }
    fun loss(target:Target)=-ln(probabilities(target.features)[target.label].coerceAtLeast(1e-12f))
    fun gradient(t:Target):FloatArray{
        val p=probabilities(t.features);p[t.label]-=1f;val z=proj(t.features);val g=FloatArray(COUNT)
        for(r in 0 until R){var dr=0f
            for(c in 0 until C){g[R*D+c*R+r]=p[c]*z[r];dr+=p[c]*values[R*D+c*R+r]}
            for(i in 0 until D)g[r*D+i]=dr*t.features.hidden[i]/sqrt(D.toFloat())
        }
        return g
    }
    fun fit(rows:List<Target>,active:()->Boolean,epochs:Int=30){
        require(rows.isNotEmpty());val m=FloatArray(COUNT);val v=FloatArray(COUNT);var step=0
        repeat(epochs){epoch->
            for(t in rows.shuffled(Random(42+epoch))){
                check(active()){"Entrenamiento suspendido"};step++
                val g=gradient(t)
                val b1=1f-.9f.pow(step);val b2=1f-.999f.pow(step)
                for(i in values.indices){
                    val gi=g[i].coerceIn(-3f,3f);m[i]=.9f*m[i]+.1f*gi;v[i]=.999f*v[i]+.001f*gi*gi
                    values[i]=(values[i]-.012f*(m[i]/b1)/(sqrt(v[i]/b2)+1e-8f)).coerceIn(-10f,10f)
                }
            }
        }
    }
}

object ExplorerTask {
    private val descriptions=mapOf("orden_limpio" to "trim lowercase remove empty duplicates sort",
        "orden_inverso" to "unique descending keep text", "limpiar_preservando" to "trim remove empty unique keep order case")
    fun prompt(challenge:Challenge,variant:Int):String{
        val t=challenge.trials[variant%challenge.trials.size]
        val sample=t.input.joinToString("|")+" to "+t.expected.joinToString("|")
        return "Task: "+descriptions.getValue(challenge.id)+". "+sample+". Steps:"
    }
    fun targets(model:TinyDecoder,r:Recipe,variant:Int,active:()->Boolean):List<Target>{
        require(RecipeLab.verify(r).accepted)
        val ch=RecipeLab.challenges.first{it.id==r.challenge}
        val (session,start)=model.context(prompt(ch,variant),active);var f=start
        val rows=mutableListOf<Target>()
        for(step in r.steps){check(active());val a=RecipeLab.operations.indexOf(step);rows+=Target(f,a);f=session.push(TinyDecoder.actionTokens[a])}
        rows+=Target(f,6);return rows
    }
    fun generate(model:TinyDecoder,adapter:ExplorerAdapter,ch:Challenge,variant:Int,active:()->Boolean,random:Random?=null):Recipe{
        val (session,start)=model.context(prompt(ch,variant),active);var f=start
        val steps=mutableListOf<String>()
        repeat(6){
            check(active());val p=adapter.probabilities(f)
            val a=if(random==null)p.indices.maxByOrNull{p[it]}!! else {
                var r=random.nextFloat();var selected=6;for(i in p.indices){r-=p[i];if(r<=0){selected=i;break}};selected
            }
            if(a==6)return Recipe(ch.id,steps)
            steps+=RecipeLab.operations[a];f=session.push(TinyDecoder.actionTokens[a])
        }
        return Recipe(ch.id,steps)
    }
}

data class LearningResult(val candidate:ExplorerAdapter,val lossBefore:Float,val lossAfter:Float,
    val functionalBefore:Int,val functionalAfter:Int,val total:Int,val accepted:Boolean,val changed:Int)

object SleepLearning {
    fun train(model:TinyDecoder,current:ExplorerAdapter,recipes:List<Recipe>,active:()->Boolean):LearningResult{
        val verified=recipes.filter{RecipeLab.verify(it).accepted}.distinctBy{it.challenge}
        require(verified.isNotEmpty()){"Sin experiencias verificadas"}
        // Distinct observed cases: training sees cases 0/1; evaluation sees 2/3,
        // never used for gradients. Replay all previously accepted skills.
        val train=verified.flatMap{r->(0..1).flatMap{ExplorerTask.targets(model,r,it,active)}}
        val validation=verified.flatMap{r->(2..3).flatMap{ExplorerTask.targets(model,r,it,active)}}
        val candidate=ExplorerAdapter(current.values.copyOf())
        val before=validation.map{current.loss(it)}.average().toFloat()
        candidate.fit(train,active,24)
        val after=validation.map{candidate.loss(it)}.average().toFloat()
        val oldResults=mutableListOf<Boolean>();val newResults=mutableListOf<Boolean>()
        for(r in verified){
            val ch=RecipeLab.challenges.first{it.id==r.challenge}
            for(v in 2..3){
                oldResults+=RecipeLab.verify(ExplorerTask.generate(model,current,ch,v,active)).accepted
                newResults+=RecipeLab.verify(ExplorerTask.generate(model,candidate,ch,v,active)).accepted
            }
        }
        val nonRegression=oldResults.indices.all{!oldResults[it]||newResults[it]}
        val changed=candidate.values.indices.count{candidate.values[it]!=current.values[it]}
        val accepted=changed>0&&before.isFinite()&&after.isFinite()&&after<before-0.005f&&nonRegression
        return LearningResult(candidate,before,after,oldResults.count{it},newResults.count{it},oldResults.size,accepted,changed)
    }
}

/** Bounded search seeded by model output, guided only by observed examples.
 * No prewritten answer or hidden verifier result enters the proposal score.
 */
object BoundedDiscovery{
    private fun distance(a:List<String>,b:List<String>):Int{
        var row=IntArray(b.size+1){it}
        for(i in a.indices){
            val next=IntArray(b.size+1);next[0]=i+1
            for(j in b.indices)next[j+1]=minOf(next[j]+1,row[j+1]+1,row[j]+if(a[i]==b[j])0 else 1)
            row=next
        }
        return row.last()
    }
    fun improve(ch:Challenge,seed:Recipe,active:()->Boolean):Recipe{
        if(RecipeLab.verify(seed).accepted)return seed
        fun score(steps:List<String>):Int=ch.trials.take(2).sumOf{t->
            val output=if(steps.isEmpty())t.input else RecipeLab.apply(steps,t.input)
            distance(output,t.expected)
        }
        val priority=seed.steps.distinct().filter{it in RecipeLab.operations}
        val operations=(priority+RecipeLab.operations).distinct()
        var beam=listOf(emptyList<String>())
        var best=seed
        var bestDistance=if(seed.steps.isEmpty())Int.MAX_VALUE else score(seed.steps)
        repeat(6){
            check(active()){"Exploración interrumpida"}
            val ranked=beam.flatMap{prefix->operations.map{prefix+it}}
                .map{it to score(it)}.sortedWith(compareBy<Pair<List<String>,Int>>{it.second}.thenBy{it.first.size})
            for((steps,dist) in ranked){
                if(dist<bestDistance){best=Recipe(ch.id,steps);bestDistance=dist}
                if(dist==0&&RecipeLab.verify(Recipe(ch.id,steps)).accepted)return Recipe(ch.id,steps)
            }
            // Preserve diverse intermediate states to escape redundant operation loops.
            beam=ranked.distinctBy{(steps,_)->ch.trials.take(2).map{RecipeLab.apply(steps,it.input)}}.take(24).map{it.first}
        }
        return best
    }
}
