plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version numbers come from the CI run number, so every build is automatically newer.
val ciRun = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
val signingKey: String? = System.getenv("SIGNING_KEYSTORE_PATH")

android {
    namespace = "com.prabhjot.quota"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.prabhjot.quota"
        minSdk = 31
        targetSdk = 36
        versionCode = 100 + ciRun
        versionName = "1.$ciRun"
        // Kept out of the repo: CI passes it from the ANTIGRAVITY_CLIENT_SECRET repo secret.
        buildConfigField("String", "ANTIGRAVITY_CLIENT_SECRET", "\"${System.getenv("ANTIGRAVITY_CLIENT_SECRET") ?: ""}\"")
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
}

dependencies {
    implementation(project(":core"))
    // Home-screen widget (Compose-style) with Material 3 colors.
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")
    // Background refresh every 15+ minutes.
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    // Sign-in pages open in a Custom Tab (Google blocks sign-in inside a WebView).
    implementation("androidx.browser:browser:1.8.0")
}
