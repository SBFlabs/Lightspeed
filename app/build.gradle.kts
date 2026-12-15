import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------
// Release Signing — reads from keystore.properties (gitignored).
// Copy keystore.properties.template → keystore.properties and fill in
// your production keystore values before running assembleRelease.
// ---------------------------------------------------------------
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
val hasReleaseKeystore = keystorePropertiesFile.exists()
if (hasReleaseKeystore) {
    keystoreProperties.load(keystorePropertiesFile.inputStream())
}

android {
    namespace = "com.sbf.lightspeed"
    compileSdk = 36
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "com.sbf.lightspeed"
        minSdk = 26
        targetSdk = 36
        versionCode = 20
        versionName = "1.6.1"
        manifestPlaceholders["appName"] = "Lightspeed"
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            // Keep the Universal APK ARM-only (strip x86/x86_64 native libs from AAR dependencies)
            excludes += setOf("**/x86/**", "**/x86_64/**")
        }
    }

    androidResources {
        noCompress += "onnx"
    }

    if (hasReleaseKeystore) {
        signingConfigs {
            create("release") {
                storeFile     = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias      = keystoreProperties["keyAlias"] as String
                keyPassword   = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
            applicationIdSuffix = ".nightly"
            versionNameSuffix = "-NIGHTLY"
            manifestPlaceholders["appName"] = "Lightspeed Nightly"
            manifestPlaceholders["widgetStackEnabled"] = "true"
            manifestPlaceholders["folderWidgetEnabled"] = "true"
            manifestPlaceholders["spacePodWidgetEnabled"] = "true"
            manifestPlaceholders["widgetStackLabel"] = "@string/widget_stack_title_nightly"
            manifestPlaceholders["folderWidgetLabel"] = "@string/folder_widget_title_nightly"
            manifestPlaceholders["spacePodWidgetLabel"] = "@string/space_pod_widget_title"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            signingConfig = if (hasReleaseKeystore) signingConfigs.getByName("release") else null
            manifestPlaceholders["appName"] = "Lightspeed"
            manifestPlaceholders["widgetStackEnabled"] = "false"
            manifestPlaceholders["folderWidgetEnabled"] = "false"
            manifestPlaceholders["spacePodWidgetEnabled"] = "true"
            manifestPlaceholders["widgetStackLabel"] = "@string/widget_stack_title"
            manifestPlaceholders["folderWidgetLabel"] = "@string/folder_widget_title"
            manifestPlaceholders["spacePodWidgetLabel"] = "@string/space_pod_widget_title"
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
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
        aidl = true
        buildConfig = true
    }
}

tasks.matching { it.name.startsWith("assembleRelease") || it.name.startsWith("bundleRelease") }
    .configureEach {
        doFirst {
            if (!hasReleaseKeystore) throw GradleException(
                "keystore.properties missing: refusing to build an unsigned/debug-signed release.")
        }
    }

dependencies {
    // Elevated system IPC (Shizuku & compatible forks) - MIT License (Zero copyleft)
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // Hidden API exemption for Shizuku Binder system services (Android 11-17) - Apache 2.0
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")

    // Realtime neural voice isolation & DSP - MIT License
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")

    // AndroidX & Jetpack Compose - Apache License 2.0
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Reuse JUnit 4 bundled with the Gradle distribution (zero new external dependencies, offline-safe)
    gradle.gradleHomeDir?.resolve("lib")?.takeIf { it.isDirectory }?.let { gradleLibDir ->
        testImplementation(
            fileTree(gradleLibDir) {
                include("junit-*.jar", "hamcrest-core-*.jar")
            }
        )
    }
}

