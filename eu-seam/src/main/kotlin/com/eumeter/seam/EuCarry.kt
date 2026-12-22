package com.eumeter.seam

import android.content.Context
import android.os.Bundle
import com.eumeter.common.CarryLent
import com.eumeter.common.EuApps
import com.eumeter.common.SafeFile
import java.io.File

/**
 * AN APP'S CARRY FOLDER, offered to eusync (docs/INTEGRATION.md §4). The
 * folder stays in the app's private files (`files/carry/`); nothing goes to
 * shared storage. eusync — and only eusync, by the package Android names —
 * lists, reads and writes it over the family door, and carries it between
 * the person's devices like any room folder. What goes in it is written in
 * [com.eumeter.common.CarryJournal]'s form (one file per device), so a
 * carry never conflicts.
 *
 * Off until the person turns "Carry with eusync" on in the app
 * ([setEnabled]); while off, every carry method answers null (absent).
 *
 * Methods (an app's [EuOffers] passes them here with [answer]):
 *  - `carryList` → `files`: "relpath\tsize:mtime" lines;
 *  - `carryRead` arg=relpath → `bytes`;
 *  - `carryWrite` arg=relpath, extras `bytes` → ok (safe write: temp, then move);
 *  - `carryDelete` arg=relpath → ok.
 * A file is at most [MAX_BYTES] (a Binder call carries about a megabyte).
 */
object EuCarry {
    const val MAX_BYTES = 512 * 1024
    val METHODS = listOf("carryList", "carryRead", "carryWrite", "carryDelete")

    fun root(ctx: Context): File = File(ctx.filesDir, "carry")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("eu-carry", Context.MODE_PRIVATE)
    fun enabled(ctx: Context): Boolean = prefs(ctx).getBoolean("on", false)
    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("on", on).apply()

    /**
     * Narrow the door to one folder of the carry folder ("with/"), or null for all of it (the default). For an
     * app whose folder holds things with switches of their own: what is switched off stays unseen and unwritten
     * while another part is carried.
     */
    fun setOnly(ctx: Context, prefix: String?) = prefs(ctx).edit().apply { if (prefix == null) remove("only") else putString("only", prefix) }.apply()
    fun only(ctx: Context): String? = prefs(ctx).getString("only", null)

    /**
     * Keep one folder of the carry folder ("with/") out of a door that is otherwise whole, or null for none (the
     * default). The other half of [setOnly], for the same kind of app: a part whose own switch is off (or was never
     * said) while another part is carried. It is not listed, read, written or deleted through the door, and hello
     * says so ([NOT_MARK]) so that eusync does not try. (2026-12-22: eusafe's backups carried, sharing through a room
     * never said yes to or taken off for a trip, and eusync still wrote the rooms' names and collections into `with/`.)
     */
    fun setWithout(ctx: Context, prefix: String?) = prefs(ctx).edit().apply { if (prefix == null) remove("without") else putString("without", prefix) }.apply()
    fun without(ctx: Context): String? = prefs(ctx).getString("without", null)

    /** Does a door narrowed to [only] and kept out of [without] let [relpath] through? */
    fun lets(only: String?, without: String?, relpath: String?): Boolean =
        relpath != null && (only == null || relpath.startsWith(only)) && (without == null || !relpath.startsWith(without))

    /** What to list in hello when on. */
    fun offers(ctx: Context): List<String> = if (!enabled(ctx)) emptyList() else
        METHODS + listOfNotNull(only(ctx)?.let { "$ONLY_MARK$it" }, without(ctx)?.let { "$NOT_MARK$it" })
    /**
     * Said in hello beside the methods when the door is narrowed ([setOnly]): "carryOnly:with/". eusync then carries
     * only that part through the door and keeps the rest in its own folder (2026-12-21, a hostile pass: told nothing,
     * it wrote the vault's files into a door that refuses them, and every vault and family pass failed).
     */
    const val ONLY_MARK = "carryOnly:"
    /** Said in hello when a part is kept out ([setWithout]): "carryNot:with/". eusync then runs no pass for that part. */
    const val NOT_MARK = "carryNot:"

    /** The file [relpath] names inside the folder, or null when it would step outside it. */
    fun resolve(root: File, relpath: String?): File? {
        if (relpath.isNullOrBlank() || relpath.startsWith("/") || relpath.split('/').any { it == ".." || it.isEmpty() }) return null
        val f = File(root, relpath)
        return f.takeIf { it.canonicalPath.startsWith(root.canonicalPath + File.separator) }
    }

    /** Every file under [root]: relpath → "size:mtime". */
    fun list(root: File): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun walk(dir: File, prefix: String) {
            for (f in dir.listFiles().orEmpty().sortedBy { it.name }) {
                if (f.name.startsWith(".") && f.name.endsWith(".part")) continue   // a write in flight
                val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                if (f.isDirectory) walk(f, rel) else if (f.name != CarryLent.FILE) out[rel] = CarryLent.stat(rel, f.length()) ?: "${f.length()}:${f.lastModified()}"
            }
        }
        walk(root, "")
        return out
    }

    /** The answer to a carry method; null when it isn't one, it's off, or [caller] isn't eusync. */
    fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        if (method !in METHODS || !enabled(ctx) || caller != EuApps.EUSYNC.androidPackage) return null
        val root = root(ctx).apply { mkdirs() }
        val only = only(ctx)
        val without = without(ctx)
        if ((only != null || without != null) && method != "carryList" && !lets(only, without, arg)) return null
        return when (method) {
            "carryList" -> Bundle().apply { putString("files", list(root).entries.filter { lets(only, without, it.key) }.joinToString("\n") { "${it.key}\t${it.value}" })
                // large files lent in pieces: a line each, and not one a piece (CarryLent)
                if (only == null) CarryLent.pack(root).takeIf { it.isNotEmpty() }?.let { putString("lent", it) }
            }
            "carryRead" -> resolve(root, arg)?.takeIf { it.isFile && it.length() <= MAX_BYTES }?.let { Bundle().apply { putByteArray("bytes", it.readBytes()) } }
                ?: arg?.let { CarryLent.bytes(root, it) }?.let { Bundle().apply { putByteArray("bytes", it) } }
            "carryWrite" -> {
                val f = resolve(root, arg) ?: return null
                val bytes = extras?.getByteArray("bytes")?.takeIf { it.size <= MAX_BYTES } ?: return null
                SafeFile.write(f, bytes)
                Bundle().apply { putBoolean("ok", true) }
            }
            "carryDelete" -> { resolve(root, arg)?.delete(); Bundle().apply { putBoolean("ok", true) } }
            else -> null
        }
    }
}
