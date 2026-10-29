pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.10.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "eumeter"
include(":app")
include(":core-sync")
include(":desktop")
include(":eusync")
include(":eulock")
include(":eusync-core")
include(":ui-core")
include(":eusync-desktop")
