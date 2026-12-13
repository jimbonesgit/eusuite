package com.eumeter.app.domain.usecase

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException

/**
 * A RECORD FILE (data.json, the main one or a room's) IS NEVER SEEN SHORT
 * (Jim, 2026-12-13). It used to be written in place (mode "wt": truncate,
 * then copy 12 MB in): killed part-way, the folder held a short data.json
 * until the next run set it aside and rewrote it, and eusync could push the
 * short one to every device in between.
 *
 * Now, the way eusync's own tree writes into this folder (SafTree.write):
 * the new content goes into `data.json.part`; once whole it is NAMED whole,
 * `data.json.whole.part`; only then does the old file go and the new one
 * take its name. Document providers cannot rename over a file, so there is
 * still a moment with no data.json, but never one with a short one: a
 * `.whole.part` with no file of its name IS that file, and whoever lists
 * the folder next gives it its name ([mended] here, SafTree.mend in
 * eusync). Names ending `.part` are never carried by eusync
 * (MirrorSync.isInFlight). A provider that cannot do the renames gets the
 * old in-place write, as before.
 */
internal object RecordFileWrite {
    const val PART = ".part"
    const val WHOLE = ".whole.part"

    /** A bare `.part` nobody has touched for this long is a write cut short, not one under way. */
    const val STALE_MS = 10 * 60_000L

    /** What to do with one leftover, by the folder's names alone (pure, tested). */
    sealed interface Mend {
        data class Name(val from: String, val to: String) : Mend
        data class Remove(val name: String) : Mend
    }

    /**
     * [files]: name → last modified, of the files (not folders) in one
     * folder; [records]: the record names looked after here. Other apps'
     * leftovers are eusync's to mend, not ours.
     */
    fun plan(files: Map<String, Long>, now: Long, records: Set<String> = setOf("data.json")): List<Mend> = buildList {
        for (r in records) {
            val whole = r + WHOLE
            val part = r + PART
            if (whole in files) add(if (r in files) Mend.Remove(whole) else Mend.Name(whole, r))
            files[part]?.let { at -> if (now - at > STALE_MS) add(Mend.Remove(part)) }
        }
    }

    /** [dir]'s listing, with what a killed [write] left behind put right first. */
    fun mended(dir: DocumentFile): Array<DocumentFile> {
        val kids = dir.listFiles()
        val files = kids.filter { !it.isDirectory }
        if (files.none { it.name?.endsWith(PART) == true }) return kids
        val todo = plan(files.mapNotNull { f -> f.name?.let { it to f.lastModified() } }.toMap(), System.currentTimeMillis())
        if (todo.isEmpty()) return kids
        for (m in todo) runCatching {
            when (m) {
                is Mend.Name -> files.firstOrNull { it.name == m.from }?.renameTo(m.to)
                is Mend.Remove -> files.firstOrNull { it.name == m.name }?.delete()
            }
        }
        return dir.listFiles()
    }

    /**
     * Puts [src] in place of [target] (a file of [dir]). True when it was
     * swapped in whole; false when the provider could not and it was written
     * in place as before. Throws when it could not be written at all.
     */
    fun write(cr: ContentResolver, dir: DocumentFile, target: DocumentFile, src: File): Boolean {
        val name = target.name ?: return inPlace(cr, target, src)
        val partName = name + PART
        val wholeName = name + WHOLE
        var part: DocumentFile? = null
        val swapped = runCatching {
            dir.findFile(partName)?.delete()
            dir.findFile(wholeName)?.delete()
            val p = dir.createFile("application/octet-stream", partName) ?: return@runCatching false
            part = p
            if (p.name != partName && !(p.renameTo(partName) && p.name == partName)) return@runCatching false
            cr.openOutputStream(p.uri, "wt")?.use { out -> src.inputStream().use { it.copyTo(out, 64 * 1024) } }
                ?: return@runCatching false
            // every byte there before it is called whole (a provider that cannot say reads as 0: trusted)
            val len = p.length()
            if (len != 0L && len != src.length()) return@runCatching false
            if (!(p.renameTo(wholeName) && p.name == wholeName)) return@runCatching false
            if (!target.delete()) return@runCatching false
            // from here a kill leaves `.whole.part` and no file of the name: mended by the next listing
            (p.renameTo(name) && p.name == name) || dir.findFile(name)?.isFile == true
        }.getOrDefault(false)
        if (swapped) return true
        // The old way. Whatever the attempt left goes first; the file itself
        // may have gone (or been given its name by eusync's listing meanwhile).
        runCatching { part?.takeIf { it.name != name }?.delete() }
        runCatching { dir.findFile(partName)?.delete() }
        runCatching { dir.findFile(wholeName)?.delete() }
        val t = target.takeIf { it.exists() }
            ?: dir.findFile(name)?.takeIf { !it.isDirectory }
            ?: dir.createFile("application/json", name)
            ?: throw IOException("Cannot create: $name")
        inPlace(cr, t, src)
        return false
    }

    private fun inPlace(cr: ContentResolver, target: DocumentFile, src: File): Boolean {
        cr.openOutputStream(target.uri, "wt")
            ?.use { out -> src.inputStream().use { it.copyTo(out, 64 * 1024) } }
            ?: throw IOException("Cannot open output stream for: ${target.name}")
        return false
    }
}
