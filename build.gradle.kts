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

// A TEST NEVER SEES THE REAL HOME (docs/TESTS.md).
// Until 2026-12-22 a test JVM had the home of whoever ran it: one desktop test opened the real record in ~/eumeter on
// every run since 2026-08-27, and any test that reached a program's settings, data or the family socket by the
// ordinary paths reached the person's own. Each test remembering was not enough, so it is made impossible here, for
// every module at once, phone modules' unit tests included:
//   - user.home and HOME are a folder made new for each run, <module>/build/eu-test/<task>/home;
//   - XDG_CONFIG_HOME, XDG_DATA_HOME, XDG_STATE_HOME and XDG_CACHE_HOME are that home's .config, .local/share,
//     .local/state and .cache;
//   - XDG_RUNTIME_DIR (where the family socket and the session bus are found) is a folder made new for each run,
//     short on purpose (a socket's path holds 108 bytes), and removed after;
//   - no DISPLAY, WAYLAND_DISPLAY or DBUS_SESSION_BUS_ADDRESS: a test cannot list, raise or draw a window on the
//     person's screen, or reach the notifications of their session. A probe meant to be run by hand on the real
//     session asks for it by name: -Peu.test.session=1.
// The folders are told to the tests as eu.test.home and eu.test.run. gradle/test-guard/…/EuTestHomeGuardTest.java is
// compiled into every module that has tests and fails the run if any of this is the real one.
// A module's own test settings are added to these (they run after); none may point one of these back.
subprojects {
    val guard = rootProject.file("gradle/test-guard")
    val hasTests = file("src/test").isDirectory
    val session = providers.gradleProperty("eu.test.session").orNull == "1"
    val runtimeBase = providers.environmentVariable("XDG_RUNTIME_DIR").orNull?.takeIf { it.isNotBlank() }
        ?: (System.getProperty("java.io.tmpdir") + "/eu-test-" + System.getProperty("user.name"))
    val realHome = System.getProperty("user.home")
    val projectName = name

    tasks.withType<Test>().configureEach {
        val base = layout.buildDirectory.dir("eu-test/$name").get().asFile
        val home = File(base, "home")
        val run = File(File(runtimeBase, "eu-test"), "$projectName-$name")
        doFirst {
            check(home.path != realHome && !File(realHome).startsWith(home)) { "the test home is the real home: $home" }
            base.deleteRecursively(); run.deleteRecursively()
            listOf(".config", ".local/share", ".local/state", ".cache").forEach { File(home, it).mkdirs() }
            run.mkdirs()
            run.setReadable(false, false); run.setWritable(false, false); run.setExecutable(false, false)
            run.setReadable(true, true); run.setWritable(true, true); run.setExecutable(true, true)
        }
        // the socket folder goes when the run ends, passed or failed (doLast alone is not reached after a failure)
        addTestListener(object : org.gradle.api.tasks.testing.TestListener {
            override fun beforeSuite(suite: org.gradle.api.tasks.testing.TestDescriptor) {}
            override fun afterSuite(suite: org.gradle.api.tasks.testing.TestDescriptor, result: org.gradle.api.tasks.testing.TestResult) {
                if (suite.parent == null) { run.deleteRecursively(); run.parentFile.delete() }   // (the parent only when empty)
            }
            override fun beforeTest(testDescriptor: org.gradle.api.tasks.testing.TestDescriptor) {}
            override fun afterTest(testDescriptor: org.gradle.api.tasks.testing.TestDescriptor, result: org.gradle.api.tasks.testing.TestResult) {}
        })
        doLast { run.deleteRecursively(); run.parentFile.delete() }
        systemProperty("user.home", home.path)
        systemProperty("eu.test.home", home.path)
        systemProperty("eu.test.run", run.path)
        environment("HOME", home.path)
        environment("XDG_CONFIG_HOME", File(home, ".config").path)
        environment("XDG_DATA_HOME", File(home, ".local/share").path)
        environment("XDG_STATE_HOME", File(home, ".local/state").path)
        environment("XDG_CACHE_HOME", File(home, ".cache").path)
        environment("XDG_RUNTIME_DIR", run.path)
        if (session) systemProperty("eu.test.session", "1")
        else listOf("DISPLAY", "WAYLAND_DISPLAY", "DBUS_SESSION_BUS_ADDRESS").forEach { environment.remove(it) }
    }

    // the guard, compiled into the tests of every module that has any
    if (hasTests) {
        plugins.withId("org.jetbrains.kotlin.jvm") {
            the<SourceSetContainer>()["test"].java.srcDir(guard)
        }
        listOf("com.android.application", "com.android.library").forEach { id ->
            plugins.withId(id) {
                extensions.getByType(com.android.build.api.dsl.CommonExtension::class.java)
                    .sourceSets.getByName("test").java.srcDir(guard)
            }
        }
    }
}
