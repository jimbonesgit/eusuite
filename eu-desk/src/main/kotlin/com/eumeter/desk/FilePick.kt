package com.eumeter.desk

import java.io.File
import java.nio.file.Files

/**
 * A FAMILY APP ASKS THE PERSON FOR A FILE, A FOLDER, OR WHERE TO SAVE: the one call for every desktop app
 * (Jim, 2026-12-27: "attach window opened by some apps still brings up nautilus"). Until today each app kept its
 * own copy of "zenity, else kdialog, else Swing" (nine of them) and two used AWT's dialog, so only eumail's
 * Attach… had ever been taught to ask eufiles.
 *
 * FILES TO OPEN OR ATTACH go to eufiles' own chooser (`eufiles --pick`, eufiles-desktop PickMode: a window of its
 * own, the paths back through a file) when BOTH hold, and to the system's chooser otherwise, exactly as before:
 *  - eufiles is installed on this computer, and
 *  - the person turned on "eufiles in GNOME Files' place" in eufiles' Settings (`~/.config/eufiles/system-role.json`),
 *    the one switch that says eufiles answers for files here; eumail's Attach… follows the same one.
 * Never forced: without that switch nothing changes. eufiles' window closed without a choice is "nothing chosen"
 * (the system's chooser is not put up after it); eufiles failing to start falls back to the system's.
 *
 * A FOLDER and WHERE TO SAVE stay with the system's chooser for now (eufiles' chooser picks files only), but
 * through this one call, so the day eufiles can, every app follows at once.
 *
 * Native chrome stays native: the system's chooser is zenity on GNOME, kdialog on KDE, Swing's only where
 * neither exists. All blocking: call off the UI thread.
 */
object FilePick {
    /** "Calendar files", `*.ics`: what the chooser narrows to. With eufiles, files of other names are turned down when pressed. */
    class Filter(val name: String, val patterns: List<String>)

    /** How a command ended and what it said; null when the program is not on this computer. */
    class Ran(val code: Int, val out: String)

