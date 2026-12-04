pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "vault-viewer"

include(":core")

// 手机上构建才需要 Android SDK，本地跑 core 测试时用 -PskipAndroid 跳过
if (!providers.gradleProperty("skipAndroid").isPresent) {
    include(":app")
}
