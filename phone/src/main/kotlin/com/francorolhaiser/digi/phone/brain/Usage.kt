package com.francorolhaiser.digi.phone.brain

import android.content.Context
import java.text.SimpleDateFormat
import java.util.*

/** App-owned labels only. One bounded aggregate per control, never an event log. */
internal object Usage {
    private fun db(c:Context)=c.getSharedPreferences("digi_controls_85",0)
    val pages=listOf("Sistema","Chat","Mente","Inicio")
    private val fixed=listOf("Chat iniciado","Chat completado","Chat cancelado","Chat con error",
        "Laboratorio iniciado","Laboratorio cancelado","Laboratorio terminado","Laboratorio parcial","Laboratorio con error",
        "Ciclo manual","Descanso automático","Descanso completado","Saludo automático","Widget · mover","Widget · agitar","Widget · abrir",
        "Widget · Enviar","Widget · Historial","Widget · Mente","Widget · ×","Widget · Aceptar","Widget · Posponer",
        "Contexto","Selector de chat","Mostrar u ocultar widget","Dormir","Indicador de estado")
    private val labels=linkedSetOf<String>().apply{addAll(fixed);addAll(pages);addAll(ControlNames.all)}
    fun enabled(c:Context)=db(c).getBoolean("active",true)
    fun enable(c:Context,value:Boolean)=db(c).edit().putBoolean("active",value).apply()
    fun clear(c:Context)=db(c).edit().clear().putBoolean("active",enabled(c)).apply()
    @Synchronized fun hit(c:Context,k:String,ms:Long=0L){
        if(k !in labels||!enabled(c))return
        val p=db(c)
        val day=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date())
        val e=p.edit()
        if(!p.contains("since"))e.putString("since",day)
        if(ms>0)e.putLong("ms$k",p.getLong("ms$k",0)+ms)
        else {
            e.putInt("n$k",p.getInt("n$k",0)+1)
            if(p.getString("day$k","")!=day)e.putInt("days$k",p.getInt("days$k",0)+1).putString("day$k",day)
        }
        e.apply()
    }
    @Synchronized fun report(c:Context):PublicLab{
        val p=db(c)
        val lines=labels.sortedByDescending{p.getInt("n$it",0)}.joinToString("\n"){k->
            val n=p.getInt("n$k",0)
            val last=p.getString("day$k","—")
            val days=p.getInt("days$k",0)
            val sec=p.getLong("ms$k",0)/1000
            "$k · $n · $days · $last"+if(k in pages)" · $sec s" else ""
        }
        return PublicLab("Digi 0.8.5 · Uso de la interfaz","Desde "+p.getString("since","hoy")+
            "\nControl o evento · usos · días · último día · tiempo visible por pantalla\nCero también puede indicar que el control no estaba disponible.\n\n"+lines)
    }
}

private object ControlNames { val all=listOf(
    "Abrir Acciones y memoria",
    "Abrir Ajustes y preferencias",
    "Abrir Aprendizaje durante el descanso",
    "Abrir Autopercepción y entorno",
    "Abrir Biblioteca de modelos",
    "Abrir Cerebro local",
    "Abrir Contacto y saludos",
    "Abrir Diagnóstico del dispositivo",
    "Abrir Diario y experiencias",
    "Abrir Historial local",
    "Abrir Iniciativa de Digi",
    "Abrir Instintos",
    "Abrir Memoria autobiográfica",
    "Abrir Personalidad · experimental",
    "Abrir Rendimiento",
    "Abrir Uso de los controles",
    "Aceptar y conversar",
    "Acoplar al borde al soltar",
    "Activar",
    "Actividad con pantalla apagada",
    "Actualizar",
    "Animaciones",
    "Borrar contadores",
    "Borrar ejemplos y ajustes de estilo",
    "Borrar registro de uso",
    "Cambiar motor manualmente",
    "Cancelar",
    "Compromisos del chat",
    "Configurar envío a GitHub",
    "Configurar modelo en Mente",
    "Copiar chat",
    "Créditos del sprite",
    "Desactivar iniciativa y detener tarea",
    "Descansar y consolidar",
    "Descargar",
    "Descargar LoRA de Gemma",
    "Descartar",
    "Deshacer último cambio",
    "Detener servicio de Digi",
    "Dormir",
    "Dormir ahora",
    "Ejecutar un ciclo de prueba",
    "Elegir otro modelo desde el teléfono",
    "Enviar",
    "Exportar a GitHub",
    "Exportar modelo instalado",
    "Exportar observaciones y rendimiento",
    "Exportar preferencias privadas",
    "Exportar uso a GitHub",
    "Guardar copia de recuerdos",
    "Guardar localmente",
    "Guía de comandos",
    "Historial de cambios",
    "Iniciar experimentos",
    "Iniciar servicio en segundo plano",
    "Iniciativa autónoma",
    "Iniciativas sociales",
    "Ir a ",
    "Ir a Chat",
    "Ir a Inicio",
    "Ir a Mente",
    "Ir a Sistema",
    "Limpiar historial",
    "Modelo 0 descartar",
    "Modelo 0 gestionar",
    "Modelo 1 descartar",
    "Modelo 1 gestionar",
    "Modelo 2 descartar",
    "Modelo 2 gestionar",
    "Mostrar señales sobre Digi",
    "Mostrar u ocultar widget",
    "Nombre de Digi",
    "Ocultar Digi en aplicaciones",
    "Permiso de uso",
    "Posponer",
    "Registrar tiempo de aplicaciones",
    "Restaurar recuerdos",
    "Revertir último ajuste de estilo",
    "Revisar preferencias",
    "Revisar uso",
    "Saludos espontáneos",
    "Selector de chat",
    "Solo Wi-Fi",
    "Sonido breve al acariciar",
    "Tamaño",
    "Tema",
    "Transparencia discreta",
    "Tu nombre",
    "Ver ejemplos guardados",
    "Ver pruebas técnicas anteriores",
    "Ver simulación experimental",
    "Ver tiempo de hoy",
    "Vibración al acariciar",
    "¿Por qué me saluda o espera?",
    "Último descanso"
)}
