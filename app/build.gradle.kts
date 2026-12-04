val buildNumber = (project.findProperty("buildNumber") as String?)?.toIntOrNull() ?: 1

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

android {
    namespace = "dev.woolaof.vault.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.woolaof.vault"
        minSdk = 24
        targetSdk = 34
        versionCode = buildNumber
        versionName = "0.1.$buildNumber"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // 固定的签名密钥，保证每次 CI 出的包能覆盖安装
    signingConfigs {
        create("vault") {
            storeFile = rootProject.file("keystore/vault.jks")
            storePassword = "vaultviewer"
            keyAlias = "vault"
            keyPassword = "vaultviewer"
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("vault")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("vault")
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.noties.markwon:core:4.6.2")
}
