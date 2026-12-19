import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------------------
// Release signing
//
// `android/key.properties` is intentionally git-ignored. It is materialized by
// CI from repository secrets and may also be created locally for signed builds.
// When it is absent (or the keystore cannot be found) release builds fall back
// to debug signing so forks and PRs still produce an installable APK.
// ---------------------------------------------------------------------------
val keyPropertiesFile = rootProject.file("key.properties")
val keyProperties = Properties().apply {
    if (keyPropertiesFile.isFile) {
        keyPropertiesFile.inputStream().use { load(it) }
    }
}
val releaseKeystore: File? = keyProperties.getProperty("storeFile")
    ?.takeIf { it.isNotBlank() }
    ?.let { raw ->
        // Accept both "app/sstvpoem-release.jks" (android/-relative) and a
        // path relative to the :app module, because local setups differ.
        val direct = file(raw)
        if (direct.isFile) direct else rootProject.file(raw).takeIf { it.isFile } ?: direct
    }
val releaseSigningReady: Boolean = keyPropertiesFile.isFile && releaseKeystore?.isFile == true

android {
    namespace = "dev.dariondong.sstvpoem"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.dariondong.sstvpoem"
        minSdk = 29
        targetSdk = 35
        versionCode = 12
        versionName = "0.11.0"

        // The Rust core is built by cargo-ndk into src/main/jniLibs/<abi>/.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // One APK per ABI plus a universal fallback. CI publishes all of them with
    // per-file SHA-256; the in-app updater picks the package matching the
    // device's primary ABI.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    signingConfigs {
        create("release") {
            if (releaseSigningReady) {
                storeFile = releaseKeystore
                storePassword = keyProperties.getProperty("storePassword")
                keyAlias = keyProperties.getProperty("keyAlias")
                keyPassword = keyProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (releaseSigningReady) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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

    androidResources {
        // Demo WAVs are read as streams; keep them uncompressed so openFd also works.
        noCompress += "wav"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    debugImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
