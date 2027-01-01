package com.francorolhaiser.digi.phone.brain

import org.json.JSONArray
import org.json.JSONObject

/** Logical names only. No input can become a filesystem path. */
internal class Desk(private val state:JSONObject){
    private val docs=state.optJSONObject("docs")?:JSONObject().also{state.put("docs",it)}
    private val log=state.optJSONArray("changes")?:JSONArray().also{state.put("changes",it)}
    private fun keys()=docs.keys().asSequence().toList().sorted()
    private fun requireParent(path:String){
        if('/' in path)require(docs.optString(path.substringBeforeLast('/'))=="D"){"Create the folder first"}
    }
    fun record(id:String,before:String,after:String,title:String){
        log.put(JSONObject().put("time",System.currentTimeMillis()).put("id",id).put("before",before).put("after",after).put("title",title))
        while(log.length()>50)log.remove(0)
    }
    fun history()=(log.length()-1 downTo 0).map{log.getJSONObject(it)}
    fun undo(setting:(String,String,String)->Unit):String{
        val last=history().firstOrNull()?:return "Nothing to undo"
        val id=last.getString("id")
        val old=last.getString("before")
        val new=last.getString("after")
        when{
            id.startsWith("doc:")->{
                val path=id.drop(4)
                require(docs.optString(path)==new){"Document changed"}
                if(old.isEmpty())docs.remove(path) else docs.put(path,old)
            }
            id=="moveDoc"->{require(!docs.has(old)&&docs.has(new));docs.put(old,docs.remove(new))}
            else->setting(id,old,new)
        }
        log.remove(log.length()-1)
        return "Undone · "+last.getString("title")
    }
    fun document(cmd:Action):String{
        if(cmd.id=="list"||cmd.id=="find")return keys().filter{Guide.norm(it).contains(Guide.norm(cmd.arg))||Guide.norm(docs.getString(it).drop(1)).contains(Guide.norm(cmd.arg))}
            .joinToString("\n"){if(docs.getString(it)=="D")"$it/" else it}.take(1050).ifBlank{"No matching notes"}
        val path=Guide.path(cmd.arg)
        val old=docs.optString(path)
        if(cmd.id=="read"){
            require(old.startsWith("F")){"Document not found"}
            return "$path\n"+old.drop(1)
        }
        if(cmd.id=="moveDoc"){
            val dest=Guide.path(cmd.value)
            require(old.startsWith("F")&&!docs.has(dest)){"Check source and destination"}
            requireParent(dest)
            docs.put(dest,docs.remove(path));record("moveDoc",path,dest,"Move $path to $dest")
            return "Moved $path to $dest."
        }
        val new=when(cmd.id){
            "mkdir"->{require(old.isEmpty()){"Already exists"};"D"}
            "delete"->{require(old.isNotEmpty()&&keys().none{it.startsWith("$path/")}){"Missing or nonempty folder"};""}
            "write","append"->{
                require(old!="D"&&cmd.value.isNotBlank()){"Use “Save note title: text”."}
                val text=(if(cmd.id=="append"&&old.isNotEmpty())old.drop(1)+"\n" else "")+cmd.value
                require(text.length<=1000){"Note exceeds 1,000 characters"}
                "F"+text
            }
            else->error("Invalid operation")
        }
        requireParent(path)
        require(old.isNotEmpty()||docs.length()<256){"Note storage full"}
        if(old==new)return "Already saved."
        if(new.isEmpty())docs.remove(path) else docs.put(path,new)
        val title=when{new.isEmpty()->"Delete";new=="D"->"Create folder";old.isEmpty()->"Create";else->"Edit"}
        record("doc:$path",old,new,"$title $path")
        return if(new.isEmpty())"Deleted $path. You can undo this." else "Saved · $path"
    }
}
