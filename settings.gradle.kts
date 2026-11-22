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
        // libsignal (Signal's official library, AGPL-3.0) for eumessages' linked Signal device: Signal publishes
        // current releases to its own Maven repository. Only the org.signal group is ever looked up there.
        exclusiveContent {
            forRepository { maven("https://build-artifacts.signal.org/libraries/maven/") }
            filter { includeGroup("org.signal") }
        }
    }
}

rootProject.name = "eumeter"
include(":app")
include(":core-sync")
// The family's plain shared code (docs/INTEGRATION_BUILD.md §3): safe write, CSV, links, app list…
include(":eu-common")
// The family's phone seam (one permission, one provider per app, one client) and desktop plumbing (socket, windows).
include(":eu-seam")
include(":eu-desk")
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
// euview desktop: the phone viewer's Linux twin over ui-core's shared viewers (docs/EUVIEW.md).
include(":euview-desktop")
// eulock — the keys app (docs/EULOCK.md). Android id com.eumeter.keys: euhome kept com.eumeter.eulock.
include(":eulock-core")
include(":eulock-desktop")
include(":eulock")
// The family's home-screen widgets: one face, one tone picker (eu-widget-kit/build.gradle.kts).
include(":eu-widget-kit")
// euclock — the family's home for time: clock, alarms, timers, stopwatches (docs/EUCLOCK.md).
include(":euclock")
// euclock desktop (stage C5): the phone's core/ and shared/ screens compiled as source.
include(":euclock-desktop")
// euweather desktop: the phone's core/ and shared/ (every screen, the store) compiled as source.
include(":euweather-desktop")
