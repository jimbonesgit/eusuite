package com.eumeter.euweather

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.Place
import com.eumeter.look.EuLabel
import com.eumeter.look.EuShapes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * FINDING A PLACE BY NAME, the one way for every place it is done in euweather (Find a place, Add a place,
 * Explore's "+ Any place", the radar's and the map's "any town"): [FindState] is what was typed and what came
 * back, [PlaceSearch] the field with its answers under it.
 *
 * PLACES ARE OFFERED WHILE TYPING (Jim, 2026-12-23: "search should provide options before needing to hit search
 * button too"). Until then a name left the device only on Search, "never per keystroke"; his ask replaces that rule,
 * and the manners that keep it light are these:
 *  - nothing is asked for one letter: from [worthAsking] on (three letters; two where the writing is not an
 *    alphabet, since two signs are a whole name there);
 *  - only after a pause in the typing ([TYPING_PAUSE_MS]): a letter typed within it puts the ask off again, so a
 *    name typed at speed is asked once, whole;
 *  - an ask that is still out when the next letter comes is let go: its answer is never shown;
 *  - what was answered is kept while euweather is open ([sessionAnswers]): going back over the same letters, or
 *    opening the search again, asks nothing.
 * Search and Enter still ask at once, from two letters. The answers stay in the service's own order, which is its
 * relevance (never ours, never A to Z, never leaning to one country), each with its region and country.
 */
class FindState(
    /** The geocoder asked for [String]; throws when it can't be reached. Off the main thread by itself. */
    private val ask: suspend (String) -> List<Place> = ::askGeocoder,
    private val pauseMs: Long = TYPING_PAUSE_MS,
    /** The wait itself (the tests' clock). */
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val answers: MutableMap<String, List<Place>> = sessionAnswers,
) {
    /** What is typed, the answers (null = none asked for), and why there were none. */
    var query by mutableStateOf(""); private set
    var results by mutableStateOf<List<Place>?>(null); private set
    var searching by mutableStateOf(false); private set
    var note by mutableStateOf<String?>(null); private set
    /** The answer the arrow keys stand on; -1 = none (Enter then searches). */
    var marked by mutableStateOf(-1); private set

    private var job: Job? = null
    private var turn = 0

    /** A letter typed (or taken away): the ask waits for the pause; the one before is let go. */
    fun typed(text: String, scope: CoroutineScope) {
        if (text == query) return
        query = text; marked = -1
        val q = text.trim()
        letGo()
        if (!worthAsking(q)) { results = null; note = null; return }
        val had = answers[keyOf(q)]
        if (had != null) { results = had; note = null; return }
        val mine = turn
        job = scope.launch { pause(pauseMs); run(q, mine) }
    }

    /** Search, or Enter: asked now (from two letters), whatever the pause. */
    fun search(scope: CoroutineScope) {
        val q = query.trim()
        if (q.length < 2) return
        letGo()
        val had = answers[keyOf(q)]
        if (had != null) { results = had; note = null; return }
        val mine = turn
        job = scope.launch { run(q, mine) }
    }

    private fun letGo() { job?.cancel(); job = null; turn++; searching = false }

    private suspend fun run(q: String, mine: Int) {
        searching = true; note = null
        try {
            val found = ask(q)
            answers[keyOf(q)] = found
            if (answers.size > KEPT_ANSWERS) answers.keys.firstOrNull()?.let { answers.remove(it) }
            if (turn == mine) { results = found; marked = -1 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (turn == mine) { results = null; note = failedWords(e) }
        } finally {
            if (turn == mine) searching = false
        }
    }

    /** The arrow keys: down and up through the answers; above the first is the field again. */
    fun move(by: Int) { val n = results?.size ?: 0; marked = if (n == 0) -1 else (marked + by).coerceIn(-1, n - 1) }

    /** Enter: the answer stood on, or null after asking now. */
    fun enter(scope: CoroutineScope): Place? = results?.getOrNull(marked) ?: run { search(scope); null }

    /** The field empty and the list as it was before anything was typed. */
    fun clear() { letGo(); query = ""; results = null; note = null; marked = -1 }

    companion object {
        /** How long the typing must rest before a name is asked for. */
        const val TYPING_PAUSE_MS = 400L
        private const val KEPT_ANSWERS = 80

        /** The answers of this run of euweather, by what was asked (and the language it was asked in). Never written anywhere. */
        internal val sessionAnswers: MutableMap<String, List<Place>> = java.util.Collections.synchronizedMap(LinkedHashMap())

        private fun keyOf(q: String) = Locale.getDefault().language + "|" + q.lowercase(Locale.ROOT)

        /** Is [q] (trimmed) enough to ask for while typing? One letter never; two only where two signs can be a whole name. */
        fun worthAsking(q: String): Boolean = q.length >= 3 || (q.length == 2 && q.any { it.code >= 0x2E80 })

        /** Why nothing came back, and what still works without the network. */
        fun failedWords(e: Throwable): String = when (val why = OpenMeteo.whyFailed(e)) {
            "no connection" -> "No connection: a place can't be looked up by name just now. Your saved places still open, with what was kept for them."
            else -> "The search couldn't be reached: $why."
        }
    }
}

/** Open-Meteo's geocoder, asked for [q] in the device's language (for the names it answers in; it weighs no country). */
internal suspend fun askGeocoder(q: String): List<Place> = withContext(Dispatchers.IO) {
    OpenMeteo.parsePlaces(OpenMeteo.get(OpenMeteo.searchUrl(q, Locale.getDefault().language.ifBlank { "en" })))
}

/**
 * THE FIELD AND ITS ANSWERS: the family's search field (eu-look `EuSearchField`), Search beside it, and under it
 * the places offered while typing. On a computer the arrow keys go down and up the answers and Enter takes the one
 * stood on (with none stood on, Enter searches at once); on a phone a tap takes one and the keyboard's Search asks.
 * [onPick] gets the place; whether the field then empties is the caller's (it calls [FindState.clear]).
 * [tag] says something more of an answer ("saved"); [pills]: the answers as one row scrolled sideways, where the
 * page under them must stay in view (the map).
 */
@Composable
internal fun PlaceSearch(
    find: FindState, onPick: (Place) -> Unit, modifier: Modifier = Modifier, placeholder: String = "Town or city",
    fieldModifier: Modifier = Modifier, tag: (Place) -> String? = { null }, pills: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    fun take(p: Place) { focus.clearFocus(); keyboard?.hide(); onPick(p) }
    fun enter() { val p = find.enter(scope); if (p != null) take(p) else keyboard?.hide() }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.eumeter.look.EuSearchField(
                find.query, { find.typed(it, scope) },
                Modifier.weight(1f).padding(start = 8.dp).then(fieldModifier).onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) false
                    else when (e.key) {
                        Key.DirectionDown -> { find.move(1); true }
                        Key.DirectionUp -> { find.move(-1); true }
                        Key.Enter, Key.NumPadEnter -> { enter(); true }
                        else -> false
                    }
                },
                placeholder = placeholder, onSearch = { enter() }, onClear = { find.clear() },
            )
            TextButton(onClick = { focus.clearFocus(); keyboard?.hide(); find.search(scope) }, enabled = find.query.trim().length >= 2 && !find.searching) { EuLabel(if (find.searching) "Searching…" else "Search") }
        }
        val found = find.results
        if (found != null && found.isEmpty()) Text("No place by that name. Try the nearest larger town, or another spelling.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (found != null && pills) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in found) Pill(p.name + if (p.detail.isNotBlank()) ", " + p.detail else "", onClick = { take(p) })
        }
        else if (found != null) for ((i, p) in found.withIndex()) PlaceAnswer(p, tag(p), i == find.marked) { take(p) }
        find.note?.let { SelectionContainer { Text(it, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) } }
    }
}

/** One place offered: its name, and under it the region and country that tell it from its namesakes. */
@Composable
internal fun PlaceAnswer(p: Place, tag: String?, marked: Boolean, onClick: () -> Unit) {
    val detail = listOfNotNull(p.detail.ifBlank { null }, tag).joinToString(" · ")
    Column(
        Modifier.fillMaxWidth().clip(EuShapes.Small)
            .background(if (marked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = listOf(p.name, detail).filter { it.isNotBlank() }.joinToString(", ") },
        verticalArrangement = Arrangement.Center,
    ) {
        Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
