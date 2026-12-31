# Digi 0.8.1 · Lectura de resultados

En Mente → Experimentos pulsa Iniciar. La sesión recoge las mediciones, ejecuta las pruebas disponibles y genera un único informe. Exportar a GitHub crea una incidencia con el resumen de ambas pruebas. Guardar localmente conserva el detalle en un JSON. Cada nueva ejecución reemplaza la anterior. Guarda una copia local antes de repetir si necesitas comparar dos ejecuciones. Revisa el resumen antes de publicarlo en GitHub. Las preferencias privadas tienen una exportación separada.

## Lab 8 · Crecimiento

El teléfono debe permanecer quieto sobre una mesa horizontal. Sigue la secuencia de cuatro mediciones. Alterna pantalla arriba, abajo, arriba y abajo. Cambia de posición con cada tono o espera unos cuatro segundos en cada posición. Si omites el sensor o pasan 90 segundos, se prueba solo el lenguaje cuando hay modelo principal. Si cambias de aplicación durante la captura se cancela esa serie.

Cada modelo disponible debe elegir una rama, seleccionar un sensor y proponer una comparación entre un eje y un umbral. La app solo admite ese tipo de regla y no ejecuta texto generado. El primer par sirve para proponer la regla y el segundo par queda oculto durante la inferencia. Un fallo antes de la validación figura como sin validar. Consulta el paso donde se detuvo. Si ambos aciertan se guarda la regla del modelo principal.

Dos aciertos son una comprobación inicial. Después de descansar, usa la habilidad guardada en posiciones diferentes. Las lecturas cerca del umbral se consideran inciertas. El ensayo no demuestra que el modelo pueda inventar herramientas arbitrarias. El crecimiento espontáneo permanece en pausa.

## Lab 7 · Lenguaje

Los tres bloques repiten las mismas preguntas. Se cuenta el formato LUZ seguido del número correcto. El archivo local incluye también el acierto numérico, la duración por solicitud, la memoria PSS al terminar y el estado térmico de Android (-1 si no está disponible). La primera petición de cada bloque incluye la carga del modelo. Los ejemplos solo se incluyen en el segundo bloque. Variaciones tras recargar pueden deberse al muestreo.

## Entrenamiento local en una computadora

El script trabaja con una carpeta de pesos de Gemma 4 compatible con Transformers y su tokenizador. El APK utiliza un archivo LiteRT-LM distinto. El script no instala adaptadores en Android. GitHub prueba la mecánica con una red diminuta inicializada al azar, sin descargar modelos ni usar conversaciones.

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
