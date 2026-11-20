// Top-level build file — configuration shared across all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.jetbrains.compose) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
}

// THE FAMILY'S DESKTOP MEMORY RULE (docs/DESKTOP_INSTALL.md, "Memory budgets").
// With no -Xmx a desktop JVM may grow to a quarter of RAM (7.75 GB on a 30 GB
// machine) and G1 hands almost none of it back: on 2026-11-20 eusync sat at
// 3.4 GB RSS with a 15 MB live set, eumeter had peaked at 4.5 GB, and the
// machine kept hitting the OOM killer. Every desktop app passes its own cap
// here; the rest is shared — G1 kept (short pauses under Compose), a GC once
// a minute when idle so garbage is collected and the heap shrunk, and tight
// free ratios so a shrink actually returns pages to the system.
extra["euDesktopJvmArgs"] = { maxHeap: String ->
    listOf(
        "-Xmx$maxHeap",
        "-XX:+UseG1GC",
        "-XX:G1PeriodicGCInterval=60000",
        "-XX:MinHeapFreeRatio=10",
        "-XX:MaxHeapFreeRatio=30",
    )
}
