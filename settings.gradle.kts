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
include(":euhome")
include(":eusync-core")
include(":ui-core")
include(":eusync-desktop")
// eumaps for Android: the module lives with the rest of eumaps (eumaps/android).
include(":eumaps")
project(":eumaps").projectDir = file("eumaps/android")
include(":euview")
include(":eufiles")
include(":euweather")
include(":eumessages")
include(":eumessages-desktop")
include(":eufiles-desktop")
// eulock — the keys app (docs/EULOCK.md). Android id com.eumeter.keys: euhome kept com.eumeter.eulock.
include(":eulock-core")
include(":eulock-desktop")
include(":eulock")
// The family's home-screen widgets: one face, one tone picker (eu-widget-kit/build.gradle.kts).
include(":eu-widget-kit")
