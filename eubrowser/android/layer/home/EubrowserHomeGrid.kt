/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

/*
 * eubrowser's home grid (Jim, 2026-11-22: "a simple eusuite style grid would be a great thing to
 * have here").
 *
 * NOT Firefox's file: it lives in eubrowser/android/layer/home/ and apply.py lays it into the app's
 * source, where ONE call in Firefox's home/ui/Homepage.kt is pointed at [EubrowserHomeGrid] instead
 * of Firefox's own shortcuts section. Everything else about the home screen is Firefox's.
 *
 * What it shows is what Firefox's shortcuts section showed, minus anything paid: the sites the person
 * pinned, then the ones they visit most. As family tiles (a rounded square with the site's icon, the
 * name under it), as many across as the screen holds.
 *
 *   - a tap opens the site; a hold on a tile opens its menu (open in a private tab, pin, edit,
 *     remove, take off the grid, arrange);
 *   - a hold on empty grid space (or "Arrange tiles" in a tile's menu) starts arranging: drag a tile to
 *     move it, × takes it off the grid (nothing is unpinned or deleted), "Add" puts back what was
 *     taken off, pins a bookmark, or adds a site by its address; "Suggested arrangement" is shown when
 *     it can do something, and "Done";
 *   - after a change the family's chip takes it back (docs/FAMILY_UI.md §14): about ten seconds, also
 *     after Done; swiped away it is gone;
 *   - with no site to show, one quiet line says that a hold there arranges and adds.
 *
 * The arrangement (the order, and what was taken off) is kept in the app's own preferences. The
 * sites themselves, pinning, editing and removing stay Firefox's (the same interactor its own
 * section used), so the shortcuts screen and sync see them as before.
 */

package org.mozilla.fenix.home.eubrowser

import android.content.SharedPreferences
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import mozilla.components.concept.storage.BookmarkNode
import mozilla.components.feature.top.sites.TopSite
import mozilla.components.support.ktx.kotlin.isUrl
import mozilla.components.support.ktx.kotlin.toNormalizedUrl
import mozilla.components.ui.icons.R as iconsR
import org.json.JSONArray
import org.json.JSONException
import org.mozilla.fenix.R
import org.mozilla.fenix.components.components
import org.mozilla.fenix.compose.Favicon
import org.mozilla.fenix.ext.components
import org.mozilla.fenix.home.topsites.AddShortcutEntryPoint
import org.mozilla.fenix.home.topsites.AddShortcutSource
import org.mozilla.fenix.home.topsites.TopSiteColors
import org.mozilla.fenix.home.topsites.TopSiteState
import org.mozilla.fenix.home.topsites.TopSitesFavicon
import org.mozilla.fenix.home.topsites.getTopSitesFavicon
import org.mozilla.fenix.home.topsites.interactor.TopSiteInteractor
import org.mozilla.fenix.home.ui.horizontalMargin
import org.mozilla.fenix.theme.FirefoxTheme

/** The family's amber (docs/FAMILY_UI.md): the one colour that says "this can be acted on". */
private val Amber = Color(0xFFD4860A)

private val CellMinWidth = 80.dp
private val CellHeight = 108.dp
private val FaceSize = 60.dp
private val FaviconSize = 32.dp
private val FaceShape = RoundedCornerShape(12.dp)   // the family's Card (FAMILY_UI §21); this layer does not compile eu-look
private const val MIN_COLUMNS = 4
private const val MAX_COLUMNS = 8
private const val BOOKMARKS_OFFERED = 60
private const val REMEMBERED_MAX = 200

/** How long the Undo chip stays: the family's (ui-core's UndoChip). */
private const val CHIP_MS = 10_000L

/** The line of an empty home waits this long: at a start the sites are still being read. */
private const val EMPTY_LINE_AFTER_MS = 1_500L

private const val KEY_ORDER = "eubrowser.home_grid.order"
private const val KEY_HIDDEN = "eubrowser.home_grid.hidden"

