plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.streamtv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.streamtv"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.6.2"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
}