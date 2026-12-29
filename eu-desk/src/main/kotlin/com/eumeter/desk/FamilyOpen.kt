package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * OPENING A THING IN A FAMILY APP ON THE DESKTOP, the one way (FAM-9; Jim,
 * 2026-11-23: "Don't like anything ever really opening a new window, we
 * don't like new windows always prefer new tab").
 *
 * A link or a file always goes to the app's window that is already open: as
 * a new tab where the app has tabs, otherwise that window switches to it and
 * comes forward. Only when the app is not running does it start, with the
 * thing open. eufiles' second launch (FIL-5) was the model.
 *
 * Two sides:
 *  - the ASKER ([open]): over the app's family socket when it runs, else its
 *    program is started with `--link=<link>`;
 *  - the APP, started a second time with arguments (another app, the
 *    desktop's `%U` / `%F`, a link clicked elsewhere): [handOver] gives the
 *    running copy what was asked, as `open {link}` or `open {path, paths}`,
 *    or `show` when nothing was, and the second copy leaves.
 *
 * Arguments read the same in every app ([linkArg], [pathArgs]): `--link=eu://…`,
 * a bare `eu://…` (how the desktop hands a link to a scheme handler), plain
 * paths and `file://` URIs.
 */
object FamilyOpen {
    /** The family link a launch names: `--link=eu://…` or a bare `eu://…`. */
    fun linkArg(args: Array<String>): String? =
        args.firstOrNull { it.startsWith("--link=") }?.removePrefix("--link=")?.takeIf { it.isNotBlank() }
            ?: args.firstOrNull { EuLink.looksLike(it) }

    /** The files and folders a launch names, as plain paths (`file://` URIs decoded; options and links left out). */
    fun pathArgs(args: Array<String>): List<String> = args.filter { !it.startsWith("-") && !EuLink.looksLike(it) && it.isNotBlank() }
        .map { a -> if (a.startsWith("file://")) runCatching { File(java.net.URI(a)).path }.getOrDefault(a.removePrefix("file://")) else a }
        // absolute: the running copy stands in another folder than this launch did
        .map { File(it).absolutePath }

    /**
     * What a second launch asks the running copy: `open {link}`, else
     * `open {path, paths}` (the first path, and all of them), else `show`.
     */
    fun request(args: Array<String>): JSONObject {
        linkArg(args)?.let { return JSONObject().put("op", "open").put("link", it) }
        val paths = pathArgs(args)
        if (paths.isNotEmpty()) return JSONObject().put("op", "open").put("path", paths.first()).put("paths", JSONArray(paths))
        return JSONObject().put("op", "show")
    }

    /**
     * A second launch of [app]: hands what [args] ask to the running copy.
     * True when it took it (this copy should leave); false when nobody
     * answered, or it didn't know the ask, after a plain `show` was tried.
     */
    fun handOver(app: String, args: Array<String>, timeoutMs: Long = 4_000): Boolean {
        val req = request(args)
        if (FamilySocket.ask(XdgPaths.socket(app), req, timeoutMs) != null) {
            // it said yes and shows nothing: it has quit, and this start is made again in its place, once
            if (req.optString("op") == "show" && System.getenv(AGAIN) == null && !FamilyQuit.showed(app)) startAgain(args)
            return true
        }
        // an older copy that doesn't know "open" still comes forward
        return req.optString("op") != "show" && FamilySocket.ask(XdgPaths.socket(app), JSONObject().put("op", "show"), timeoutMs) != null
    }

    private const val AGAIN = "EU_STARTED_AGAIN"
    private fun startAgain(args: Array<String>) {
        val me = ProcessHandle.current().info().command().orElse(null) ?: return
        runCatching {
            ProcessBuilder(listOf(me) + args).apply { environment()[AGAIN] = "1" }.withoutOurLauncher()
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }
    }

    /**
     * WHERE A FAMILY PROGRAM IS on this computer, or null: the one place that knows (Jim, 2026-12-25: "seems like the
     * family connection might have a bug in those detections"; the layer apps euinstaller puts on, and euoffice, were
     * found by nobody). Ours of the package builds are in /opt; eubrowser, eumail and eutube are set up in the person's
     * own folder, and until then, or when only the package is there, start from /usr/share/eusuite; euoffice's command
     * is /usr/bin/euoffice, its program coda-qt. [root] and [home]: a test's own.
     */
    fun program(name: String, root: File = File("/"), home: File = File(System.getProperty("user.home"))): File? {
        if (!Regex("[a-z]+").matches(name)) return null
        return listOf(
            File(root, "opt/$name/bin/$name"),
            File(home, ".local/bin/$name"),
            File(root, "usr/share/eusuite/$name/start"),
            File(root, "usr/bin/$name"),
            File(root, "opt/$name/bin/coda-qt"),
        ).firstOrNull { it.isFile && it.canExecute() }
    }

    /**
     * Opens [link] in its app: the running one takes it (a new tab, or its
     * window switches to it) and comes forward; a closed one is started with
     * it. False when the app is neither running nor installed here. Blocking
     * (a socket ask): call it off the UI thread.
     */
    fun open(link: EuLink, timeoutMs: Long = FamilySocket.DEFAULT_TIMEOUT_MS): Boolean {
        val app = link.target?.takeIf { it.door } ?: return false   // (an app without a door takes no link)
        if (FamilySocket.ask(app, JSONObject().put("op", "open").put("link", link.format()), timeoutMs) != null) return true
        val bin = app.desktopProgram?.let(::program) ?: return false
        return runCatching {
            ProcessBuilder(bin.absolutePath, "--link=" + link.format()).withoutOurLauncher()
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            true
        }.getOrDefault(false)
    }

    /**
     * [app] itself, as an app tile opens it: the running copy comes forward (`show`), else its
     * program is started. False when it is neither running nor installed here. Blocking.
     */
    fun show(app: EuApps.App, timeoutMs: Long = FamilySocket.DEFAULT_TIMEOUT_MS): Boolean {
        if (FamilySocket.ask(app, JSONObject().put("op", "show"), timeoutMs) != null) return true
        val bin = program(app.desktopProgram ?: app.name) ?: return false
        return runCatching {
            ProcessBuilder(bin.absolutePath).withoutOurLauncher()
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            true
        }.getOrDefault(false)
    }

    /** [open] on its own thread; [failed] is told (on that thread) when it couldn't. */
    fun openAsync(link: EuLink, failed: () -> Unit = {}) {
        Thread({ if (!open(link)) failed() }, "eu-open-${link.app}").apply { isDaemon = true }.start()
    }

    /**
     * THE DESKTOP'S `eu://` HANDLER: a launch of [self] that names another
     * app's link hands it on ([open]) and should leave. True when it did
     * (or tried: the link was not this app's).
     */
    fun dispatch(self: EuApps.App, args: Array<String>): Boolean {
        val link = EuLink.parse(linkArg(args) ?: return false) ?: return false
        if (link.app == self.name) return false
        open(link)
        return true
    }
}

/**
 * One packaged family program started by another. The packager's launcher leaves two words in its program's
 * environment, and a second packaged program that inherits them takes itself for the first and never starts
 * (seen 2026-12-29: euview asked eufiles for a file and got the system's chooser). They are left out here.
 */
fun ProcessBuilder.withoutOurLauncher(): ProcessBuilder = apply { environment().keys.removeAll(setOf("_JPACKAGE_LAUNCHER", "LD_LIBRARY_PATH")) }