/**
 * How the person arranged the grid. Both empty is the suggested arrangement: Firefox's own order
 * (pinned first, then most visited), nothing taken off.
 *
 * @property order Addresses in the order the person put them; sites not listed follow in Firefox's order.
 * @property hidden Addresses taken off the grid. They stay pinned / in history and can be added back.
 */
internal data class HomeArrangement(
    val order: List<String> = emptyList(),
    val hidden: Set<String> = emptySet(),
) {
    val isSuggested: Boolean
        get() = order.isEmpty() && hidden.isEmpty()
}

/** The sites that may be on the grid at all: never a paid one, each address once. */
internal fun ownSites(sites: List<TopSite>): List<TopSite> = sites.filter { it !is TopSite.Provided }.distinctBy { it.url }

/** [sites] as [arrangement] has them: what was taken off is left out, the rest is in the person's order. */
internal fun arranged(sites: List<TopSite>, arrangement: HomeArrangement): List<TopSite> {
    val place = HashMap<String, Int>()
    arrangement.order.forEachIndexed { index, url -> place[url] = index }
    return ownSites(sites)
        .filter { it.url !in arrangement.hidden }
        .withIndex()
        .sortedWith(compareBy({ place[it.value.url] ?: Int.MAX_VALUE }, { it.index }))
        .map { it.value }
}

/** [arrangement] with the tile at [from] put at [to] (positions on the grid as shown). */
internal fun moved(sites: List<TopSite>, arrangement: HomeArrangement, from: Int, to: Int): HomeArrangement {
    val urls = arranged(sites, arrangement).map { it.url }.toMutableList()
    if (from !in urls.indices || to !in urls.indices || from == to) return arrangement
    urls.add(to, urls.removeAt(from))
    return arrangement.copy(order = urls)
}

/** An order that is Firefox's own again is not kept as an order (so "Suggested arrangement" is not offered for it). */
internal fun tidied(sites: List<TopSite>, arrangement: HomeArrangement): HomeArrangement {
    val plain = arrangement.copy(order = emptyList())
    val same = arranged(sites, arrangement).map { it.url } == arranged(sites, plain).map { it.url }
    val tidy = if (same) plain else arrangement
    return tidy.copy(order = tidy.order.take(REMEMBERED_MAX), hidden = tidy.hidden.take(REMEMBERED_MAX).toSet())
}

private fun SharedPreferences.readUrls(key: String): List<String> =
    try {
        val array = JSONArray(getString(key, null) ?: "[]")
        List(array.length()) { array.optString(it) }.filter { it.isNotEmpty() }
    } catch (e: JSONException) {
        emptyList()
    }

private fun SharedPreferences.readArrangement() =
    HomeArrangement(order = readUrls(KEY_ORDER), hidden = readUrls(KEY_HIDDEN).toSet())

private fun SharedPreferences.writeArrangement(arrangement: HomeArrangement) {
    val editor = edit()
    if (arrangement.order.isEmpty()) {
        editor.remove(KEY_ORDER)
    } else {
        editor.putString(KEY_ORDER, JSONArray(arrangement.order).toString())
    }
    if (arrangement.hidden.isEmpty()) {
        editor.remove(KEY_HIDDEN)
    } else {
        editor.putString(KEY_HIDDEN, JSONArray(arrangement.hidden.toList()).toString())
    }
    editor.apply()
}

/** One line of a tile's menu. */
private class TileAction(val title: String, val act: () -> Unit)

/**
 * The home screen's grid of sites. Takes exactly what Firefox's own shortcuts section took, so the
 * call in Homepage.kt changes by its name only.
 *
 * @param state The sites to show (Firefox's own list: pinned, then most visited).
 * @param showHeader Firefox's section title; the grid has none.
 * @param interactor Firefox's own handlers for opening, pinning, editing and removing a site.
 * @param onTopSitesItemBound Invoked once per tile drawn, as Firefox's section did.
 * @param onAddShortcutClicked Firefox's own "add shortcut" sheet; the grid has its own "Add".
 */
