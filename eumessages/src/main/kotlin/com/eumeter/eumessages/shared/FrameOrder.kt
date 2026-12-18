package com.eumeter.eumessages

/**
 * EACH APP AS ITSELF, THE ORDER OF ITS TILES (2026-12-18; phone and computer, one rule): a tile keeps its place, a new
 * app comes at the end in the order its messages came; never A–Z, never moving as messages arrive.
 *
 * [seen]: the apps that have tiles now, each with when its newest message came; [kept]: the order kept so far.
 * Returns (the tiles in order, the order to keep: every app ever kept, so one that comes back finds its place).
 */
object FrameOrder {
    fun order(seen: List<Pair<String, Long>>, kept: List<String>): Pair<List<String>, List<String>> {
        val now = seen.map { it.first }.toSet()
        val tiles = kept.filter { it in now } + seen.filter { it.first !in kept }.sortedBy { it.second }.map { it.first }
        return tiles to (kept + tiles.filter { it !in kept })
    }

    fun read(kept: String): List<String> = kept.split('\n').filter { it.isNotBlank() }
    fun write(order: List<String>): String = order.joinToString("\n")
}
