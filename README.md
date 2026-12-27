# Digi Pomodoro · Wear OS · v0.2

App nativa en Kotlin, independiente del teléfono, para un reloj Wear OS
como el Samsung Galaxy Watch4. Sin internet, cuenta, IA, sensores ni
permisos de salud.

## Uso

- Digi: criatura pixel art de 16 × 16 con cuatro poses idle; tonos verdes para foco y azules para descanso.
- Foco: 25 minutos iniciales. Descanso: 5 minutos.
- Iniciar, pausar, continuar y reiniciar con el botón de flecha circular.
- El botón inferior cambia la fase cuando el temporizador está listo.
- Al finalizar una fase, se muestra la siguiente lista para iniciar
  manualmente; no se encadena un temporizador automáticamente.
- El icono de ajustes permite cambiar foco (1–90 min) y descanso (1–30 min).
  La configuración se habilita cuando el temporizador está listo.
- Se conserva la fase, la duración elegida y el temporizador al cerrar la app.
- El aviso de fin utiliza una notificación con vibración, si el sistema y
  los permisos lo permiten. El modo ahorro, No molestar y permisos pueden
  modificar o retrasar el aviso. Forzar la detención puede cancelar alarmas.

## Instalar desde el teléfono

1. Descarga el APK. El APK está destinado al reloj, no al teléfono.
2. En reloj y celular, conecta ambos a la misma Wi-Fi.
3. En el reloj: Ajustes > Acerca del reloj > Información de software.
   Toca varias veces la versión de software hasta activar las opciones de
   desarrollador (la ruta puede variar según la versión).
4. Activa Depuración ADB y Depuración inalámbrica (o Depurar por Wi-Fi).
5. En el celular instala Bugjaeger Mobile ADB:
   https://play.google.com/store/apps/details?id=eu.sisik.hackendebug
6. En Bugjaeger, abre una conexión de red. Si el reloj muestra
   "Emparejar nuevo dispositivo", usa Pair y después conecta a la IP y
   puerto de la pantalla principal de depuración inalámbrica (es distinto
   del puerto de emparejamiento). Si el reloj presenta un único IP:puerto,
   conéctate directamente y acepta la autorización en el reloj.
7. Abre Packages > + > seleccionar archivo APK, elige el APK y confirma.
8. Abre Digi Pomodoro en el reloj y permite las notificaciones. Desactiva
   la depuración ADB/inalámbrica una vez instalado.

Referencias:
https://developer.android.com/training/wearables/get-started/debug-wifi
https://sisik.eu/bugjaeger_faq

## Compilar

Abrir la carpeta en Android Studio con JDK 17 y SDK Android 35. El proyecto
incluye Gradle Wrapper 8.9. Desde la raíz: `./gradlew assembleDebug`
(en Windows: `gradlew.bat assembleDebug`). APK en
`app/build/outputs/apk/debug/app-debug.apk`.

El paquete es com.francorolhaiser.digipomodoro. minSdk 28, targetSdk 34,
compileSdk 35. El APK v0.2 instalado se firmó con una clave beta privada.
Para actualizarlo sin desinstalar ni perder datos, debe mantenerse esa firma.
La clave nunca debe subir a GitHub, tampoco sus contraseñas. Por defecto,
Gradle usa una firma debug local que no sirve para actualizar la beta instalada.
Para compilar con la firma beta en un entorno privado, establecer
`DIGI_KEYSTORE_PATH`, `DIGI_STORE_PASSWORD`, `DIGI_KEY_ALIAS` y
`DIGI_KEY_PASSWORD` mediante variables de entorno protegidas.

## Arquitectura

- TimerModel.kt: estados y lógica pura.
- TimerStore.kt: persistencia, alarmas, recuperación y notificación.
- MainActivity.kt: controles del reloj y anillo de progreso.
- app/src/test/java/com/francorolhaiser/digipomodoro/TimerModelChecks.kt: pruebas ejecutables de la lógica pura.

Validación realizada: compilación Kotlin, conversión DEX, empaquetado,
verificación de firma e integridad, y pruebas de la máquina de estados.
No se ha ejecutado todavía en un Galaxy Watch4 físico; se debe verificar
la notificación, el ajuste visual y la duración de batería en el dispositivo.


## Desarrollo

- `main`: base estable; desarrollar cambios en ramas `feature/...` y revisar
  las pruebas antes de integrarlos.
