import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

android {
    namespace = "com.pocketcode.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pocketcode.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 19
        versionName = "1.5.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Phase 3: NDK configuration for native run engines (QuickJS, CPython, Lua, ECJ/D8)
        // Uncomment when adding native engine binaries:
        // ndk {
        //     abiFilters "armeabi-v7a", "arm64-v8a", "x86_64"
        // }
        // sourceSets {
        //     main {
        //         jniLibs.srcDirs = ["src/main/jniLibs"]
        //     }
        // }
        // externalNativeBuild {
        //     cmake {
        //         path "src/main/cpp/CMakeLists.txt"
        //         version "3.22.1"
        //     }
        // }
    }

    signingConfigs {
        create("release") {
            val storeFilePath = keystoreProperties.getProperty("storeFile")
                ?: System.getenv("RELEASE_KEYSTORE_PATH")
            val storeFileCandidate = storeFilePath?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
            if (storeFileCandidate != null && storeFileCandidate.exists()) {
                storeFile = storeFileCandidate
                storePassword = keystoreProperties.getProperty("storePassword")
                    ?: System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                    ?: System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                    ?: System.getenv("RELEASE_KEY_PASSWORD")
            } else {
                // Fall back to the debug key so CI releases stay installable without secrets.
                initWith(getByName("debug"))
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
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
        // Phase 3: Keep native libs uncompressed so they're executable
        // doNotStrip "*.so"
        // jniLibs {
        //     pickFirsts += ["*.so"]
        // }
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

    // Phase 3: Run engines — add when native binaries are built
    // Chaquopy for Python (MIT):
    // implementation("com.chakuopy:chaquopy:0.10.0")
    //
    // ECJ for Java compilation (EPL-2.0):
    // implementation("org.eclipse.jdt.core:org.eclipse.jdt.core:3.32.0")
    //
    // D8/R8 for dex compilation (BSD-3-Clause):
    // implementation("com.android.tools:r8:8.7.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}