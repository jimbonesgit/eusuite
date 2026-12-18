package com.eumeter.seam

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import com.eumeter.common.EuApps
import com.eumeter.common.EuRestoreStage
import com.eumeter.common.TarOut
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * AN APP'S BACKUP, HANDED TO EUSAFE ON THE PHONE (docs/EUSAFE_PROTECT.md).
 *
 * A backup can be large (eumeter's data.json alone is ~12 MB, and holding
 * the record in memory has crashed the phone), so it never travels in a
 * Bundle. It STREAMS through a pipe, Android's own way of streaming between
 * apps: eusafe opens
 *
 *     content://com.eumeter.<app>.family/backup        (mode "r")
 *
 * and the app's family door ([EuFamilyProvider.openFile]) answers with the
 * read end of a reliable pipe, writing its export into the other end on a
 * thread of its own, as a tar ([com.eumeter.common.EuTar]) through a small
 * buffer. If the export fails half-way the pipe is closed WITH the error, so
 * eusafe's read fails too and no half-backup is ever kept as a whole one;
 * the tar's own end blocks make a cut-off stream evident besides.
 *
 * Restoring is the same, the other way: eusafe opens `…/restore` (mode "w")
 * and writes the backup; the app reads it and does with it what its data
 * needs ([stageRestore] for app-private data: unpacked beside the data and
 * put in place the next time the app starts). `restoreStatus` (a call) then
 * says how it went.
 *
 * Only eusafe (by the package Android names, never a claim) may open either.
 * The provider's FAMILY_SEAM permission already keeps everyone else out.
 * An app offers `backup` / `restore` simply by answering [EuOffers.backup] /
 * [EuOffers.restore]; hello lists them by itself.
 */
object EuBackup {
    const val BACKUP = "backup"
    const val RESTORE = "restore"
    const val RESTORE_STATUS = "restoreStatus"

    /** Writes the app's whole export into the stream (a tar; [TarOut.finish] at the end). */
    fun interface Source { fun write(out: OutputStream) }

    /** Reads a whole backup from the stream; returns one plain sentence of what happens next. */
    fun interface Sink { fun read(input: InputStream): String }

    // ---- the app's side --------------------------------------------------------

    @Volatile private var lastRestore: Bundle? = null

    internal fun open(ctx: Context, offers: EuOffers?, uri: Uri, mode: String, caller: String?): ParcelFileDescriptor {
        if (caller != EuApps.EUSAFE.androidPackage) throw SecurityException("only eusafe")
        val o = offers ?: throw FileNotFoundException("absent")
        return when (uri.lastPathSegment) {
            BACKUP -> {
                if (mode != "r") throw FileNotFoundException("read only")
                val src = o.backup(ctx) ?: throw FileNotFoundException("absent")
                val (r, w) = ParcelFileDescriptor.createReliablePipe()
                Thread({
                    try {
                        val out = FileOutputStream(w.fileDescriptor).buffered(64 * 1024)
                        src.write(out); out.flush()
                        w.close()
                    } catch (e: Throwable) {
                        runCatching { w.closeWithError(e.message ?: e.javaClass.simpleName) }
                    }
                }, "eu-backup").start()
                r
            }
            RESTORE -> {
                if (!mode.startsWith("w")) throw FileNotFoundException("write only")
                val sink = o.restore(ctx) ?: throw FileNotFoundException("absent")
                val (r, w) = ParcelFileDescriptor.createReliablePipe()
                lastRestore = status("running", "")
                Thread({
                    try {
                        val input = CheckedInput(r)
                        val said = sink.read(input)
                        lastRestore = status("done", said)
                        r.close()
                    } catch (e: Throwable) {
                        lastRestore = status("failed", e.message ?: e.javaClass.simpleName)
                        runCatching { r.closeWithError(e.message ?: "failed") }
                    }
                }, "eu-restore").start()
                w
            }
            else -> throw FileNotFoundException("absent")
        }
    }

    internal fun answerStatus(caller: String?): Bundle? =
        if (caller != EuApps.EUSAFE.androidPackage) null else (lastRestore ?: status("none", ""))

    private fun status(state: String, said: String) = Bundle().apply { putString("state", state); putString("said", said) }

    /**
     * App-private data as a tar: `files/…` (the app's files folder),
     * `shared_prefs/…`, and `databases/<name>` from a CONSISTENT snapshot of
     * each database ([snapshots]: name → a function writing a snapshot file).
     * [skipFiles] leaves out paths under files/ ("cache/", throwaway data).
     */
    fun writeAppData(ctx: Context, out: OutputStream, snapshots: Map<String, (File) -> Unit> = emptyMap(), skipFiles: (String) -> Boolean = { false }) {
        val tar = TarOut(out)
        com.eumeter.common.EuTar.writeTree(ctx.filesDir, tar, "files/", skip = skipFiles)
        File(ctx.applicationInfo.dataDir, "shared_prefs").takeIf { it.isDirectory }?.let { com.eumeter.common.EuTar.writeTree(it, tar, "shared_prefs/") }
        val tmp = File(ctx.cacheDir, "eu-backup").apply { deleteRecursively(); mkdirs() }
        try {
            for ((name, snap) in snapshots.toSortedMap()) {
                val f = File(tmp, name)
                snap(f)
                if (f.isFile) tar.file("databases/$name", f)
                f.delete()
            }
        } finally { tmp.deleteRecursively() }
        tar.finish()
    }

