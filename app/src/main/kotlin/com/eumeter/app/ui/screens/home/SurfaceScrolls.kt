package com.eumeter.app.ui.screens.home

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import kotlin.math.roundToInt

/**
 * WHERE EACH SURFACE OF THE HOME SCREEN STANDS (T54): the home, every room and every cabinet share one screen, and
 * each has its own scroll. A surface is (room, cabinet); (null, null) is the home.
 */
internal class SurfaceScrolls {
    private val states = HashMap<Pair<Long?, String?>, ScrollState>()
    /** How far down the page a surface's tiles begin (under the home's header, or the room's banner). */
    private val tops = mutableStateMapOf<Pair<Long?, String?>, Int>()

    fun of(surface: Pair<Long?, String?>): ScrollState = states.getOrPut(surface) { ScrollState(0) }

    /** [surface] stands with its top at [y] on the screen, at its present scroll. */
    fun placed(surface: Pair<Long?, String?>, y: Float) {
        val top = y.roundToInt() + of(surface).value
        if (tops[surface] != top) tops[surface] = top
    }

    /** Where [surface]'s top is on the screen when it is the one showing; [unknown] until it has been placed once. */
    fun topOnScreen(surface: Pair<Long?, String?>, unknown: Float): Float = tops[surface]?.let { (it - of(surface).value).toFloat() } ?: unknown

    /** What moves [leaving] back to where it stood, now that the page stands as [now] has it. */
    fun holdShift(leaving: Pair<Long?, String?>, now: Pair<Long?, String?>): Float {
        val begins = tops[leaving] ?: return 0f
        return ((begins - of(leaving).value) - ((tops[now] ?: begins) - of(now).value)).toFloat()
    }

    companion object {
        val Saver: Saver<SurfaceScrolls, Any> = listSaver(
            save = { s -> s.states.flatMap { (k, v) -> listOf(k.first, k.second, v.value) } },
            restore = { l -> SurfaceScrolls().also { s -> l.chunked(3).forEach { (r, d, v) -> s.states[(r as Long?) to (d as String?)] = ScrollState(v as Int) } } },
        )
    }
}
