# Digi — inicio de continuidad (0.6.3, código 25)

Implementación inicial, no APK validado. Se mantiene internamente
`com.francorolhaiser.digipomodoro.v06betapreview`, identificador real de beta.1/beta.2,
para evitar otro paquete en el teléfono. El nombre visible es únicamente **Digi**.
El código de versión aumenta a 25. No renombrar internamente el paquete: Android
lo trataría como otra app. Las versiones antiguas de otros paquetes no se actualizan
ni se borran automáticamente.

Se centralizan los identificadores de almacenamiento de identidad, cuerpo,
ajustes, diagnóstico, cerebro, transferencias, percepción y carpeta de modelos
sin alterar ningún valor anterior. No se borra ningún dato. El panel obtiene la
versión real de Android y muestra disponibilidad y tamaño del modelo.
El sprite puede permanecer sobre el panel propio, salvo bloqueos de pantalla,
apps sensibles, sistema o ausencia de permisos. Todavía no se ha unificado
completamente el controlador de instintos ni implementado la memoria autobiográfica.

## Entrega de un APK de actualización

La clave privada original de beta.2 es imprescindible para instalar sobre
esa app conservando los datos. No basta el APK anterior; contiene el certificado
público, no la clave. La clave no se incluye en Git ni en el ZIP. No se debe instalar
un APK debug con otra firma, ni desinstalar la beta actual. El script
`tools/verify-update.sh` comprueba paquete, certificado, nombre y código mayor;
debe pasar antes de entregar cualquier APK. El procedimiento manual original
requiere SDK 35, LiteRT-LM y D8 compatible (BUILD_PREVIEW.md).

Para repositorio sin los binarios TinyStories, `tools/fetch-learning-assets.sh`
descarga los archivos públicos y exige el mismo SHA-256 del fuente entregado.
El ZIP distribuido incluye los binarios exactos. No descarga Gemma; el modelo
de usuario permanece en almacenamiento de la aplicación. El build release
requiere variables de firma privadas. El build CI debug no es una actualización.

## Validaciones pendientes

- Compilar contra SDK y runtime real; verificar APK firmado.
- Actualizar una instalación beta.2, confirmar identidad, chats, recetas, adaptador,
  estado corporal y modelo instalado intactos; revisar descarga al bloquear pantalla.
- Verificar la superposición sobre el panel propio y que los diálogos sensibles de
  Android no queden bloqueados.
- Separar y versionar los contratos de estado, preparar exportación/importación
  controlada y migraciones para cambios de esquema futuros, y avanzar al controlador
  instintivo compartido.
