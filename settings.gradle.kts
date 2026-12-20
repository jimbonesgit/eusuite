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
// euhome on the desktop: the head of the family, a window that is no app in particular (docs/SHARED_TABS.md §14)
include(":euhome-desktop")
// euview desktop: the phone viewer's Linux twin over ui-core's shared viewers (docs/EUVIEW.md).
include(":euview-desktop")
// eusafe — the keys app (docs/EUSAFE.md). Android id com.eumeter.keys: euhome kept com.eumeter.eulock.
include(":eusafe-core")
include(":eusafe-desktop")
include(":eusafe")
// eubooks (docs/EUBOOKS.md): the reader for the person's own books, and the Kindle import. Core first:
// parsing, matching and placing, plain Kotlin; the phone and desktop apps come next.
include(":eubooks-core")
include(":eubooks")
// eubooks desktop: the phone's shared/ screens compiled as source.
include(":eubooks-desktop")
// The family's home-screen widgets: one face, one tone picker (eu-widget-kit/build.gradle.kts).
include(":eu-widget-kit")
// eutime — the family's home for time: clock, alarms, timers, stopwatches (docs/EUTIME.md).
include(":eutime")
// eutime desktop (stage C5): the phone's core/ and shared/ screens compiled as source.
include(":eutime-desktop")
// euweather desktop: the phone's core/ and shared/ (every screen, the store) compiled as source.
include(":euweather-desktop")
// eureferences (docs/EUREFERENCES.md): citations and reference lists read, matched and corrected by rule. Core only so far.
include(":eureferences-core")
// eustudio (docs/EUSTUDIO.md): making music from nothing. The core (project files, engine, ways in), then the desktop window.
include(":eustudio-core")
include(":eustudio-desktop")
// eustudio on the phone (docs/EUSTUDIO.md, 2026-12-09): the same studio as the desktop's (its studio/ folder is compiled by both), touch screens of its own.
include(":eustudio")
// eucalendar (docs/EUCALENDAR.md): the family's calendar. Its own events, calendar files (.ics) and the phone's calendars in one space.
include(":eucalendar")
// eumusic (docs/EUMUSIC.md): every player on the phone in one place, and the gate between them.
include(":eumusic")
// euinstaller (docs/EUINSTALLER.md): gets the family's apps and keeps them up to date, from the signed public list.
include(":euinstaller")
// euinstaller desktop: the store's window on the computer, the phone's core/ and shared/ compiled as source; its package also carries the update helper.
include(":euinstaller-desktop")
// eucalendar desktop: the phone's core/ and shared/ (every screen, the files) compiled as source.
include(":eucalendar-desktop")
// eureferences desktop (docs/EUREFERENCES.md): the library, bringing in from Zotero, Word documents.
include(":eureferences-desktop")
// eureferences on the phone (2026-12-20): the same screens; shared/ is compiled by both.
include(":eureferences")
// eu-runtime (docs/SHARED_RUNTIME.md): the Java and the libraries the desktop apps share, gathered once. No program.
include(":eu-runtime")