- `./gradlew testDebugUnitTest`: pruebas de Kotlin/JUnit, incluyendo
  la lógica original del temporizador.
- GitHub Actions: comprueba los tests y genera un APK debug de CI en cada
  cambio. **No instalar ese APK sobre la beta firmada existente**: su firma
  no coincide y la firma debug de CI puede variar entre ejecuciones.
- Una entrega al reloj requiere una compilación con la clave beta original
  en entorno privado (y verificación de firma). No subir claves al repositorio.
- v0.3 aún no implementada: consultar Proyecto Digi en ChatGPT Space,
  especialmente el plan P0–P7:
  https://chatgpt.com/space/page_c66ecf9ecafc8191a9f9921158f0f9ba
- Este repositorio solo contendrá código y pruebas sintéticas; no historial
  personal de Pomodoros ni telemetría del usuario.

### Corte de prueba P1 — 0.3-dev.1 (en desarrollo)
- Módulo `core`: reducer determinista, recuperación, registro y borradores,
  contrato transaccional y codec versionado. Wear usa un adaptador SQLite
  con una fila atómica por agregado en lugar de Room para este corte,
  evitando dependencias Android adicionales. Normalizar/migrar tablas
  antes de escalar la analítica y el historial; no borrar la fila original.
- La migración desde v0.2 preserva ajustes compatibles y sesión en curso,
  sin crear un historial anterior inexistente. La sesión importada se
  marca legacy y se excluye de análisis/evolución porque no tiene fecha
  de inicio original fiable. El historial nuevo sí registra fecha y zona.
- Interfaz temporal de evaluación; todavía no incluye adaptación,
  santuario, evolución, sincronización o estadísticas. Se requieren
  pruebas en el Galaxy Watch4 antes de integrar.

### Corte B — 0.3-dev.2: Pomodoro adaptativo
- Ventana móvil de tres focos completos productivos de igual duración,
  posteriores a la última propuesta resuelta o edición manual. Tres
  notas >= 8 y tres respuestas afirmativas permiten +5 min; dos notas
  <= 5 permiten -5 min. Los límites son 10–90 min. Se conserva una
  propuesta pendiente al cerrar o reiniciar; no modifica duración sin
  consentimiento ni se repiten muestras tras resolverla.
- Un bloque improductivo da paso a una elección explícita de saltar o
  realizar el descanso. No se asigna una nota inventada. El resto de
  preguntas permanece sin temporizador de cierre.
- Codec de estado v2 lee v1 sin destruir registros y comienza la ventana
  de adaptación con las futuras evaluaciones. Cursor local append-only;
  no reordenar historial Wear al implementar sincronización.
- Las pruebas físicas de todos los cortes se aplazan hasta integración
  final por decisión de Franco. Mantener las pruebas automáticas en cada
  cambio; main conserva v0.2. La interfaz provisional será reemplazada
  en P3.

### Corte C inicial — santuario visual
- Fondo negro fijo con estrellas, nubes y templo a escala pixelada. Capullo
  de 32×32 original, colores marfil/oro y animación ligera por estado.
- Doble toque fuera de Digi/anillo para iniciar/pausar; toque del anillo
  muestra tiempo 5 s; mantén pulsado el fondo para abrir menú. El menú
  también contiene acciones accesibles, duraciones, fin confirmado y
  reducción de animaciones. El descanso y las evaluaciones no autoencadenan.
- Preguntas persistentes con globo de texto progresivo y transición del
  personaje hacia un lateral con mirada al centro. El clic en Digi se
  reservará a los hallazgos reales de P6.
- Diseño visual todavía requiere verificación en esfera física; no se
  fuerza pantalla siempre activa. La vibración depende de notificaciones
  autorizadas. La reacción por puntuación y tendencia es provisional.

### Corte C — 0.3-dev.4: evolución
- Cuatro diseños originales: capullo de 32×32 y tres formas de 48×48,
  reinterpretaciones simplificadas de los conceptos elegidos A2/B3/C3.
- Siete fechas locales distintas con al menos cuatro horas de focos completos
  declarados productivos. Excluye legado, incompletos, improductivos y
  descansos. Elección de una de tres formas con RNG uniforme; se persiste
  en la misma transacción que la evaluación y no se vuelve a sortear.
- Codec v3 migra v1/v2 sin pérdida. La transición visual es breve y
  decorativa; la forma persistida prevalece tras reiniciar.
