package com.eumeter.euinstaller.shared

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.core.Picture
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuOutlinedTextField
import com.eumeter.look.EuSection
import com.eumeter.look.EuShapes
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuThemeRow
import com.eumeter.look.EuTonesRow
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.eumeter.look.EuSearchField

const val SOURCE = "https://github.com/jimbonesgit/eusuite"

enum class Place(val label: String, val icon: ImageVector) { APPS("Apps", Icons.Outlined.Apps), UPDATES("Updates", Icons.Outlined.SystemUpdateAlt), SETTINGS("Settings", EuIcons.Settings) }

/** The app whose page a family link asks for (eu://euinstaller/app/eubooks); null for anything else. */
fun pageAsked(link: String?): String? = com.eumeter.common.EuLink.parse(link)
    ?.takeIf { it.app == com.eumeter.common.EuApps.EUINSTALLER.name && it.kind == "app" }?.let { com.eumeter.common.EuApps.byName(it.id)?.name }

/**
 * THE STORE: Apps, Updates and Settings (Jim, 2026-12-20: "Navigation more like normal"), along the foot of a phone
 * and down the side of a wide screen; an app's page over any of them. [start]: an app whose page is asked for (another
 * app's link, [pageAsked]); [onStart] says it was taken, so it is not asked again.
 */
@Composable
fun StoreApp(ui: StoreUi, host: StoreHost, start: String? = null, onStart: () -> Unit = {}) {
    var place by rememberSaveable { mutableStateOf(Place.APPS) }
    var page by rememberSaveable { mutableStateOf(start) }
    LaunchedEffect(start) { if (start != null) { page = start; onStart() } }
    var asked by rememberSaveable { mutableStateOf("") }
    val tv = host.device == Device.TV
    val first = remember { FocusRequester() }
    // each place keeps where it was scrolled to while a page is open over it
    val scrolls = Place.entries.associateWith { rememberScrollState() }
    // on a TV the remote starts somewhere: at the first thing that can be pressed
    LaunchedEffect(tv, page, place, ui.items.isEmpty()) { if (tv) runCatching { first.requestFocus() } }
    host.Back(page != null || place != Place.APPS || asked.isNotEmpty()) {
        when { page != null -> page = null; asked.isNotEmpty() && place == Place.APPS -> asked = ""; else -> place = Place.APPS }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = tv || maxWidth >= 720.dp
        val shown = page?.let { ui.item(it) }
        val go = { p: Place -> page = null; place = p }
        Row(Modifier.fillMaxSize()) {
            if (wide) NavigationRail(Modifier.fillMaxHeight(), containerColor = MaterialTheme.colorScheme.background) {
                Spacer(Modifier.height(if (tv) 24.dp else 8.dp))
                Place.entries.forEach { p ->
                    NavigationRailItem(place == p && shown == null, { go(p) }, { PlaceIcon(p, ui) }, Modifier.seen(tv), label = { EuLabel(p.label) })
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (shown != null) AppPage(shown, ui, host, first, onBack = { page = null }, onApp = { a -> if (ui.item(a) != null) page = a })
                    else when (place) {
                        Place.APPS -> Apps(ui, host, scrolls.getValue(place), asked, { asked = it }, first) { page = it }
                        Place.UPDATES -> Updates(ui, host, scrolls.getValue(place), first) { page = it }
                        Place.SETTINGS -> Settings(ui, host, scrolls.getValue(place), first)
                    }
                }
                if (!wide) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Place.entries.forEach { p -> NavigationBarItem(place == p && shown == null, { go(p) }, { PlaceIcon(p, ui) }, label = { EuLabel(p.label) }) }
                }
            }
        }
    }
}

@Composable
private fun PlaceIcon(p: Place, ui: StoreUi) {
    val n = if (p == Place.UPDATES) ui.updates.size else 0
    BadgedBox({ if (n > 0) Badge(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) { Text("$n") } }) { Icon(p.icon, contentDescription = null) }
}

