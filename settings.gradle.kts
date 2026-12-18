pluginManagement {
    repositories {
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
        google()
        mavenCentral()
        // UPnPCast（DLNA 控制点）只在 JitPack 发布；Maven Central 停更在 1.1.2
        maven(url = "https://jitpack.io") {
            content { includeGroup("com.github.yinnho") }
        }
    }
}

rootProject.name = "Takanashi"
include(":app")
