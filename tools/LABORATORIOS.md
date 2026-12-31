# Digi 0.8.5 · Laboratorio de Gemma

En **Mente → Experimentos** pulsa **Iniciar experimentos**. Usa el modelo Gemma 4 E2B IT instalado desde la biblioteca de Digi. La sesión se ejecuta en el teléfono y puede durar más de una hora. No hace falta mover el teléfono. Android muestra el progreso en una notificación si le diste permiso. Puedes cancelar y luego iniciar de nuevo para retomar el caso pendiente. Exporta la sesión antes de empezar otra. La pantalla muestra la última sesión.

## Qué se mide

Se programan 181 casos. El último contiene múltiples mediciones. Las pruebas usan escenarios ficticios, sin acceso a documentos del usuario. Los presupuestos de contexto y razonamiento solo se aplican al laboratorio.

| Bloque | Diseño |
|---|---|
| A | 20 mediciones por motor en bloques de cinco. Cambio si hay 20 aciertos por lado, al menos 15 victorias pareadas y una mediana de razones de tiempo de 0,90 o menos. Si falla la carga del motor actual se intenta conservar uno funcional. |
| B | 2.048, 4.096, 8.192 y 16.384 tokens de capacidad solicitada, con una clave al inicio, medio o final. 8K y 16K dependen de la RAM disponible. La longitud real de entrada puede diferir. |
| C | Cinco problemas con presupuestos de razonamiento de 0, 128, 256, 512 y 1.024 tokens. El motor puede no aprovechar todo el presupuesto. |
| D | Selección directa, carpetas, plan y llamadas nativas. Tres objetivos de cada longitud entre 1, 2, 3 y 5 pasos. Las herramientas son simuladas. |
| E | Siete situaciones de error para leer cómo propone recuperarse. |
| F | Selección directa y jerárquica entre 4, 8, 16, 32 y 64 lectores ficticios. |
| G | Al final, 15 minutos continuos de inferencias. Si se interrumpe, inicia otro segmento completo al retomar. |
| H | Cinco días sintéticos en memoria aislada. Se compara recuperación local con resumen asistido. La promesa se comprueba con el motor de reglas. |
| I | Ocho preguntas sobre un perfil ficticio, sus necesidades, permisos e historial. |

## Leer los resultados

**Guardar localmente** genera un JSON. **Exportar a GitHub** muestra una vista previa pública. Los informes largos se publican con el token de Issues en una incidencia seguida de comentarios numerados. Mantén la app abierta hasta la confirmación. Si se corta el envío, vuelve a exportar la misma sesión para continuar desde la última parte confirmada. Comprueba la numeración antes de darla por completa.

- `ok` y `wrong` indican un resultado comprobable. `review` queda para lectura, sin penalización automática. `technical` y `skip` indican errores u omisiones.
- `ms` mide el caso. La carga se registra aparte. `cpuMs` corresponde al proceso. `trace` guarda las consignas y respuestas de prueba. Las métricas del motor como `ttftSec` y `tokensPerSec` solo aparecen si el motor devuelve datos positivos.
- `pssMiB` mide memoria proporcional del proceso. La temperatura y corriente de batería son del teléfono completo. Los tiempos de varias acciones incluyen todas las llamadas necesarias. La desviación estándar es poblacional.
- **Sistema → Uso de los controles** permite consultar, desactivar, borrar y exportar por separado contadores locales. El cero también puede corresponder a un control que nunca estuvo disponible. El tiempo visible se contabiliza al salir de la pantalla.

---

## Archivo de versiones anteriores

### Digi 0.8.3 · Lectura de resultados

En Mente → Experimentos pulsa Iniciar. La sesión recoge las mediciones, ejecuta las pruebas disponibles y genera un único informe. Exportar a GitHub crea una incidencia con el resumen de las pruebas. Guardar localmente conserva el detalle en un JSON. Cada nueva ejecución reemplaza la anterior. Guarda una copia local antes de repetir si necesitas comparar dos ejecuciones. Revisa el resumen antes de publicarlo en GitHub. Las preferencias privadas tienen una exportación separada.

## Lab 9 · Diagnóstico de agentes

Cada modelo resuelve 48 casos de herramientas ficticias. Seis objetivos se repiten con nombres solos, descripciones, índices, argumentos JSON, lectura de resultados, navegación por tres niveles, secuencias y recuperación ante un error simulado. La semilla guardada permite comparar los mismos menús en ambos modelos. El ensayo termina si el sistema informa temperatura elevada. La duración incluye la carga del motor cuando corresponde.

