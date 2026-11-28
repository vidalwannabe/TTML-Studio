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
        versionCode = 13
        versionName = "1.13"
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
