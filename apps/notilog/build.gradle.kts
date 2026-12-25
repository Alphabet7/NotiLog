plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version numbers come from the CI run number, so every build is automatically newer.
val ciRun = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
val signingKey: String? = System.getenv("SIGNING_KEYSTORE_PATH")

android {
    namespace = "com.prabhjot.notilog"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.prabhjot.notilog"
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

    // On-device Gemini Nano via ML Kit GenAI Prompt API
    implementation("com.google.mlkit:genai-prompt:1.0.0-beta5")

    // "About me": a small model that runs inside the app while the phone charges (Gemini Nano is blocked in the background)
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.google.ai.edge.litertlm:litertlm-jvm:0.21.0")
}

// The model check on CI uses LiteRT-LM's desktop build, which needs a newer Java than the Android tools.
tasks.withType<Test>().configureEach {
    System.getenv("TEST_JAVA")?.let { executable = it }
}
