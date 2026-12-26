package com.eumeter.look

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/*
 * SETTINGS, ORGANISED (Jim, 2026-11-23: "eumessages and actually many apps
 * settings are great to be so extensive but overwhelming and hard to
 * navigate, nicely organising and using visuals to organize could do a
 * lot"). ONE COMPONENT for every family app's settings:
 *
 *  - THE FIRST PAGE is a few named groups: each a small icon, its name, and
 *    one quiet line saying what is inside. Nothing else.
 *  - A SEARCH FIELD over every setting of every group. A result names the
 *    setting and its group; a tap opens the group's page AT that setting,
 *    which shows for a moment on a faint ground.
 *  - EACH GROUP OPENS ITS OWN PAGE: the app's own sections and rows as they
 *    were (EuSection, EuSwitchRow, EuNavRow, FAMILY_UI §8), in one scrolling
 *    column in the 16 dp gutter. Nothing is removed or renamed by moving in.
 *
 * HOW AN APP ADOPTS IT
 *  1. Cut its long settings column into groups: `EuSettingsGroup(id, title,
 *     about, icon, items) { …the rows it already has… }`. `items` lists the
 *     group's settings by the words on them (what search reads).
 *  2. Wrap a section or row that search should land on in
 *     `EuSettingAnchor("its label") { … }` (the same words as in `items`).
 *     A setting with no anchor still opens its group's page, at the top.
 *  3. Show `EuSettingsPages(groups, state, onBack)` where the old column was,
 *     with `val state = rememberEuSettingsState()`; Back asks the state first:
 *     `BackHandler { if (!state.back()) leave() }` (desktop: the same from Esc).
 *  To open at a place (a set-up card's "See how"): `rememberEuSettingsState(
 *  open = "group id", focus = "the setting's label")`.
 *  A row that must stay first on the first page, above the groups (eumeter's
 *  "What is recorded"), is `lead`, found by search through `leadWords`; a
 *  quiet line under the groups (a motto, a build) is `foot`.
 *
 * Free of Android, like the rest of this package: the phone and the desktop
 * draw the same pages.
 */

/** One setting as search knows it: the [label] on its row or section, and other [words] a person might look for it by. */
class EuSetting(val label: String, val words: String = "")

/** One group of an app's settings: a row on the first page, and a page of its own. */
class EuSettingsGroup(
    val id: String,
    val title: String,
    /** One quiet line: what is inside. */
    val about: String,
    val icon: ImageVector,
    /** Every setting on the page, by its words (search reads these; nothing is drawn from them). */
    val items: List<EuSetting> = emptyList(),
    /** False for a page that scrolls by itself (a lazy list): it is given the whole height instead of a scrolling column. */
    val scrolls: Boolean = true,
    /** The page: the app's own sections and rows, in the 16 dp gutter. */
    val content: @Composable () -> Unit,
)

/** Finding a setting, pure (so an app's tests can hold it): every word, in any order, in the setting's words or its group's name. */
object EuSettingsSearch {
    class Entry(val group: String, val groupTitle: String, val label: String, val words: String = "")
    class Hit(val group: String, val groupTitle: String, /** null = the group itself */ val label: String?)

    fun entries(groups: List<EuSettingsGroup>): List<Entry> = groups.flatMap { g ->
        listOf(Entry(g.id, g.title, "", g.about)) + g.items.map { Entry(g.id, g.title, it.label, it.words) }
    }

    /** In the groups' own order (never A to Z): a group whose name matches, then its settings that match. */
    fun find(entries: List<Entry>, query: String): List<Hit> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return entries.mapNotNull { e ->
            val own = (e.label + " " + e.words).lowercase()
            val all = own + " " + e.groupTitle.lowercase()
            when {
                e.label.isEmpty() -> if (words.all { it in e.groupTitle.lowercase() }) Hit(e.group, e.groupTitle, null) else null
                // a setting is found by its own words; the group's name may supply the rest, never all of them
                words.all { it in all } && words.any { it in own } -> Hit(e.group, e.groupTitle, e.label)
                else -> null
            }
        }
    }
}

/** Where the person is in the settings: the first page, or a group's ([open]); what is searched; the setting to land on. */
@Stable
class EuSettingsState(open: String? = null, focus: String? = null, query: String = "") {
    var open by mutableStateOf(open)
        private set
    var focus by mutableStateOf(focus)
        private set
    var query by mutableStateOf(query)
    /** Counts each landing, so the same setting found twice shows itself twice. */
    internal var landing by mutableIntStateOf(0)

    /** The open group was opened from outside the settings (a row on an app's home): Back from it leaves the settings. */
    private var direct = false

    /**
     * Opens [group]'s page, at [setting] when one is named. [direct]: straight from outside the settings, so Back
     * goes to where the person came from and not to a first page they never saw ([back] answers false and is at the first page).
     */
    fun go(group: String, setting: String? = null, direct: Boolean = false) { open = group; focus = setting; landing++; this.direct = direct }

    /** One step back inside the settings (a group's page → the first page; a search → cleared); false = already at the first page. */
    fun back(): Boolean = when {
        open != null -> { open = null; focus = null; val stays = !direct; direct = false; stays }
        query.isNotEmpty() -> { query = ""; true }
        else -> false
    }

    companion object {
        val Saver = listSaver<EuSettingsState, String>(
            save = { listOf(it.open.orEmpty(), it.query) },
            restore = { EuSettingsState(it[0].ifEmpty { null }, null, it[1]) },
        )
    }
}

@Composable
fun rememberEuSettingsState(open: String? = null, focus: String? = null): EuSettingsState =
    rememberSaveable(saver = EuSettingsState.Saver) { EuSettingsState(open, focus) }

