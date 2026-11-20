package com.eumeter.euview

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * WHAT EUVIEW REMEMBERS FOR ITS START SCREEN (Jim: "it's so bare when you
 * open it fresh"): the files opened lately, the folders the person added
 * through the system picker, and a Zotero library if one is set up. All of it
 * in euview's own private preferences on this phone — names, links and small
 * thumbnails, never the files themselves.
 */
data class Recent(
    val uri: String,
    val name: String,
    val mime: String?,
    val size: Long?,
    val openedAt: Long,
    /** A small picture of it in euview's own files (Thumbs), when one could be made. */
    val thumb: String? = null,
)

/** A folder added from the system picker: a tree link euview holds a lasting grant for. */
data class Place(val uri: String, val name: String, val addedAt: Long)

/** A Zotero library euview reads (docs/EUVIEW.md, "Zotero"): Zotero's data folder, or a library export. */
data class ZoteroSetup(val uri: String, val name: String, val export: Boolean, val addedAt: Long)

/** The pure rules, held by the JVM tests. */
object LibraryRules {
    const val RECENT_CAP = 60

    /** [r] at the front; the same file (by link) only once; never more than [cap]. */
    fun addRecent(list: List<Recent>, r: Recent, cap: Int = RECENT_CAP): List<Recent> =
        (listOf(r) + list.filter { it.uri != r.uri }).take(cap)

    /** What [addRecent] pushed off the end (their grants and thumbnails can go). */
    fun dropped(before: List<Recent>, after: List<Recent>): List<Recent> {
        val kept = after.map { it.uri }.toSet()
        return before.filter { it.uri !in kept }
    }

    fun addPlace(list: List<Place>, p: Place): List<Place> = list.filter { it.uri != p.uri } + p

    /**
     * How far a file was read, for its Recent row: a PDF's page ("p. 42 of 310"), a book's share
     * ("37%"); null when nothing is known or it is still at its start.
     */
    fun progressLabel(page: Long?, pages: Long?, percent: Long?): String? = when {
        page != null && page > 1 && pages != null && pages >= page -> "p. $page of $pages"
        page != null && page > 1 -> "p. $page"
        percent != null && percent > 0 -> "$percent%"
        else -> null
    }
}

class Library(private val ctx: Context) {
    private val sp = ctx.getSharedPreferences("euview_library", Context.MODE_PRIVATE)

    var recents by mutableStateOf(readRecents())
        private set
    var places by mutableStateOf(readPlaces())
        private set
    var zotero by mutableStateOf(readZotero())
        private set
    /** Whether files opened are remembered at all (Settings › Recent files). */
    var keepRecents by mutableStateOf(sp.getBoolean(K_KEEP, true))
        private set

    fun changeKeepRecents(on: Boolean) {
        keepRecents = on
        sp.edit().putBoolean(K_KEEP, on).apply()
        if (!on) clearRecents()
    }

    fun remember(r: Recent) {
        if (!keepRecents) return
        val next = LibraryRules.addRecent(recents, r)
        LibraryRules.dropped(recents, next).forEach { forgetFiles(it) }
        recents = next
        save()
    }

    /** A thumbnail made after the file was remembered. (Names below avoid the JVM setters of the properties above.) */
    fun putThumb(uri: String, thumb: String) {
        if (recents.none { it.uri == uri }) return
        recents = recents.map { if (it.uri == uri) it.copy(thumb = thumb) else it }
        save()
    }

    fun forget(r: Recent) {
        recents = recents.filter { it.uri != r.uri }
        forgetFiles(r)
        save()
    }

    fun clearRecents() {
        recents.forEach { forgetFiles(it) }
        recents = emptyList()
        save()
    }

    fun addPlace(p: Place) { places = LibraryRules.addPlace(places, p); save() }

    fun removePlace(p: Place) {
        places = places.filter { it.uri != p.uri }
        release(p.uri, tree = true)
        save()
    }

    fun changeZotero(z: ZoteroSetup?) {
        zotero?.let { old -> if (old.uri != z?.uri && places.none { it.uri == old.uri }) release(old.uri, tree = true) }
        zotero = z
        save()
    }

    /** Keeps the grant for a file picked here, so it still opens from recents after a restart. */
    fun hold(uri: Uri, write: Boolean) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        if (write) runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    private fun forgetFiles(r: Recent) {
        r.thumb?.let { runCatching { java.io.File(it).delete() } }
        // a grant held for this file alone goes with it (files under an added folder hold none of their own)
        release(r.uri, tree = false)
    }

    private fun release(uri: String, tree: Boolean) {
        val u = Uri.parse(uri)
        val held = ctx.contentResolver.persistedUriPermissions.filter { it.uri == u }
        if (held.isEmpty()) return
        // a folder still used as a place or as the Zotero folder keeps its grant
        if (tree && (places.any { it.uri == uri } || zotero?.uri == uri)) return
        runCatching { ctx.contentResolver.releasePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        runCatching { ctx.contentResolver.releasePersistableUriPermission(u, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
    }

    private fun save() {
        val r = JSONArray()
        recents.forEach { x ->
            r.put(JSONObject().put("uri", x.uri).put("name", x.name).put("mime", x.mime ?: JSONObject.NULL)
                .put("size", x.size ?: JSONObject.NULL).put("at", x.openedAt).put("thumb", x.thumb ?: JSONObject.NULL))
        }
        val p = JSONArray()
        places.forEach { x -> p.put(JSONObject().put("uri", x.uri).put("name", x.name).put("at", x.addedAt)) }
        val z = zotero?.let { JSONObject().put("uri", it.uri).put("name", it.name).put("export", it.export).put("at", it.addedAt) }
        sp.edit().putString(K_RECENTS, r.toString()).putString(K_PLACES, p.toString())
            .putString(K_ZOTERO, z?.toString()).apply()
    }

    private fun readRecents(): List<Recent> = runCatching {
        val a = JSONArray(sp.getString(K_RECENTS, null) ?: return emptyList())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Recent(
                uri = o.getString("uri"), name = o.getString("name"),
                mime = o.optStringOrNull("mime"), size = if (o.isNull("size")) null else o.optLong("size"),
                openedAt = o.optLong("at"), thumb = o.optStringOrNull("thumb"),
            )
        }
    }.getOrDefault(emptyList())

    private fun readPlaces(): List<Place> = runCatching {
        val a = JSONArray(sp.getString(K_PLACES, null) ?: return emptyList())
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Place(it.getString("uri"), it.getString("name"), it.optLong("at")) } }
    }.getOrDefault(emptyList())

    private fun readZotero(): ZoteroSetup? = runCatching {
        val o = JSONObject(sp.getString(K_ZOTERO, null) ?: return null)
        ZoteroSetup(o.getString("uri"), o.getString("name"), o.optBoolean("export"), o.optLong("at"))
    }.getOrNull()

    private fun JSONObject.optStringOrNull(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }

    private companion object {
        const val K_RECENTS = "recents"
        const val K_PLACES = "places"
        const val K_ZOTERO = "zotero"
        const val K_KEEP = "keep_recents"
    }
}
