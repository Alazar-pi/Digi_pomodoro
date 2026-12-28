# Digi Android v0.6-alpha.1 — laboratorio cognitivo local

Basado en el código fuente entregado de v0.55-beta.1 (d566721). Se preservan cuerpo, interacción táctil, zonas evitadas, percepción consentida y la estructura de preferencias de identidad cuando se instala con el mismo paquete y firma. El APK de prueba usa **otro paquete** (.v06preview) para que conviva con v0.55 sin desinstalarla ni sobrescribir sus datos. No se transfiere identidad automáticamente a esa instalación independiente.

## Funciones implementadas
- LiteRT-LM Android 0.21.0, backend CPU/GPU seleccionable y modelo importable; descarga explícita del checkpoint Gemma 4 E2B IT (2.58 GB, licencia Apache 2.0) desde Hugging Face. Modelo no incluido en el APK.
- Inferencia local en un único ejecutor, con contexto máximo 2048, salida limitada, errores visibles, memoria de conversación privada acotada y descarga del motor tras inactividad. El formato se valida; no se ejecuta texto generado.
- Selector determinista de instintos: exploración, sociabilidad, conservación. Activación opcional, ciclo máximo cada tres minutos con el servicio iniciado, descanso nocturno o con batería baja. La inferencia no se inicia en pantalla bloqueada salvo mantenimiento determinista. No se garantiza continuidad si Android mata el proceso.
- Exploración: laboratorio de tres retos de combinación de seis operaciones puras sobre listas. El modelo elige reto y propone una receta de 1–6 pasos; un evaluador externo prueba casos conocidos y reservados; guarda solo recetas aprobadas o mejoras de longitud. Reutilización desde el panel Cerebro. La memoria retiene objetivos pendientes, intentos, resultados y habilidades. No permite código generado, instalación, permisos ni modificación de pesos.
- Monólogo breve tras pruebas exitosas; registro explícito de evidencia del host.
- Sociabilidad: iniciativas in-app opcionales, aceptar/posponer, vencimiento, espacio de conversación. No se envían notificaciones sociales invasivas. No se afirma que exista una necesidad psicológica real.
- Conservación: consolidación de diario, resumen opcional con modelo, guardar objetivo, sueño y despertar manuales, liberar motor. No entrena pesos ni borra la identidad. En batería baja o pantalla apagada, mantenimiento sin inferencia.
- Exploración web opcional: propone un tema público; muestra la consulta exacta antes de enviarla a Wikipedia en español. Tras autorización explícita recupera fragmentos y enlaces y genera una síntesis. No equivale a búsqueda web general ni a una validación independiente de las fuentes. El usuario puede descartar la consulta.

## Primer ensayo físico
1. Instalar APK de prueba junto a v0.55, **no desinstalar la versión anterior**.
2. Abrir Cerebro. Descargar Gemma 4 E2B con Wi-Fi y espacio suficiente, o importar un archivo .litertlm compatible. Empezar con CPU; si funciona, probar GPU. Recomendación orientativa 8 GB RAM para Gemma 4 E2B; si no carga, probar un modelo pequeño compatible. El modelo no se ha ejecutado en este entorno.
3. Abrir Chat; enviar un saludo y comprobar una respuesta sin internet después de la descarga. Verificar RAM, latencia, temperatura y batería.
4. En Cerebro habilitar iniciativa y ejecutar un ciclo de prueba. Verificar diario, objetivo, resultados reales. Si el modelo falla al generar JSON, debe reportar error y no desbloquear nada.
5. Después de una receta validada, probar una entrada nueva en el panel, cerrar/reabrir y comprobar que se conserva. No asumir que el modelo logra desbloquear una receta hasta observarlo.
6. Activar sociabilidad, esperar iniciativa, aceptar/posponer; comprobar que no insiste.
7. Proponer una búsqueda pública, revisar consulta y autorizar solo si procede; verificar fuentes.
8. Dormir; despertar; comprobar objetivos y recetas persistentes; probar botón de detención y suspensión.
9. Si se quiere, iniciar el flotante y probarlo en otras aplicaciones con permisos explícitos, pantalla bloqueada y reinicio. La frecuencia y el consumo requieren validación real.

## Desarrollo
Código en phone/src/main/kotlin/.../brain. CognitionTest valida 18 comprobaciones deterministas; AgentTest contiene verificaciones de v0.55. El motor no depende de un servicio de IA pago. Para Gradle, el proyecto original utiliza AGP 8.7.3 y Kotlin 2.1.20; LiteRT-LM 0.21.0 contiene clases Java 25 y requiere un D8/R8 reciente. Véanse notas de compilación del APK de prueba. Las pruebas físicas y eficacia del modelo quedan pendientes. El prototipo conserva los sprites y su aviso de licencia existente; verificar sus derechos antes de distribuir públicamente.

## Referencias
- https://developers.google.com/edge/litert-lm/android
- https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm
- https://chatgpt.com/space/page_8227bf6a24c08191bb169cf0fb5b2985
