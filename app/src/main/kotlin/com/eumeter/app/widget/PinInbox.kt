package com.eumeter.app.widget

import com.eumeter.ui.grid.GRID_COLUMNS
import com.eumeter.ui.widget.WidgetSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * WIDGETS ON THEIR WAY TO THE HOME. Another app's widget is bound in euhome
 * (the picker, or an app's own "Add to the home screen" — PinWidgetActivity)
 * while the home grid may not even be on screen; what was bound waits here
 * and the home places it, on the page being looked at, the next moment it
 * is shown. In memory only: the binding activity and the home share the
 * process, and a widget nobody placed is released by euhome's own sweep of
 * nothing — it simply stays bound until removed, as on any launcher.
 */
object PinInbox {
    /** One bound widget: the panel's name, what it shows, its span in eumeter's grid. */
    data class Pending(
        val name: String, val spec: WidgetSpec, val span: Pair<Int, Int>?,
        /**
         * The pin names one of the record's own alarms, timers or reminders
         * (eutime's "Put on home", eu-common FamilyClock.pinnedItem): the home
         * puts THAT METRIC'S OWN TILE on the page; [spec] (a link to it in
         * eutime) is what it places when the metric isn't one it can put here.
         */
        val metricUid: String? = null,
    )

    private val waiting = MutableStateFlow<List<Pending>>(emptyList())
    val pending: StateFlow<List<Pending>> = waiting

    fun offer(item: Pending) = waiting.update { it + item }

    /** Hands over everything waiting, once. */
    fun take(): List<Pending> {
        var out = emptyList<Pending>()
        waiting.update { out = it; emptyList() }
        return out
    }
}

/**
 * A widget's size in LAUNCHER cells (a four-column home, as its provider
 * states it) as a span in eumeter's grid. One launcher cell is one standard
 * eumeter panel: two columns, two rows (88 × 80 dp). The rows used to be one
 * and a half per cell, which gave a 4×2 widget 120 dp where a launcher gives
 * it some 200: euweather's graph widget, which asks for 110 dp, came in with
 * no room for its graph (2026-11-17, emulator). Null when the size is
 * unknown (the home then uses its old default, the full width and three rows).
 */
fun hostedSpan(cellsW: Int, cellsH: Int): Pair<Int, Int>? {
    if (cellsW <= 0 || cellsH <= 0) return null
    val cols = (cellsW * 2).coerceIn(2, GRID_COLUMNS)
    val rows = (cellsH * 2).coerceIn(2, 8)
    return cols to rows
}
