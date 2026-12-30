package com.eumeter.eureferences.shared

import com.eumeter.common.FreshStart
import com.eumeter.common.SafeFile
import com.eumeter.eureferences.Json
import com.eumeter.eureferences.PdfKeep
import java.io.File

/**
 * STARTING AGAIN WITH AN EMPTY LIBRARY (Jim, 2026-12-30; eu-common FreshStart, docs/EUREFERENCES.md "Starting again").
 * What this device holds of the library goes into one dated folder beside it, by moving, and this device has a new name
 * among the devices. The styles, and how a page looks, stay. Zotero is not touched.
 *
 * One act that can be stopped anywhere: written down first ([ask]) and done where eureferences opens its library for the
 * first time ([finish], the first thing a [Store] does), so a stop only means it is finished at the next start.
 */
internal object StartAgain {
    private const val DUE = "again"; private const val INTO = "again-into"
    /** The start this device is at, and since when it carries (empty: as `sync.json` says). */
    const val START = "carry-start"
    private val KEPT = setOf("library.json", "removed.json", "arrangement.json", "bin.json", "brought.json", "came.json", "said.json", "annotations.json", "pdfs")
    private val GONE = listOf("links-elsewhere.txt", "published-asked.json", "zotero-read", "sync.json")
    private fun read(f: File): Map<String, Any?> = runCatching { Json.obj(Json.parse(f.readText()))!!.entries.associate { it.key.toString() to it.value } }.getOrDefault(emptyMap())
    /** This device's name among the devices, and since when it carries by its own clock; null while it never did. */
    fun carried(dir: File): Pair<String, Long>? = read(File(dir, "sync.json")).takeIf { it["joined"] == true }?.let { Json.text(it["device"]) to ((it["since"] as? Number)?.toLong() ?: 0) }

    fun ask(prefs: File, start: String) = SafeFile.writeText(prefs, Json.write(read(prefs) + (DUE to start)))

    /** Why it could not be done, in words; null when it is done or nothing was asked. */
    fun finish(dir: File, side: Side, prefs: File): String? {
        val p = read(prefs); if (DUE !in p) return null
        return try {
            val start = Json.text(p[DUE]); val into = File(dir, Json.text(p[INTO]).ifEmpty { FreshStart.aside(dir).name.also { SafeFile.writeText(prefs, Json.write(p + (INTO to it))) } })
            dir.listFiles().orEmpty().filter { it.name in KEPT || it.name.startsWith("half") && it.name.endsWith(".json") }.filter { it.isFile || !it.list().isNullOrEmpty() }.forEach { FreshStart.move(it, into) }
            side.pdfs?.let { d -> val keep = PdfKeep(d.carry, d.keep) { f, t -> SafeFile.writeText(f, t) }; keep.wanted().keys.forEach(keep::unwant)
                d.keep.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(".pdf") }.forEach { FreshStart.move(it, File(into, "PDFs")) } }
            if (start.isNotEmpty()) { val carry = side.pdfs?.carry ?: File(dir, "carry"); FreshStart.enter(carry, start, listOfNotNull(carried(dir)?.first)); FreshStart.tidy(carry, start, listOf("log")) }
            for (n in GONE) File(dir, n).deleteRecursively()
            val q = p - setOf(DUE, INTO, START, "zotero-read-at", "zotero-said", "zotero-stamp", "zotero-counted")
            SafeFile.writeText(prefs, Json.write(if (start.isEmpty()) q else q + (START to start))); null
        } catch (e: Exception) { e.message ?: e.javaClass.simpleName }
    }
}
