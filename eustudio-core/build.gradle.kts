// eustudio's core (docs/EUSTUDIO.md): everything of the studio that has no
// screen. The project format (a folder of plain files a person or a helper
// can read and edit: FORMAT.md beside this file), the instruments (a drawn
// wave, a sampler, a drum kit made of nothing), the engine that renders a
// project offline or in real time, the ways in (hum to notes, tap to rhythm,
// MIDI) and the command-line tools a helper checks its work with.
//
// Pure Kotlin on the JVM, no audio device, no network, and no library but
// eu-common (the family's safe write): the JSON reader is its own, so files
// keep their key order and errors name a line.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":eu-common"))
    testImplementation(libs.junit)
}

// FORMAT.md travels inside the jar: the editor lays a copy in every project
// folder, so a helper opened there finds the format beside the files.
tasks.processResources {
    from("FORMAT.md") { into("eustudio") }
}

// The tools without the window:
//   scripts/gb -q :eustudio-core:tool --args="validate <project folder>"
//   scripts/gb -q :eustudio-core:tool --args="describe <project folder>"
//   scripts/gb -q :eustudio-core:tool --args="render <project folder> <out.wav>"
tasks.register<JavaExec>("tool") {
    group = "eustudio"
    description = "validate | describe | render a project folder"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.eumeter.eustudio.ToolKt")
    // paths are given as the person typed them, from where they stood
    workingDir = File(System.getProperty("user.dir"))
}

// One jar holding the tools and what they need, so a helper can check a
// project in a moment without waiting for a build's turn:
//   scripts/gb :eustudio-core:toolJar
//   java -jar eustudio-core/build/libs/eustudio-tool.jar validate <project folder>
tasks.register<Jar>("toolJar") {
    group = "eustudio"
    description = "The command-line tools as one runnable jar"
    archiveFileName.set("eustudio-tool.jar")
    manifest { attributes["Main-Class"] = "com.eumeter.eustudio.ToolKt" }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(sourceSets["main"].output)
    dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) } }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF")
    }
}
