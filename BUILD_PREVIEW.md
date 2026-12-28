# Build de la vista previa entregada (alpha.1)

El APK no se generó con la tarea assembleDebug original: el proyecto v0.55 usa Gradle 8.9/AGP 8.7.3; la resolución completa de nuevas dependencias no finalizó y el D8 original rechazó bytecode Java 25 de LiteRT-LM. Para obtener un paquete comprobable se compiló **todo el Kotlin Android** contra Android 35 y la biblioteca LiteRT-LM real y se empaquetó con D8 9.6.3. No se realizó instalación ni inferencia física.

## Componentes exactos

- Android SDK platform 35 revision 2, build-tools 35.0.0 (aapt2, zipalign y apksigner).
- Compilador Kotlin 1.9.23 incluido en Gradle 8.9, con -Xskip-metadata-version-check, -no-stdlib, -no-reflect, apuntando al SDK 35 y classes.jar de LiteRT-LM.
- D8 9.6.3: https://dl.google.com/dl/android/maven2/com/android/tools/r8/9.6.3/r8-9.6.3.jar
- AAR Google Maven: com.google.ai.edge.litertlm:litertlm-android:0.21.0; com.google.ai.edge.litert:litert-ynnpack:2.5.0, litert-gpu:2.5.0, litert-api:2.5.0.
- JAR Maven Central: gson 2.14.0, kotlin-stdlib y kotlin-reflect 2.4.0, kotlinx-coroutines-android y kotlinx-coroutines-core-jvm 1.11.0.

## Procedimiento

1. Copiar el manifest y añadir package="com.francorolhaiser.digipomodoro.v06preview"; etiqueta «Digi 0.6 (prueba)» y extractNativeLibs=true. Para la eventual actualización con firma original conservar applicationId del proyecto. No reutilizar la identidad de una instalación eliminándola.
2. aapt2 compile --dir phone/src/main/res; aapt2 link -I android.jar --manifest [copia] --min-sdk-version 28 --target-sdk-version 34 --version-code 22 --version-name 0.6-alpha.1 --java [directorio] -A phone/src/main/assets. Generar la clase R con las constantes reales de recursos.
3. Compilar todos los .kt de phone/src/main/kotlin contra android.jar y classes.jar de LiteRT-LM; empaquetar clases en app.jar. D8 9.6.3 --min-api 28 --lib android.jar --output [dex] [app.jar y los JAR de dependencias, incluyendo classes.jar de cada AAR].
4. Insertar classes.dex y bibliotecas nativas de los cuatro AAR bajo lib/arm64-v8a y lib/x86_64, sus licencias/avisos y recursos no ejecutables de los JAR (incluyendo META-INF/services y recursos de Kotlin; excluir class y META-INF/versions).
5. zipalign -P 16 4, firmar con tu keystore y verificar con apksigner verify --verbose. Se utilizó una firma de vista previa aislada, no el certificado original de v0.55. No se incluye ningún keystore o secreto en esta entrega.

La ruta Gradle estándar permanece en el proyecto; se debe actualizar AGP/Kotlin/D8 a versiones compatibles con LiteRT-LM 0.21.0 para un build de producción reproducible por Gradle. El APK entregado fue compilado directamente con el procedimiento anterior, con comprobación de AndroidManifest, firma v3 y contenido APK.

## Beta.1

Se repitió la compilación manual de arriba, con el mismo SDK y versiones de dependencias, incluyendo el nuevo código de entrenamiento Kotlin y los activos TinyStories 15M. La versión es `0.6-beta.1`, versionCode 23 y package `com.francorolhaiser.digipomodoro.v06betapreview`. aapt2 genera R.java; en el entorno sin javac se convierten las constantes de R.java en constantes de un objeto Kotlin R antes de compilar, sin inventar IDs. Se verificó el APK firmado (esquema v3, compatible con minSdk 28) y alineación de 16KiB. La firma es de prueba y no se incluye la clave privada. En producción usar el certificado original. Para pruebas de pesos: compilar CognitiveProtocol.kt, TrainableExplorer.kt, WeightTrainingChecks.kt con Kotlin/JVM y ejecutar `com.francorolhaiser.digi.phone.WeightTrainingChecks phone/src/main/assets/learning`. No requiere Android ni Gemma. El APK no fue instalado ni ejecutado físicamente.
