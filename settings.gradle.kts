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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // NewPipeExtractor и его зависимость nanojson публикуются только через JitPack.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroupByRegex("com\\.github\\..*") }
        }
    }
}

rootProject.name = "Music"

include(":app")
include(":playback")
include(":core:domain")
include(":core:data")
include(":sources:api")
include(":sources:newpipe")
include(":sources:spotify-link")
include(":sources:ytm-account")
// Версия для ПК (Windows): тот же поиск и источники, свой интерфейс и плеер.
include(":desktop")
