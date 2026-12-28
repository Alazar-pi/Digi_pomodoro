# Digi Android 0.55 beta.1

Digi es un experimento de criatura digital local. Esta versión prepara el agente para conectar un motor de lenguaje en 0.6, sin incorporar IA, fine-tuning ni automodificación. Android API 28+, Kotlin; un APK autónomo, sin red obligatoria ni permiso de internet.

## Estado y continuidad

- Base anterior conservada en la rama local `feature/v04-phone` (commit `8d4b1d0`), junto con Pomodoro, terrario, Wear OS y pruebas históricas. El paquete Android y certificado beta se mantienen para instalar encima de v0.5-beta.3. No se elimina ningún archivo de historial local del usuario; sus datos Pomodoro quedan inactivos. No desinstalar si se quieren conservar.
- Versión activa: `feature/v055-agent-shell`, APK 0.55-beta.1, versionCode 21. Solo módulo Gradle :phone. El código anterior permanece recuperable por Git, no se empaqueta.
- El sprite existente de Chromium se mantiene junto a su aviso de licencia, accesible desde la aplicación. Icono blanco/negro adaptativo construido usando ese recurso local, no un dinosaurio nuevo. La procedencia y licencia declaradas por el recurso de base están documentadas; verificar derechos de distribución externa antes de publicar.
- La UI de Android tiene tres páginas: Digi (activar, permisos, identidad), Chat (transporte de prueba, mensajes en memoria de sesión), Diagnóstico (estado, eventos acotados, recursos). El overlay está visible en otras aplicaciones, no encima de la propia pantalla de control; puede detenerse con notificación o botón. No usa accesibilidad, no realiza toques sobre otras aplicaciones.

## Arquitectura

| Paquete | Responsabilidad y contrato |
|---|---|
| agent | AgentCore recibe Observation, usa Policy para obtener Decision, valida mediante SkillRegistry, registra Trace. Resultado ACCEPTED no equivale a movimiento concluido; se confirma o cancela cuando el cuerpo informa el resultado. |
| brain | RulePolicy: política determinista, objetivos predefinidos. Una nueva implementación de Policy es el punto de entrada para v0.6; no accederá directamente a Android ni ejecutará herramientas. |
| body | FloatingDigiModel: estado y primitivas de movimiento/poses, reacción, memoria espacial, duración y reflejos. FloatingDigiService aloja la vista y adapta eventos Android. Las animaciones continúan localmente sin invocar el agente cada fotograma. |
| skills | Catálogo local por id, descripción, precondición y ejecución. Solo acciones integradas de cuerpo; no código dinámico. |
| perception | Environment: instantánea tipada (reloj, pantalla, último contacto con Digi, aplicación en primer plano si se autoriza, tiempo agregado disponible); DigiUsage conserva tiempos aproximados locales limitados a 30 días mientras Digi esté activo. No se inspeccionan pantallas ni texto. |
| resources | DeviceResources: RAM disponible del sistema, heap Java/Kotlin (no PSS total), almacenamiento libre, batería y carga; caché de 15 s para el agente. Estado de pantalla, pausa del servicio y permisos limitan la actividad. No hay economía ni control autónomo de permisos. |
| memory | Identidad UUID+nombre+fecha de creación del registro, posición y postura, zonas evitadas previas, catálogo inicial de habilidades; estado versionado en preferencias privadas. Diagnóstico separado, máximo 80 eventos sin contenido de chat ni nombres de aplicaciones registrados. |
| communication | MessageChannel y MessageResponder, reemplazables. TestResponder devuelve una confirmación explícita de prueba; el texto no se almacena entre sesiones. |

Flujo: eventos táctiles, cuerpo disponible y cambios permitidos de aplicación → instantánea → objetivo → habilidad → resultado → espera. Solo una acción iniciada puede estar pendiente; el usuario puede interrumpirla. Cuando la pantalla no está activa o la app de control está visible, se suspende la animación. El registro de tiempo requiere permiso de uso y activación manual, contabiliza por muestras, no es una medición exacta de atención ni actividad física. La inactividad disponible es tiempo desde último contacto con Digi, no toca ni vigila otras aplicaciones.

## Compilación y pruebas

Gradle: `./gradlew :phone:testDebugUnitTest :phone:assembleDebug`. Firma beta mediante variables de entorno DIGI_KEYSTORE_PATH, DIGI_STORE_PASSWORD, DIGI_KEY_ALIAS, DIGI_KEY_PASSWORD; el repositorio no incluye claves. La rama tiene CI actualizado para teléfono; no se ejecutó CI remoto. Minificación de clases sin ofuscación ni optimización agresiva para que el beta siga siendo depurable.

La prueba JVM AgentTest ejecuta 20 semillas del cuerpo con el núcleo, decisiones por reglas, interrupción, herramienta desconocida, pausa, recuperación tras toque, memoria espacial restaurada, posturas y canal de prueba sustituible. La compilación local separada utiliza SDK 35, Kotlin 2.1 y R8 8.9.35; ver la hoja de control del Space para resultados y comprobaciones físicas. Las pruebas JVM no sustituyen Android real.

## Pruebas físicas pendientes (no desinstalar)
1. Instalar como actualización; abrir y comprobar icono. Activar; aceptar ventana flotante y notificaciones si Android las solicita.
2. Salir a otra app; observar caminar, juego/reposo, toque, arrastrar y pulsación larga; comprobar que no obstaculice el uso, que se oculte al bloquear y se detenga desde notificación.
3. Abrir Diagnóstico; comprobar objetivos/resultados reales, recursos y registro; limpiar historial sin afectar identidad.
4. Enviar mensaje de prueba; verificar que se identifica como prueba. Cambiar nombre; detener, cerrar y reiniciar el teléfono; verificar ID, nombre y memoria espacial. Reactivar manualmente el overlay tras reinicio.
5. Activar opcionalmente tiempos de uso; conceder permiso de Android, cambiar aplicaciones, esperar al menos 30 s; revisar registro y desactivar/revocar el permiso. Probar que funciona sin él.
6. Comparar RAM y batería en el mismo teléfono con periodos equivalentes y registrar fluidez; el tamaño APK medido localmente no representa RAM, batería ni tamaño instalado.
