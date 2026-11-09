package com.eumeter.app.domain.model

import org.json.JSONObject

/**
 * Filing (FILING_CABINET_SPEC.md §3, §16): a standing note's place in the
 * tree is the `drawerUid` in its metric config — an ordinary config key,
 * so it travels with the metric row, survives the form editors'
 * unknown-key pass-through, and needs no uid twin (it already is one).
 *
 * HOME IS THE TOP OF THE TREE (§16): a note with NO drawerUid is filed at
 * its record's home, and its home panel is its filing panel — exactly what
 * every standing note was before cabinets existed. Absence is a legal,
 * primary filing, not a gap for a repair to fill.
 */
object Filing {
    const val KEY = "drawerUid"
    /** Where a note was filed before it was archived — so "bring back" can re-file it. */
    const val LAST_KEY = "lastDrawerUid"
    /**
     * A loose note that has not been named yet: born as "Untitled note" by
     * the compose button, it takes its name from what gets written (its
     * title line, else its first line) at the first save, and this flag
     * comes off. Set at creation only; never re-set.
     */
    const val UNTITLED_KEY = "untitled"
    const val UNTITLED_NAME = "Untitled note"
    /**
     * THE NAME THE NOTE GAVE ITSELF (Jim, 2026-11-06): once an untitled
     * note is named from its text, that name is remembered here. While the
     * stored name still equals it, nobody has named the note by hand, so a
     * TITLE set on a later version becomes the note's name "in all ways
     * including panels". The moment the stored name differs (rename in
     * place, File-in, settings — any path), the name is the person's and
     * this mark comes off. Set only by the finish on leaving the editor.
     */
    const val AUTO_NAME_KEY = "autoName"

    /** Still auto-named: untitled, or carrying the name it gave itself. */
    fun isAutoNamed(config: String?): Boolean =
        runCatching { JSONObject(config ?: return false).let { it.optBoolean(UNTITLED_KEY, false) || it.optString(AUTO_NAME_KEY, "").isNotBlank() } }
            .getOrDefault(false)

    fun drawerUidOf(config: String?): String? =
        runCatching { JSONObject(config ?: return null).optString(KEY, "") }
            .getOrDefault("").takeIf { it.isNotBlank() }

    fun lastDrawerUidOf(config: String?): String? =
        runCatching { JSONObject(config ?: return null).optString(LAST_KEY, "") }
            .getOrDefault("").takeIf { it.isNotBlank() }

    /** [config] with the note filed in [drawerUid] (null = unfiled; the previous drawer is remembered). */
    fun file(config: String?, drawerUid: String?): String {
        val o = runCatching { JSONObject(config ?: "{}") }.getOrDefault(JSONObject())
        val prev = o.optString(KEY, "").takeIf { it.isNotBlank() }
        if (drawerUid != null) {
            o.put(KEY, drawerUid)
            o.remove(LAST_KEY)
        } else {
            o.remove(KEY)
            if (prev != null) o.put(LAST_KEY, prev)
        }
        return o.toString()
    }

    /** [config] with the note filed AT HOME: no drawer, nothing remembered. */
    fun fileAtHome(config: String?): String {
        val o = runCatching { JSONObject(config ?: "{}") }.getOrDefault(JSONObject())
        o.remove(KEY)
        o.remove(LAST_KEY)
        return o.toString()
    }

    fun isUntitled(config: String?): Boolean =
        runCatching { JSONObject(config ?: return false).optBoolean(UNTITLED_KEY, false) }
            .getOrDefault(false)

    fun withUntitled(config: String?, untitled: Boolean): String {
        val o = runCatching { JSONObject(config ?: "{}") }.getOrDefault(JSONObject())
        if (untitled) o.put(UNTITLED_KEY, true) else o.remove(UNTITLED_KEY)
        return o.toString()
    }
}
