import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val backupAvailable = file("google-services.json").exists()
if (backupAvailable) {
    apply(plugin = "com.google.gms.google-services")
}

android {
    namespace = "lune.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "lune.app"
        minSdk = 26
        targetSdk = 35
        // CI numbers each build from the workflow run, so every published build is newer than the last.
        val build = System.getenv("LUNE_BUILD_NUMBER")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.1.$build"
        // The repository in-app updates read from. CI passes the real one, so a rename needs no code change.
        val repo = System.getenv("GITHUB_REPOSITORY")?.takeIf { it.isNotBlank() } ?: "adithyansanalkumar/lune-app"
        buildConfigField("String", "LUNE_REPO", "\"$repo\"")
        buildConfigField("boolean", "BACKUP_AVAILABLE", backupAvailable.toString())
        // The map engine ships native code per CPU type; real phones only need these two.
        ndk { abiFilters += setOf("arm64-v8a", "armeabi-v7a") }
    }

    val keystoreB64 = System.getenv("LUNE_KEYSTORE_B64")
    val releaseSigning = if (!keystoreB64.isNullOrBlank()) {
        val ks = layout.buildDirectory.file("lune-release.jks").get().asFile
        ks.parentFile.mkdirs()
        ks.writeBytes(Base64.getMimeDecoder().decode(keystoreB64))
        signingConfigs.create("release") {
            storeFile = ks
            storePassword = System.getenv("LUNE_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("LUNE_KEY_ALIAS")
            keyPassword = System.getenv("LUNE_KEY_PASSWORD")
        }
    } else {
        // No release key configured: sign with the debug key so the APK still installs.
        signingConfigs.getByName("debug")
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = releaseSigning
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

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources.excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/INDEX.LIST")
        // Compress the map engine's native code: a much smaller download for sideloaded updates.
        jniLibs.useLegacyPackaging = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.activity.compose)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.core.ktx)
    implementation(libs.play.services.location)
    implementation(libs.maplibre)
    implementation(libs.okhttp)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.googleid)
    testImplementation(libs.junit4)
}
