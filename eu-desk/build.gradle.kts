// eu-desk — what every family app on the desktop would otherwise write for
// itself (docs/INTEGRATION_BUILD.md §3–4):
//
//   - FamilySocket: one Unix socket per running app,
//     $XDG_RUNTIME_DIR/eu/<app>.sock (folder 0700, socket 0600), one JSON
//     line in, one out; doubles as the single-instance lock;
//   - X11: list the open windows and bring one forward (Xlib through JNA);
//   - DragOut: a file, a picture or words dragged out of a window into
//     another program, the one way for every app;
//   - XdgPaths, EumeterDesktop (where eumeter's folder is), Autostart.
//
// Plain Kotlin on the JVM, no Compose. org.json is compileOnly: every
// desktop app already carries it.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":eu-common"))
    compileOnly(libs.org.json)
    implementation(libs.jna)
    // FamilyTray speaks D-Bus (dbus-java, as eumeter's notifications do); compileOnly: only the programs
    // with a tray carry it (euweather, eusync), and they also need jdk.security.auth in their runtime
    compileOnly(libs.dbus.java.core)
    compileOnly(libs.dbus.java.unixsocket)
    testImplementation(libs.dbus.java.core)
    testImplementation(libs.dbus.java.unixsocket)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
