# Digi 0.8.3 · Lectura de resultados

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
