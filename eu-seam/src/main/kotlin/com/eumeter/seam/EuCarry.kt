package com.eumeter.seam

import android.content.Context
import android.os.Bundle
import com.eumeter.common.CarryDoor
import com.eumeter.common.EuApps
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
    const val MAX_BYTES = CarryDoor.MAX_BYTES
    val METHODS = CarryDoor.METHODS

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

    /** The door as it stands now: the folder, and the three switches ([CarryDoor], plain Kotlin, where the rules are). */
    fun door(ctx: Context): CarryDoor = CarryDoor(root(ctx), enabled(ctx), only(ctx), without(ctx), com.eumeter.common.CarryLent.From.onPhone(ctx.packageName, ctx.filesDir))

    /** Does a door narrowed to [only] and kept out of [without] let [relpath] through? */
    fun lets(only: String?, without: String?, relpath: String?): Boolean = CarryDoor.lets(only, without, relpath)

    /** What to list in hello when on. */
    fun offers(ctx: Context): List<String> = door(ctx).offers()
    /**
     * Said in hello beside the methods when the door is narrowed ([setOnly]): "carryOnly:with/". eusync then carries
     * only that part through the door and keeps the rest in its own folder (2026-12-21, a hostile pass: told nothing,
     * it wrote the vault's files into a door that refuses them, and every vault and family pass failed).
     */
    const val ONLY_MARK = CarryDoor.ONLY_MARK
    /** Said in hello when a part is kept out ([setWithout]): "carryNot:with/". eusync then runs no pass for that part. */
    const val NOT_MARK = CarryDoor.NOT_MARK

    /** The file [relpath] names inside the folder, or null when it would step outside it. */
    fun resolve(root: File, relpath: String?): File? = CarryDoor.resolve(root, relpath)

    /** Every file under [root]: relpath → "size:mtime". */
    fun list(root: File): Map<String, String> = CarryDoor.list(root)

    /** The answer to a carry method; null when it isn't one, it's off, or [caller] isn't eusync. What is answered is [CarryDoor]'s. */
    fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        if (method !in METHODS || caller != EuApps.EUSYNC.androidPackage) return null
        val door = door(ctx)
        return when (method) {
            "carryList" -> door.list()?.let { l -> Bundle().apply { putString("files", l.files); l.lent?.let { putString("lent", it) } } }
            "carryRead" -> door.read(arg)?.let { Bundle().apply { putByteArray("bytes", it) } }
            "carryWrite" -> if (door.write(arg, extras?.getByteArray("bytes"))) Bundle().apply { putBoolean("ok", true) } else null
            "carryDelete" -> if (door.delete(arg)) Bundle().apply { putBoolean("ok", true) } else null
            else -> null
        }
    }
}
