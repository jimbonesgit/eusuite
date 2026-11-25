package com.eumeter.desk

import java.io.File

/**
 * A FAMILY APP'S OWN NOTIFICATION ON THE DESKTOP, and the picture it
 * carries: THE GLOWING ORB (Jim, 2026-11-23: "notif icons for euapps on
 * desktop also use the glowing orb of mobile. That glowing orb is a core
 * eumeter theme object wherever it can be used"). The orb is eu-look's
 * EuOrb, the dot a tile wears while its app has a notification; here it is
 * the same light as a picture (resource eu-orb.png: EuOrb's colours and
 * falloff), since the desktop's notification service takes a file.
 *
 * Every desktop app's notification goes through here or, where an app
 * keeps its own connection to the service (eumeter's helper, eumessages'
 * bus), passes [orb] as the notification's icon. Which program it is from
 * is still said by the app's own name and menu entry (its mark).
 *
 * The system's own notification: native chrome, native do-not-disturb.
 * Straight to the session bus with gdbus (libnotify from a confined shell
 * said "Unknown app", 2026-11-03); notify-send if gdbus isn't there;
 * quietly nothing otherwise.
 */
object FamilyNotify {
    @Volatile private var orbPath: String? = null

    /**
     * The orb as a file the notification service can read: written once a
     * run into the family's runtime folder. "" if it cannot be written (the
     * notification then shows the app's own icon alone).
     */
    val orb: String get() = orbPath ?: synchronized(this) {
        orbPath ?: runCatching {
            val f = File(XdgPaths.familyRuntime(), "orb.png")
            val bytes = FamilyNotify::class.java.getResourceAsStream("/eu-orb.png")!!.use { it.readBytes() }
            if (!f.exists() || f.length() != bytes.size.toLong()) f.writeBytes(bytes)
            f.absolutePath
        }.getOrDefault("").also { orbPath = it }
    }

    /** A string as gdbus reads it (GVariant text), whatever is in it. */
    fun gv(s: String): String = "'" + s.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n") + "'"

    /** The call that raises one notification named for [app], carrying the orb. */
    fun command(app: String, title: String, body: String, urgent: Boolean = false, icon: String = orb): List<String> = listOf(
        "gdbus", "call", "--session", "--dest", "org.freedesktop.Notifications",
        "--object-path", "/org/freedesktop/Notifications", "--method", "org.freedesktop.Notifications.Notify",
        gv(app), "0", gv(icon), gv(title), gv(body), "[]",
        "{'desktop-entry': <${gv(app)}>" + (if (urgent) ", 'urgency': <byte 2>" else "") + "}", "int32 -1",
    )

    /** One notification from [app]. [urgent]: shown through do-not-disturb (an alarm). */
    fun post(app: String, title: String, body: String, urgent: Boolean = false) {
        val ok = runCatching {
            ProcessBuilder(command(app, title, body, urgent))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
                .start().waitFor() == 0
        }.getOrDefault(false)
        if (ok) return
        runCatching {
            ProcessBuilder(listOfNotNull(
                "notify-send", "--app-name=$app", "--hint=string:desktop-entry:$app",
                orb.takeIf { it.isNotBlank() }?.let { "--icon=$it" },
                if (urgent) "--urgency=critical" else null, title, body,
            )).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }
    }
}
