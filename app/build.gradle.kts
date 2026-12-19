plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.winbox.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.winbox.app"
        minSdk = 26
        targetSdk = 33
        versionCode = 1
        versionName = "0.1"
        ndk { abiFilters += "arm64-v8a" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // QEMU binary ships as lib*.so so Android allows executing it
    packaging { jniLibs { useLegacyPackaging = true } }
}
