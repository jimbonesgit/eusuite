package com.eumeter.desktop.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * WHERE A TAB'S SCREEN STOOD, KEPT ACROSS A RESTART (Jim, 2026-11-27: "jumping between tabs … jumps between scroll
 * levels, make sure across apps this is maintained"). Within a run a tab's screen keeps its place by its saved state
 * (App's per-tab SaveableStateProvider); that state does not outlive the program, so the places that matter — the
 * lists' scroll, the home's page and its grid's scroll — are also written into the tab's entry of the saved strip
 * ([Prefs.workspacesJson], the "keep" object) and read back when the restored tab is first shown.
 *
 * Only positions are kept here: never text, never a choice that changes what a screen DOES.
 */
class TabKeep(private val values: MutableMap<String, String>, private val prefix: String, private val moved: () -> Unit) {
    fun get(key: String): String? = values[prefix + key]
    fun set(key: String, v: String) { if (values[prefix + key] != v) { values[prefix + key] = v; moved() } }
}

/** The tab's keep, provided by App once the saved strip has been read (null before: nothing is read or written). */
val LocalTabKeep = staticCompositionLocalOf<TabKeep?> { null }

private fun pair(s: String?): Pair<Int, Int>? = s?.split(':')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

/** A list's state that starts where the tab's list was at the last run, and keeps saying where it is. */
@Composable
fun rememberKeptListState(key: String): LazyListState {
    val keep = LocalTabKeep.current
    val start = remember(key) { pair(keep?.get(key)) }
    // (saveable: within a run the tab's saved state wins, as before; [start] only matters to a list made afresh)
    val state = rememberLazyListState(start?.first ?: 0, start?.second ?: 0)
    var applied by rememberSaveable(key) { mutableStateOf(start != null) }
    LaunchedEffect(state, keep, key) {
        if (keep == null) return@LaunchedEffect
        // made before the strip was read (the first frame of a start): taken there once now
        if (!applied) { applied = true; pair(keep.get(key))?.let { (i, o) -> runCatching { state.scrollToItem(i, o) } } }
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }.collect { (i, o) -> keep.set(key, "$i:$o") }
    }
    return state
}

/** A scroll that starts where the tab's was at the last run, and keeps saying where it is. */
@Composable
fun rememberKeptScrollState(key: String): ScrollState {
    val keep = LocalTabKeep.current
    val start = remember(key) { keep?.get(key)?.toIntOrNull() }
    val state = rememberScrollState(start ?: 0)
    var applied by rememberSaveable(key) { mutableStateOf(start != null) }
    LaunchedEffect(state, keep, key) {
        if (keep == null) return@LaunchedEffect
        if (!applied) { applied = true; keep.get(key)?.toIntOrNull()?.let { runCatching { state.scrollTo(it) } } }
        snapshotFlow { state.value }.collect { keep.set(key, it.toString()) }
    }
    return state
}

/** A number (a page) that starts where the tab's was at the last run, and keeps saying what it is. */
@Composable
fun rememberKeptInt(key: String, default: Int = 0): MutableState<Int> {
    val keep = LocalTabKeep.current
    val state = rememberSaveable(key) { mutableStateOf(keep?.get(key)?.toIntOrNull() ?: default) }
    var applied by rememberSaveable(key) { mutableStateOf(keep != null) }
    LaunchedEffect(keep, key) {
        if (keep == null) return@LaunchedEffect
        if (!applied) { applied = true; keep.get(key)?.toIntOrNull()?.let { state.value = it } }
        snapshotFlow { state.value }.collect { keep.set(key, it.toString()) }
    }
    return state
}
