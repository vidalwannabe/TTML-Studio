import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use(::load)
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
        applicationId = "com.vidal.ttmlstudio"
        minSdk = 26
        targetSdk = 34
        versionCode = 112
        versionName = "5.2"
        resValue("string", "app_name", "TTML Studio")
        buildConfigField("boolean", "UPDATES", "true")
    }

    // These five artifacts ship identical Apache 2.0 text. Keep one copy and
    // its module list in src/main/resources/META-INF/androidx/LICENSE.txt.
    packaging.resources.excludes += setOf(
        "META-INF/androidx/annotation/annotation/LICENSE.txt",
        "META-INF/androidx/collection/collection-ktx/LICENSE.txt",
        "META-INF/androidx/collection/collection/LICENSE.txt",
        "META-INF/androidx/lifecycle/lifecycle-common-java8/LICENSE.txt",
        "META-INF/androidx/lifecycle/lifecycle-common/LICENSE.txt",
        "META-INF/androidx.*.version",
        "DebugProbesKt.bin",
    )

    signingConfigs {
        val storePath = keystoreProps.getProperty("storeFile")
        if (!storePath.isNullOrBlank()) {
            create("release") {
                storeFile = file(storePath)
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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
    testImplementation("junit:junit:4.13.2")
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
}
