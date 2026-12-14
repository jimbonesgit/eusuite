package com.eumeter.look

/**
 * THE TABS CLOSED IN ONE WINDOW, newest last, so Ctrl+Shift+T (and a tab's
 * "Reopen closed tab") brings the last one back at its old place, as it was
 * (Jim, 2026-12-14; docs/SHARED_TABS.md §30). One stack for the whole
 * strip: the app's own tabs, other family apps' tabs shown in it, and other
 * programs' windows held in it, in the order they were closed. The window's
 * [StripExtras] holds it; what a tab was is the app's to say ([Own.what])
 * and to put back ([StripExtras.ownReopen]).
 *
 * Plain rules, nothing drawn and nothing written: an app that keeps the
 * stack between runs writes [all] itself and hands it back with [set].
 */
class ClosedTabs(private val cap: Int = CAP) {
    /** [at]: where it stood, among the app's own tabs ([Own]) or among the guests ([Guest], [Window]). */
    sealed class Entry { abstract val at: Int }

    /** One of the app's own tabs; [what] is whatever the app needs to open it again as it was. */
    class Own(override val at: Int, val what: Any) : Entry()

    /** Another family app's tab that was shown here: its owner is asked for it again. */
    class Guest(override val at: Int, val owner: String, val tab: String, val link: String, val title: String) : Entry()

    /** Another program's window that was held here and closed: its program ended it, so it cannot come back; it is only said. */
    class Window(override val at: Int, val title: String) : Entry()

    private val list = ArrayList<Entry>()

    /** The stack changed (an app that keeps it between runs writes it). */
    var changed: () -> Unit = {}

    /** An entry fell off the far end ([cap]): what the app kept for it can go. */
    var dropped: (Entry) -> Unit = {}

    val size: Int get() = list.size
    val isEmpty: Boolean get() = list.isEmpty()
    val all: List<Entry> get() = list.toList()

    fun push(e: Entry) {
        list += e
        while (list.size > cap) dropped(list.removeAt(0))
        changed()
    }

    /** The one closed last, taken off; null: none. */
    fun pop(): Entry? = list.removeLastOrNull()?.also { changed() }

    /** The stack of an earlier run (oldest first), in place of what is here. Says nothing to [changed]. */
    fun set(kept: List<Entry>) { list.clear(); list += kept.takeLast(cap) }

    companion object {
        /** How many closed tabs a window remembers. */
        const val CAP = 25

        /** The words on a tab's menu, and the key every family window answers. */
        const val REOPEN = "Reopen closed tab"
        const val KEY = "Ctrl+Shift+T"
    }
}
