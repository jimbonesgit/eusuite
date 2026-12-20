package com.eumeter.eumessages

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private fun Conv.person() = Person(id, title, unread, lastTime, lastText, lastOut, parseColor(color))

/** The people grid (shared/PeopleGrid.kt, one copy with the computer), over this phone's store. */
@Composable
fun GridHome(store: Store, state: GridHomeState, open: (Long) -> Unit, openSpace: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val placed = loaded(store, initial = null as Pair<List<Placed>, Map<Long, Conv>>?, keep = "peopleGrid") {
        val convs = HashMap<Long, Conv>()
        fun p(c: Conv): Person { convs[c.id] = c; return c.person() }
        store.tiles().mapNotNull { t ->
            if (t.kind == "conv") store.conv(t.ref.toLongOrNull() ?: -1)?.takeIf { store.shows(it.kind) }?.let { Placed(t, p(it), emptyList()) }
            else store.convsIn(t.ref).takeIf { it.isNotEmpty() }?.let { m -> Placed(t, null, m.map(::p)) }
        } to convs
    } ?: return
    val picking = state.adding
    val on = loaded(store, picking, initial = emptyList()) { if (picking) store.tiles() else emptyList() }
    val spaces = loaded(store, picking, initial = emptyList()) { if (picking) store.spaces() else emptyList() }
    val all = loaded(store, picking, initial = emptyList<Conv>()) { if (picking) store.conversations(null, "", archived = false, unreadOnly = false).map { it.conv } else emptyList() }
    BackHandler(state.arranging) { state.arranging = false }
    val faces = remember(placed, all) { placed.second + all.associateBy { it.id } }
    val news = accentBrush(); val onNews = onAccent()
    fun io(act: () -> Unit) { scope.launch(Dispatchers.IO) { act() } }
    val doors = GridDoors(
        face = { p, size, badge -> faces[p.id]?.let { Face(store, it, size, badge) } }, stamp = { shortWhen(context, it) }, news = news, onNews = onNews,
        setCells = { io { store.setTileCells(it) } }, remove = { io { store.removeTile(it) } }, add = { k, r, page -> io { store.addTile(k, r, page) } },
    )
    PeopleGrid(placed.first, state, doors, on, spaces, remember(all) { all.map { it.person() } }, open, openSpace)
}