- Pruebas de reloj y revisión de sprites físicos aplazadas al final,
  incluyendo autonomía, vibración, legibilidad, gestos y recuperación.

### Corte D inicial — teléfono y sincronización local (0.3-dev.5)
- Módulo phone: historial SQLite por UUID/revisión/origen, filtro 7/28/mes,
  minutos efectivos versus temporizador, concentración media y gráfico.
  Sin timer propio ni datos ficticios. Diario de hallazgos pendiente de P6.
- Transportes Data Layer evaluados: DataClient puede respaldar datos en
  Google Cloud, incompatible con el requisito de no enviar historial a
  servidores. Se elige RFCOMM Bluetooth seguro y directo, sin INTERNET ni
  ubicación, solo dispositivos vinculados y elegidos por el usuario.
  Referencias: https://developer.android.com/training/wearables/data/client-types
  y https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices
- Protocolo binario v1 con límites, UUID de la instalación receptora,
  lotes de registros finalizados, acuses y reintentos; el wearable es
  prioritario ante conflictos y no se transmite el temporizador activo.
  Acuses en SQLite antes de avanzar cola; recepción atómica e idempotente.
  Un borrado local en teléfono rota su generación para poder recibir
  historial de nuevo. No elimina los registros del reloj.
- Primer transporte solo mientras ambas apps están visibles; el reloj
  reintenta cada minuto y tras evaluación. No afirmar sincronización
  en segundo plano ni compatibilidad Galaxy Watch4 hasta verificar.
  Pendientes: integración de hallazgos teléfono→reloj, robustecer
  reanudación/reconexión fuera de primer plano y pruebas físicas.

### Corte E inicial — hallazgos, diario y diálogo (0.3-dev.6)
- F1–F9 calculadas sobre registros válidos; F10 reservado. Contrastes
  exploratorios por fecha (2.000 réplicas de bootstrap, semilla reproducible,
  p aproximado ajustado Bonferroni; mínimos de muestra/efecto, dispersión,
  intervalo y techo de certeza con pocas fechas independientes).
  No implica causalidad ni validación empírica de supuestos.
- F5 compara pares por jornada; F6/F8 requieren rest completo y vínculos
  consecutivos; F7 meses; F9 récord observado sin p-valor.
- Diario conserva texto/evidencia original y la versión vigente; candidatos
  repetidos no duplican entradas. Pool válido enviado por Bluetooth al reloj.
  Por prudencia los hallazgos analíticos expiran al final del día siguiente
  al cálculo si no se sincronizan; F9 vence tras 7 fechas salvo nuevo récord.
- Digi habla solo por toque en reposo/descanso, 50% de probabilidad, recencia
  exponencial, permite repetir; si no hay hallazgos válidos dice que aún no
  observó nada curioso. No detiene el descanso; texto progresivo, toque
  para revelar/cerrar, cierre tras 30 s una vez revelado.
- Protocolo local v2 (ambos APK deben coincidir). El transporte todavía
  requiere probar Galaxy Watch4 y teléfono; no se promete segundo plano.
  La calibración estadística con datos reales permanece abierta.

### Candidato 0.3-beta.1
- Ambos APK usan el identificador y certificado beta original (instalar
  como actualización; no desinstalar para evitar perder historial).
- Opcional: servicio de sincronización en primer plano en el teléfono
  (activación explícita y notificación del sistema), tarea Wear periódica
  de 15 min sujeta a batería y restricciones de Android. Si está
  desactivado, sincroniza al abrir ambas aplicaciones. No se garantiza
  tiempo exacto ni funcionamiento en el Galaxy Watch4 hasta prueba física.
- El menú Wear incluye vista de prueba aislada de las cuatro formas y
  gestos; no cambia el personaje real ni escribe historial. Las pruebas
  sintéticas de temporizador siguen fuera del historial (reloj inyectado).
- La beta candidata requiere prueba física integral, revisión estética,
  permisos Bluetooth/alarmas, recuperación, alertas, autonomía, sincronización
  real y calibración empírica del análisis. No declarar release final ni
  fusionar main antes de validar. La decisión de Franco es posponer pruebas
  físicas hasta el final, manteniendo comprobaciones automatizadas.

