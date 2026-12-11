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

rootProject.name = "AETHER-HIFI"

include(":app")
include(":core:common")
include(":core:design-system")
include(":core:database")
include(":core:datastore")
include(":feature:onboarding")
include(":feature:settings")
include(":feature:library")
include(":library:local-library")
include(":audio:playback")
include(":feature:player")
include(":audio:usb")
include(":audio:usbdirect")
include(":feature:dac")
