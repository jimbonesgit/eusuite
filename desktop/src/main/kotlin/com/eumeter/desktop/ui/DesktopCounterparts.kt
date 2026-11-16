package com.eumeter.desktop.ui

import com.eumeter.ui.widget.WidgetKind
import java.io.File
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * COUNTERPARTS (Jim, 2026-10-26: "some widgets have obvious counterparts,
 * like settings and camera and browser"). What this computer plainly has
 * for a phone basic, found once per kind by looking down the PATH.
 *
 * Three are OBVIOUS and open at once: the browser, Settings, the camera.
 * The rest (mail, files, pictures, music, calculator, calendar, contacts,
 * maps) are only a guess — "native apps for the ones I didn't specify as
 * obvious are probably not what I want, a lot of those probably want to
 * go to browser" — so the first click ASKS: use this one, or change it to
 * something else. Saying yes writes the counterpart's [target] into the
 * widget's own link, after which it is simply linked. A link set in the
 * widget's settings always wins over these. The clock has none: a tap on
 * it does nothing — eumeter is the alarm app.
 */
object DesktopCounterparts {
    /** [target] is what DesktopWidgetHost.launch runs: a command, a folder, or an address. */
    class Counterpart(val label: String, val target: String, val obvious: Boolean = false) {
        fun launch(onProblem: (String) -> Unit) = DesktopWidgetHost.launch(target, onProblem)
    }

    private val cache = ConcurrentHashMap<WidgetKind, Optional<Counterpart>>()

    fun of(kind: WidgetKind): Counterpart? =
        cache.getOrPut(kind) { Optional.ofNullable(runCatching { find(kind) }.getOrNull()) }.orElse(null)

    private val os = System.getProperty("os.name", "").lowercase()
    private val linux get() = os.contains("linux") || os.contains("bsd")
    private val mac get() = os.contains("mac")
    private val windows get() = os.contains("win")
    private val home get() = System.getProperty("user.home")

    internal fun onPath(cmd: String): Boolean {
        val path = System.getenv("PATH") ?: return false
        val names = if (windows) listOf("$cmd.exe", cmd) else listOf(cmd)
        return path.split(File.pathSeparator).any { dir -> names.any { File(dir, it).canExecute() } }
    }

    /** The first of [cmds] on the PATH, as a counterpart that runs it. */
    private fun program(obvious: Boolean, vararg cmds: String): Counterpart? =
        cmds.firstOrNull(::onPath)?.let { c -> Counterpart(c, c, obvious) }

    private fun folder(label: String, path: File): Counterpart? =
        if (path.isDirectory) Counterpart(label, path.path) else null

    private fun macApp(name: String, obvious: Boolean = false) = Counterpart(name, "open -a \"$name\"", obvious)
    private fun winStart(label: String, target: String, obvious: Boolean = false) = Counterpart(label, target, obvious)

    /** A settings page: GNOME's panel on Linux, ms-settings on Windows. */
    private fun settingsPage(label: String, gnomePanel: String, msSettings: String): Counterpart? = when {
        linux -> if (onPath("gnome-control-center")) Counterpart(label, "gnome-control-center $gnomePanel", obvious = true) else null
        windows -> winStart(label, msSettings, obvious = true)
        else -> null
    }

    /** THE BROWSER, with no page: on Linux the program the desktop names as
     *  its default (xdg-settings → the menu entry's own command), or the
     *  first browser on the PATH — "about:blank" through the desktop's URI
     *  opener failed quietly under GNOME, since no program claims the
     *  "about" scheme (Jim, 2026-10-27: "some desktop buttons doing
     *  nothing, like browser"). Elsewhere the desktop opens a blank page. */
    private fun browser(): Counterpart? {
        if (linux) {
            val byDefault = runCatching {
                val p = ProcessBuilder("xdg-settings", "get", "default-web-browser").redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText().trim()
                if (p.waitFor() == 0 && out.endsWith(".desktop")) out.removeSuffix(".desktop") else null
            }.getOrNull()?.let { id -> DesktopApps.list().firstOrNull { it.id == id } }
            if (byDefault != null) return Counterpart(byDefault.name, byDefault.exec, obvious = true)
            System.getenv("BROWSER")?.takeIf { it.isNotBlank() && onPath(it.substringBefore(' ')) }
                ?.let { return Counterpart("the browser", it, obvious = true) }
            return program(true, "firefox", "chromium", "chromium-browser", "google-chrome", "brave-browser", "epiphany",
                "konqueror", "vivaldi", "opera", "x-www-browser", "sensible-browser")
        }
        val ok = java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)
        return if (ok) Counterpart("the browser", "about:blank", obvious = true) else null
    }

    private fun mail(): Counterpart? {
        val ok = (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) || onPath("xdg-open")
        return if (ok) Counterpart("your mail program", "mailto:") else null
    }

    private fun find(kind: WidgetKind): Counterpart? = when (kind) {
        WidgetKind.BROWSER -> browser()
        // THE POWER BUTTON: lock the session, the desktop's own way.
        WidgetKind.SCREEN_OFF -> when {
            linux -> program(true, "loginctl")?.let { Counterpart("the session lock", "loginctl lock-session", obvious = true) }
                ?: program(true, "xdg-screensaver")?.let { Counterpart("the screen saver", "xdg-screensaver lock", obvious = true) }
                ?: program(true, "gnome-screensaver-command")?.let { Counterpart("the screen lock", "gnome-screensaver-command --lock", obvious = true) }
                ?: program(true, "xdg-screensaver", "loginctl")
            mac -> Counterpart("the lock screen", "pmset displaysleepnow", obvious = true)
            windows -> Counterpart("the lock screen", "rundll32.exe user32.dll,LockWorkStation", obvious = true)
            else -> null
        }
        // MORE POWER (Jim, 2026-10-28). Sleep is obvious; the menu, a
        // restart and a shutdown are the desktop's own dialog where it has
        // one (asked about on first use), else the bare command — which
        // DesktopWidgetHost confirms before every run.
        WidgetKind.SLEEP -> when {
            linux -> program(true, "systemctl")?.let { Counterpart("sleep", "systemctl suspend", obvious = true) }
            mac -> Counterpart("sleep", "pmset sleepnow", obvious = true)
            windows -> Counterpart("sleep", "rundll32.exe powrprof.dll,SetSuspendState 0,1,0", obvious = true)
            else -> null
        }
        WidgetKind.POWER -> when {
            linux -> program(false, "gnome-session-quit")?.let { Counterpart("the power menu", "gnome-session-quit --power-off") }
                ?: program(false, "cinnamon-session-quit")?.let { Counterpart("the power menu", "cinnamon-session-quit --power-off") }
                ?: program(false, "xfce4-session-logout")?.let { Counterpart("the logout menu", "xfce4-session-logout") }
                ?: program(false, "mate-session-save")?.let { Counterpart("the shutdown menu", "mate-session-save --shutdown-dialog") }
            else -> null
        }
        WidgetKind.RESTART -> when {
            linux -> program(false, "gnome-session-quit")?.let { Counterpart("the restart menu", "gnome-session-quit --reboot") }
                ?: program(false, "systemctl")?.let { Counterpart("a restart", "systemctl reboot") }
            mac -> Counterpart("a restart", "osascript -e 'tell application \"System Events\" to restart'")
            windows -> Counterpart("a restart", "shutdown /r /t 0")
            else -> null
        }
        WidgetKind.SHUTDOWN -> when {
            linux -> program(false, "gnome-session-quit")?.let { Counterpart("the shutdown menu", "gnome-session-quit --power-off") }
                ?: program(false, "systemctl")?.let { Counterpart("a shutdown", "systemctl poweroff") }
            mac -> Counterpart("a shutdown", "osascript -e 'tell application \"System Events\" to shut down'")
            windows -> Counterpart("a shutdown", "shutdown /s /t 0")
            else -> null
        }
        WidgetKind.SETTINGS -> when {
            linux -> program(true, "gnome-control-center", "systemsettings", "systemsettings5", "xfce4-settings-manager",
                "cinnamon-settings", "mate-control-center", "lxqt-config", "unity-control-center", "budgie-control-center")
            mac -> Counterpart("System Settings", "open x-apple.systempreferences:", obvious = true)
            windows -> winStart("Settings", "ms-settings:", obvious = true)
            else -> null
        }
        // THE SHADE'S TILES: the computer's own settings page for each.
        WidgetKind.WIFI -> settingsPage("Wi-Fi settings", "wifi", "ms-settings:network-wifi")
        WidgetKind.BLUETOOTH -> settingsPage("Bluetooth settings", "bluetooth", "ms-settings:bluetooth")
        WidgetKind.MOBILE_DATA -> settingsPage("network settings", "network", "ms-settings:network-status")
        WidgetKind.AIRPLANE -> settingsPage("network settings", "network", "ms-settings:network-airplanemode")
        WidgetKind.LOCATION -> settingsPage("location settings", "location", "ms-settings:privacy-location")
        WidgetKind.HOTSPOT -> settingsPage("hotspot settings", "wifi", "ms-settings:network-mobilehotspot")
        WidgetKind.DND -> settingsPage("notification settings", "notifications", "ms-settings:quiethours")
        WidgetKind.SOUND -> settingsPage("sound settings", "sound", "ms-settings:sound")
        WidgetKind.DISPLAY -> settingsPage("display settings", "display", "ms-settings:display")
        WidgetKind.BATTERY -> settingsPage("power settings", "power", "ms-settings:batterysaver")
        WidgetKind.NFC -> null
        WidgetKind.FILE -> null
        WidgetKind.CAMERA -> when {
            linux -> program(true, "cheese", "kamoso", "guvcview", "snapshot", "webcamoid")
            mac -> macApp("Photo Booth", obvious = true)
            windows -> winStart("Camera", "microsoft.windows.camera:", obvious = true)
            else -> null
        }
        // A code reader on a computer: a webcam scanner where one is
        // installed; Windows's Camera app reads codes itself. Faded until
        // linked otherwise, like any basic with nothing to open.
        WidgetKind.QR_SCANNER -> when {
            linux -> program(false, "cobang", "qtqr", "zbarcam")
            windows -> winStart("Camera", "microsoft.windows.camera:")
            else -> null
        }
        WidgetKind.EMAIL -> mail()
        WidgetKind.FILES -> folder("your home folder", File(home))
        WidgetKind.GALLERY -> folder("your Pictures folder", File(home, "Pictures"))
        WidgetKind.MUSIC -> when {
            linux -> program(false, "rhythmbox", "lollypop", "elisa", "strawberry", "clementine", "amarok", "spotify")
            mac -> macApp("Music")
            windows -> winStart("Media Player", "mswindowsmusic:")
            else -> null
        } ?: folder("your Music folder", File(home, "Music"))
        WidgetKind.CALCULATOR -> when {
            linux -> program(false, "gnome-calculator", "kcalc", "qalculate-gtk", "galculator", "mate-calc", "xcalc")
            mac -> macApp("Calculator")
            windows -> program(false, "calc")
            else -> null
        }
        WidgetKind.CALENDAR -> when {
            linux -> program(false, "gnome-calendar", "korganizer", "merkuro-calendar", "kalendar", "orage")
            mac -> macApp("Calendar")
            windows -> winStart("Calendar", "outlookcal:")
            else -> null
        }
        WidgetKind.CONTACTS -> when {
            linux -> program(false, "gnome-contacts", "kaddressbook", "merkuro-contact")
            mac -> macApp("Contacts")
            windows -> winStart("People", "ms-people:")
            else -> null
        }
        WidgetKind.MAPS -> when {
            linux -> program(false, "gnome-maps", "marble")
            mac -> macApp("Maps")
            windows -> winStart("Maps", "bingmaps:")
            else -> null
        }
        else -> null
    }
}
