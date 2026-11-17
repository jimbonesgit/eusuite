package com.eumeter.ui.files.core

/**
 * CONNECTING EUMETER'S FOLDER IN ONE STEP — the deciding part, pure.
 *
 * eumeter tells eufiles (over its signature seam) WHERE its folder is, as
 * the tree URI it keeps. From that, and whether eufiles holds All-files
 * access, [plan] says what one consent looks like: use the path directly,
 * or open the system folder picker already standing on that folder. Only
 * the location is ever looked at here — never anything inside the folder.
 */
object EumeterLink {

    /** A folder as Android's document providers name it. */
    data class Spot(val authority: String, val docId: String)

    sealed interface Plan {
        /** eumeter has no folder yet: there is nothing to connect to. */
        data object NoFolderYet : Plan
        /** All-files access and a plain path: ask once, then use it. */
        data class UsePath(val path: String) : Plan
        /** Open the folder picker already on the folder; "Use this folder" is the consent. */
        data class PickAt(val spot: Spot) : Plan
        /** The location isn't one the picker can be pointed at: the ordinary picker. */
        data object PickAnywhere : Plan
    }

    /**
     * The folder a tree URI names. eumeter keeps either the picked tree
     * itself (`…/tree/<id>`) or the "eumeter" folder it made inside one
     * (`…/tree/<id>/document/<id>`): the document wins when there is one.
     */
    fun spotOf(treeUri: String): Spot? {
        val rest = treeUri.trim().removePrefix("content://").takeIf { it.length < treeUri.trim().length } ?: return null
        val parts = rest.split('/')
        val authority = parts.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        fun after(marker: String): String? = parts.indexOf(marker).takeIf { it >= 1 && it + 1 < parts.size }?.let { decode(parts[it + 1]) }
        val id = after("document") ?: after("tree") ?: return null
        return Spot(authority, id)
    }

    /**
     * The plain path of [spot] when it is on the device's own storage
     * ("primary:Documents/eumeter" under [primaryRoot]) or a memory card
     * ("1A2B-3C4D:eumeter" under /storage/1A2B-3C4D); null for any other provider.
     */
    fun pathOf(spot: Spot, primaryRoot: String): String? {
        if (spot.authority != EXTERNAL_STORAGE || ':' !in spot.docId) return null
        val volume = spot.docId.substringBefore(':')
        val rel = spot.docId.substringAfter(':').trim('/')
        if (volume.isEmpty() || rel.split('/').any { it == ".." }) return null
        val base = if (volume == "primary") primaryRoot.trimEnd('/') else "/storage/$volume"
        return if (rel.isEmpty()) base else "$base/$rel"
    }

    /**
     * What connecting takes. [isFolder] answers whether a path is a folder
     * eufiles can see (only asked with [fullAccess]).
     */
    fun plan(treeUri: String?, fullAccess: Boolean, primaryRoot: String, isFolder: (String) -> Boolean): Plan {
        if (treeUri.isNullOrBlank()) return Plan.NoFolderYet
        val spot = spotOf(treeUri) ?: return Plan.PickAnywhere
        if (fullAccess) pathOf(spot, primaryRoot)?.takeIf(isFolder)?.let { return Plan.UsePath(it) }
        return Plan.PickAt(spot)
    }

    private fun decode(s: String): String = runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
}