### Candidato 0.3-beta.2 — arte final v4
- Las cuatro formas usan atlas aprobados de 192×576, 27 celdas de 64×64
  cada uno, nueve estados, tres dibujos distintos por animación. El orden
  de filas es reposo, foco, descanso, pausa, conversación, aprobación,
  alegría, ánimo y celebración. Tiempos originales del paquete v4
  conservados (idle 0→1→2→1 excepto Ofanim 0→1→2).
- Exterior negro con transparencia para integrar el santuario (no se
  recolorean las ilustraciones). Escalado entero sin suavizado, posiciones
  de los atlas preservadas. Carga por forma y caché de cuatro atlas;
  solo se solicita repintado al cambiar fotograma si la vista es visible.
- El menú Vista de prueba recorre las cuatro formas y nueve estados sin
  cambiar historial, reloj ni evolución real. Pequeña reacción al concluir
  una fase; se conserva el diálogo y la reacción tras evaluación.
- Wear y Android actualizados a versionCode 10. Sin migración adicional
  ni cambios al protocolo v2, manteniendo compatibilidad de firma.
- Android en este alcance es Digi Diario (historial, estadísticas, diario)
  y no un temporizador paralelo. No se incorporan LLM, salud ni F10.
- La versión se entrega para instalación y pruebas físicas, no se declara
  validada en hardware. Wear OS controla retorno de pantalla, alarmas y
  tareas en segundo plano. Pendiente verificar permisos, sincronización,
  autonomía y legibilidad en el Galaxy Watch4.

### Candidato 0.3-beta.3 — revisión final de peso y errores
- Atlas v4 recodificados como PNG indexados con transparencia, comprobados
  píxel por píxel en RGBA contra beta.2: 426.889 a 120.151 bytes, sin
  modificaciones artísticas, resolución, anclajes ni tiempos.
- El reloj consulta el estado cada 500 ms en vez de cada 250 ms; las
  animaciones conservan su temporización propia. La programación de la
  tarea Bluetooth se revisa al intentar sincronizar en lugar de cada tick.
- Reintento tras reabrir la aplicación y cuando otro cliente ocupa el
  transporte, estado de desconexión explícito y comprobación de generación
  antes de guardar una respuesta. Un callback de tarea anterior no
  puede finalizar la tarea nueva ni una conexión vieja borrar su referencia.
- El teléfono conserva la posición de lectura en actualizaciones y reutiliza
  el análisis del mismo día si el historial no cambió (caché en memoria,
  sin schema nuevo). No cambia fórmulas, registros ni evolución.
- VersionCode 11, firma beta original y protocolo v2 sin cambio.
- 42 comprobaciones del núcleo y pruebas antiguas ejecutadas de nuevo.
  La reconexión, autonomía y apariencia física siguen pendientes en hardware.

## 0.4-beta.1 — Android autónomo (celular primero)

Rama `feature/v04-phone` a partir de v0.3-beta.3. La versión Wear OS no se
promueve ni se requiere. El teléfono reutiliza la máquina de estados y las
nueve funciones estadísticas ya verificadas. La conexión Bluetooth anterior
queda en la rama v0.3; el nuevo APK no solicita ese permiso.

- Interfaz adaptada a pantalla táctil: fondo oscuro, paleta crema/lavanda/dorado,
  temporizador digital, registro, evaluación y ajustes. Se reutiliza el atlas
  transparente original del Serafín (64×64, ampliación entera); no hay nuevas
  evoluciones en esta beta.
- Foco/pausa/reanudación/cancelación, 25/5 min editables y descanso largo opcional
  cada 4 ciclos (15 min por defecto). Pregunta de trabajo efectivo, puntuación
  1–10 y posibilidad de continuar; actividad principal del descanso. Los
  bloques improductivos no reciben una puntuación inventada y permiten saltar
  el descanso. Las propuestas adaptativas requieren confirmación.
- Estado y borradores guardados atómicamente en archivos privados
  (`phone-timer-v04.bin`); proyección idempotente a SQLite `digi_history.db`
  que conserva registros anteriores. Alarma de fin de ciclo y recuperación
  después de cierre o reinicio; pedir notificaciones y permitir alarmas exactas
  en Ajustes para avisos puntuales en reposo. Android puede retrasar alarmas
  inexactas o impedirlas si se fuerza la detención.
- Histograma horario, resumen diario/semanal/mensual, diario de hallazgos con
  evidencia estadística, exportación CSV. No se fabrican datos. Se desbloquean
  hasta dos hallazgos nuevos al día; toque al Digi en reposo/descanso con
  probabilidad del 50%, peso por novedad, repeticiones permitidas, texto gradual
  y salida táctil o a los 30 s tras mostrar el texto.
