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
        // org.robolectric 组改走 Google 的 Maven Central 镜像优先解析：其
        // android-all 大 jar（144~190MB）冷下载时，GitHub 共享出口 IP 会被
        // Maven Central 限流（HTTP 429），曾导致 CI 整批单测在沙箱初始化
        // 阶段全灭。镜像无数据时 Gradle 会回落到下面的 mavenCentral()。
        maven {
            url = uri("https://maven-central.storage-download.googleapis.com/maven2")
            content { includeGroup("org.robolectric") }
        }
        mavenCentral()
    }
}

rootProject.name = "VibeReading"
include(":app")
