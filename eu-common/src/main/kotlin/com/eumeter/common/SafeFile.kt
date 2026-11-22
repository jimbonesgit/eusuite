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

    /** Writes [bytes] to [target] safely. [ownerOnly] makes the file rw------- (POSIX disks). */
    fun write(target: File, bytes: ByteArray, ownerOnly: Boolean = false, tmp: File = tmpFor(target)) {
        target.absoluteFile.parentFile?.mkdirs()
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            if (ownerOnly) runCatching {
                Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------"))
            }
            moveOver(tmp, target)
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
        val needsBreak = target.isFile && target.length() > 0 && lastByte(target) != '\n'.code
        FileOutputStream(target, true).use { out ->
            out.write(((if (needsBreak) "\n" else "") + lines.joinToString("\n", postfix = "\n")).toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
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

    private fun lastByte(f: File): Int = java.io.RandomAccessFile(f, "r").use { r ->
        r.seek(r.length() - 1); r.read()
    }
}
