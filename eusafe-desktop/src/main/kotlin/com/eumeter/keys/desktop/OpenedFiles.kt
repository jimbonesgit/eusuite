package com.eumeter.keys.desktop

import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom

/**
 * WHERE A FILE KEPT WITH AN ENTRY LIES WHILE ANOTHER PROGRAM SHOWS IT (docs/EUSAFE.md §14.8). To open a file in
 * the person's own viewer its bytes have to exist unsealed somewhere that program can read. Here that is:
 *
 *   $XDG_RUNTIME_DIR/eusafe/open/<random>/<the file's name>
 *
 * a folder the system keeps in memory, for this account only, and throws away at logout: an unsealed copy there
 * never reaches the disk. (Without such a folder: ~/.cache/eusafe/open, on the disk, which is said in the page.)
 * Each folder is made for this account alone (0700) and each file likewise from its first byte (0600); every
 * file gets a folder of its own, under a name nobody can guess, so two files of one name never meet and the
 * viewer shows the file's own name.
 *
 * [clear] removes all of it: when the vault locks, when eusafe quits, and when it next starts (after a kill).
 * What it cannot take back: a program that was shown the file may have kept a copy of its own.
 */
class OpenedFiles(val root: File = defaultRoot()) {
    private val random = SecureRandom()

    /** True when [root] is in memory (under the system's runtime folder), not on the disk. */
    val inMemory: Boolean get() = runtimeDir()?.let { root.absolutePath.startsWith(it.absolutePath + File.separator) } == true

    /**
     * A new unsealed copy, named [name], written by [write]; the file, whole, or nothing at all (a [write] that
     * throws leaves no file and no folder).
     */
    fun put(name: String, write: (OutputStream) -> Unit): File = synchronized(this) {
        privateDir(root.parentFile); privateDir(root)
        val dir = File(root, ByteArray(12).also(random::nextBytes).joinToString("") { "%02x".format(it) })
        privateDir(dir)
        val f = File(dir, safeName(name))
        try {
            // made for this account only, before a byte is in it
            try { Files.createFile(f.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))) }
            catch (_: UnsupportedOperationException) { Files.createFile(f.toPath()) }
            Files.newOutputStream(f.toPath(), StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).buffered(64 * 1024).use(write)
            f
        } catch (e: Throwable) {
            f.delete(); dir.delete()
            throw e
        }
    }

    /** Remove every copy. True when nothing is left. */
    fun clear(): Boolean = synchronized(this) {
        if (!root.exists()) return true
        root.listFiles()?.forEach { it.deleteRecursively() }
        root.listFiles().isNullOrEmpty()
    }

    private fun privateDir(d: File) {
        d.mkdirs()
        runCatching { Files.setPosixFilePermissions(d.toPath(), PosixFilePermissions.fromString("rwx------")) }
    }

    companion object {
        private fun runtimeDir(): File? = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isDirectory && it.canWrite() }

        fun defaultRoot(): File = runtimeDir()?.resolve("eusafe/open")
            ?: DesktopPlatform.xdg("XDG_CACHE_HOME", ".cache").resolve("eusafe/open")

        /** The file's own name, as one safe part of a path. */
        fun safeName(name: String): String {
            val n = name.substringAfterLast('/').substringAfterLast('\\').map { c -> if (c < ' ' || c.code == 127 || c in "/\\:*?\"<>|") '_' else c }.joinToString("").trim().trimStart('.')
            return (if (n.length > 120) n.take(60) + n.takeLast(60) else n).ifEmpty { "file" }
        }

        /** Endings of files that are programs, scripts, installers or launchers: what a desktop's opener may RUN, not show. */
        private val RUNS = setOf(
            "desktop", "sh", "bash", "zsh", "fish", "csh", "ksh", "command", "run", "bin", "elf", "appimage", "py", "pyc", "pyw", "pl", "rb", "php", "lua", "tcl",
            "js", "mjs", "jar", "jnlp", "class", "exe", "com", "bat", "cmd", "msi", "ps1", "vbs", "vbe", "wsf", "scr", "pif", "lnk", "url", "reg", "hta",
            "deb", "rpm", "snap", "flatpakref", "flatpakrepo", "apk", "dmg", "pkg",
        )

        /**
         * WHY EUSAFE WILL NOT OPEN [f], or null when it may (2026-12-15, docs/EUSAFE.md §14.12). "Open" hands a file to
         * the desktop's opener, and on some desktops that RUNS a launcher (`.desktop`), a script or a program rather than
         * show it. A file kept with an entry can come from an import or have been saved long ago under any name, so one
         * that is a program by its name, or by how it begins (a `#!` line, a program's own first bytes, a launcher's
         * `[Desktop Entry]`), is never handed over. Saving a copy stays, and what the person does with the copy is theirs.
         */
        fun runs(f: File): String? {
            val name = f.name.lowercase()
            val ext = name.substringAfterLast('.', "")
            val head = runCatching { f.inputStream().use { it.readNBytes(64) } }.getOrDefault(ByteArray(0))
            val text = String(head, Charsets.ISO_8859_1)
            val what = when {
                ext in RUNS -> "its name says it is a program, a script or a launcher"
                text.startsWith("#!") -> "it begins as a script does"
                head.size >= 4 && head[0] == 0x7f.toByte() && text.startsWith("ELF", 1) -> "it is a program"
                text.startsWith("MZ") -> "it is a program"
                text.trimStart().startsWith("[Desktop Entry]") -> "it is a launcher"
                else -> return null
            }
            return "eusafe does not open this file: $what, and opening it could run it. Save a copy instead, and open that yourself only if you trust it"
        }

        /** Hand [f] to the desktop's own opener: the program the person has set for such files. Null once handed over, else why not. */
        fun handOver(f: File): String? {
            runs(f)?.let { return it }
            for (cmd in listOf(listOf("xdg-open", f.absolutePath), listOf("gio", "open", f.absolutePath))) {
                try {
                    val p = ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                    // xdg-open answers at once when nothing opens such a file; a viewer it starts itself may keep it waiting
                    if (!p.waitFor(4, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() == 0) return null
                    if (p.exitValue() in 3..4) return "no program on this computer is set to open this kind of file. Save a copy instead"
                } catch (_: Exception) {
                    // not installed: try the next
                }
            }
            if (runCatching { java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN) }.getOrDefault(false))
                return try { java.awt.Desktop.getDesktop().open(f); null } catch (e: Exception) { "this computer could not open it (${e.message ?: e.javaClass.simpleName}). Save a copy instead" }
            return "this computer has no way to open a file from here. Save a copy instead"
        }
    }
}
