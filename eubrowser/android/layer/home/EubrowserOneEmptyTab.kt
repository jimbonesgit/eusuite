package org.mozilla.fenix.home.eubrowser

/**
 * eubrowser (layer file, laid by eubrowser/android/apply.py): ONE EMPTY TAB, ALWAYS THE LAST (Jim, 2027-01-01: "make
 * empty tabs real tabs but that there can only be 1 max and its the last tab of the list"), as rules on plain values
 * (tests/new_tab_swipe_test.sh runs them on the computer). Ordinary and private tabs are two lists, each with its own.
 *
 * An empty tab shows the new tab page and has no page behind it. A tab with a page behind it is never one, so no page
 * is closed or moved by this.
 */
object EubrowserOneEmptyTab {
    class T(val id: String, val private: Boolean, val empty: Boolean)

    /** What puts the list right: [drop] these, [select] this if the one in front was dropped, [move] each after the other. */
    class Plan(val drop: List<String>, val select: String?, val move: List<Pair<String, String>>)

    /**
     * [tabs] as they stand after something happened, [before] the ids there were, [selected] the one in front. Of
     * several empty tabs the one that just came stays, else the one in front, else the last.
     */
    fun plan(tabs: List<T>, before: Set<String>, selected: String?): Plan {
        val drop = mutableListOf<String>(); var select: String? = null; val move = mutableListOf<Pair<String, String>>()
        for (private in listOf(false, true)) {
            val list = tabs.filter { it.private == private }
            val empty = list.filter { it.empty }
            val stays = empty.lastOrNull { it.id !in before } ?: empty.find { it.id == selected } ?: empty.lastOrNull() ?: continue
            val goes = empty.filter { it.id != stays.id }.map { it.id }
            drop += goes
            if (selected in goes) select = stays.id
            val last = list.last { it.id !in goes }
            if (last.id != stays.id) move += stays.id to last.id
        }
        return Plan(drop, select, move)
    }

    enum class Shown { RIGHT, PAGE, EMPTY_TAB }

    /**
     * The new tab page came to the front: is the tab in front ([selectedHome]: it shows that page; [selectedFits]: it
     * is of this mode) the one it belongs to? If not, what is typed would go over an open page. [editsPage]: the
     * address of a page is being edited there, which is right as it is. [closed]: the empty tab that stood here was closed.
     */
    fun shown(selectedFits: Boolean, selectedHome: Boolean, editsPage: Boolean, closed: Boolean): Shown = when {
        selectedFits && selectedHome || editsPage -> Shown.RIGHT
        selectedFits && closed -> Shown.PAGE
        else -> Shown.EMPTY_TAB
    }
}