@Composable
@Suppress("UNUSED_PARAMETER", "LongMethod", "CyclomaticComplexMethod")
internal fun EubrowserHomeGrid(
    state: TopSiteState,
    showHeader: Boolean,
    interactor: TopSiteInteractor,
    onTopSitesItemBound: () -> Unit,
    onAddShortcutClicked: () -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { context.components.settings.preferences }
    var arrangement by remember { mutableStateOf(preferences.readArrangement()) }
    var arranging by rememberSaveable { mutableStateOf(false) }
    val undo = remember { mutableStateListOf<HomeArrangement>() }
    var beforeDrag by remember { mutableStateOf<HomeArrangement?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var addingSite by rememberSaveable { mutableStateOf(false) }

    val sites = remember(state.topSites) { ownSites(state.topSites) }
    val shown = remember(sites, arrangement) { arranged(sites, arrangement) }
    val takenOff = remember(sites, arrangement) { sites.filter { it.url in arrangement.hidden } }

    // Every finished change goes through here: remembered for the Undo chip, kept, drawn.
    val keep: (HomeArrangement, HomeArrangement) -> Unit = { next, before ->
        val tidy = tidied(sites, next)
        if (tidy != before) undo.add(before)
        arrangement = tidy
        preferences.writeArrangement(tidy)
    }
    val takeOff: (TopSite) -> Unit = { site -> keep(arrangement.copy(hidden = arrangement.hidden + site.url), arrangement) }
    val pin: (String, String) -> Unit = { title, url ->
        interactor.onSaveShortcut(
            title = title,
            url = url,
            source = AddShortcutSource.MANUAL,
            entryPoint = AddShortcutEntryPoint.HOMEPAGE,
        )
    }

    val privateTab = stringResource(R.string.bookmark_menu_open_in_private_tab_button)
    val edit = stringResource(R.string.top_sites_edit_top_site)
    val unpin = stringResource(R.string.remove_top_site)
    val forget = stringResource(R.string.delete_from_history)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalMargin)) {
        BoxWithConstraints(
            modifier =
                Modifier.fillMaxWidth()
                    // A hold on the grid's own ground, between or beside the tiles (a tile takes its own hold).
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { arranging = true }) }
                    .padding(vertical = 8.dp)
        ) {
            val columns = (maxWidth / CellMinWidth).toInt().coerceIn(MIN_COLUMNS, MAX_COLUMNS)
            val cellWidth = maxWidth / columns

            SiteTiles(
                shown = shown,
                columns = columns,
                cellWidth = cellWidth,
                arranging = arranging,
                onDragStart = { beforeDrag = arrangement },
                onMove = { from, to -> arrangement = moved(sites, arrangement, from, to) },
                onDragEnd = {
                    beforeDrag?.let { before -> keep(arrangement, before) }
                    beforeDrag = null
                },
            ) { site ->
                val pinned = site is TopSite.Pinned || site is TopSite.Default
                val actions = buildList {
                    add(TileAction(privateTab) { interactor.onOpenInPrivateTabClicked(site) })
                    if (!pinned) add(TileAction("Pin") { pin(site.title ?: site.url, site.url) })
                    add(TileAction(edit) { interactor.onEditTopSiteClicked(site) })
                    if (pinned) {
                        add(TileAction(unpin) { interactor.onRemoveTopSiteClicked(site) })
                    } else {
                        add(TileAction("Take off the grid") { takeOff(site) })
                        add(TileAction(forget) { interactor.onRemoveTopSiteClicked(site) })
                    }
                    add(TileAction("Arrange tiles") { arranging = true })
                }

                SiteTile(
                    site = site,
                    pinned = pinned,
                    colors = state.colors,
                    arranging = arranging,
                    actions = actions,
                    onOpen = { interactor.onSelectTopSite(topSite = site, position = state.topSites.indexOf(site)) },
                    onHold = { interactor.onTopSiteLongClicked(site) },
                    onTakeOff = { takeOff(site) },
                    onBound = onTopSitesItemBound,
                )
            }

            if (shown.isEmpty() && !arranging) EmptyLine(color = state.colors.titleTextColor)
        }

        if (arranging) {
            ArrangeBar(
                canReturn = !arrangement.isSuggested,
                onAdd = { adding = true },
                onSuggested = { keep(HomeArrangement(), arrangement) },
                onDone = { arranging = false },
            )
        }

        if (undo.isNotEmpty()) {
            LaunchedEffect(undo.toList()) {
                delay(CHIP_MS)
                undo.clear()
            }
            UndoChip(
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp, bottom = 8.dp),
                onUndo = {
                    val before = undo.removeAt(undo.lastIndex)
                    arrangement = before
                    preferences.writeArrangement(before)
                },
                onDismiss = { undo.clear() },
            )
        }
    }

    if (adding) {
        AddDialog(
            takenOff = takenOff,
            onGrid = remember(sites) { sites.mapTo(HashSet()) { it.url } },
            onAddBack = { site -> keep(arrangement.copy(hidden = arrangement.hidden - site.url), arrangement) },
            onAddBookmark = pin,
            onAddSite = {
                adding = false
                addingSite = true
            },
            onDismiss = { adding = false },
        )
    }

    if (addingSite) {
        AddSiteDialog(
            onAdd = { title, url ->
                // An address that was taken off before comes back with it.
                if (url in arrangement.hidden) keep(arrangement.copy(hidden = arrangement.hidden - url), arrangement)
                pin(title, url)
                addingSite = false
            },
            onDismiss = { addingSite = false },
        )
    }
}

