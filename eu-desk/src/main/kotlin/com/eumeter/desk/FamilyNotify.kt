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

    /**
     * A LENT APP'S NOTIFICATIONS (docs/SHARED_TABS.md §19; Jim, 2026-12-02: "when eumail or other apps are open only
     * in another app, notifs should either come from the app its open in or be silent"). Set while this app lives only
     * as a tab in another family app (its page lent, no window of its own): [post] then hands the notification to that
     * host, which shows it as its own and, clicked, comes forward with the tab chosen ([click] then runs here).
     * Null: the app has a window of its own; its notifications are its own.
     */
    fun interface Route {
        /** True: the host showed it; false: it did not (shown nowhere); null: the app has a window of its own now after all. */
        fun send(title: String, body: String, urgent: Boolean, tag: String?, click: (() -> Unit)?): Boolean?
        /** The thing [tag] was seen here: the host takes its notification down. */
        fun withdraw(tag: String) {}
    }
    @Volatile var lentTo: Route? = null

    /** The thing [tag] was seen in this app: a host showing its notification takes it down (nothing when not lent). */
    fun withdraw(tag: String) { runCatching { lentTo?.withdraw(tag) } }

    /**
     * Through the host while lent: true = the host showed it; false = lent, but the host did not (it is shown nowhere:
     * the app is not seen as a window of its own that isn't there); null = not lent, the app shows its own.
     * [tag]: the app's name for the thing (the same again replaces it there).
     */
    fun routed(title: String, body: String, urgent: Boolean = false, tag: String? = null, click: (() -> Unit)? = null): Boolean? {
        val r = lentTo ?: return null
        return runCatching { r.send(title, body, urgent, tag, click) }.getOrDefault(false)
    }

    /**
     * One notification from [app]. [urgent]: shown through do-not-disturb (an alarm). While the app is lent ([lentTo])
     * it goes through its host, or nowhere; except an urgent one the host could not show (an alarm must be seen): that
     * one is the app's own, as before.
     */
    fun post(app: String, title: String, body: String, urgent: Boolean = false, click: (() -> Unit)? = null) {
        when (routed(title, body, urgent, null, click)) {
            true -> return
            false -> if (!urgent) return
            null -> Unit
        }
        own(app, title, body, urgent, click)
    }

    /**
     * One notification as [app] itself, never through a host (a host showing a guest's is this). On a connection kept
     * for the run ([NotifyLine]: GNOME keeps it only while its sender is there, and hears the click there); `gdbus` if
     * that fails. The desktop's id, or null.
     */
    fun own(app: String, title: String, body: String, urgent: Boolean = false, click: (() -> Unit)? = null, replaces: Long = 0L): Long? {
        NotifyLine.shared.post(app, title, body, orb, urgent, replaces, click)?.let { return it }
        oneShot(app, title, body, urgent)
        return null
    }

    /** Takes down one notification [own] put up. */
    fun close(id: Long) = NotifyLine.shared.close(id)

    private fun oneShot(app: String, title: String, body: String, urgent: Boolean) {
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
