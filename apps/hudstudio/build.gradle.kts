// VESC HUD Studio: turns VESC Tool CSV logs into an animated HUD overlay video for editing.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version numbers come from the CI run number, so every build is automatically newer.
val ciRun = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
val signingKey: String? = System.getenv("SIGNING_KEYSTORE_PATH")

android {
    // Kotlin sources keep their original package; the installed app id follows the repo convention.
    namespace = "com.veschud.studio"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.prabhjot.hudstudio"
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
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.material3:material3-window-size-class:1.4.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
