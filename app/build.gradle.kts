plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

base {
    archivesName.set("ttml_studio")
}

android {
    namespace = "com.vidal.ttmldownloader"
    // Só o compileSdk sobe (o Compose 1.13 pede o 37.1); o targetSdk fica em 34 durante o port
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "com.vidal.ttmldownloader"
        minSdk = 26
        targetSdk = 34
        versionCode = 96
        versionName = "4.224"
        resValue("string", "app_name", "TTML Studio")
        // Branch compose: sem Auto update (o release da main instalaria o app antigo). No merge, true
        buildConfigField("boolean", "UPDATES", "false")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Branch compose: release de teste com R8, com a chave de debug e o mesmo pacote da build
            // de debug (instala por cima do TTML Compose, sem tocar no app da main). No merge, tirar
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".compose"
            resValue("string", "app_name", "TTML Studio")
        }
        // Branch compose: instala ao lado do app da main, com outro nome. No merge, tirar
        debug {
            applicationIdSuffix = ".compose"
            resValue("string", "app_name", "TTML Studio")
        }
    }
    buildFeatures {
        buildConfig = true
        resValues = true // o AGP 9 desliga por padrão; o nome do app vem de resValue
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Kotlin embutido do AGP 9: o jvmTarget segue o targetCompatibility acima (17)
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
}
