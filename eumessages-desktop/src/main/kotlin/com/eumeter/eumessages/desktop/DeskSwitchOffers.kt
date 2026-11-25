package com.eumeter.eumessages.desktop

import com.eumeter.common.FamilySwitches

/**
 * EUMESSAGES' SWITCHES FOR EUMETER'S "WHAT IS RECORDED" on the desktop
 * (docs/TRACKED.md §4): which programs' notifications it reads, each the
 * very switch of its Settings, written the same way:
 *
 *  - `from:<source>` — Settings › "Messages come from" ([Store.setIncluded]),
 *    one per source messages have come from, named as Settings names it;
 *  - `other:<program>` — Settings › "Other programs that notify" (the
 *    `on.desktop:<program>` setting), one per program heard so far.
 *
 * Over the family socket, the person's own (0600), as every desktop op.
 */
object DeskSwitchOffers {
    const val FROM = "from:"
    const val OTHER = "other:"

    fun offers(store: Store): List<FamilySwitches.Offer> {
        val from = store.sources().map { s ->
            FamilySwitches.Offer(FROM + s.pkg, { store.sources().firstOrNull { it.pkg == s.pkg }?.included ?: s.included },
                { on -> store.setIncluded(s.pkg, on) }, name = Sources.label(s.pkg))
        }
        val others = store.pref("heard").split('\n').filter { it.startsWith("p:") }.map { it.drop(2) }.distinct().map { o ->
            val key = "on.desktop:" + o.lowercase()
            FamilySwitches.Offer(OTHER + o.lowercase(), { store.pref(key) == "1" }, { on -> store.setPref(key, if (on) "1" else "0") }, name = o)
        }
        return from + others
    }
}
