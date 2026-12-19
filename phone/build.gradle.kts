plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.streamphone"
    // AGP 8.13 cannot resolve the installed android-37.0 platform.
    //noinspection GradleDependency
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.streamphone"
        minSdk = 26
        // Keep TV discovery working until local network permission handling is in place.
        //noinspection OldTargetApi
        targetSdk = 35
        versionCode = 7
        versionName = "1.3.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Keep these versions compatible with compileSdk 35 and Kotlin 2.0.
    //noinspection GradleDependency
    implementation("androidx.core:core-ktx:1.16.0")
    //noinspection GradleDependency
    implementation("androidx.activity:activity-compose:1.10.1")
    //noinspection GradleDependency
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.ui:ui")
    //noinspection GradleDependency
    implementation("androidx.compose.material3:material3")
}