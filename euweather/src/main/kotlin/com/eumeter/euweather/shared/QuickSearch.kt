package com.eumeter.euweather

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.Glyph
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.euweather.core.roundCoord
import com.eumeter.look.EuLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * QUICK SEARCH (Jim, 2026-11-26: "search up a place without it getting
 * added to list … go between here or explore"). A town found here is LOOKED
 * AT: its whole page — the same page every saved place has — is shown over
 * the pages with "Save" in its bar, and Back returns to where the search
 * began. Nothing is added to Places unless Save is pressed; what was fetched
 * for it goes when it is left (Store.forgetUnsaved).
 *
 * Reached from the magnifier in the bar of every place's page and of
 * Explore (Jim, 2026-12-03: "an icon top row bar like how eumeter has the
 * search"), and it is the first page itself when there is no "Here"
 * (location off, or the desktop). The places looked at lately are listed
 * under the field until cleared (Store.recentFinds, this device only).
 *
 * What it asks of the network is the geocoder Add a place already uses: the
 * name as typed, once per Search, never per keystroke.
 */
class FindState {
    /** What was typed, the answers, and why there were none: kept while euweather is open, so search reopens as it was left. */
    var query by mutableStateOf("")
    var results by mutableStateOf<List<Place>?>(null)
    var searching by mutableStateOf(false)
    var note by mutableStateOf<String?>(null)
}

/** A place looked at, as one line for rememberSaveable (the system may end the app while it is shown). */
internal fun peekCode(p: Place): String = listOf(p.name, p.detail, p.lat.toString(), p.lon.toString()).joinToString("\u0001")

internal fun peekOf(code: String): Place? = code.split("\u0001").takeIf { it.size == 4 }?.let { a ->
    val lat = a[2].toDoubleOrNull(); val lon = a[3].toDoubleOrNull()
    if (lat == null || lon == null) null else Place(a[0], a[1], lat, lon)
}

/**
 * The search itself: a field, the answers, and the places looked at lately.
 * [onPick] gets the place chosen (the caller decides: a look, or its saved
 * page). [offerLocation]: the first page's one quiet "Use my location", only
 * while the person has never decided (Store.locationUndecided).
 */
@Composable
internal fun QuickSearch(
    store: Store, find: FindState, onPick: (Place) -> Unit, modifier: Modifier = Modifier,
    focusFirst: Boolean = false, offerLocation: Boolean = false, onLocated: (Place) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val first = remember { FocusRequester() }
    if (focusFirst) LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    fun search() {
        val q = find.query.trim()
        if (q.length < 2 || find.searching) return
        focus.clearFocus(); keyboard?.hide()
        find.searching = true; find.note = null
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { OpenMeteo.get(OpenMeteo.searchUrl(q, Locale.getDefault().language.ifBlank { "en" })) }
                find.results = OpenMeteo.parsePlaces(json)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                find.results = null; find.note = "The search couldn't be reached: " + OpenMeteo.whyFailed(e) + "."
            } finally {
                find.searching = false
            }
        }
    }
    val host = LocalHost.current
    var locNote by remember { mutableStateOf<String?>(null) }
    val locate = host.rememberLocate(
        onFound = { lat, lon -> onLocated(store.moveHere(roundCoord(lat), roundCoord(lon), asked = true)) },
        // Turned down: said once, and the first page stops offering it (Add a place still does). A fix not had just now is only said.
        onFail = { locNote = it; if (!host.locationAllowed()) store.declineLocation() },
    )

    Column(modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.eumeter.look.EuOutlinedTextField(
                value = find.query, onValueChange = { find.query = it }, singleLine = true,
                label = { Text("Town or city") }, modifier = Modifier.weight(1f).padding(start = 8.dp).focusRequester(first),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
            )
            TextButton(onClick = { search() }, enabled = find.query.trim().length >= 2 && !find.searching) { EuLabel(if (find.searching) "Searching…" else "Search") }
        }
        find.results?.let { found ->
            if (found.isEmpty()) Text("No place by that name. Try the nearest larger town, or another spelling.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (p in found) PlaceRow(p, store.savedAt(p) != null) { onPick(p) }
        }
        find.note?.let { SelectionContainer { Text(it, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error) } }
        val recent = store.recentFinds
        if (find.results == null && recent.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                // (the section heading fills its width: it is given what the Clear button leaves)
                androidx.compose.foundation.layout.Box(Modifier.weight(1f)) { Section("Looked at lately") }
                TextButton(onClick = { store.clearFinds() }) { EuLabel("Clear") }
            }
            for (p in recent) PlaceRow(p, store.savedAt(p) != null) { onPick(p) }
        }
        if (offerLocation && host.canLocate) Row(Modifier.padding(start = 8.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Use my location", onClick = { locNote = null; locate() }, glyph = Glyph.HERE)
        }
        locNote?.let { SelectionContainer { Text(it, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error) } }
        Note("A place found here is shown, not saved: Save on its page adds it to your places.")
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PlaceRow(p: Place, saved: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val detail = listOfNotNull(p.detail.ifBlank { null }, if (saved) "saved" else null).joinToString(" · ")
        if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Search as its own view, over the pages: the bar's Back, then [QuickSearch] with the field ready to type in. */
@Composable
internal fun QuickSearchScreen(store: Store, find: FindState, onPick: (Place) -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Header("Find a place", onDone)
        QuickSearch(store, find, onPick, Modifier.weight(1f), focusFirst = true)
    }
}

/**
 * THE BAR OF A PLACE LOOKED AT: Back (to where the search began), the
 * place's name with "Not saved" under it, then Save, search again, and the
 * family's gear last.
 */
@Composable
internal fun PeekBar(place: Place, status: String, onBack: () -> Unit, onSave: () -> Unit, onSearch: () -> Unit, gear: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Glyph.BACK, "Back", onClick = onBack)
        Column(Modifier.weight(1f).padding(horizontal = 4.dp).semantics { contentDescription = "${place.name}, not saved" }) {
            Text(place.name, style = MaterialTheme.typography.titleLarge, color = scheme.onBackground, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            Text(status, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Pill("Save", onClick = onSave, glyph = Glyph.ADD, filled = true, modifier = Modifier.padding(end = 4.dp))
        IconBtn(Glyph.SEARCH, "Find another place", onClick = onSearch)
        gear()
    }
}
