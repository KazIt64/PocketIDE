import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.chaquo.python")
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val releaseStoreFile = (keystoreProperties.getProperty("storeFile")
    ?: System.getenv("RELEASE_KEYSTORE_PATH"))
    ?.takeIf { it.isNotBlank() }
    ?.let { rootProject.file(it) }
    ?.takeIf { it.exists() }

// Start.io (StartApp) & Unity LevelPlay keys. Debug builds use Start.io test ads only
// so local testing never generates live ad traffic. Release builds read secrets from
// GitHub Actions; if unset, that network stays cleanly disabled.
val startioDebugAppId = "205489527"
val releaseStartioAppId = System.getenv("STARTIO_APP_ID")?.takeIf { it.isNotBlank() } ?: ""
val releaseLevelPlayAppKey = System.getenv("LEVELPLAY_APP_KEY")?.takeIf { it.isNotBlank() } ?: ""
val admobSampleAppId = "ca-app-pub-3940256099942544~3347511713"
val admobAppId = System.getenv("ADMOB_APP_ID")?.takeIf { it.isNotBlank() } ?: admobSampleAppId

android {
    namespace = "com.pocketcode.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pocketcode.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 33
        versionName = "2.0.6"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["admobAppId"] = admobAppId

        ndk {
            // Support all active Android ABIs (64-bit + 32-bit). Chaquopy 17 requires Python 3.11 for 32-bit ABIs.
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = keystoreProperties.getProperty("storePassword")
                    ?: System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                    ?: System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                    ?: System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "STARTIO_APP_ID", "\"$startioDebugAppId\"")
            buildConfigField("Boolean", "STARTIO_TEST_ADS", "true")
            buildConfigField("String", "LEVELPLAY_APP_KEY", "\"\"")
        }
        release {
            // Fall back to the debug key so CI releases stay installable without secrets.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            buildConfigField("String", "STARTIO_APP_ID", "\"$releaseStartioAppId\"")
            buildConfigField("Boolean", "STARTIO_TEST_ADS", "false")
            buildConfigField("String", "LEVELPLAY_APP_KEY", "\"$releaseLevelPlayAppKey\"")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    lint {
        // androidX lifecycle lint crashes with the Kotlin 2.1 analysis API used by AGP 8.7.
        disable += "NullSafeMutableLiveData"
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
        jniLibs {
            // proot and its loader must be extracted into the executable native library
            // directory so they can be launched as separate processes (extractNativeLibs).
            useLegacyPackaging = true
            // libtermux.so is rebuilt with 16 KB page alignment for Android 15+ devices.
            pickFirsts += listOf("lib/**/libtermux.so")
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.documentfile:documentfile:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Code editor. LGPL-2.1 — see docs/NATIVE_MIGRATION.md (decision D1) and THIRD_PARTY_NOTICES.md.
    implementation("io.github.Rosemoe.sora-editor:editor:0.23.6")

    // Phase 3 run engines and terminal.
    implementation("org.mozilla:rhino:1.8.0")            // JavaScript (MPL-2.0)
    implementation("org.luaj:luaj-jse:3.0.1")            // Lua (MIT)
    implementation("org.eclipse.jdt:ecj:3.32.0")         // Java compiler (EPL-2.0)
    implementation("com.android.tools:r8:8.7.18")        // D8 dexer (BSD-3-Clause)
    implementation("com.github.termux.termux-app:terminal-emulator:v0.118.1") {
        isTransitive = false
    }                                                     // Apache-2.0
    implementation("com.github.termux.termux-app:terminal-view:v0.118.1") {
        exclude(group = "com.github.termux.termux-app", module = "terminal-emulator")
    }                                                     // Apache-2.0

    // Ad waterfall: Start.io primary + Unity LevelPlay (ironSource Ads) fallback with AdMob & Moloco adapters.
    implementation("com.startapp:inapp-sdk:5.2.6")
    implementation("com.unity3d.ads-mediation:mediation-sdk:9.8.0")
    implementation("com.unity3d.ads-mediation:admob-adapter:5.21.0")
    implementation("com.unity3d.ads-mediation:moloco-adapter:5.23.0")
    implementation("com.google.android.gms:play-services-appset:16.0.0")
    implementation("com.google.android.gms:play-services-ads-identifier:18.1.0")
    implementation("com.google.android.gms:play-services-basement:18.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

configure<com.chaquo.python.ChaquopyExtension> {
    defaultConfig {
        // Python 3.11 is the latest Chaquopy 17 runtime supporting both 64-bit and 32-bit ABIs.
        version = "3.11"
        pip {}
    }
}