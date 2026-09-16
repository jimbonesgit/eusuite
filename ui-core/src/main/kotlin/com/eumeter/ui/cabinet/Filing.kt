package com.eumeter.ui.cabinet


/**
 * Shared filing pieces (FILING_CABINET_SPEC.md §16) — the phone and the
 * desktop editors show the same chip and derive the same name.
 */

/** Destination keys the File-in picker and the "new notes go to" setting share. */
object FilingKeys {
    const val HOME = "home"
    const val UNSORTED = "unsorted"
    const val DRAWER_PREFIX = "drawer:"
    fun drawer(uid: String) = DRAWER_PREFIX + uid
    fun drawerUidOf(key: String): String? = key.takeIf { it.startsWith(DRAWER_PREFIX) }?.removePrefix(DRAWER_PREFIX)
}

/**
 * The name a loose note takes from what was written: its title line when
 * there is one, else the first line of text with markdown scaffolding
 * (heading marks, list bullets, task boxes, emphasis) stripped, trimmed
 * to a name's length at a word boundary. Null when there is nothing to
 * name it by.
 */
object NoteNaming {
    private const val MAX = 60

    fun fromText(title: String?, text: String): String? {
        title?.trim()?.takeIf { it.isNotBlank() }?.let { return cap(clean(it)) }
        val line = text.lineSequence().map { clean(it) }.firstOrNull { it.isNotBlank() } ?: return null
        return cap(line)
    }

    private fun clean(raw: String): String = raw
        .trim()
        .replace(Regex("^#{1,6}\\s+"), "")
        .replace(Regex("^(?:[-*+]|\\d+[.)])\\s+"), "")
        .replace(Regex("^\\[[ xX]]\\s+"), "")
        .replace(Regex("^>\\s+"), "")
        .replace(Regex("[*_`~]"), "")
        .replace(Regex("\\[\\[([^\\]|]+)(?:\\|[^\\]]*)?]]"), "$1")
        .replace(Regex("[\\\\/:*?\"<>|]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun cap(s: String): String? {
        if (s.isBlank()) return null
        if (s.length <= MAX) return s
        val cut = s.take(MAX)
        val atWord = cut.lastIndexOf(' ').takeIf { it >= MAX / 2 } ?: MAX
        return cut.take(atWord).trimEnd(' ', ',', ';', ':', '-', '.')
    }
}

/**
 * Recent filing destinations, device-local: the OpenedLedger shape (key →
 * when), read back as the few most recent keys so repeated filing is two
 * taps. [keep] limits how many the picker lifts to the top.
 */
object FilingRecents {
    const val KEEP = 3
    fun recent(json: String?, keep: Int = KEEP): List<String> =
        OpenedLedger.parse(json).entries.sortedByDescending { it.value }.take(keep).map { it.key }
    fun withUsed(json: String?, key: String): String = OpenedLedger.withOpened(json, key)
}
