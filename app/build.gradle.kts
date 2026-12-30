plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.lyricsoverlay"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.lyricsoverlay"
        minSdk = 26
        targetSdk = 34
        versionCode = 48
        versionName = "5.2"
    }

    // Release signing is enabled only when valid credentials are supplied as
    // environment variables by CI. No credentials are stored in the project.
    signingConfigs {
        val ksPath = System.getenv("KEYSTORE_FILE")
        val ksPass = System.getenv("KEYSTORE_PASSWORD")
        val keyAliasEnv = System.getenv("KEY_ALIAS")
        val keyPass = System.getenv("KEY_PASSWORD")
        if (!ksPath.isNullOrBlank() && !ksPass.isNullOrBlank() &&
            !keyAliasEnv.isNullOrBlank() && !keyPass.isNullOrBlank() && file(ksPath).exists()
        ) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = keyAliasEnv
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            val releaseSigning = signingConfigs.findByName("release")
            if (releaseSigning != null) signingConfig = releaseSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Glass and background rendering are implemented in-project (AGSL RuntimeShader
    // on capable GPUs, layered fallback on Android 12 and weaker GPUs). The previous
    // LiquidGlass library dependency was removed because its lens refraction path
    // requires API 33+ and failed on devices such as the Galaxy F22.
}
