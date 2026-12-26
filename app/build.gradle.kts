plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.faceforge.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.faceforge.app"
        minSdk = 34
        targetSdk = 35
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: 1
        versionName = "0.1"
        // Where the gallery is read from. Another branch is only for testing changes to it.
        buildConfigField("String", "GALLERY_BRANCH", "\"${System.getenv("GALLERY_BRANCH") ?: "main"}\"")
        // Current phones only; add "x86_64" to run it in an emulator.
        ndk { abiFilters += "arm64-v8a" }
    }
    signingConfigs {
        System.getenv("SIGNING_KEY_FILE")?.let { path ->
            create("personal") {
                storeFile = file(path)
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "amazwatch"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            // Not debuggable. Without the personal key it falls back to a throwaway one.
            signingConfig = signingConfigs.findByName("personal") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.google.mlkit:text-recognition:16.0.1") // bundled model, runs offline
    implementation("com.google.zxing:core:3.5.3")
}
