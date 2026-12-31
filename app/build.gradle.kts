import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Load defaults cleanly from Gradle properties, process env (GitHub Secrets), or local .env
val dotEnv = Properties().apply {
    val f = rootProject.file(".env")
    if (f.exists()) {
        f.readLines().forEach { raw ->
            val line = raw.trim()
            if (line.isNotEmpty() && !line.startsWith("#") && "=" in line) {
                val idx = line.indexOf("=")
                val k = line.substring(0, idx).trim()
                val v = line.substring(idx + 1).trim().trim('"', '\'')
                if (k.isNotEmpty()) setProperty(k, v)
            }
        }
    }
}

fun envVal(name: String, fallback: String = ""): String {
    val raw = (project.findProperty(name)?.toString()
        ?: System.getenv(name)
        ?: dotEnv.getProperty(name)
        ?: fallback).trim()
    return raw.replace("\\", "\\\\").replace("\"", "\\\"")
}

android {
    namespace = "com.dunakachetan.nani"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dunakachetan.nani"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        vectorDrawables {
            useSupportLibrary = true
        }

        buildConfigField("String", "DEFAULT_OLLAMA_URL", "\"${envVal("OLLAMA_URL")}\"")
        buildConfigField("String", "DEFAULT_MODEL_NAME", "\"${envVal("MODEL_NAME", "qwen3.5:9b")}\"")
        buildConfigField("String", "DEFAULT_STT_URL", "\"${envVal("STT_URL")}\"")
        buildConfigField("String", "DEFAULT_TTS_URL", "\"${envVal("TTS_URL")}\"")
        buildConfigField("String", "DEFAULT_OCR_URL", "\"${envVal("OCR_URL")}\"")
        buildConfigField("String", "DEFAULT_TAVILY_API_KEY", "\"${envVal("TAVILY_API_KEY")}\"")

        buildConfigField("String", "DEFAULT_GEMINI_API_KEY", "\"${envVal("GEMINI_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_GROQ_API_KEY", "\"${envVal("GROQ_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_NVIDIA_API_KEY", "\"${envVal("NVIDIA_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_OPENROUTER_API_KEY", "\"${envVal("OPENROUTER_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_OPENAI_API_KEY", "\"${envVal("OPENAI_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_ANTHROPIC_API_KEY", "\"${envVal("ANTHROPIC_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_DEEPSEEK_API_KEY", "\"${envVal("DEEPSEEK_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_ZAI_API_KEY", "\"${envVal("ZAI_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_MINIMAX_API_KEY", "\"${envVal("MINIMAX_API_KEY")}\"")
        buildConfigField("String", "DEFAULT_ATLASCLOUD_API_KEY", "\"${envVal("ATLASCLOUD_API_KEY")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.11.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
}
