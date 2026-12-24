import java.util.zip.ZipFile
import org.gradle.api.artifacts.component.ModuleComponentIdentifier

// ONE RUNTIME FOR THE FAMILY'S DESKTOP APPS (Jim, 2026-11-27; docs/SHARED_RUNTIME.md). This module is no program: it
// gathers what every one of them carries a copy of, so that the computer keeps one. scripts/desktop-runtime/share.py makes
// a package of it (/opt/euruntime/<id>) and takes it out of each app's own.
//
//   scripts/gb :eu-runtime:sharedRuntime  →  eu-runtime/build/shared/{runtime,jars,native}
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.compose)
}

kotlin { jvmToolchain(17) }

// What the apps have in common, and nothing of the family's own (that changes with every build, and each change would be
// another runtime on the computer). A library here that an app does not use costs that app nothing.
dependencies {
    implementation(project(":eu-desk"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(libs.coroutines.swing)
    implementation(libs.org.json)
}

// Every Java module any of them asks for (each app's `modules(...)` and Compose's own).
val modules = listOf(
    "java.base", "java.datatransfer", "java.desktop", "java.logging", "java.naming", "java.net.http", "java.prefs", "java.security.jgss",
    "java.security.sasl", "java.sql", "java.transaction.xa", "java.xml", "jdk.crypto.ec", "jdk.net", "jdk.security.auth", "jdk.unsupported",
)
val packagingJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(17)) }

val sharedRuntime by tasks.registering {
    group = "distribution"
    description = "The Java runtime and the libraries every desktop app shares"
    val jars = configurations.named("runtimeClasspath").map { c ->
        c.incoming.artifactView { componentFilter { it is ModuleComponentIdentifier } }.files
    }
    val jdk = packagingJdk.map { it.metadata.installationPath.asFile.absolutePath }
    val out = layout.buildDirectory.dir("shared")
    val wanted = modules.joinToString(",")
    // each desktop app's own `modules(...)`, read from its build file as text (no app is configured for this)
    val appsAsk: Map<String, List<String>> = rootDir.listFiles()!!.filter { File(it, "build.gradle.kts").isFile }.associate { d ->
        d.name to Regex("""(?m)^\s*modules\(([^)]*)\)""").findAll(File(d, "build.gradle.kts").readText()).flatMap { Regex("\"([a-z.]+)\"").findAll(it.groupValues[1]).map { m -> m.groupValues[1] } }.toList()
    }.filterValues { it.isNotEmpty() }
    inputs.property("appsAsk", appsAsk.toString())
    inputs.files(jars); inputs.property("jdk", jdk); inputs.property("modules", wanted); outputs.dir(out)
    doLast {
        val to = out.get().asFile
        to.deleteRecursively(); File(to, "jars").mkdirs(); File(to, "native").mkdirs()
        jars.get().files.filter { it.extension == "jar" }.forEach { it.copyTo(File(to, "jars/${it.name}"), overwrite = true) }
        val p = ProcessBuilder("${jdk.get()}/bin/jlink", "--add-modules", wanted, "--strip-debug", "--no-header-files", "--no-man-pages", "--output", File(to, "runtime").path)
            .redirectErrorStream(true).start()
        val said = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "jlink: $said" }
        // What was asked for is what is in it, read from the runtime itself; and every module an app names for its own
        // package is named here (2026-12-24: eusafe's own code used jdk.net, no list named it, and every installed
        // eusafe ran without the check that asks who connects to it; docs/EUSAFE.md §14.35).
        val has = Regex("MODULES=\"([^\"]*)\"").find(File(to, "runtime/release").readText())!!.groupValues[1].split(" ").toSet()
        check(has.containsAll(wanted.split(","))) { "the shared runtime is without ${(wanted.split(",") - has).joinToString(", ")}" }
        // (jdk.net is every desktop app's: the root build file names it for all of them, for eu-desk's FamilyPeer)
        check("jdk.net" in has) { "the shared runtime is without jdk.net, which every desktop app's family socket asks through" }
        appsAsk.forEach { (app, asks) -> check(has.containsAll(asks)) { "$app names ${(asks - has).joinToString(", ")} in its modules(...), and the shared runtime does not hold it: add it to the list in eu-runtime/build.gradle.kts" } }
        // Skia, as the apps' own packages carry it: beside their jars, and its jar (with nothing else in it) left out
        val skiko = File(to, "jars").listFiles()!!.single { it.name.startsWith("skiko-awt-runtime-linux-x64") }
        ZipFile(skiko).use { z ->
            for (n in listOf("libskiko-linux-x64.so", "libskiko-linux-x64.so.sha256")) z.getInputStream(z.getEntry(n)).use { i -> File(to, "native/$n").outputStream().use { i.copyTo(it) } }
            check(z.entries().asSequence().all { it.isDirectory || it.name.startsWith("META-INF/") || it.name.startsWith("libskiko") }) { "${skiko.name} has more in it than Skia" }
        }
        skiko.delete()
    }
}
