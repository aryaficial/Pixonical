plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.mediastudio.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mediastudio.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 30
        versionName = "4.9.5"
        // Every ARM phone, 64-bit and 32-bit. Add "x86_64" to run on an emulator.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        resourceConfigurations += listOf("en")
    }

    buildTypes {
        release {
            // Unused code and resources are removed; see proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Installable as built. Use your own key before publishing the app anywhere.
            signingConfig = signingConfigs.getByName("debug")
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
        // FlowRow is still marked experimental in this Compose release.
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
        )
    }

    packaging {
        resources.excludes += listOf(
            "/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version", "/META-INF/LICENSE*", "/META-INF/NOTICE*",
            "/META-INF/DEPENDENCIES", "DebugProbesKt.bin", "kotlin-tooling-metadata.json", "**/*.kotlin_builtins", "**/*.kotlin_metadata",
        )
        // Native libraries are compressed inside the APK, which makes the download much smaller.
        jniLibs { useLegacyPackaging = true }
    }

    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":image-engine"))
    implementation(project(":video-engine"))
    implementation(project(":audio-engine"))
    implementation(project(":pdf-engine"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.video)

    testImplementation(libs.junit)
}
