package com.eumeter.common

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.Properties

/**
 * THE FAMILY'S SAFE WRITE. A crash, a full disk or a reader arriving mid-way
 * must never see half a file: write beside the target, flush to the disk,
 * then move over it in one step.
 *
 * Until 2026-11-18 about a dozen copies of this lived across the family
 * (eusafe's vault, eumeter desktop's prefs, eusync desktop, eufiles desktop,
 * eusafe desktop's device record and bridge settings…), each a little
 * different — some without the flush, some without a fallback for disks that
 * can't move atomically, one (eufiles desktop) writing straight over its file
 * until its torn-file fault was noticed. This is the most careful of them
 * (eusafe's), with the others' extras folded in.
 *
 * The temp file is `.<name>.part` by default: a dot-name, which every lister
 * in the family already skips (eusafe's vault list, eufiles, the note vault,
 * inventories), and `.part`, which sync walkers skip. Pass [tmp] when a
 * caller's readers expect another name.
 *
 * On the phone, `android.util.AtomicFile` stays where it is already used;
 * this is for plain `File`s.
 */
object SafeFile {

    /**
     * Writes [bytes] to [target] safely. [ownerOnly] makes the file rw------- (POSIX disks), from the moment it
     * exists: the temp file is made owner-only before a byte of it is written, not after.
     *
     * What is flushed to the disk: the temp file's bytes before the move, and the folder after it (so the new name
     * survives a power cut, where the disk lets a folder be flushed; where it doesn't, that step is skipped).
     */
    fun write(target: File, bytes: ByteArray, ownerOnly: Boolean = false, tmp: File = tmpFor(target)) {
        target.absoluteFile.parentFile?.mkdirs()
        val f = faults
        try {
            f?.before("open", tmp)
            if (ownerOnly) runCatching {
                Files.deleteIfExists(tmp.toPath())
                Files.createFile(tmp.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            }
            FileOutputStream(tmp).use { out ->
                put(out, tmp, bytes, f)
                out.flush()
                f?.before("sync", tmp)
                out.fd.sync()
            }
            if (ownerOnly) runCatching {
                Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------"))
            }
            f?.before("move", target)
            moveOver(tmp, target)
            f?.before("dirsync", target)
            syncDir(target.absoluteFile.parentFile)
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /**
     * The same safe write for what is too large to hold in memory (eusafe's sealed files, 2026-12-15): [body]
     * writes into the temp file through a 64 KiB buffer; then the flush, the move and the folder's flush as in
     * [write]. [body] failing leaves no file under [target]'s name and removes the temp file.
     */
    fun writeStream(target: File, ownerOnly: Boolean = false, tmp: File = tmpFor(target), body: (java.io.OutputStream) -> Unit) {
        target.absoluteFile.parentFile?.mkdirs()
        val f = faults
        try {
            f?.before("open", tmp)
            if (ownerOnly) runCatching {
                Files.deleteIfExists(tmp.toPath())
                Files.createFile(tmp.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            }
            FileOutputStream(tmp).use { raw ->
                val out = java.io.BufferedOutputStream(object : java.io.OutputStream() {
                    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        if (f == null) raw.write(b, off, len) else put(raw, tmp, b.copyOfRange(off, off + len), f)
                    }
                }, 64 * 1024)
                body(out)
                out.flush()
                f?.before("sync", tmp)
                raw.fd.sync()
            }
            if (ownerOnly) runCatching {
                Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------"))
            }
            f?.before("move", target)
            moveOver(tmp, target)
            f?.before("dirsync", target)
            syncDir(target.absoluteFile.parentFile)
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    fun writeText(target: File, text: String, ownerOnly: Boolean = false, tmp: File = tmpFor(target)) =
        write(target, text.toByteArray(Charsets.UTF_8), ownerOnly, tmp)

    /** A `.properties` file, written safely (the form every desktop app's settings use). */
    fun writeProperties(target: File, props: Properties, comment: String? = null, ownerOnly: Boolean = false) {
        val buf = java.io.ByteArrayOutputStream()
        props.store(buf, comment)
        write(target, buf.toByteArray(), ownerOnly)
    }

    /** Reads a `.properties` file; empty when missing or unreadable. */
    fun readProperties(file: File): Properties = Properties().apply {
        runCatching { if (file.isFile) file.inputStream().use { load(it) } }
    }

    /**
     * Appends whole lines, flushed to the disk (an append-only journal's
     * write). A file whose last line has no newline gets one first, so a
     * torn tail never glues itself to the next line.
     */
    fun appendLines(target: File, lines: List<String>) {
        if (lines.isEmpty()) return
        target.absoluteFile.parentFile?.mkdirs()
        val f = faults
        f?.before("open", target)
        val isNew = !target.isFile
        val needsBreak = !isNew && target.length() > 0 && lastByte(target) != '\n'.code
        FileOutputStream(target, true).use { out ->
            put(out, target, ((if (needsBreak) "\n" else "") + lines.joinToString("\n", postfix = "\n")).toByteArray(Charsets.UTF_8), f)
            out.flush()
            f?.before("sync", target)
            out.fd.sync()
        }
        // a file that did not exist before: its name is flushed too
        if (isNew) { f?.before("dirsync", target); syncDir(target.absoluteFile.parentFile) }
    }

    /** The default temp name beside [target]. */
    fun tmpFor(target: File): File = File(target.absoluteFile.parentFile, ".${target.name}.part")

    /** True for a name this file's writes leave behind while working. */
    fun isTemp(name: String): Boolean = name.startsWith(".") && name.endsWith(".part")

    private fun moveOver(tmp: File, target: File) {
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** Flushes a folder's own entry list to the disk (a new or renamed file's name). Skipped where the disk can't. */
    private fun syncDir(dir: File?) {
        if (dir == null) return
        runCatching { java.nio.channels.FileChannel.open(dir.toPath(), java.nio.file.StandardOpenOption.READ).use { it.force(true) } }
    }

    private fun lastByte(f: File): Int = java.io.RandomAccessFile(f, "r").use { r ->
        r.seek(r.length() - 1); r.read()
    }

    // ---- a seam for crash tests ---------------------------------------------------

    /**
     * FOR TESTS ONLY (eusafe's crash tests, 2026-12-14): every step of a write passes here, so a test can end
     * the "process" at any of them and look at what the disk then holds. Null everywhere else, and then
     * nothing here changes anything.
     */
    interface Faults {
        /**
         * Called before a step on [file]: "open", "write", "sync", "move", "dirsync". Throw [Killed] to die there.
         * ("move" and "dirsync" name the target; the others the file being written.)
         */
        fun before(step: String, file: File)
        /** Of the [n] bytes about to be written to [file], how many reach it before the process dies; [n] = all, and it lives. */
        fun cut(file: File, n: Int): Int = n
    }

    /** The process "died" here. An Error on purpose: no `catch (e: Exception)` on the way tidies up after it, as none would. */
    class Killed(what: String) : Error(what)

    @Volatile var faults: Faults? = null

    private fun put(out: FileOutputStream, file: File, bytes: ByteArray, f: Faults?) {
        if (f == null) { out.write(bytes); return }
        f.before("write", file)
        val n = f.cut(file, bytes.size).coerceIn(0, bytes.size)
        out.write(bytes, 0, n)
        if (n < bytes.size) { out.flush(); throw Killed("cut after $n of ${bytes.size} bytes of ${file.name}") }
    }
}
