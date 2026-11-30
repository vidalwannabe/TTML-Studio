plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vidal.ttmldownloader"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.vidal.ttmldownloader"
        minSdk = 26
        targetSdk = 34
        versionCode = 61
        versionName = "3.115"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