/** The tiles, each in its cell; while arranging, a tile follows the finger and the others make room. */
@Composable
@Suppress("LongParameterList")
private fun SiteTiles(
    shown: List<TopSite>,
    columns: Int,
    cellWidth: Dp,
    arranging: Boolean,
    onDragStart: () -> Unit,
    onMove: (Int, Int) -> Unit,
    onDragEnd: () -> Unit,
    tile: @Composable (TopSite) -> Unit,
) {
    val density = LocalDensity.current
    val cellW = with(density) { cellWidth.toPx() }
    val cellH = with(density) { CellHeight.toPx() }
    val rows = ((shown.size + columns - 1) / columns).coerceAtLeast(1) // an empty home keeps a row to hold on

    val current by rememberUpdatedState(shown)
    val dragStart by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onMove)
    val dragEnd by rememberUpdatedState(onDragEnd)
    var heldUrl by remember { mutableStateOf<String?>(null) }
    var heldAt by remember { mutableStateOf(Offset.Zero) }

    Box(modifier = Modifier.fillMaxWidth().height(CellHeight * rows)) {
        shown.forEachIndexed { index, site ->
            key(site.url) {
                val url = site.url
                val cell = IntOffset((index % columns * cellW).roundToInt(), (index / columns * cellH).roundToInt())
                val resting by animateIntOffsetAsState(targetValue = cell, label = "eubrowser home tile")
                val held = heldUrl == url

                Box(
                    modifier =
                        Modifier.zIndex(if (held) 1f else 0f)
                            .offset { if (held) IntOffset(heldAt.x.roundToInt(), heldAt.y.roundToInt()) else resting }
                            .size(width = cellWidth, height = CellHeight)
                            .then(
                                if (arranging) {
                                    Modifier.pointerInput(url, columns, cellW) {
                                        detectDragGestures(
                                            onDragStart = { _ ->
                                                val at = current.indexOfFirst { it.url == url }.coerceAtLeast(0)
                                                heldAt = Offset(at % columns * cellW, at / columns * cellH)
                                                heldUrl = url
                                                dragStart()
                                            },
                                            onDragEnd = {
                                                heldUrl = null
                                                dragEnd()
                                            },
                                            onDragCancel = {
                                                heldUrl = null
                                                dragEnd()
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                heldAt += amount
                                                val from = current.indexOfFirst { it.url == url }
                                                val column = ((heldAt.x + cellW / 2) / cellW).toInt().coerceIn(0, columns - 1)
                                                val row = ((heldAt.y + cellH / 2) / cellH).toInt().coerceAtLeast(0)
                                                val to = (row * columns + column).coerceIn(0, current.lastIndex.coerceAtLeast(0))
                                                if (from >= 0 && to != from) move(from, to)
                                            },
                                        )
                                    }
                                } else {
                                    Modifier
                                }
                            )
                ) {
                    tile(site)
                }
            }
        }
    }
}

