package com.eumeter.eusync.desktop.nearby

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.LinkHome
import com.eumeter.desk.FamilyNotify
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import org.json.JSONObject
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.util.concurrent.TimeUnit

/** eusync's one [NearbyDesk] on this computer, with the real world behind it. */
object Nearby {
    /** The window comes forward (set by Main: its show requests). */
    @Volatile var showWindow: () -> Unit = {}

    fun dataDir(): File = File(
        System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share"),
        "eusync/link",
    )

    val desk: NearbyDesk by lazy {
        val dir = dataDir()
        val home = LinkHome(dir)
        NearbyDesk(
            home,
            myName = {
                com.eumeter.eusync.desktop.DeskPrefs.userDeviceName?.takeIf { it.isNotBlank() }
                    ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull() ?: "Computer"
            },
            ports = RealPorts,
            wireFor = { addr -> HelperWire(dir, addr) { home.phoneAudio } },
        )
    }

    /** Where files from the phone land: the person's Downloads folder › From phone. */
    fun downloads(): File {
        val dir = runCatching {
            val p = ProcessBuilder("xdg-user-dir", "DOWNLOAD").redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(3, TimeUnit.SECONDS)
            out.takeIf { it.isNotBlank() && it != System.getProperty("user.home") }
        }.getOrNull() ?: (System.getProperty("user.home") + "/Downloads")
        return File(dir, "From phone")
    }

    private fun run(vararg cmd: String) {
        runCatching {
            ProcessBuilder(*cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }
    }

    object RealPorts : NearbyPorts {
        override fun setClipboard(text: String) {
            runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
        }

        override fun clipboard(): String? = runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
        }.getOrNull()

        override fun open(url: String) {
            // asked once more at the last step before a program is started: only a web address or a family link
            val u = com.eumeter.common.LinkFrames.openTarget(url) ?: return
            // a family link goes to its app's open window (FamilyOpen); anything else to the person's own handler
            EuLink.parse(u)?.let { if (FamilyOpen.open(it)) return }
            run("xdg-open", u)
        }

        override fun notify(title: String, body: String, click: (() -> Unit)?) { runCatching { FamilyNotify.post("eusync", title, body, click = click) } }
        override fun landing(): File = downloads()
        override fun toEumessages(req: JSONObject): JSONObject? = FamilySocket.ask(EuApps.EUMESSAGES, req, 3_000)
        override fun showWindow() { Nearby.showWindow() }
        override fun openFolder(dir: File) { run("xdg-open", dir.path) }
    }

    /**
     * `eusync --send-clipboard` / `eusync --send-file <paths>` (the desktop
     * entry's action, a keyboard shortcut the person binds to it): handed to
     * the running eusync over its family socket. Returns the exit code, or
     * null when [args] ask neither.
     */
    fun cli(args: Array<String>): Int? {
        val req = when {
            "--send-clipboard" in args -> JSONObject().put("op", com.eumeter.common.LinkFamily.CLIPBOARD)
            "--send-file" in args -> {
                val paths = args.dropWhile { it != "--send-file" }.drop(1).filter { !it.startsWith("--") }
                    .map { a -> if (a.startsWith("file://")) runCatching { File(java.net.URI(a)).path }.getOrDefault(a) else a }
                    .map { File(it).absolutePath }
                JSONObject().put("op", com.eumeter.common.LinkFamily.FILE).put("paths", org.json.JSONArray(paths))
            }
            else -> return null
        }
        val r = FamilySocket.ask(EuApps.EUSYNC, req, 30_000)
        val why = when {
            r == null -> "eusync isn't running, so nothing was sent."
            r.optBoolean("ok") -> null
            else -> r.optString("why").ifBlank { "It could not be sent." }
        }
        if (why != null) {
            System.err.println(why)
            runCatching { FamilyNotify.post("eusync", "Not sent to the phone", why) }
            return 1
        }
        r?.optString("note")?.takeIf { it.isNotBlank() }?.let { println(it) }
        return 0
    }
}
