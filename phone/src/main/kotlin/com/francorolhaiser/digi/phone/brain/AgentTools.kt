package com.francorolhaiser.digi.phone.brain

import android.content.Context
import android.provider.Settings
import com.google.ai.edge.litertlm.*
import com.francorolhaiser.digi.phone.FloatingDigiService
import com.francorolhaiser.digi.phone.memory.DigiMemory
import com.francorolhaiser.digi.phone.resources.DeviceResources
import org.json.JSONObject
import java.io.File

/** Read-only capabilities. Neither model supplies a path, permission or executable. */
internal class AgentTools(val c:Context,val s:BrainStore){
    private val help=File(c.filesDir,"digi-ayuda.txt")
    private class Spec(val description:String,val read:(String)->String)
    private val registry=linkedMapOf<String,Spec>()
    init{
        if(!help.exists())help.writeText("Digi puede observar su estado y consultar sus habilidades. Las acciones requieren validación.")
        registry["capacidades"]=Spec("Enumera las herramientas disponibles"){registry.keys.joinToString()}
        registry["estado"]=Spec("Consulta identidad, instinto y estado corporal"){
            DigiMemory.identity(c).name+" · "+LocalBrain.instinct+" · "+FloatingDigiService.bodyState}
        registry["archivos"]=Spec("Enumera archivos propios y tamaños"){
            "ayuda: ${help.length()} bytes, modelo principal: ${LocalBrain.modelSize(c)} bytes, Qwen: ${if(Qwen.ready(c))Qwen.size else 0} bytes"}
        registry["leer_ayuda"]=Spec("Lee el documento propio de ayuda"){help.readText().take(300)}
        registry["entorno"]=Spec("Consulta entorno Android y batería"){
            "Android ${android.os.Build.VERSION.SDK_INT}, flotante: ${Settings.canDrawOverlays(c)}, batería: ${DeviceResources.read(c).battery}"}
        registry["habilidades"]=Spec("Lista habilidades verificadas"){s.recipes().joinToString{it.id}.ifBlank{"Sin habilidades verificadas"}}
        registry["recuerdos"]=Spec("Consulta recuerdos locales con una palabra clave"){s.recall(it).ifBlank{"Sin coincidencias"}}
    }
    fun catalog()=registry.entries.joinToString("\n"){it.key+(if(it.key=="recuerdos")"(consulta)" else "()")+" — "+it.value.description}
    fun nativeTools()=registry.map{(id,spec)->tool(object:OpenApiTool{
        override fun getToolDescriptionJsonString():String{
            val schema=if(id=="recuerdos")"""{"type":"object","properties":{"consulta":{"type":"string"}},"required":["consulta"]}""" else """{"type":"object","properties":{}}"""
            return JSONObject().put("name",id).put("description",spec.description).put("parameters",JSONObject(schema)).toString()
        }
        override fun execute(paramsJsonString:String):String=error("Solo ejecución manual")
    })}
    fun execute(id:String,args:JSONObject):String{
        val spec=registry[id]?:error("Herramienta desconocida")
        val query=if(id=="recuerdos"){
            require(args.length()==1&&args.opt("consulta") is String){"Se requiere consulta de texto"}
            args.getString("consulta").trim().also{require(it.length in 2..80){"Consulta fuera de límites"}}
        }else{require(args.length()==0){"No admite argumentos"};""}
        return spec.read(query).take(300)
    }
}
