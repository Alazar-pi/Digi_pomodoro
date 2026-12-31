plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.francorolhaiser.digi.phone"
    compileSdk = 35
    defaultConfig {
        // Preserve the actual package used by beta.1 and beta.2. The launcher label is Digi.
        applicationId = "com.francorolhaiser.digipomodoro.v06betapreview"
        minSdk = 28
        targetSdk = 34
        versionCode = 41
        versionName = "0.7.10"
    }
    val betaKey = providers.environmentVariable("DIGI_KEYSTORE_PATH").orNull
    if (!betaKey.isNullOrBlank()) {
        signingConfigs { create("digiUpdate") {
            storeFile = rootProject.file(betaKey)
            storePassword = providers.environmentVariable("DIGI_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("DIGI_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("DIGI_KEY_PASSWORD").get()
        } }
        buildTypes.getByName("debug").signingConfig = signingConfigs.getByName("digiUpdate")
    }
    buildTypes.getByName("release") {
        isMinifyEnabled = false
        if (!betaKey.isNullOrBlank()) signingConfig = signingConfigs.getByName("digiUpdate")
    }
    buildTypes.getByName("debug") {
        isMinifyEnabled = false
        proguardFiles("agent-shrink.pro")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }
    kotlinOptions { jvmTarget = "1.8"; freeCompilerArgs += "-Xskip-metadata-version-check" }
}
dependencies {
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    testImplementation("junit:junit:4.13.2")
}

// Refuse to produce a distribution build without an explicitly provided signing key.
tasks.matching { it.name == "assembleRelease" || it.name == "packageRelease" }.configureEach {
    doFirst {
        require(!providers.environmentVariable("DIGI_KEYSTORE_PATH").orNull.isNullOrBlank()) {
            "Falta la clave privada de firma de Digi. No distribuir como actualización."
        }
    }
}

