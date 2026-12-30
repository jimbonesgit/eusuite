package com.eumeter.common

import java.io.File

/**
 * STARTING AGAIN WITH NOTHING, ON EVERY DEVICE (Jim, 2026-12-30: "im perfectly ok with starting blank on these 2 apps";
 * eubooks and eureferences). In a carry folder nothing is ever deleted by being missing, and lines and rows of what was
 * removed stay for good: emptied by hand it is full again at the next sync, and a book once taken off stays off. So
 * nothing is emptied and hoped for. A START is written, a file whose name is its time (`fresh/1798625730000-k3f9`), and
 * all that is said after it stands in folders of its own (`notes/<start>/…`, `files/<start>/…`). The newest start counts:
 *
 *  - a device that carried before that start sets what it holds aside and is empty, whenever it comes back;
 *  - nothing said before it is read any more, so neither a book nor a removal of then has a say;
 *  - an app from before 2026-12-30 looks into no folder inside those folders: it goes on by itself with what it had, and
 *    sees nothing of the new until it is updated. Neither loses anything to the other.
 *
 * What was carried before is emptied too: books' pieces at once, lines once every device that wrote them has started
 * again (`fresh/<start>.<device>`), so an app not updated yet does not lose what others had told it.
 */
object FreshStart {
    const val DIR = "fresh"
    private val NAME = Regex("[0-9]{13}-[0-9a-z]{4}")

    /** The newest start among the carried [paths]; empty: there was none. */
    fun newest(paths: Iterable<String>): String = paths.filter { it.startsWith("$DIR/") }.map { it.substring(DIR.length + 1) }.filter(NAME::matches).maxOrNull().orEmpty()
    fun newest(carry: File): String = newest(File(carry, DIR).list().orEmpty().map { "$DIR/$it" })
    /** When [start] was made, by the clock of the device it was made on. */
    fun at(start: String): Long = start.substringBefore('-').toLongOrNull() ?: 0

    /** The name of a new start: later than every one there is, whatever the clock says. */
    fun name(carry: File, own: String, now: Long = System.currentTimeMillis()): String =
        "%013d-".format(java.util.Locale.ROOT, maxOf(now, maxOf(at(newest(carry)), at(own)) + 1)) + (1..4).map { "23456789abcdefghijkmnpqrstuvwxyz".random() }.joinToString("")

    /** The folder what is said since [start] stands in: `notes/<start>`; `notes` itself while there was none. */
    fun inside(kind: String, start: String): String = if (start.isEmpty()) kind else "$kind/$start"

    /** This device is at [start], and wrote as [devices] before it. */
    fun enter(carry: File, start: String, devices: Collection<String> = emptyList()) {
        if (start.isEmpty()) return
        val dir = File(carry, DIR); dir.mkdirs()
        for (n in listOf(start) + devices.filter { CarryNames.word(it) != null }.map { "$start.$it" }) File(dir, n).let { if (!it.isFile) SafeFile.writeText(it, "Started again with nothing.\n") }
    }

    /** What stands under [kind] and was said before [start]. */
    private fun before(carry: File, kind: String, start: String): List<File> { val now = File(carry, "$kind/$start")
        return File(carry, kind).walkTopDown().onEnter { it != now }.filter { it.isFile && CarryNames.carried(it.name) }.toList() }

    /** Empties what was carried before [start]: lines ([lines]: their folders) once all who wrote them started again, pieces of files at once. */
    fun tidy(carry: File, start: String, lines: List<String>, pieces: List<String> = emptyList()) {
        if (start.isEmpty()) return
        val old = lines.flatMap { before(carry, it, start) }.filter { it.length() > 0 }
        if (old.isNotEmpty()) { val moved = File(carry, DIR).list().orEmpty().filter { it.startsWith("$start.") }.map { it.substring(start.length + 1) }.toSet()
            if (old.all { it.name.substringBefore('.') in moved }) old.forEach { it.writeText("") } }
        for (f in pieces.flatMap { before(carry, it, start) }) if (f.length() > 0) f.writeText("")
    }

    /** Is [path] a piece of a file that was carried before [start]? */
    fun oldPiece(path: String, kind: String, start: String): Boolean = start.isNotEmpty() && path.startsWith("$kind/") && !path.startsWith("$kind/$start/") && CarryLent.piece(path) != null

    // ── setting aside ──

    /** A folder of today's date in [parent] that is not there yet, made when something is put into it. */
    fun aside(parent: File, day: java.time.LocalDate = java.time.LocalDate.now()): File = generateSequence(1) { it + 1 }.map { File(parent, "$ASIDE $day" + if (it == 1) "" else " ($it)") }.first { !it.exists() }
    const val ASIDE = "Set aside"
    /** Those there are in [parent], the oldest first. */
    fun asides(parent: File): List<File> = parent.listFiles { f -> f.isDirectory && f.name.startsWith("$ASIDE ") }.orEmpty().sortedBy { it.name }

    /** Moves [from], a file or a folder, into [dir]. On another disk it is copied whole first, and only then taken away. Throws where it cannot. */
    fun move(from: File, dir: File) {
        if (!from.exists()) return
        dir.mkdirs(); var to = File(dir, from.name)
        if (from.isDirectory && to.isDirectory) { from.listFiles().orEmpty().forEach { move(it, to) }; from.delete(); return }
        // (one of that name: left by a move that was stopped on its way to another disk, and begun again)
        if (to.exists() && from.isFile && to.length() == from.length() && to.readBytes().contentEquals(from.readBytes())) { from.delete(); return }
        if (to.exists()) to = generateSequence(2) { it + 1 }.map { File(dir, "${from.nameWithoutExtension} ($it)" + from.extension.let { e -> if (e.isEmpty()) "" else ".$e" }) }.first { !it.exists() }
        if (from.renameTo(to)) return
        val part = File(dir, ".${to.name}.part"); part.deleteRecursively()
        if (!from.copyRecursively(part) || !part.renameTo(to)) { part.deleteRecursively(); throw java.io.IOException("${from.path} could not be moved to ${to.path}") }
        from.deleteRecursively()
    }
}
