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
        if(!help.exists())help.writeText("Digi can check its state and list its skills. Actions require validation.")
        registry["capacidades"]=Spec("List tools"){registry.keys.joinToString()}
        registry["estado"]=Spec("Check identity, instinct and body"){
            DigiMemory.identity(c).name+" · "+LocalBrain.instinct+" · "+FloatingDigiService.bodyState}
        registry["archivos"]=Spec("List app files and sizes"){
            "help: ${help.length()} bytes, main model: ${LocalBrain.modelSize(c)} bytes, Qwen: ${if(Qwen.ready(c))Qwen.size else 0} bytes"}
        registry["leer_ayuda"]=Spec("Read help"){help.readText().take(300)}
        registry["entorno"]=Spec("Check Android and battery"){
            "Android ${android.os.Build.VERSION.SDK_INT}, overlay: ${Settings.canDrawOverlays(c)}, battery: ${DeviceResources.read(c).battery}"}
        registry["habilidades"]=Spec("List verified skills"){s.recipes().joinToString{it.id}.ifBlank{"No verified skills"}}
        registry["recuerdos"]=Spec("Find local memories by keyword"){s.recall(it).ifBlank{"No matches"}}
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
