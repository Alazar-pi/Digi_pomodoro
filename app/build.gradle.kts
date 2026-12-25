plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.francorolhaiser.digipomodoro"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.francorolhaiser.digipomodoro"
        minSdk = 28
        targetSdk = 34
        versionCode = 10
        versionName = "0.3-beta.2"
    }
    // The installed beta's signing key stays outside version control.
    val betaKey = providers.environmentVariable("DIGI_KEYSTORE_PATH").orNull
    if (!betaKey.isNullOrBlank()) {
        signingConfigs {
            create("beta") {
                storeFile = rootProject.file(betaKey)
                storePassword = providers.environmentVariable("DIGI_STORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("DIGI_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("DIGI_KEY_PASSWORD").get()
            }
        }
        buildTypes.getByName("debug").signingConfig = signingConfigs.getByName("beta")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_1_8; targetCompatibility = JavaVersion.VERSION_1_8 }
    kotlinOptions { jvmTarget = "1.8" }
}

dependencies { implementation(project(":core")); testImplementation("junit:junit:4.13.2") }