/** The setting a search landed on, read by [EuSettingAnchor]. */
internal class EuSettingsLanding(val label: String?, val count: Int)
internal val LocalEuSettingsLanding = compositionLocalOf<EuSettingsLanding?> { null }

/**
 * A PLACE SEARCH CAN LAND ON: wrap a section or a row in it, named by the
 * words in the group's `items`. When a search (or a link into the settings)
 * asked for one of [labels], the page scrolls it into view and it stands on
 * a faint ground for a moment. Otherwise it draws its content and nothing more.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EuSettingAnchor(vararg labels: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val landing = LocalEuSettingsLanding.current
    val hit = landing?.label != null && landing.label in labels
    val place = remember { BringIntoViewRequester() }
    var lit by remember { mutableStateOf(false) }
    LaunchedEffect(hit, landing?.count) {
        if (!hit) { lit = false; return@LaunchedEffect }
        delay(260)                      // the page is still sliding in
        place.bringIntoView()
        lit = true; delay(1600); lit = false
    }
    val ground by animateColorAsState(if (lit) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent, tween(350), label = "landed")
    Column(modifier.fillMaxWidth().bringIntoViewRequester(place).background(ground, EuShapes.Small)) { content() }
}

/**
 * THE SETTINGS OF AN APP: the first page of [groups] with search, and each
 * group's own page. [onBack] leaves the settings; a step back inside them is
 * [EuSettingsState.back], which the app's Back asks first.
 */
@Composable
fun EuSettingsPages(
    groups: List<EuSettingsGroup>,
    state: EuSettingsState,
    /** Null where the settings are a place of their own with nothing to leave to (a desktop window's Settings tab): no arrow on the first page. */
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    title: String = "Settings",
    /** False where the person asked for screens that simply change (an app's "classic motion"): no slide, no fade. */
    motion: Boolean = true,
    /** A row that stays first on the first page, above the groups (it opens somewhere of its own). */
    lead: (@Composable () -> Unit)? = null,
    /** The words a search finds [lead] by; while a search is typed, [lead] shows only when every word is in these. */
    leadWords: String = "",
    /** Drawn under the groups on the first page (not while searching). */
    foot: (@Composable () -> Unit)? = null,
) {
    AnimatedContent(
        targetState = state.open?.takeIf { id -> groups.any { it.id == id } },
        modifier = modifier.fillMaxSize(),
        // into a group from the right, back out to the left: short, and the page never jumps
        transitionSpec = { euPageTransition(into = targetState != null, motion) },
        label = "settings",
    ) { open ->
        val group = groups.firstOrNull { it.id == open }
        if (group == null) FirstPage(groups, state, onBack, title, lead, leadWords, foot)
        else Column(Modifier.fillMaxSize()) {
            EuTopBar(group.title, { if (!state.back()) onBack?.invoke() })
            CompositionLocalProvider(LocalEuSettingsLanding provides EuSettingsLanding(state.focus, state.landing)) {
                if (group.scrolls) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp).euSettingsWidth()) { group.content() }
                else Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) { group.content() }
            }
        }
    }
}

/**
 * A settings page in a wide window: its sentences are read, so they are no wider than a sentence is read at (720 dp), and a row's switch
 * stands at the end of its sentence and not a window's width away. The page still scrolls from anywhere. A phone is never that wide.
 */
// (wrapContentWidth first: the page's column is handed the window's exact width, which a bare widthIn could not narrow)
private fun Modifier.euSettingsWidth(): Modifier = if (EuDesk.active) this.wrapContentWidth(Alignment.Start).widthIn(max = 720.dp) else this

@Composable
private fun FirstPage(
    groups: List<EuSettingsGroup>, state: EuSettingsState, onBack: (() -> Unit)?, title: String,
    lead: (@Composable () -> Unit)?, leadWords: String, foot: (@Composable () -> Unit)?,
) {
    val entries = remember(groups) { EuSettingsSearch.entries(groups) }
    val hits = remember(entries, state.query) { EuSettingsSearch.find(entries, state.query) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        EuTopBar(title, onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp).euSettingsWidth()) {
            EuSearchField(state.query, { state.query = it }, Modifier.fillMaxWidth(), placeholder = "Search settings")
            Spacer(Modifier.height(8.dp))
            val words = state.query.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val leadFound = lead != null && words.isNotEmpty() && words.all { it in leadWords.lowercase() }
            if (lead != null && (state.query.isBlank() || leadFound)) lead()
            if (state.query.isBlank()) {
                for (g in groups) GroupRow(g) { state.go(g.id) }
                if (foot != null) foot()
            } else if (hits.isEmpty() && !leadFound) {
                SelectionContainer { Text("No setting holds “${state.query.trim()}”.", Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
            } else {
                for (h in hits) {
                    val g = groups.first { it.id == h.group }
                    if (h.label == null) GroupRow(g) { state.go(g.id) }
                    else Row(
                        Modifier.fillMaxWidth().clip(EuShapes.Card).clickable { state.go(h.group, h.label) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { Icon(g.icon, contentDescription = null, Modifier.size(20.dp), tint = colors.onSurfaceVariant) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(h.label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                            Text(h.groupTitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** A group on the first page: its icon on a quiet tile, its name, one line of what is inside, the arrow of a row that leads somewhere. */
@Composable
private fun GroupRow(g: EuSettingsGroup, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(EuShapes.Card).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).background(colors.surfaceContainerHigh, EuShapes.Card), contentAlignment = Alignment.Center) {
            Icon(g.icon, contentDescription = null, Modifier.size(22.dp), tint = colors.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(g.title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(g.about, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Icon(EuIcons.Into, contentDescription = null, tint = colors.onSurfaceVariant)
    }
}
