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
        versionName = "0.2.$buildNumber"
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

// Robolectric 缓存放到工作区，避免写 ~ 被沙箱拦住
tasks.withType<Test>().configureEach {
    systemProperty("robolectric.dependency.dir", rootProject.layout.projectDirectory.dir(".robolectric-deps").asFile.absolutePath)
}

android {
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:image:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:ext-tasklist:4.6.2")
    implementation("io.noties.markwon:ext-strikethrough:4.6.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
