# Digi — continuidad de la instalación (código 25)

**Estado del nuevo fuente:** cambios iniciales sin compilar. Consultar [CHANGELOG_CONTINUIDAD.md](CHANGELOG_CONTINUIDAD.md). Se conserva la identidad de paquete de beta.2 y el nombre visible Digi.

## Antecedente: beta.2 — aprendizaje de pesos experimental y segundo plano

**Actualización beta.2:** véase [CHANGELOG_BETA2.md](CHANGELOG_BETA2.md) para la corrección de descarga persistente y la actividad con pantalla apagada. Se conserva la arquitectura y resultados de entrenamiento originales de beta.1.

La beta.1 conservó la alpha.1, pero añade un modelo neuronal entrenable **real**, integrado en el instinto de conservación. No se ha probado en un teléfono físico. La vista previa se instala con ID separado `com.francorolhaiser.digipomodoro.v06betapreview`, no reemplaza v0.55 ni alpha.1 y no migra su identidad. El ID original permanece en Gradle para una compilación posterior con su certificado original.

## Modelos

- **TinyStories 15M (karpathy/tinyllamas, arquitectura Llama 2, MIT)**: 15 millones de parámetros, pesos FP32 (60.816.028 bytes), contexto 256, incluido junto al tokenizador. Un motor Kotlin implementa forward causal con RMSNorm, RoPE, atención y SwiGLU. No necesita red, GPU, servicio externo ni LiteRT para aprender. TinyStories fue preentrenado en cuentos sencillos en inglés: no se usa como conversador general.
- **Gemma 4 E2B IT LiteRT-LM**: motor de conversación, sociabilidad, investigación y propuesta de experimentos (descarga opcional, 2,583 GB). LiteRT-LM Android 0.21.0, CPU/GPU. Sus pesos NO se entrenan en esta beta. No se transfieren los adaptadores de TinyStories a Gemma. El mecanismo del explorador solo admite el checkpoint exacto TinyStories 15M.
- **Adaptador**: LoRA de rango 4 sobre siete filas de la proyección de salida del transformer (seis tokens representan operaciones y un token el final). 1.180 parámetros entrenables; los 15M de base permanecen congelados, y el delta modifica los logits que determinan la secuencia de acciones. No es fine-tuning general de todo el vocabulario ni de las capas internas de Gemma.

## Ciclo integrado

1. Exploración: el modelo propone una secuencia; si no pasa, un buscador acotado utiliza esa propuesta como semilla y combina operaciones autorizadas, guiado por resultados observables (dos ejemplos). El motor nunca ejecuta código arbitrario. Gemma y TinyStories alternan cuando ambos están habilitados. TinyStories funciona sin descargar Gemma.
2. Verificación programática: cuatro casos originales más doce casos generados independientes de la propuesta; solo se guarda una habilidad o mejora comprobada. Los datos de entrenamiento son las habilidades efectivamente adquiridas por Digi, no chats ni fuentes web.
3. Conservación: con habilidad pendiente de entrenamiento y cargador conectado, el selector prioriza el descanso; también se puede dormir manualmente. Libera Gemma antes de entrenar, conserva objetivo y diario. Mínimo 30% de batería, memoria disponible ≥350 MB para comenzar y 200 MB durante, margen de heap ≥100 MB para comenzar, ahorro de batería desactivado, y temperatura inferior a moderada en Android 10+. Revisa periódicamente mientras entrena; cancela tras 3 minutos. Intervalo mínimo 5 min; hasta tres lotes por conjunto de experiencias. Solo si el servicio o app permanece activo; Android puede suspender el proceso, no se promete ejecución nocturna continua.
4. Datos: de cada receta validada se construyen muestras autoregresivas sobre los ejemplos 0 y 1, incluyendo fin de secuencia. Repite habilidades previas para evitar olvido. Mantiene 2 y 3 separados del gradiente para evaluación.
5. Entrenamiento real: calcula entropía cruzada y gradientes de A y B, optimiza Adam en 24 épocas de un microlote local. La base se congela. Se cambia una copia candidata; interrupciones o errores no sustituyen la versión activa.
6. Evaluación: compara pérdida y ejecución funcional del **decoder sin buscador** con la versión anterior en los prompts reservados; requiere pérdida menor, pesos cambiados, y no perder ningún caso funcional ya correcto. El evaluador de recetas prueba los 16 casos. No certifica generalización a tareas nuevas: los retos son tres y la validación es de variantes.
7. Consolidación: guarda pesos y checkpoint anterior en una única transacción privada de preferencias, incluye revisión y métricas en diario. Puede volver a pesos previos desde Cerebro. A partir de la siguiente exploración el decoder usa los pesos guardados directamente. Los pesos no se envían a ningún servidor.

## Validación realizada

Se compiló todo el Kotlin con Android SDK 35 y LiteRT-LM real. Se ejecutaron pruebas JVM con los pesos publicados y un heap máximo de 160 MB. Se generaron las recetas en el laboratorio con el decoder y el buscador acotado; no se incluyeron soluciones como entrenamiento preprogramado. Se verificaron 16 casos por receta, el gradiente analítico por diferencia finita, pesos modificados, modelo base no mutado, cancelación y tres entrenamientos secuenciales con replay. Véase `TEST_RESULTS_BETA.txt`. Estos resultados **no son mediciones Android**, ni garantizan el uso de RAM o la latencia en un teléfono particular.

## Primer ensayo (sin descargar Gemma)

1. Instalar el APK de prueba sin desinstalar ninguna versión anterior.
2. Cerebro → Aprendizaje durante el descanso. El explorador viene incluido y habilitado.
3. Pulsar **Explorar en laboratorio (sin Gemma)**; esperar a que termine. Repetir hasta adquirir los tres retos. El diario registra separadamente la propuesta neuronal y el resultado comprobado.
4. Conectar cargador, batería ≥30%, sin ahorro de energía; esperar al menos 5 minutos desde un entrenamiento anterior. Pulsar **Dormir ahora** y mantener la app abierta en la primera prueba. Debe aparecer revisión 1 (o siguiente), métricas o motivo de rechazo/espera. El entrenamiento no sucede si no hay experiencias.
5. Despertar, explorar otra vez, observar la propuesta neuronal. Cerrar/reabrir la app y confirmar que la revisión se conserva. Probar **Restaurar pesos anteriores**.
6. Si se desea conversación: descargar Gemma 4 E2B desde Cerebro por Wi-Fi; empezar con CPU. Pendiente verificar inferencia Android, RAM, temperatura, rendimiento y comportamiento con pantalla apagada.
7. Activar iniciativa autónoma, iniciar el flotante si se desea, verificar que las actividades se alternan y el descanso ocurre cuando corresponde. Se conserva la pantalla Chat, investigación pública con autorización explícita y los demás componentes de la alpha.

## Referencias y activos

- https://huggingface.co/karpathy/tinyllamas (MIT)
- https://github.com/karpathy/llama2.c (MIT; aviso incluido)
- Pesos SHA-256: cd590644d963867a2b6e5a1107f51fad663c41d79c149fbecbbb1f95fa81f49a
- Tokenizador SHA-256: 50a52ef822ee9e83de5ce9d0be0a025a773d019437f58b5ff9dcafb063ece361
- https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm
- https://github.com/Edge-Intelligence-Lab/MobileFineTuner (ruta a evaluar para el fine-tuning más amplio de un LLM de mayor capacidad; su SDK Android actual declara límites en checkpoint y exposición de inferencia).
- `README_v06_alpha.md` explica las funciones previas; `BUILD_PREVIEW.md` registra el proceso de compilación manual y ajustes beta.