- Pulsaciones con vibración breve y tono del sistema; reacciones con tono
  distinto. Ajustes independientes de sonido, vibración, animación, color y
  notificaciones. Sin audio ni modelos descargados, sin LLM ni internet.
- Candidato compilado para API 28–34 (compile SDK 35), versionCode 12, con
  firma compatible con las betas previas. Instalación directa en teléfono.
  Validar en hardware: legibilidad y tamaños de controles, avisos con pantalla
  apagada, permisos, latencia, audio y vibración.

### v0.4-beta.2 — Casa de Digi (Android)

Se sustituye la vista decorativa del avatar del teléfono por un pequeño terrario isométrico con una casa, un estanque, vegetación estática y objetos que aparecen. El dinosaurio se muestra con el recurso original de Chromium (BSD-3-Clause; aviso y procedencia en assets y dentro del APK), presentado en un solo color con fondo transparente. El atlas anterior queda en el historial de Git y los recursos de Wear no se modifican.

Motor local `TerrariumWorld`: hambre, energía, exploración, alimentación, curiosidad por objetos, colección y descanso. La simulación avanza únicamente mientras la vista está visible y las animaciones están habilitadas; no modifica el temporizador ni la base de datos. El mundo se conserva al cambiar de vista en la misma actividad, pero empieza de nuevo al cerrar/recrear el proceso/actividad. No incluye superposición encima de otras apps, LLM, voz, persistencia de la mascota ni simulación en segundo plano. El toque conserva el sistema previo de comentarios. Las reacciones se representan con movimiento sencillo, no con una simulación de articulaciones.

Pruebas JVM: 43 escenarios existentes del core y 20 simulaciones deterministas de terrario (comida, colección, reposo, límites y tiempo máximo de avance). Falta prueba de instalación y experiencia visual en hardware.

### v0.4-beta.3 — Instintos y cristales

El consumo de energía, hambre y sed aumenta con la distancia recorrida, además de un metabolismo basal pequeño. El Digi sube una pendiente real a una meseta con un pequeño manantial; el estanque grande desaparece. Los alimentos y cristales aparecen en posiciones variadas. Las nueve tonalidades de los cristales representan una colección base 9 (blanco a negro): nueve del mismo tono se convierten en uno del siguiente; la última categoría no se fusiona. El total se conserva en preferencias separadas del temporizador; los demás estados vitales siguen siendo temporales. Los gestos de boca, parpadeos de intervalo variable, paso y movimientos de comer y beber se calculan al dibujar utilizando la hoja de Chromium intacta. Paleta de interfaz verde apagado, negro verdoso y marfil; nuevo icono original de cristal digital. No hay permisos de superposición ni cambios al reloj.

### Android 0.4-beta.4 — ecosistema del terrario
- Relieve en las dos caras traseras: barranco, bosque y refugio; río en el desnivel delantero.
- Tres necesidades alimentarias independientes: recolección en bosque, caza en hierbas y pesca en estanque/río. Digi puede fallar una caza o pesca; lleva el alimento al refugio.
- Un único generador comparte el máximo de dos oportunidades alimentarias simultáneas, con reposición y espera por categoría. No quedan restos acumulados.
- Peces saltan ocasionalmente, Digi espera y sumerge la cabeza; hierbas ocultan parte del cuerpo. Las perlas son más espaciadas; se conserva el contador y la conversión de cristales.
- El terreno estático se rasteriza una sola vez; la simulación sigue suspendida fuera de pantalla o con movimiento reducido. Sin cambios en el Pomodoro ni en el almacenamiento de sesiones.
- Verificación JVM: 20 semillas, 800 segundos simulados por semilla; rutas sin atravesar agua, consumo de las tres categorías, descanso, bebida y persistencia de cristales.

### Android 0.4-beta.5 — terrario ampliado
- Lienzo de 256 × 196 frente a 160 × 112, mayor altura adaptable en la pantalla de inicio, personaje relativamente más pequeño y más puntos de exploración.
- Terreno enriquecido con estratos, sendero, rocas, raíces, árboles, cabaña con ventana, orillas y plantas acuáticas. Fondo y cuatro grupos de hierba se rasterizan y reutilizan; no hay texturas externas nuevas.
- Hierbas ancladas al mundo y ordenadas por profundidad para ocultar el cuerpo. Postura articulada y gradual a partir de la imagen existente, con pies apoyados, piernas flexionadas y cabeza inclinada al esconderse, pescar o beber.
- Viajes más largos en relación con el tamaño de Digi, conservación de las tres categorías de alimento, límite global de oportunidades y cristales. Pomodoro y datos sin cambios.

