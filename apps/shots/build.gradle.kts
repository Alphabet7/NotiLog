plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version numbers come from the CI run number, so every build is automatically newer.
val ciRun = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
val signingKey: String? = System.getenv("SIGNING_KEYSTORE_PATH")

android {
    namespace = "com.prabhjot.shots"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.prabhjot.shots"
        minSdk = 31
        targetSdk = 36
        versionCode = 100 + ciRun
        versionName = "1.$ciRun"
        // Pixel 10 Pro XL is arm64-only: drop native code for other chips (much smaller APKs).
        // -Psmoke adds x86_64 so CI's emulator can launch the same release build.
        ndk { abiFilters += if (project.hasProperty("smoke")) listOf("arm64-v8a", "x86_64") else listOf("arm64-v8a") }
    }

    // One permanent key (from repo secrets) so every build installs as an update.
    signingConfigs {
        create("release") {
            if (signingKey != null) {
                storeFile = file(signingKey)
                storePassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
                keyAlias = "notilog"
                keyPassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (signingKey != null) "release" else "debug")
        }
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
    implementation(project(":core"))

    // On-device Gemini Nano (image descriptions) + on-device text recognition + background indexing
    implementation("com.google.mlkit:genai-prompt:1.0.0-beta5")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    // Video playback
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")

}
