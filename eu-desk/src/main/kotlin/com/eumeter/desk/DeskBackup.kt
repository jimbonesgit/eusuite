package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.EuRestoreStage
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/**
 * AN APP'S BACKUP, HANDED TO EUSAFE ON THE DESKTOP (docs/EUSAFE_PROTECT.md),
 * over the family socket. A socket line carries at most 64 KB, so the data
 * itself never goes through it: eusafe makes a private work folder
 * (`~/.cache/eusafe/work/<random>`, 0700), and asks
 *
 *     {"op":"backup","dir":"<that folder>"}
 *
 * The app writes its export there as `backup.tar` (temp name first, renamed
 * when whole) through a small buffer, and answers `{ok, file, bytes}`.
 * eusafe streams the file into its sealed pieces and deletes it. Restoring:
 * `{"op":"restore","file":"<a tar in such a folder>"}` → `{ok, said}`.
 *
 * Both ops are answered only for a folder under eusafe's work folder, so
 * the socket can't be used to make an app write elsewhere or read an
 * arbitrary file. An app offers them by listing [BACKUP] / [RESTORE] in its
 * socket's offers and passing the requests to [answerBackup] / [answerRestore].
 */
object DeskBackup {
    const val BACKUP = "backup"
    const val RESTORE = "restore"
    const val FILE = "backup.tar"

    /** eusafe's work folder, the only place the ops accept. */
    fun workRoot(): File = File(System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.cache"), "eusafe/work")

    private fun inside(f: File, root: File = workRoot()): Boolean =
        f.canonicalPath.startsWith(root.canonicalPath + File.separator)

    // ---- the app's side ----------------------------------------------------------

    fun answerBackup(req: JSONObject, root: File = workRoot(), write: (OutputStream) -> Unit): JSONObject {
        val dir = File(req.optString("dir"))
        if (req.optString("dir").isEmpty() || !dir.isDirectory || !inside(dir, root)) return FamilySocket.err("not-allowed")
        val tmp = File(dir, ".$FILE.part"); val out = File(dir, FILE)
        return try {
            tmp.outputStream().buffered(64 * 1024).use { write(it); it.flush() }
            if (!tmp.renameTo(out)) throw IOException("couldn't finish the backup file")
            FamilySocket.ok().put("file", out.path).put("bytes", out.length())
        } catch (e: Exception) {
            tmp.delete(); out.delete()
            FamilySocket.err("failed").put("why", e.message ?: e.javaClass.simpleName)
        }
    }

    fun answerRestore(req: JSONObject, root: File = workRoot(), read: (InputStream) -> String): JSONObject {
        val f = File(req.optString("file"))
        if (req.optString("file").isEmpty() || !f.isFile || !inside(f, root)) return FamilySocket.err("not-allowed")
        return try { FamilySocket.ok().put("said", f.inputStream().buffered(64 * 1024).use(read)) }
        catch (e: Exception) { FamilySocket.err("failed").put("why", e.message ?: e.javaClass.simpleName) }
    }

    /** Where an app's settings travel in its backup tar (its `~/.config/<app>` folder), beside [DATA]. */
    const val SETTINGS = "settings"
    const val DATA = "data"

    /**
     * App-data restore on the desktop: unpacked beside [home]; put in place at
     * the next start ([applyPending]). An app whose backup also carries its
     * settings folder under "settings/" names it as [settings].
     */
    fun stage(home: File, input: InputStream, appWord: String, settings: File? = null): String {
        val n = EuRestoreStage.stage(File(home.path + ".restore"), if (settings != null) setOf(DATA, SETTINGS) else setOf(DATA), input)
        return "$n files ready. $appWord uses them the next time it starts; what it has now is set aside, not deleted."
    }

    /** Call first thing at start, before [home] (or [settings]) is opened. The replaced data goes to `<home>.restore/before-<time>/`. */
    fun applyPending(home: File, settings: File? = null): File? = runCatching {
        EuRestoreStage.applyPending(File(home.path + ".restore"), if (settings != null) mapOf(DATA to home, SETTINGS to settings) else mapOf(DATA to home))
    }.getOrNull()

    // ---- eusafe's side -----------------------------------------------------------

    fun newWorkDir(root: File = workRoot()): File {
        root.mkdirs()
        runCatching { Files.setPosixFilePermissions(root.toPath(), PosixFilePermissions.fromString("rwx------")) }
        return Files.createTempDirectory(root.toPath(), "w").toFile().also {
            runCatching { Files.setPosixFilePermissions(it.toPath(), PosixFilePermissions.fromString("rwx------")) }
        }
    }

    /**
     * Asks [app] (running) for its backup. The stream deletes the file and
     * its folder when closed. Null with [why] set when it can't be had.
     */
    class Fetched(val stream: InputStream?, val why: String?)

    fun fetch(app: EuApps.App, timeoutMs: Long = 30 * 60_000L, root: File = workRoot(),
              ask: (JSONObject, Long) -> JSONObject? = { r, t -> FamilySocket.ask(app, r, t) }): Fetched {
        val dir = newWorkDir(root)
        val a = ask(JSONObject().put("op", BACKUP).put("dir", dir.path), timeoutMs)
        val file = a?.optString("file")?.takeIf { a.optBoolean("ok") }?.let(::File)
        if (file == null || !file.isFile || !inside(file, root)) {
            dir.deleteRecursively()
            return Fetched(null, when {
                a == null -> "${app.name} wasn't running"
                else -> a.optString("why").ifEmpty { a.optString("error") }.ifEmpty { "it said no" }
            })
        }
        val input = FileInputStream(file)
        return Fetched(object : java.io.FilterInputStream(input) {
            override fun close() { runCatching { super.close() }; dir.deleteRecursively() }
        }, null)
    }

    /** Hands [app] a backup: [write] fills a work file, the app restores from it. Returns the app's sentence, or throws why not. */
    fun restore(app: EuApps.App, write: (OutputStream) -> Unit, timeoutMs: Long = 30 * 60_000L, root: File = workRoot(),
                ask: (JSONObject, Long) -> JSONObject? = { r, t -> FamilySocket.ask(app, r, t) }): String {
        val dir = newWorkDir(root)
        try {
            val f = File(dir, FILE)
            f.outputStream().buffered(64 * 1024).use { write(it) }
            val a = ask(JSONObject().put("op", RESTORE).put("file", f.path), timeoutMs) ?: throw IOException("${app.name} isn't running; start it and try again")
            if (!a.optBoolean("ok")) throw IOException(a.optString("why").ifEmpty { a.optString("error") })
            return a.optString("said")
        } finally { dir.deleteRecursively() }
    }
}
