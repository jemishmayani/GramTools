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
    }
}

rootProject.name = "GramTools"

include(":app")
include(":core:model", ":core:editing", ":core:render", ":core:storage", ":core:ui", ":core:fonts", ":core:media", ":core:export")
include(":feature:home", ":feature:songs", ":feature:editor", ":feature:settings", ":feature:carousel", ":feature:export")
