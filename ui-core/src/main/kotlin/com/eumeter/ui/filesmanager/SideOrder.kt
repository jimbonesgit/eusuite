package com.eumeter.ui.filesmanager

/**
 * THE SIDE LIST'S ORDER IS THE PERSON'S (Jim, 2026-11-23: "rearranging
 * order of things in side tab"). The list starts in the suggested order
 * (Home at the top); once a row is dragged, the order is stored as the rows'
 * ids and kept. Rows come and go by themselves (a drive plugged in, a new
 * bookmark, eumeter's folder connected), so the stored order is never the
 * whole truth: what it doesn't name takes its place from the suggested
 * order, and what it names but isn't there now keeps its place for later.
 *
 * Pure: ids in, ids out.
 */
object SideOrder {
    /** The order to show: [stored] for what it names of [suggested], everything else woven in where the suggestion has it. */
    fun shown(suggested: List<String>, stored: List<String>?): List<String> {
        if (stored == null) return suggested
        val there = suggested.toHashSet()
        return weave(stored.filter { it in there }.distinct(), suggested)
    }

    /** Row [from] of [shown] dropped at [to]: what to store. Rows the old [stored] named that aren't there now keep their place. */
    fun moved(shown: List<String>, from: Int, to: Int, stored: List<String>?): List<String> {
        if (from !in shown.indices || to !in shown.indices) return stored ?: shown
        val now = shown.toMutableList().apply { add(to, removeAt(from)) }
        return if (stored == null) now else weave(now, stored)
    }

    /** [base], with each id of [reference] it lacks put after the nearest id before it in [reference] that is there (or first). */
    internal fun weave(base: List<String>, reference: List<String>): List<String> {
        val out = base.toMutableList()
        val have = base.toHashSet()
        reference.forEachIndexed { i, id ->
            if (have.add(id)) {
                val before = (i - 1 downTo 0).firstOrNull { reference[it] in have && reference[it] != id }?.let { reference[it] }
                out.add(if (before == null) 0 else out.indexOf(before) + 1, id)
            }
        }
        return out
    }
}
