plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version numbers come from the CI run number, so every build is automatically newer.
val ciRun = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
// -Pplay builds the edition for Google Play: its own id, a sky drawn for it, a shop, no self-updater, every kind of phone chip.
// -Pfakeshop swaps Google's till for a pretend one, only for the test phones, which have no Google Play.
val play = project.hasProperty("play")
val signingKey: String? = System.getenv("SIGNING_KEYSTORE_PATH")

android {
    namespace = "com.prabhjot.infall"
    compileSdk = 37

    defaultConfig {
        applicationId = if (play) "app.infall.blackhole" else "com.prabhjot.infall"
        minSdk = 31
        targetSdk = 36
        versionCode = 100 + ciRun
        versionName = if (play) "1.0.$ciRun" else "1.$ciRun"
        // Pixel 10 Pro XL is arm64-only: drop native code for other chips (much smaller APKs).
        // -Psmoke adds x86_64 so CI's emulator can launch the same release build.
        ndk { abiFilters += if (project.hasProperty("smoke")) listOf("arm64-v8a", "x86_64") else if (play) listOf("arm64-v8a", "armeabi-v7a", "x86_64") else listOf("arm64-v8a") }
    }

    sourceSets.getByName("main") {
        for (part in if (play) listOf("play", if (project.hasProperty("fakeshop")) "pretend" else "till") else listOf("own")) kotlin.directories.add("src/$part/java")
        assets.directories.add(if (play) "src/play/assets" else "src/own/assets")
    }
    if (play) sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")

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
    // Follows the phone through the room. Optional: without it the app uses the gyroscope.
    implementation("com.google.ar:core:1.49.0")
    if (play && !project.hasProperty("fakeshop")) {
        implementation("com.android.billingclient:billing:9.2.1")
        implementation("androidx.fragment:fragment:1.8.9") // Google's till brings one from 2018 that breaks the camera question
    }
}