/** A place's page: its bar, and what is in it, no wider than it reads well. */
@Composable
private fun PlacePage(title: String, tv: Boolean, scroll: ScrollState, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        EuTopBar(title, onBack = null, actions = { actions() })
        Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
            // (a TV may cut off its edges, so its page keeps further in)
            Column(Modifier.widthIn(max = 860.dp).fillMaxWidth().padding(horizontal = if (tv) 48.dp else 16.dp, vertical = if (tv) 24.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

@Composable
private fun Apps(ui: StoreUi, host: StoreHost, scroll: ScrollState, asked: String, onAsk: (String) -> Unit, first: FocusRequester, onApp: (String) -> Unit) {
    val tv = host.device == Device.TV
    PlacePage("euinstaller", tv, scroll, actions = { CheckIcon(ui, host) }) {
        Notices(ui, host)
        if (!tv) EuSearchField(asked, onAsk, Modifier.fillMaxWidth(), placeholder = "Search the apps and what they do")
        val words = asked.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        var at = 0
        val row: @Composable (Item) -> Unit = { i ->
            AppRow(i, ui, host, if (at++ == 0) Modifier.focusRequester(first) else Modifier, why = if (words.isEmpty()) null else ui.book?.pages?.get(i.app)?.let { found(it, words) }) { onApp(i.app) }
        }
        if (words.isNotEmpty()) {
            val hits = ui.items.map { it to rank(it, ui, words) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
            hits.forEach { row(it) }
            if (hits.isEmpty()) Quiet("No app here has “${asked.trim()}” in its page.")
            return@PlacePage
        }
        val here = ui.items.filter { it.kind != null }
        val sections = ui.book?.sections ?: listOf("The family" to here.map { it.app })
        val listed = sections.flatMap { it.second }.toSet()
        (sections + listOf("More" to here.map { it.app }.filter { it !in listed })).forEach { (title, apps) ->
            val rows = apps.mapNotNull { a -> here.firstOrNull { it.app == a } }
            if (rows.isNotEmpty()) { Spacer(Modifier.height(4.dp)); EuSection(title); rows.forEach { row(it) } }
        }
        val elsewhere = ui.items.filter { it.kind == null }
        if (elsewhere.isNotEmpty() && !tv) {
            Spacer(Modifier.height(4.dp))
            EuSection(if (host.device == Device.PHONE) "On a computer" else "On a phone",
                about = if (host.device == Device.PHONE) "These run on a computer; get them with euinstaller there." else "These run on a phone; get them with euinstaller there.")
            elsewhere.forEach { row(it) }
        }
        // the very first time there is nothing kept to show while the list is on its way, or when it cannot be had
        if (ui.items.isEmpty()) {
            Quiet(if (ui.checking) "Reading what there is to get" else "The apps, their pages and pictures come from the internet the first time. After that they are kept here.")
            if (ui.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            else FilledTonalButton({ host.check() }, (if (tv) Modifier.focusRequester(first) else Modifier).seen(tv)) { EuLabel("Try again") }
        }
    }
}

/** How well an app answers the words asked for: its name, its line, then anything on its page. Every word must be found. */
private fun rank(i: Item, ui: StoreUi, words: List<String>): Int {
    val page = ui.book?.pages?.get(i.app)
    val all = page?.let { p -> (p.about + p.groups.flatMap { g -> g.second.map { it.title + " " + it.text } } + p.custom.map { it.title + " " + it.text } + p.together.map { it.text }).joinToString(" ").lowercase() }.orEmpty()
    var sum = 0
    for (w in words) sum += when { i.name.startsWith(w) -> 100; w in i.name -> 60; w in i.line.lowercase() -> 30; w in all -> 10; else -> return 0 }
    return sum
}

/** The thing on the page that has the words, to show under a search's row. */
private fun found(p: com.eumeter.euinstaller.core.StorePage, words: List<String>): String? =
    (p.groups.flatMap { it.second } + p.custom).firstOrNull { t -> (t.title + " " + t.text).lowercase().let { x -> words.all { it in x } } }?.title

@Composable
private fun Updates(ui: StoreUi, host: StoreHost, scroll: ScrollState, first: FocusRequester, onApp: (String) -> Unit) {
    val tv = host.device == Device.TV
    PlacePage("Updates", tv, scroll) {
        Notices(ui, host)
        val due = ui.updates
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(when {
                    ui.checking && ui.items.isEmpty() -> "Checking for updates"
                    due.size == 1 -> "1 update"
                    due.isNotEmpty() -> "${due.size} updates"
                    ui.have.isEmpty() || ui.items.none { it.kind != null } -> "No app of the family is listed yet"
                    ui.items.any { it.whenClosed } -> ui.items.count { it.whenClosed }.let { n -> if (n == 1) "1 update is ready" else "$n updates are ready" }
                    else -> "Everything is up to date"
                }, style = MaterialTheme.typography.titleLarge)
                Quiet(if (ui.checking && ui.items.isNotEmpty()) "Checking for changes" else lastLooked(ui))
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton({ host.check() }, Modifier.focusRequester(first).seen(tv), enabled = !ui.checking) { EuLabel("Check for updates") }
        }
        if (ui.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (due.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            if (due.size > 1) FilledTonalButton({ host.install(due.map { it.app }) }, Modifier.seen(tv), enabled = ui.mayInstall && due.any { !ui.busy(it.app) }) { EuLabel("Update all") }
            due.forEach { i ->
                AppRow(i, ui, host) { onApp(i.app) }
                // what the update brings, without opening the page
                ui.book?.pages?.get(i.app)?.news?.filter { newer(it.date, i) }?.flatMap { it.items }?.take(3)?.forEach { Quiet("• $it", Modifier.padding(start = 60.dp)) }
            }
        }
        val closing = ui.items.filter { it.whenClosed }
        if (closing.isNotEmpty()) {
            Spacer(Modifier.height(8.dp)); EuSection("Ready, waiting for the app to be closed"); closing.forEach { i -> AppRow(i, ui, host) { onApp(i.app) } }
        }
        val own = ui.own
        if (own.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            EuSection("Your own builds", about = "${own.size} ${if (own.size == 1) "app" else "apps"} here came from a build of your own, as new as the public one. " +
                "They take the next public build by themselves. Or take today's now, and nothing you keep in them changes.")
            FilledTonalButton({ host.install(own.map { it.app }) }, Modifier.seen(tv), enabled = ui.mayInstall && own.any { !ui.busy(it.app) }) { EuLabel("Take the public builds") }
        }
        val rest = ui.have.filter { it !in due && it !in closing }
        if (rest.isNotEmpty()) {
            Spacer(Modifier.height(8.dp)); EuSection("On ${host.device.here}"); rest.forEach { i -> AppRow(i, ui, host) { onApp(i.app) } }
        }
        // what went on, and when: updates that go on by themselves say so here and nowhere else (no notification, no mark)
        if (ui.lately.isNotEmpty()) {
            Spacer(Modifier.height(8.dp)); EuSection("Lately")
            Copyable(tv) { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { ui.lately.forEach { Quiet(it) } } }
        }
    }
}

@Composable
private fun Settings(ui: StoreUi, host: StoreHost, scroll: ScrollState, first: FocusRequester) {
    val tv = host.device == Device.TV
    PlacePage("Settings", tv, scroll) {
        EuSection("Updates")
        // (a TV's remote starts here)
        Box(Modifier.focusRequester(first)) { Column { host.Settings() } }
        HorizontalDivider()
        EarlyBuilds(ui, host)
        HorizontalDivider()
        EuSection("Look")
        EuThemeRow(Modifier.seen(tv), device = if (tv) "TV" else host.device.word)
        EuTonesRow(Modifier.seen(tv))
        HorizontalDivider()
        EuSection("About")
        Copyable(tv) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Quiet(host.self)
                if (ui.release.isNotEmpty()) Quiet("The newest release is ${ui.release}.")
                if (ui.early && ui.earlyRelease.isNotEmpty()) Quiet("The newest early builds are ${ui.earlyRelease}.")
                Quiet("Everything comes from github.com/jimbonesgit/eusuite. Each file, page and picture is checked against the family's signed list before it is used. " +
                    "No account, and nothing about you is sent.")
            }
        }
        if (!tv) {
            EuNavRow("Every release", { host.link("$SOURCE/releases") }, about = "Older versions too, with their checksums.")
            EuNavRow("The source", { host.link(SOURCE) }, about = "All of it is open. Take it, change it, or have your own AI agent change it to your own way of working.")
            EuNavRow("Say what is wrong, or what is missing", { host.link("$SOURCE/issues") }, about = "Opens the family's page for that.")
        }
    }
}

/** Said on every device in the same words, before the switch is pressed either way. */
const val EARLY_ABOUT = "They are newer, less tested and may have faults: for people who help try them out."
const val EARLY_STAYS = "Switched off again, nothing goes back by itself: an app already on an early build stays on it until a newer public one comes, and then takes that. " +
    "It is best left so. Android refuses an older version over a newer one, and on any device an older version may not be able to read what a newer one has written."

const val EARLY_NONE = "No early builds are out at the moment. You get the public ones as before."

/** "Try early builds" (Jim, 2026-12-25): off unless a person switches it on here, on this device alone. */
@Composable
private fun EarlyBuilds(ui: StoreUi, host: StoreHost) {
    val tv = host.device == Device.TV
    EuSwitchRow("Try early builds", ui.early, { host.tryEarly(it) }, modifier = Modifier.seen(tv),
        about = EARLY_ABOUT + if (host.device == Device.COMPUTER) " Changing this asks for your password." else "")
    val here = ui.items.filter { it.onEarly }
    if (ui.early || here.isNotEmpty()) Copyable(tv) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (here.isNotEmpty()) Quiet("On an early build here: ${here.joinToString(", ") { it.name }}.")
            ui.earlySaid?.let { Quiet(it) }
            Quiet(EARLY_STAYS)
        }
    }
}

/** What stands above everything while it matters: installing not allowed yet, something went wrong, an app going on now. */
@Composable
private fun Notices(ui: StoreUi, host: StoreHost) {
    val tv = host.device == Device.TV
    if (!ui.mayInstall) {
        EuNavRow("Allow euinstaller to install apps", { host.allowInstalling() }, Modifier.seen(tv), about = "Android asks this once. Until then nothing can be installed or updated.")
        HorizontalDivider()
    }
    ui.trouble?.let { Copyable(tv) { Text(it, style = MaterialTheme.typography.bodyMedium, color = if (ui.quiet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error) } }
    ui.said?.let { Copyable(tv) { Quiet(it) } }
}

@Composable
private fun CheckIcon(ui: StoreUi, host: StoreHost) {
    IconButton({ host.check() }, Modifier.seen(host.device == Device.TV), enabled = !ui.checking) { Icon(Icons.Outlined.Refresh, "Check for updates") }
}

@Composable
internal fun AppRow(i: Item, ui: StoreUi, host: StoreHost, modifier: Modifier = Modifier, why: String? = null, onPage: () -> Unit) {
    val tv = host.device == Device.TV
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).seen(tv).clip(EuShapes.Card).clickable(onClickLabel = "Open ${i.name}'s page", onClick = onPage).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(i, ui, host, 48.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(i.name, style = MaterialTheme.typography.bodyLarge)
                    Text(why ?: i.line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    state(i)?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = if (i.kind == Kind.UPDATE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Spacer(Modifier.width(8.dp))
            Act(i, ui, host)
        }
        Going(i, ui, Modifier.padding(start = 60.dp))
    }
}

/** What a row says of the app's state; nothing for one that is not here or cannot be. */
internal fun state(i: Item): String? = when {
    // (never left hunting: what is still running is named, with or without a window, where the app says so)
    i.whenClosed -> i.running.ifEmpty { "Goes on when you close ${i.name}" }
    i.waiting -> "Waits for you to allow it"
    i.kind == Kind.UPDATE -> "Update of ${day(i.built)}" + if (i.early) ", early build" else ""
    i.kind == Kind.UP_TO_DATE || i.kind == Kind.NEWER_HERE -> "Up to date" + if (i.onEarly) ", early build" else ""
    i.kind == Kind.GET && i.early -> "Early build"
    i.kind == Kind.NEEDS_ANDROID -> "Needs a newer Android"
    else -> null
}

/** The one thing to press for an app: Get, Update, Allow, Open, or Stop while it is going on. */
@Composable
internal fun Act(i: Item, ui: StoreUi, host: StoreHost, big: Boolean = false, focus: Modifier = Modifier) {
    val m = focus.seen(host.device == Device.TV).then(if (big) Modifier.widthIn(min = 140.dp) else Modifier)
    when {
        ui.busy(i.app) && !(if (ui.now == i.app) ui.canStop else ui.canUnqueue) -> Unit
        ui.busy(i.app) -> TextButton({ host.stop(i.app) }, m) { EuLabel("Stop") }
        i.waiting -> FilledTonalButton({ host.allow(i.app) }, m) { EuLabel("Allow") }
        i.kind == Kind.UPDATE && !i.whenClosed -> FilledTonalButton({ host.install(listOf(i.app)) }, m, enabled = ui.mayInstall) { EuLabel("Update") }
        i.kind == Kind.GET -> FilledTonalButton({ host.install(listOf(i.app)) }, m, enabled = ui.mayInstall) { EuLabel("Get") }
        // an update that waits for the app to be closed: the app is asked to quit (its own Quit), and the update goes on
        i.whenClosed && i.canClose && host.close != null -> FilledTonalButton({ host.close?.invoke(i.app) }, m, enabled = ui.asking == null && ui.now == null) { EuLabel(if (ui.asking == i.app) "Asking" else i.closeWord) }
        i.canOpen && big -> FilledTonalButton({ host.open(i.app) }, m) { EuLabel("Open") }
        i.canOpen -> TextButton({ host.open(i.app) }, m) { EuLabel("Open") }
    }
}

/** How far an app being put on is. */
@Composable
internal fun Going(i: Item, ui: StoreUi, modifier: Modifier = Modifier) {
    if (!ui.busy(i.app)) return
    Column(modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        if (ui.now != i.app) { Quiet("Waits its turn"); return@Column }
        val p = ui.progress
        Quiet((ui.doing ?: "Working") + if (p != null && i.size > 0) ", ${(p * 100).toInt()}% of ${size(i.size)}" else "")
        if (p != null) LinearProgressIndicator({ p }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

/** An app's own icon as its page carries it; its first letters on the family's ground until it is here. */
@Composable
internal fun AppIcon(i: Item, ui: StoreUi, host: StoreHost, side: Dp) {
    val image = picture(ui.book?.pages?.get(i.app)?.icon, host)
    val shape = RoundedCornerShape(side * 0.22f)   // the family's icon tile (FAMILY_UI §18)
    Box(Modifier.size(side).clip(shape).background(Color(0xFF0D0A08)).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shape), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(i.name.removePrefix("eu").take(2), style = MaterialTheme.typography.titleMedium, color = com.eumeter.look.EuPalette.LogoAmber)
    }
}

/** A picture of the store, read off the screen's thread; null until it is here, and when it cannot be had. */
@Composable
internal fun picture(p: Picture?, host: StoreHost): ImageBitmap? {
    var got by remember(p?.sha256) { mutableStateOf(p?.let { Seen.get(it.sha256) }) }
    LaunchedEffect(p?.sha256) {
        if (p != null && got == null) got = withContext(Dispatchers.IO) { host.picture(p)?.let(host::decode) }?.also { Seen.put(p.sha256, it) }
    }
    return got
}

/** The pictures last drawn, a few at a time (one screen of a phone is 10 MB unpacked). */
private object Seen {
    private const val MOST = 24
    private val kept = LinkedHashMap<String, ImageBitmap>(16, 0.75f, true)
    @Synchronized fun get(k: String) = kept[k]
    @Synchronized fun put(k: String, v: ImageBitmap) { kept[k] = v; while (kept.size > MOST) kept.remove(kept.keys.first()) }
}

@Composable
internal fun Quiet(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** On a TV, where the remote is: a line round what OK would press (a phone needs none, and gets none). */
@Composable
internal fun Modifier.seen(tv: Boolean): Modifier {
    if (!tv) return this
    var on by remember { mutableStateOf(false) }
    return onFocusChanged { on = it.hasFocus }
        .border(2.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, EuShapes.Sheet).padding(4.dp)
}

/** Text that can be copied; on a TV something the remote can stop at instead, so a long page scrolls under it. */
@Composable
internal fun Copyable(tv: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (tv) Box(modifier.seen(true).focusable()) { content() } else SelectionContainer(modifier) { content() }
}

/** A day as the family writes it: 2026/12/20. */
fun day(ms: Long): String = java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.ROOT).format(java.util.Date(ms))
internal fun day(iso: String): String = iso.replace('-', '/')
internal fun size(bytes: Long): String = if (bytes < 1_000_000) "${(bytes + 999) / 1000} KB" else "${(bytes + 999_999) / 1_000_000} MB"

/** News of a day after this device last put the app on: what an update would bring. The day itself is not claimed. */
internal fun newer(date: String, i: Item): Boolean =
    i.kind == Kind.UPDATE && i.installedAt > 0 && date > java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(i.installedAt))

internal fun lastLooked(ui: StoreUi): String {
    if (ui.lastCheck == 0L) return "Not checked yet"
    val min = (System.currentTimeMillis() - ui.lastCheck) / 60_000
    return when { min < 1 -> "Checked just now"; min < 60 -> "Checked $min min ago"; min < 48 * 60 -> "Checked ${min / 60} h ago"; else -> "Checked ${day(ui.lastCheck)}" }
}

/** A phone's or a TV's Settings: what is still asked at an install, and by whom ([quiet]: this Android updates unasked, 12 on). */
@Composable
fun AsksWords(tv: Boolean, quiet: Boolean) {
    Copyable(tv) {
        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Quiet("A new app: Android asks, every time.")
            Quiet(if (quiet) "An update: no question once euinstaller is the app's installer. An app put on another way asks once, and not again."
                  else "An update: this Android asks every time. From Android 12 on, updates go on by themselves.")
            Quiet("Play Protect is Google's, not Android's: it may still ask to scan a build it has not seen before. No app can answer that for you, and euinstaller never switches it off.")
            Quiet("Every file is checked against the family's signed list and the family's key first, asked or not. What went on is under Updates, Lately.")
        }
    }
}
