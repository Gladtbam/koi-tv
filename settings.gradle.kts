pluginManagement {
    includeBuild("build-logic")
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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Koi"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

include(":app")
include(":core:model")
include(":core:data")
include(":core:designsystem")
include(":core:fonts")
include(":core:icons")
include(":core:telemetry")
include(":core:testing")
include(":core:ui")
include(":core:uitest")
include(":feature:detail")
include(":feature:home")
include(":feature:library")
include(":feature:login")
include(":feature:player")
include(":feature:search")
include(":feature:screensaver")
include(":feature:settings")
include(":server:common")
include(":server:emby")
include(":server:jellyfin")
include(":player:engine")
include(":player:ffmpeg")