    /** The computer as this call meets it; the tests give a made-up one. */
    open class World {
        /** eufiles' launcher when it is installed: the package's own place and nothing else (no variable can name another program to start). */
        open fun eufiles(): String? = "/opt/eufiles/bin/eufiles".takeIf { File(it).canExecute() }
        /** eufiles' own note of the switch "in GNOME Files' place". */
        open fun roleFile(): File = File(XdgPaths.config, "eufiles/system-role.json")
        open fun run(cmd: List<String>): Ran? = try {
            val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).withoutOurLauncher().start()
            val out = p.inputStream.bufferedReader().readText()
            Ran(p.waitFor(), out)
        } catch (_: Exception) { null }
        /** The last resort where there is neither zenity nor kdialog. */
        open fun swing(title: String, start: File, mode: Mode, several: Boolean, suggested: File?): List<File> {
            val ch = javax.swing.JFileChooser(start).apply {
                dialogTitle = title; isMultiSelectionEnabled = several; preferredSize = java.awt.Dimension(820, 540)
                if (mode == Mode.FOLDER) fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                if (suggested != null) selectedFile = suggested
            }
            val ok = (if (mode == Mode.SAVE) ch.showSaveDialog(null) else ch.showOpenDialog(null)) == javax.swing.JFileChooser.APPROVE_OPTION
            val one = ch.selectedFile
            // (zenity and kdialog ask before a file is written over; Swing's chooser does not, so it is asked here)
            if (ok && mode == Mode.SAVE && one != null && one.exists() && javax.swing.JOptionPane.showConfirmDialog(null, "${one.name} is already there. Replace it?", title,
                    javax.swing.JOptionPane.OK_CANCEL_OPTION) != javax.swing.JOptionPane.OK_OPTION) return emptyList()
            return if (!ok) emptyList() else if (several) ch.selectedFiles.toList() else listOfNotNull(one)
        }
    }

    enum class Mode { OPEN, FOLDER, SAVE }

    @Volatile var world: World = World()

    /** eufiles is the chooser here: it is installed and the person put it in GNOME Files' place. */
    fun eufilesChooses(): Boolean = world.eufiles() != null && roleOn(world.roleFile())

    /** `{"on": true}` in eufiles' system-role.json, read without a JSON library (eu-desk carries none). */
    internal fun roleOn(f: File): Boolean = runCatching {
        f.isFile && f.length() < 65_536 && Regex(""""on"\s*:\s*true\b""").containsMatchIn(f.readText())
    }.getOrDefault(false)

    private fun home() = File(System.getProperty("user.home") ?: "/")

    /**
     * Files to open, import or attach: the ones chosen, none when the person closed the chooser.
     * [wants] says it in eufiles' own words ("files to attach"; "a calendar file").
     */
    fun open(title: String, several: Boolean = false, start: File? = null, filter: Filter? = null, wants: String? = null): List<File> {
        val dir = start?.takeIf { it.isDirectory } ?: home()
        if (eufilesChooses()) withEufiles(title, several, dir, filter, wants)?.let { return it }
        val patterns = filter?.patterns.orEmpty()
        val z = listOf("zenity", "--file-selection", "--title=$title", "--filename=${dir.absolutePath}/") +
            (if (several) listOf("--multiple", "--separator=\n") else emptyList()) +
            (if (filter != null && patterns.isNotEmpty()) listOf("--file-filter=${filter.name} | ${patterns.joinToString(" ")}", "--file-filter=All files | *") else emptyList())
        val k = listOf("kdialog", "--getopenfilename", dir.absolutePath) +
            (if (filter != null && patterns.isNotEmpty()) listOf("${patterns.joinToString(" ")}|${filter.name}") else emptyList()) +
            (if (several) listOf("--multiple", "--separate-output") else emptyList()) + listOf("--title", title)
        system(listOf(z, k))?.let { return it }
        return world.swing(title, dir, Mode.OPEN, several, null)
    }

    /** A folder, or null when the person closed the chooser. The system's chooser (see the head of this file). */
    fun folder(title: String, start: File? = null): File? {
        val dir = start?.takeIf { it.isDirectory } ?: home()
        system(listOf(
            listOf("zenity", "--file-selection", "--directory", "--title=$title", "--filename=${dir.absolutePath}/"),
            listOf("kdialog", "--getexistingdirectory", dir.absolutePath, "--title", title),
        ))?.let { return it.firstOrNull() }
        return world.swing(title, dir, Mode.FOLDER, false, null).firstOrNull()
    }

    /** Where to save, [suggested] offered; null when closed. The chooser itself asks before a file is written over. The system's chooser. */
    fun save(title: String, suggested: File, filter: Filter? = null): File? {
        val patterns = filter?.patterns.orEmpty()
        system(listOf(
            listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=$title", "--filename=${suggested.absolutePath}") +
                (if (filter != null && patterns.isNotEmpty()) listOf("--file-filter=${filter.name} | ${patterns.joinToString(" ")}", "--file-filter=All files | *") else emptyList()),
            listOf("kdialog", "--getsavefilename", suggested.absolutePath) +
                (if (filter != null && patterns.isNotEmpty()) listOf("${patterns.joinToString(" ")}|${filter.name}") else emptyList()) + listOf("--title", title),
        ))?.let { return it.firstOrNull() }
        return world.swing(title, suggested.parentFile ?: home(), Mode.SAVE, false, suggested).firstOrNull()
    }

    /** The first of [candidates] that is installed: what was chosen (empty = closed), or null when none is installed. */
    private fun system(candidates: List<List<String>>): List<File>? {
        for (cmd in candidates) {
            val r = world.run(cmd) ?: continue          // not installed: the next one
            val lines = r.out.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (r.code == 0 && lines.isNotEmpty()) return lines.map(::File)
            if (r.code == 1 || r.code == 0) return emptyList()   // closed
            // any other end (a tool that crashed): the next one
        }
        return null
    }

    /** eufiles' chooser: the files chosen, empty when its window was closed, null when it could not be started (the system's then). */
    private fun withEufiles(title: String, several: Boolean, dir: File, filter: Filter?, wants: String?): List<File>? {
        val exe = world.eufiles() ?: return null
        val out = runCatching { Files.createTempFile("eu-pick", ".txt").toFile() }.getOrNull() ?: return null
        try {
            val cmd = listOf(exe, "--pick") + (if (several) listOf("--multiple") else emptyList()) +
                listOf("--title=$title") + (wants?.let { listOf("--wants=$it") } ?: emptyList()) +
                (filter?.patterns?.takeIf { it.isNotEmpty() }?.let { listOf("--accept=${it.joinToString(";")}") } ?: emptyList()) +
                listOf("--out=${out.absolutePath}", dir.absolutePath)
            val r = world.run(cmd) ?: return null
            if (r.code == CANCELLED) return emptyList()
            if (r.code != 0) return null
            val paths = out.readText().split('\u0000').filter { it.startsWith("/") }
            return if (paths.isEmpty()) null else paths.map(::File)
        } finally { out.delete() }
    }

    /** eufiles' chooser closed without a choice (eufiles-desktop PickMode.CANCELLED). */
    const val CANCELLED = 4
}
