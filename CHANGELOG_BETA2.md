# Digi Android 0.6-beta.2 — descarga y actividad con pantalla apagada

Corrección de la incidencia reportada por el usuario: la descarga de Gemma en beta.1 se cancelaba al bloquear el teléfono. El modelo de 2,583 GB se transfería en el mismo ejecutor cognitivo; las cancelaciones y la suspensión del proceso podían interrumpirla y borrar el temporal.

## Cambios
- Transferencia a Android DownloadManager, con identificador persistente y notificación de progreso del sistema. El gestor del SO se encarga de continuar/reintentar frente a cambios de conectividad. Si el gestor informa una falla definitiva, la interfaz muestra el motivo y permite volver a iniciar. El temporal de beta.1 no es compatible con DownloadManager: una descarga truncada de la versión anterior debe reiniciarse una vez. Se permite Wi-Fi y datos móviles (sin roaming).
- El archivo se guarda en almacenamiento externo específico de Digi, no en la carpeta pública Descargas. Verificación posterior de tamaño exacto 2.583.085.056 bytes y SHA-256 publicado por Hugging Face para la revisión fijada: ab7838cdfc8f77e54d8ca45eadceb20452d9f01e4bfade03e5dce27911b27e42. Cambio de nombre dentro del mismo directorio y selección persistente solo después de verificar. La descarga no se cancela por detener el cerebro: existe un botón independiente para cancelar. Si la app no está activa al terminar, la verificación se hace al volver a abrirla o cuando el servicio cognitivo pueda procesarla.
- Servicio de Digi en primer plano controlado por el usuario, con notificación y opción de detener. Puede funcionar sin permiso de superposición para el cerebro. La UI flotante permanece oculta con pantalla bloqueada.
- Permiso WAKE_LOCK y bloqueo parcial de CPU renovable con plazo, únicamente con iniciativa y actividad en segundo plano habilitadas mientras el servicio está activo, suficiente batería o cargador, sin ahorro de energía y sin temperatura severa. No enciende la pantalla. Se libera al detener el servicio o al detectar condiciones no aptas. No elimina restricciones de Doze/OEM.
- El selector admite exploración con pantalla apagada si el modo está habilitado, conserva el descanso nocturno/por batería y no inicia sociabilidad cuando está bloqueada. Las reglas de entrenamiento de beta.1 no cambian.
- Mismo package de beta.1 (com.francorolhaiser.digipomodoro.v06betapreview) y mismo certificado de vista previa; versionCode 24. Se comprobó igualdad de huellas SHA-256 del certificado; instalación como actualización sobre beta.1, sin desinstalar. No equivale a una actualización de v0.55 o alpha.1.

## Prueba
Se recompiló todo Kotlin contra SDK 35, LiteRT-LM 0.21.0 real y D8 9.6.3; firma v3 y alineación verificadas. CognitionChecks pasó 22 comprobaciones (cuatro nuevas sobre exploración, sociabilidad, batería y descanso con pantalla apagada). El hash y tamaño del modelo coinciden con los encabezados de la revisión remota. No hay prueba física de DownloadManager, conectividad, Doze, consumo de batería, ni inferencia Android en este entorno.

1. Actualizar directamente sobre beta.1, sin desinstalar.
2. Cerebro → Descargar Gemma. Bloquear pantalla; comprobar notificación del gestor y progreso tras desbloquear.
3. Cuando termine, abrir Digi y esperar verificación. Conectar Wi-Fi/cargador si se desea evitar datos móviles/Doze. Probar chat.
4. Cerebro → Iniciar servicio en segundo plano; activa iniciativa y modo pantalla apagada. Bloquear pantalla y comprobar nuevas experiencias en el diario; las invitaciones no se inician mientras está bloqueado. Probar detener y controlar consumo.
5. Si el teléfono sigue suspendiendo la actividad, revisar el ajuste de batería de Digi (permitir uso en segundo plano/sin restricciones, según fabricante). Android puede aplazar trabajo, suspender servicios o detener la app por política del sistema; no se garantiza ejecución ininterrumpida en todos los dispositivos.

Referencias: https://developer.android.com/reference/android/app/DownloadManager ; https://developer.android.com/training/monitoring-device-state/doze-standby ; https://developer.android.com/develop/background-work/background-tasks/awake
