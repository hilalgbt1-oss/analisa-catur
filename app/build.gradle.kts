plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.catur.overlay"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.catur.overlay"
        minSdk = 26
        targetSdk = 34
        versionCode = 10
        versionName = "2.8"
        ndk { abiFilters += "arm64-v8a" }
    }
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
