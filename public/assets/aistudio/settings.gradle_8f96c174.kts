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

rootProject.name = "RiderBol"

// One Gradle module per folder. New modules are added here as they are built.
include(":app")
include(":profile")
include(":connector")
include(":intents")
include(":voice-engine")
include(":order-brief")
include(":order-asking")
include(":vehicle-health")
include(":earnings")
include(":ride-plan")
include(":safety-and-noise")
include(":competition")
include(":intro")
