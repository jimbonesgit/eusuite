package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.ChatExport
import com.eumeter.eumessages.ChatExportParser
import com.eumeter.eumessages.ImportWords
import com.eumeter.eumessages.Imported
import com.eumeter.eumessages.SignalExport
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * EARLIER MESSAGES, BROUGHT IN FROM A FILE (the phone's Sharing.readExport and its Settings › Earlier messages):
 * each program can hand over its own history, and eumessages reads the file it writes. A WhatsApp chat export
 * (the text file, or the zip with its pictures), a Signal chat export, and Signal's whole history (main.jsonl).
 * The readers are the phone's (shared ChatExport, SignalExport); here is where the files come from and where
 * they land. Nothing is fetched and no program is asked: the person chooses a file they already have.
 */
object DeskImport {
    private const val MAX_PICTURE = 12L * 1024 * 1024
    private const val MAX_PICTURES = 3000

    /** A chat file read: the chat, and its pictures kept under eumessages' own names (attached name → kept name). */
    class Read(val export: ChatExport, val pictures: Map<String, String>)

    /** Do these look like something to read as a chat export at all (so a dropped photo is not opened as one)? */
    fun mayBeExport(files: List<File>): Boolean = files.any { it.name.endsWith(".txt", true) || it.name.endsWith(".zip", true) }

    /**
     * Reads [files] as a chat export: the chat's text file on its own, the text file with its pictures beside it,
     * or a zip holding both. Null = no chat file among them (and no picture is kept).
     */
    fun read(store: Store, files: List<File>, dayFirst: Boolean = dayFirst()): Read? {
        var lines: List<String>? = null
        var textName: String? = null
        var outerName: String? = null
        val pictures = HashMap<String, String>()
        fun keep(input: InputStream, name: String) {
            if (pictures.size >= MAX_PICTURES) return
            val kept = "imp_" + MessageDigest.getInstance("SHA-1").digest(name.toByteArray()).joinToString("") { "%02x".format(it) }
            val f = File(store.mediaDir, kept)
            if (!f.exists()) {
                store.mediaDir.mkdirs()
                val tmp = File(store.mediaDir, "$kept.tmp")
                var total = 0L; var ok = true
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val r = input.read(buf); if (r < 0) break; total += r; if (total > MAX_PICTURE) { ok = false; break }; out.write(buf, 0, r) }
                }
                if (!ok || !tmp.renameTo(f)) { tmp.delete(); return }
            }
            pictures[name] = kept
        }
        for (file in files) runCatching {
            val name = file.name
            file.inputStream().use { input ->
                when {
                    name.endsWith(".zip", true) -> {
                        outerName = name
                        val zip = ZipInputStream(input)
                        while (true) {
                            val e = zip.nextEntry ?: break
                            val base = e.name.substringAfterLast('/')
                            when {
                                e.isDirectory -> {}
                                // the entry's bytes, read without closing the zip (a reader's readLines would close it, and the pictures after it would be lost)
                                base.endsWith(".txt", true) && lines == null -> { lines = String(zip.readBytes(), Charsets.UTF_8).lines(); textName = base }
                                ChatExportParser.isPicture(base) -> keep(zip, base)
                            }
                        }
                    }
                    name.endsWith(".txt", true) && lines == null -> { lines = input.bufferedReader(Charsets.UTF_8).readLines(); textName = name }
                    ChatExportParser.isPicture(name) -> keep(input, name)
                    else -> {}
                }
            }
        }
        val export = lines?.let { ChatExportParser.parse(it.asSequence(), textName, dayFirst) }
        if (export == null) { drop(store, pictures.values); return null }
        return Read(if (export.title == null) export.copy(title = outerName?.let { ChatExportParser.titleOf(it) }) else export, pictures)
    }

    /** Pictures kept for an import that did not happen, or that no message carries, are removed again. */
    fun drop(store: Store, kept: Collection<String>) { kept.forEach { File(store.mediaDir, it).delete() } }

    /**
     * How this computer writes a date, day first or month first, read from its own settings (never assumed): an
     * export's "01/02/2026" is read the way the person's programs write it.
     */
    fun dayFirst(locale: java.util.Locale = java.util.Locale.getDefault(java.util.Locale.Category.FORMAT)): Boolean {
        val pattern = (java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT, locale) as? java.text.SimpleDateFormat)?.toPattern() ?: return true
        val d = pattern.indexOf('d'); val m = pattern.indexOf('M')
        return d < 0 || m < 0 || d < m
    }

    /** Lands a read chat in the conversation called [title] ([me] = which name is the person's own). Returns the conversation. */
    fun land(store: Store, read: Read, me: String, title: String): Long {
        val export = read.export
        val pkg = if (export.signal) Sources.SIGNAL else Sources.WHATSAPP
        val conv = store.convForImport(pkg, title, group = export.participants.size > 2)
        val used = HashSet<String>()
        store.importMessages(conv, ImportWords.messages(export, me, read.pictures, used) { sender, text, time, out, media -> Incoming(sender, text, time, out, media) })
        drop(store, read.pictures.values.filter { it !in used })
        return conv
    }

    /** Signal's whole history (its main.jsonl), every chat into its conversation. */
    fun signal(store: Store, file: File): Imported = file.inputStream().use { input ->
        SignalExport.import(input, { title, group, addr -> store.convForImport(Sources.SIGNAL, title, group, addr) },
            { sender, text, time, out -> Incoming(sender, text, time, out) }, store::importMessages)
    }

    /** The system's own file dialog (native chrome). Null = nothing chosen. */
    fun pick(title: String, several: Boolean = false): List<File> {
        val d = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.LOAD)
        d.isMultipleMode = several
        d.isVisible = true
        return d.files.orEmpty().filter { it.isFile }
    }
}