/** One site: its icon on a rounded square, its name under it. */
@Composable
@Suppress("LongParameterList", "LongMethod")
private fun SiteTile(
    site: TopSite,
    pinned: Boolean,
    colors: TopSiteColors,
    arranging: Boolean,
    actions: List<TileAction>,
    onOpen: () -> Unit,
    onHold: () -> Unit,
    onTakeOff: () -> Unit,
    onBound: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val name = site.title?.takeIf { it.isNotBlank() } ?: site.url

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier =
                Modifier.fillMaxSize()
                    .then(
                        if (arranging) {
                            Modifier
                        } else {
                            Modifier.combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onOpen,
                                onLongClick = {
                                    onHold()
                                    menuOpen = true
                                },
                            )
                        }
                    ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            Box(
                modifier =
                    Modifier.size(FaceSize)
                        .clip(FaceShape)
                        .background(colors.faviconCardBackgroundColor)
                        .then(if (arranging) Modifier.border(width = 1.5.dp, color = Amber, shape = FaceShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                SiteFavicon(site = site)

                if (pinned && !arranging) {
                    Icon(
                        painter = painterResource(id = iconsR.drawable.mozac_ic_pin_8),
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                        tint = Amber,
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = name,
                modifier = Modifier.padding(horizontal = 4.dp),
                color = colors.titleTextColor,
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                style = FirefoxTheme.typography.caption,
            )
        }

        if (arranging) {
            Box(
                modifier =
                    Modifier.align(Alignment.TopEnd)
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable(onClickLabel = "Take $name off the grid", onClick = onTakeOff),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(id = iconsR.drawable.mozac_ic_cross_20),
                        contentDescription = "Take $name off the grid",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(text = action.title) },
                    onClick = {
                        menuOpen = false
                        action.act()
                    },
                )
            }
        }
    }

    LaunchedEffect(Unit) { onBound() }
}

@Composable
private fun SiteFavicon(site: TopSite) {
    when (val favicon = getTopSitesFavicon(site)) {
        is TopSitesFavicon.ImageUrl -> Favicon(url = site.url, size = FaviconSize, imageUrl = favicon.imageUrl)
        is TopSitesFavicon.Drawable -> Favicon(size = FaviconSize, imageResource = favicon.drawableResId)
    }
}

/** What arranging offers, under the grid. Nothing is shown that could not do anything. */
@Composable
@Suppress("LongParameterList")
private fun ArrangeBar(
    canReturn: Boolean,
    onAdd: () -> Unit,
    onSuggested: () -> Unit,
    onDone: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tonal(text = "Add", onClick = onAdd)
        if (canReturn) Tonal(text = "Suggested arrangement", onClick = onSuggested)
        Tonal(text = "Done", onClick = onDone)
    }
}

/** The family's chip (eu-look's EuChip): a pill that takes the last change back; swiped sideways it goes. */
@Composable
private fun UndoChip(modifier: Modifier, onUndo: () -> Unit, onDismiss: () -> Unit) {
    var swipe by remember { mutableStateOf(0f) }
    val dismiss by rememberUpdatedState(onDismiss)
    Surface(
        onClick = onUndo,
        modifier =
            modifier
                .offset { IntOffset(swipe.roundToInt(), 0) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = { if (abs(swipe) > 80.dp.toPx()) dismiss() else swipe = 0f },
                        onDragCancel = { swipe = 0f },
                    ) { _, amount -> swipe += amount }
                },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = "Undo",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
        )
    }
}

