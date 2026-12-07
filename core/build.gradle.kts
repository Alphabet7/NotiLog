// Shared design system for every app in this repo: theme, motion, shapes.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.prabhjot.core"
    compileSdk = 37

    defaultConfig {
        minSdk = 31
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    // api: every app gets Material 3 Expressive and the core Compose stack through :core.
    api("androidx.compose.material3:material3:1.5.0")
    api("androidx.compose.material:material-icons-core:1.7.8")
    api("androidx.core:core-ktx:1.17.0")
    api("androidx.activity:activity-compose:1.12.0")
    api("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    api("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
