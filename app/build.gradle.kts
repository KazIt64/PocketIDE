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

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
val unityGameId = (project.findProperty("UNITY_GAME_ID") as? String
    ?: localProperties.getProperty("UNITY_GAME_ID")
    ?: System.getenv("UNITY_GAME_ID"))
    ?.trim()
    .orEmpty()
val unityRewardedPlacement = (project.findProperty("UNITY_REWARDED_PLACEMENT") as? String
    ?: localProperties.getProperty("UNITY_REWARDED_PLACEMENT")
    ?: System.getenv("UNITY_REWARDED_PLACEMENT"))
    ?.trim()
    ?.ifEmpty { "Rewarded_Android" }
    ?: "Rewarded_Android"

fun quoteBuildConfig(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

// Release signing is optional; CI reads keystore secrets from environment variables.

android {
    namespace = "com.pocketcode.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pocketcode.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 36
        versionName = "2.0.9"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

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
            // Fallback to Unity's sample test Game ID in debug builds so test ads work out of the box.
            val debugUnityGameId = unityGameId.ifEmpty { "14851" }
            buildConfigField("String", "UNITY_GAME_ID", quoteBuildConfig(debugUnityGameId))
            buildConfigField("String", "UNITY_REWARDED_PLACEMENT", quoteBuildConfig(unityRewardedPlacement))
            buildConfigField("boolean", "UNITY_TEST_MODE", "true")
        }
        release {
            // Fall back to the debug key so CI releases stay installable without secrets.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            buildConfigField("String", "UNITY_GAME_ID", quoteBuildConfig(unityGameId))
            buildConfigField("String", "UNITY_REWARDED_PLACEMENT", quoteBuildConfig(unityRewardedPlacement))
            buildConfigField("boolean", "UNITY_TEST_MODE", "false")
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

    // Rewarded video ads (Unity Ads direct SDK, single provider).
    implementation("com.unity3d.ads:unity-ads:4.22.0")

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