    /** A consistent copy of an open SQLite database: VACUUM INTO where the phone's SQLite has it (Android 11+), else a copy under an exclusive lock. */
    fun snapshot(db: android.database.sqlite.SQLiteDatabase, dbFile: File, into: File) {
        into.delete()
        val vacuumed = runCatching { db.execSQL("VACUUM INTO ?", arrayOf(into.absolutePath)); into.isFile }.getOrDefault(false)
        if (vacuumed) return
        db.beginTransaction()   // EXCLUSIVE: no writer can touch the file or its log meanwhile, so the pair copied is consistent
        try {
            dbFile.copyTo(into, overwrite = true)
            val wal = File(dbFile.path + "-wal")
            if (wal.isFile && wal.length() > 0) wal.copyTo(File(into.path + "-wal"), overwrite = true)
        } finally { db.endTransaction() }
        // fold the copied log into the copy, so the backup is one plain file
        android.database.sqlite.SQLiteDatabase.openDatabase(into.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { c ->
            c.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            runCatching { c.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() } }
        }
        File(into.path + "-wal").delete(); File(into.path + "-shm").delete()
    }

    private fun stageDir(ctx: Context) = File(ctx.applicationInfo.dataDir, "eu-restore")
    private fun roots(ctx: Context) = mapOf(
        "files" to ctx.filesDir,
        "shared_prefs" to File(ctx.applicationInfo.dataDir, "shared_prefs"),
        "databases" to File(ctx.applicationInfo.dataDir, "databases"),
    )

    /** For [EuOffers.restore]: unpacks an app-data backup beside the data; it is put in place at the next start ([applyPendingRestore]). */
    fun stageRestore(ctx: Context, input: InputStream, appWord: String): String {
        val n = EuRestoreStage.stage(stageDir(ctx), roots(ctx).keys, input)
        return "$n files ready. $appWord uses them the next time it starts; what it has now is set aside, not deleted."
    }

    /**
     * Call FIRST when the app's process starts (Application.onCreate, before
     * any database or preference is opened). Puts a staged restore in place;
     * the data it replaces goes to `eu-restore/before-<time>/`.
     */
    fun applyPendingRestore(ctx: Context): File? = runCatching { EuRestoreStage.applyPending(stageDir(ctx), roots(ctx)) }.getOrNull()

    // ---- eusafe's side -----------------------------------------------------------

    fun uri(app: EuApps.App, what: String): Uri = Uri.parse("content://${EuSeam.authority(app)}/$what")

    /** [app]'s backup as a stream (read it to its end, then close); null when the app is absent or doesn't offer it. */
    fun openBackup(ctx: Context, app: EuApps.App): InputStream? = runCatching {
        // only the family app's own door (EuSeam.isFamilyDoor): a squatter's "backup" is never sealed as the app's
        if (!EuSeam.isFamilyDoor(ctx, app)) return@runCatching null
        ctx.contentResolver.openFileDescriptor(uri(app, BACKUP), "r")?.let { CheckedInput(it) }
    }.getOrNull()

    /** Hands [app] a backup to restore: [write] writes it; returns the app's sentence, or throws why not. */
    fun restoreInto(ctx: Context, app: EuApps.App, write: (OutputStream) -> Unit): String {
        // the opened backup goes to the family app's own door only (EuSeam.isFamilyDoor), never to an app squatting its authority
        if (!EuSeam.isFamilyDoor(ctx, app)) throw IOException("${app.name} isn't installed as the family's")
        val pfd = ctx.contentResolver.openFileDescriptor(uri(app, RESTORE), "w") ?: throw IOException("${app.name} doesn't take a restore")
        val out = FileOutputStream(pfd.fileDescriptor)
        try { write(out); out.flush() } catch (e: Exception) { runCatching { pfd.closeWithError(e.message ?: "failed") }; throw e }
        pfd.close()
        val until = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < until) {
            val b = EuSeam.call(ctx, app, RESTORE_STATUS)
            when (b?.getString("state")) {
                "done" -> return b.getString("said").orEmpty()
                "failed" -> throw IOException(b.getString("said").orEmpty())
            }
            Thread.sleep(300)
        }
        throw IOException("${app.name} didn't say whether it took the restore")
    }

    /** A pipe's read end that, at its end, checks the other side closed it cleanly (a failed export is an error here, never a short stream). */
    private class CheckedInput(private val pfd: ParcelFileDescriptor) : InputStream() {
        private val input = FileInputStream(pfd.fileDescriptor)
        private fun check(n: Int): Int { if (n < 0) pfd.checkError(); return n }
        override fun read(): Int = check(input.read())
        override fun read(b: ByteArray, off: Int, len: Int): Int = check(input.read(b, off, len))
        override fun close() { runCatching { input.close() }; runCatching { pfd.close() } }
    }
}
