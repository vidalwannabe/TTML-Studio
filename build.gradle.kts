buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // O AGP 9 já traz o Kotlin (plugin org.jetbrains.kotlin.android não é mais aplicado), na
        // versão 2.2.10; esta linha usa a 2.4.21, a mesma do compilador do Compose abaixo
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}

plugins {
    id("com.android.application") version "9.5.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
