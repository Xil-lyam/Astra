plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Les cles viennent des secrets GitHub (variables d'environnement) au moment de la compilation.
fun cleBuild(nom: String): String = "\"" + (System.getenv(nom) ?: "").trim() + "\""

android {
    namespace = "com.xillyam.astra"
    compileSdk = 34

    defaultConfig {
        buildConfigField("String", "GROQ_KEY", cleBuild("GROQ_KEY"))
        buildConfigField("String", "MISTRAL_KEY", cleBuild("MISTRAL_KEY"))
        buildConfigField("String", "OPENROUTER_KEY", cleBuild("OPENROUTER_KEY"))
        buildConfigField("String", "GEMINI_KEY", cleBuild("GEMINI_KEY"))
        buildConfigField("String", "NVIDIA_KEY", cleBuild("NVIDIA_KEY"))
        applicationId = "com.xillyam.astra"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("../astra.p12")
            storeType = "pkcs12"
            storePassword = "astra123"
            keyAlias = "astra"
            keyPassword = "astra123"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("net.java.dev.jna:jna:5.13.0@aar")
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("androidx.work:work-runtime:2.8.1")
    implementation("com.google.mediapipe:tasks-genai:0.10.27")
}