/** What an empty home says, quietly; gone once there is a site. The hold itself is the ground's, under it. */
@Composable
private fun EmptyLine(color: Color) {
    val ready by
        produceState(initialValue = false) {
            delay(EMPTY_LINE_AFTER_MS)
            value = true
        }
    if (!ready) return
    Box(modifier = Modifier.fillMaxWidth().height(CellHeight), contentAlignment = Alignment.Center) {
        Text(
            text = "Hold here to arrange tiles or add a site",
            color = color.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            style = FirefoxTheme.typography.caption,
        )
    }
}

/** The family's ordinary button: tonal, in amber (docs/FAMILY_UI.md, the button weight rule). */
@Composable
private fun Tonal(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        colors =
            ButtonDefaults.filledTonalButtonColors(
                containerColor = Amber.copy(alpha = 0.22f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Text(text = text, maxLines = 1)
    }
}

/** "Add": a site by its address, what was taken off the grid, and the person's bookmarks (newest first). */
@Composable
@Suppress("LongParameterList", "LongMethod")
private fun AddDialog(
    takenOff: List<TopSite>,
    onGrid: Set<String>,
    onAddBack: (TopSite) -> Unit,
    onAddBookmark: (String, String) -> Unit,
    onAddSite: () -> Unit,
    onDismiss: () -> Unit,
) {
    val storage = components.core.bookmarksStorage
    val bookmarks by
        produceState(initialValue = emptyList<BookmarkNode>(), key1 = storage) {
            value = withContext(Dispatchers.IO) { storage.getRecentBookmarks(BOOKMARKS_OFFERED).getOrDefault(emptyList()) }
        }
    val offered = bookmarks.filter { node -> node.url?.let { it !in onGrid } == true }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(vertical = 12.dp)) {
                Column(modifier = Modifier.weight(weight = 1f, fill = false).verticalScroll(rememberScrollState())) {
                    AddRow(title = "A site by its address…", url = null, onClick = onAddSite)

                    if (takenOff.isNotEmpty()) {
                        AddHeading(text = "Taken off the grid")
                        takenOff.forEach { site ->
                            key(site.url) {
                                AddRow(title = site.title?.takeIf { it.isNotBlank() } ?: site.url, url = site.url) { onAddBack(site) }
                            }
                        }
                    }

                    if (offered.isNotEmpty()) {
                        AddHeading(text = stringResource(R.string.home_bookmarks_title))
                        offered.forEach { node ->
                            val url = node.url.orEmpty()
                            key(node.guid) {
                                AddRow(title = node.title?.takeIf { it.isNotBlank() } ?: url, url = url) {
                                    onAddBookmark(node.title?.takeIf { it.isNotBlank() } ?: url, url)
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Tonal(text = "Done", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun AddHeading(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = FirefoxTheme.typography.caption,
    )
}

@Composable
private fun AddRow(title: String, url: String?, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (url != null) {
            Favicon(url = url, size = 24.dp)
        } else {
            Icon(
                painter = painterResource(id = iconsR.drawable.mozac_ic_plus_24),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = Amber,
            )
        }

        Spacer(modifier = Modifier.width(16.dp))

        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
            style = FirefoxTheme.typography.body2,
        )
    }
}

/** A site by its address: pinned, as Firefox's own "add shortcut" does it. */
@Composable
private fun AddSiteDialog(onAdd: (String, String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf("") }
    val typed = address.trim()
    val valid = typed.isNotEmpty() && typed.isUrl()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Add a site") },
        text = {
            Column {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(text = "Address") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(text = "Name") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Tonal(text = "Add", enabled = valid) {
                val url = typed.toNormalizedUrl()
                onAdd(name.trim().ifEmpty { url }, url)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(text = "Cancel") } },
    )
}
