// Repository mirrors.
//
// The stock repositories are reachable from this machine but slow: repo1.maven.org takes ~2s
// per request and dl.google.com/dl/android/maven2 is not usable at all. Annotation processing
// (KSP/Hilt) resolves hundreds of artifacts, so that latency looks like a hang. Aliyun's mirrors
// answer the same artifacts in 20-250ms and are therefore listed first, with the originals kept
// as fallbacks in case the mirrors fall behind on a version.

pluginManagement {
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        google()
        mavenCentral()
    }
}

rootProject.name = "LosslessCut"
include(":app")
include(":engine")
include(":core:data")
include(":core:domain")