### Android 0.4-beta.6 — mundo más extenso
- Lienzo 416 × 366 y escala física del mundo 2,10 (antes 1,35); 25 destinos de exploración en lugar de 12. Mayor distancia real por trayecto, velocidad reajustada y un claro con flores y zona de cantos rodados. El ancho del personaje se limita a 28 dp en el terrario.
- Acantilado notablemente más alto y elevación del terreno asimétrica; estanque al oeste cerca del bosque, hierbas altas al este y navegación recalculada.
- Cámara lateral que sigue a Digi suavemente en pantallas estrechas, terrario de 70% de la altura de pantalla con desplazamiento vertical disponible, Pomodoro compacto fijo bajo la vista.
- Dos cuadros de agacharse importados sin redibujar de la hoja original oficial de Chromium, conservando licencia y atribución. Digi baja y levanta el cuerpo de forma intermitente dentro de las hierbas, y usa la misma postura en pesca y bebida.
- Prueba de 20 hábitats de 1200 segundos virtuales: verifica ambas posturas en hierba, ambos lugares de pesca, comida, agua, sueño, perlas, navegación y desnivel asimétrico.

### Android 0.5-beta.1 — Digi flotante
- Activación manual en Ajustes: aparece encima de otras apps mediante ventana pequeña, con permiso explícito. Servicio visible con acción de detener, no se inicia al encender el dispositivo; se oculta cuando la pantalla está bloqueada/apagada o se abre Digi.
- Paseos, sueño en una esquina, reacción de susto y torsión al arrastrar, mimos y travesuras ocasionales. Dos toques de cariño durante una travesura, o arrastre mantenido durante 0,7 s como salida incondicional; si se ignora se aparta. Opción para desactivar bromas.
- Registro opcional e independiente: permiso de acceso de uso, muestreo aproximado de aplicación en primer plano cada 5 s mientras el compañero está activo, pantalla encendida y desbloqueada. Totales diarios locales durante hasta 30 días, lista de hoy y borrado en Ajustes. No se usa accesibilidad, no se lee pantalla ni mensajes ni se interceptan los toques de otras apps. La pequeña preferencia de posición de travesuras se aprende exclusivamente de los mimos sobre Digi y se reinicia al parar.

### Android 0.5-beta.2 — personalidad y nuevo icono
- Icono adaptativo original: silueta moderna de dinosaurio en menta sobre verde oscuro, con icono de notificación monocromático independiente.
- Tolerancia a caricias variable: cinco a siete mimos rápidos aproximadamente pueden saturarlo; las caricias espaciadas no acumulan la misma molestia. Protesta, corre hacia una esquina y se esconde durante 10–19 segundos. La ventana escondida es semitransparente y no intercepta toques.
- Arranques de energía, pequeños juegos con una chispa digital y travesuras visuales propias; no se inyectan pulsaciones ni se manipula la interfaz de otras aplicaciones. El gesto de arrastre sigue teniendo prioridad sobre las bromas.

### Android 0.5 beta.3 — aprendizaje y poses flotantes

- Al arrastrar a Digi, aprende a evitar la región de origen: los desplazamientos repetidos aumentan su peso y la memoria decae lentamente. El mapa local de 5×5 se conserva entre ejecuciones, sin registrar toques de otras apps.
- Mantener pulsado al personaje alterna sentado, acostado y libre. Arrastrarlo restablece el comportamiento autónomo. Dormir utiliza el sprite bajo existente y una expresión de ojos cerrados.
- Travesuras reales experimentales, desactivadas por defecto: consentimiento en Digi y permiso de accesibilidad de Android. Solo teclas numéricas visibles de calculadoras compatibles Samsung, Google y AOSP; no operadores ni otras aplicaciones. Se exige ocho segundos sin interacción y un intervalo aleatorio de 4–7 minutos entre oportunidades; si una tecla se pulsa con éxito, Digi se ríe y huye. Sin permiso o tecla elegible no se ejecuta ninguna acción. Las travesuras visuales siguen siendo independientes.
