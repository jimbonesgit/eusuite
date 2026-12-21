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

// THE FAMILY'S VERSION NUMBER (gradle/eu-version.properties says what it is and who moves it; docs/EUINSTALLER.md,
// "One number"). Every phone module takes its versionCode and versionName from here and writes none of its own, so
// the whole family rises together with each release and Android refuses an older build over a newer one.
run {
    val v = java.util.Properties().apply { file("gradle/eu-version.properties").inputStream().use { load(it) } }
    extra["euVersionCode"] = v.getProperty("code").trim().toInt()
    extra["euVersionName"] = v.getProperty("name").trim()
}

// THE FAMILY'S DESKTOP MEMORY RULE (docs/DESKTOP_INSTALL.md, "Memory budgets").
// With no -Xmx a desktop JVM may grow to a quarter of RAM (7.75 GB on a 30 GB
// machine) and G1 hands almost none of it back: on 2026-11-20 eusync sat at
// 3.4 GB RSS with a 15 MB live set, eumeter had peaked at 4.5 GB, and the
// machine kept hitting the OOM killer. Every desktop app passes its own cap
// here; the rest is shared — G1 kept (short pauses under Compose), a GC once
// a minute when idle so garbage is collected and the heap shrunk, and tight
// free ratios so a shrink actually returns pages to the system.
//
// And the C library's share (docs/MEMORY_2026-12.md): a third to a half of
// an idle app's memory was glibc's malloc arenas holding what Skia, AWT and
// the JIT had already freed (eusync after 10 h: 356 MB of 656 MB), which
// glibc keeps until asked. The JVM asks every 30 s (a product flag in the
// packaged JDK 17.0.20; a trim takes no measurable time and stops no thread). Fewer
// JIT and GC threads were tried with it and NOT taken for the family: on
// eumeter's record they doubled the longest GC pause (240 → 544 ms) and
// slowed the record's load by half.
extra["euDesktopJvmArgs"] = { maxHeap: String ->
    listOf(
        "-Xmx$maxHeap",
        "-XX:+UseG1GC",
        "-XX:G1PeriodicGCInterval=60000",
        "-XX:MinHeapFreeRatio=10",
        "-XX:MaxHeapFreeRatio=30",
        "-XX:TrimNativeHeapInterval=30000",
    )
}