Con ambos modelos se agregan seis relevos por sentido. El modelo de origen solicita una herramienta y una clave. Solo si son correctas, el entorno simulado entrega el dato al otro modelo para interpretarlo. Los fallos de origen se cuentan aparte en el desglose y reducen el éxito conjunto. Son 108 casos en total. Las herramientas no acceden a documentos ni a dispositivos externos. El JSON local incluye consignas y respuestas. GitHub recibe únicamente estadísticas del diagnóstico.

## Lab 8 · Crecimiento

El teléfono debe permanecer quieto sobre una mesa horizontal. Sigue la secuencia de cuatro mediciones. Alterna pantalla arriba, abajo, arriba y abajo. Cambia de posición con cada tono o espera unos cuatro segundos en cada posición. Si omites el sensor o pasan 90 segundos, se continúa con las otras pruebas disponibles. Si cambias de aplicación durante la captura se cancela esa serie.

Cada modelo disponible debe elegir una rama, seleccionar un sensor y proponer una comparación entre un eje y un umbral. La app solo admite ese tipo de regla y no ejecuta texto generado. El primer par sirve para proponer la regla y el segundo par queda oculto durante la inferencia. Un fallo antes de la validación figura como sin validar. Consulta el paso donde se detuvo. Si ambos aciertan se guarda la regla del modelo principal.

Dos aciertos son una comprobación inicial. Después de descansar, usa la habilidad guardada en posiciones diferentes. Las lecturas cerca del umbral se consideran inciertas. El ensayo no demuestra que el modelo pueda inventar herramientas arbitrarias. El crecimiento espontáneo permanece en pausa.

## Lab 7 · Lenguaje

Antes de publicar en GitHub, puedes desmarcar la opción de incluir las respuestas de matemáticas. Si la dejas marcada, podrás pedir una evaluación del significado de cada respuesta, separada de la puntuación automática. Solo se incluyen preguntas fijas y hasta 500 caracteres por respuesta, sin el chat. Los tres bloques repiten las mismas preguntas. Se evalúan por separado el valor matemático (también en palabras) y el formato LUZ. Las respuestas dudosas se marcan para revisar. El archivo local incluye también el acierto numérico, la duración por solicitud, la memoria PSS al terminar y el estado térmico de Android (-1 si no está disponible). La primera petición de cada bloque incluye la carga del modelo. Los ejemplos solo se incluyen en el segundo bloque. Variaciones tras recargar pueden deberse al muestreo.

## Entrenamiento local en una computadora

El script trabaja con una carpeta de pesos de Gemma 4 compatible con Transformers y su tokenizador. El APK utiliza un archivo LiteRT-LM distinto. El script no instala adaptadores en Android. En Biblioteca de modelos se puede descargar el adaptador inicial de rango 4 de Gemma 4 E2B. Tras guardar una copia, el argumento opcional --initial permite cargarla en el entrenador de escritorio. El archivo contiene factores para 50 proyecciones de atención. Su efecto es cero hasta entrenarlo. El entrenamiento de Qwen está pausado.

Entorno de referencia con Python 3.11 en Linux y CPU

```sh
python -m pip install torch==2.9.1 --index-url https://download.pytorch.org/whl/cpu
python -m pip install transformers==5.6.2 safetensors
python tools/gemma_lab.py --smoke --out /tmp/digi-sintetico
```

Para una ejecución privada en un equipo con recursos suficientes, usa rutas fuera del repositorio. Se necesitan como mínimo seis preguntas distintas y respuestas aprobadas o corregidas. Conserva en privado los adaptadores y las preferencias.

```sh
HF_HUB_OFFLINE=1 python tools/gemma_lab.py --model ~/modelos/gemma-4-E2B-it --examples ~/privado/preferencias-privadas.json --out ~/privado/ensayo-01
```

Se comparan dos pasadas con un mismo adaptador y dos pasadas con fusión y reinicio intermedio. Esta variante simplifica ReLoRA. La carpeta original queda intacta. Para volver al modelo de referencia se carga la base original sin aplicar los factores guardados.

El informe compara la pérdida sobre ejemplos de entrenamiento, preguntas reservadas y dos controles fijos. La última evaluación reconstruye el modelo desde los factores guardados. Una menor pérdida en las respuestas preferidas no demuestra por sí sola mejor conversación ni descarta olvido. La prueba con pesos completos de E2B requiere validación independiente.
