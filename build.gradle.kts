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
        // the last step before Java's exit (eu-desk EndSure): without it one close in some hundred leaves the process behind
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.desktop/sun.awt=ALL-UNNAMED",
        // Swing's look (GTK's) is not set before the first window: eu-desk sets it once that window is drawn (SwingLook)
        "-Dskiko.rendering.laf.global=false",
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
        // a test is run, never taken from the build cache: what it proves depends on more than its inputs
        outputs.cacheIf("tests are run, never taken from a cache") { false }
        val base = layout.buildDirectory.dir("eu-test/$name").get().asFile
        val home = File(base, "home")
        // a test's temporary files are its own too, and gone when the run ends (2026-12-26: tests killed half-way had
        // left twenty thousand files and two of 1.9 GB in /tmp, which is memory, until writes there failed). One folder
        // per run, named by this Gradle's process, so two worktrees testing one module never share it; what a killed
        // run left is taken away by the next run of anything. A short path: tests bind sockets under it, and a
        // socket's path may be 107 letters long.
        val tmpTop = File("/tmp/eut")
        var tmp: File? = null
        val run = File(File(runtimeBase, "eu-test"), "$projectName-$name")
        doFirst {
            check(home.path != realHome && !File(realHome).startsWith(home)) { "the test home is the real home: $home" }
            base.deleteRecursively(); run.deleteRecursively()
            listOf(".config", ".local/share", ".local/state", ".cache").forEach { File(home, it).mkdirs() }
            run.mkdirs()
            tmpTop.listFiles()?.forEach { d ->
                val pid = d.name.substringAfterLast('-').toLongOrNull()
                if (pid == null || !ProcessHandle.of(pid).isPresent) d.deleteRecursively()
            }
            tmp = File(tmpTop, "${if (name == "test") projectName else "$projectName-$name"}-${ProcessHandle.current().pid()}").also { it.mkdirs() }
            systemProperty("java.io.tmpdir", tmp!!.path)
            environment("TMPDIR", tmp!!.path)
            run.setReadable(false, false); run.setWritable(false, false); run.setExecutable(false, false)
            run.setReadable(true, true); run.setWritable(true, true); run.setExecutable(true, true)
        }
        // the socket folder goes when the run ends, passed or failed (doLast alone is not reached after a failure)
        addTestListener(object : org.gradle.api.tasks.testing.TestListener {
            override fun beforeSuite(suite: org.gradle.api.tasks.testing.TestDescriptor) {}
            override fun afterSuite(suite: org.gradle.api.tasks.testing.TestDescriptor, result: org.gradle.api.tasks.testing.TestResult) {
                if (suite.parent == null) { run.deleteRecursively(); run.parentFile.delete(); tmp?.deleteRecursively() }   // (the parent only when empty)
            }
            override fun beforeTest(testDescriptor: org.gradle.api.tasks.testing.TestDescriptor) {}
            override fun afterTest(testDescriptor: org.gradle.api.tasks.testing.TestDescriptor, result: org.gradle.api.tasks.testing.TestResult) {}
        })
        doLast { run.deleteRecursively(); run.parentFile.delete(); tmp?.deleteRecursively() }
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

// THE PACKED JAVA OF EVERY DESKTOP APP HOLDS EVERY PART OF JAVA THAT THE FAMILY'S OWN CODE IN IT USES, OR THERE IS NO
// PACKAGE (2026-12-24; docs/SHARED_RUNTIME.md, docs/EUSAFE.md §14.35). The tests run on a whole Java; a package carries
// a cut-down one, made of the modules its build file names. Code that uses a part nobody named compiles and passes
// every test and fails only once installed: every installed eusafe was without jdk.net until that date, could not ask
// the kernel who connects to its sockets, and went on without the check.
//   - jdk.net is named here for all of them: eu-desk, which every desktop app carries, asks who is at the other end of
//     the family socket (FamilyPeer), and a door that cannot ask stays shut.
//   - checkPackedJava runs before every package is made: the modules of the Java that was packed (its `release` file)
//     against what Java's own `jdeps` finds in the app's compiled classes and in the family's own libraries it
//     carries (eu-desk, eu-common, the cores). One missing: no package, and the words say which.
subprojects {
    val app = this
    if (app.name != "desktop" && !app.name.endsWith("-desktop")) return@subprojects
    plugins.withId("org.jetbrains.compose") {
        app.afterEvaluate {
            val compose = app.extensions.getByType(org.jetbrains.compose.ComposeExtension::class.java)
            val desktop = (compose as ExtensionAware).extensions.getByType(org.jetbrains.compose.desktop.DesktopExtension::class.java)
            if ("jdk.net" !in desktop.application.nativeDistributions.modules) desktop.application.nativeDistributions.modules("jdk.net")
        }
        val jdk = app.extensions.getByType(JavaToolchainService::class.java)
            .launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }.map { it.metadata.installationPath.asFile.absolutePath }
        val check = app.tasks.register("checkPackedJava") {
            group = "verification"
            description = "The Java packed with this app has every module the family's own code in it uses"
            dependsOn("createRuntimeImage", "classes")
            val runtime = app.layout.buildDirectory.dir("compose/tmp/main/runtime")
            val classes = app.extensions.getByType(SourceSetContainer::class.java)["main"].output.classesDirs
            // the family's own libraries this app carries (project dependencies), as the jars that go into the package
            val family = app.configurations.named("runtimeClasspath").map { c ->
                c.incoming.artifactView { componentFilter { it is org.gradle.api.artifacts.component.ProjectComponentIdentifier } }.files
            }
            inputs.files(classes); inputs.files(family); inputs.file(runtime.map { it.file("release") }); inputs.property("jdk", jdk)
            val seen = app.layout.buildDirectory.file("checkPackedJava.txt"); outputs.file(seen)
            val name = app.name
            doLast {
                val has = Regex("MODULES=\"([^\"]*)\"").find(File(runtime.get().asFile, "release").readText())!!.groupValues[1].split(" ").toSet()
                val read = (classes.files + family.get().files).filter { it.exists() }.map { it.path }
                val p = ProcessBuilder(listOf("${jdk.get()}/bin/jdeps", "--multi-release", "17", "--ignore-missing-deps", "--print-module-deps") + read)
                    .redirectErrorStream(true).start()
                val said = p.inputStream.bufferedReader().readText().trim()
                check(p.waitFor() == 0 && said.lines().last().matches(Regex("[a-z.,]+"))) { "jdeps could not read $name's classes: $said" }
                val needs = said.lines().last().split(",").toSet()
                val missing = needs - has
                check(missing.isEmpty()) { "The Java packed with $name is without ${missing.sorted().joinToString(", ")}, which the family's own code in it uses: " +
                    "name it in modules(...) in $name/build.gradle.kts and in eu-runtime/build.gradle.kts. No package is made without it." }
                seen.get().asFile.writeText("uses: ${needs.sorted().joinToString(" ")}\npacked: ${has.sorted().joinToString(" ")}\n")
            }
        }
        app.tasks.matching { it.name == "createDistributable" || it.name == "packageDeb" }.configureEach { dependsOn(check) }
    }
}
