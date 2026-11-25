package com.eumeter.eufiles.desktop

import com.eumeter.desk.DesktopApps

/** What "Open with…" offers when a file is several kinds at once (a .kt is Kotlin source, and text): pure. */
object OpenChoice {
    /** [each]: the choice for every kind, the file's own first. The default is the nearest kind's; each app once. */
    fun merged(kind: String, each: List<DesktopApps.Choice>): DesktopApps.Choice {
        val default = each.firstNotNullOfOrNull { it.default }
        val mine = (listOfNotNull(default) + each.flatMap { it.forType }).distinctBy { it.id }
        val ids = mine.mapTo(HashSet()) { it.id }
        return DesktopApps.Choice(kind, default, mine, each.firstOrNull()?.others.orEmpty().filter { it.id !in ids })
    }
}
