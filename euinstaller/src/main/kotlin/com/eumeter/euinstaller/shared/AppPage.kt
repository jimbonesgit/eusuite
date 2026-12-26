package com.eumeter.euinstaller.shared

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.core.Picture
import com.eumeter.euinstaller.core.StorePage
import com.eumeter.euinstaller.core.Titled
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuFoldHeader
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSection
import com.eumeter.look.EuShapes
import com.eumeter.look.EuTopBar
import kotlinx.coroutines.launch

/**
 * AN APP'S PAGE (Jim, 2026-12-20: "should have info and details about them available to users before installation,
 * seeing the tools, some screenshots even of pretend cases, relevant information … versions and whats new with updates").
 * Pictures first, then what it does, every way it can be made one's own, what it needs, what it cannot do, what is new.
 */
@Composable
internal fun AppPage(i: Item, ui: StoreUi, host: StoreHost, first: FocusRequester, onBack: () -> Unit, onApp: (String) -> Unit) {
    val tv = host.device == Device.TV
    val page = ui.book?.pages?.get(i.app)
    // this device's own pictures first; the others still show what the app is elsewhere
    val shots = page?.shots.orEmpty().sortedBy { if (it.where == host.device.word) 0 else 1 }
    var large by rememberSaveable(i.app) { mutableIntStateOf(-1) }
    var taking by remember(i.app) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            EuTopBar(i.name, onBack = onBack)
            val scroll = rememberSaveable(i.app, saver = androidx.compose.foundation.ScrollState.Saver) { androidx.compose.foundation.ScrollState(0) }
            Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 860.dp).fillMaxWidth().padding(horizontal = if (tv) 48.dp else 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Head(i, ui, host, first)
                    ui.trouble?.let { Copyable(tv) { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) } }
                    if (shots.isNotEmpty()) Shots(shots, host) { large = it }
                    if (page == null) Quiet("This app's page could not be read. Check for updates to try again.")
                    else Words(page, i, ui, host, onApp)
                    Manage(i, host) { taking = true }
                }
            }
        }
        if (large in shots.indices) Large(shots, large, host) { large = -1 }
        host.Back(large >= 0) { large = -1 }
        host.remove?.takeIf { taking }?.let { take ->
            EuConfirm(title = "Take ${i.name} off this computer?", confirm = "Take off", onConfirm = { taking = false; take(i.app) }, onDismiss = { taking = false },
                text = "The program goes. What you keep in it stays where it is, and is there again if you put ${i.name} back.", destructive = true)
        }
    }
}

@Composable
private fun Head(i: Item, ui: StoreUi, host: StoreHost, first: FocusRequester) {
    val tv = host.device == Device.TV
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(i, ui, host, 72.dp)
        Spacer(Modifier.width(16.dp))
        Copyable(tv, Modifier.weight(1f)) {
            Column {
                Text(i.name, style = MaterialTheme.typography.headlineSmall)
                Text(i.line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Act(i, ui, host, big = true, focus = Modifier.focusRequester(first))
        // an update does not take Open away
        if (i.canOpen && (i.kind == Kind.UPDATE || i.waiting || i.whenClosed) && !ui.busy(i.app)) TextButton({ host.open(i.app) }, Modifier.seen(tv)) { EuLabel("Open") }
    }
    Going(i, ui)
    Copyable(tv) { Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (i.kind == null) Quiet(if (host.device == Device.COMPUTER) "Runs on a phone. Get it with euinstaller there." else "Runs on a computer. Get it with euinstaller there.")
        else {
            state(i)?.let { Quiet(it) }
            Quiet(listOfNotNull("Version ${i.version}".takeIf { i.version.isNotEmpty() }, "built ${day(i.built)}".takeIf { i.built > 0 }, size(i.size).takeIf { i.size > 0 }).joinToString(", "))
        }
        if (i.installed) Quiet("On ${host.device.here}: " + listOfNotNull(i.installedVersion?.let { "version $it" }, "put on ${day(i.installedAt)}".takeIf { i.installedAt > 0 }).joinToString(", ").ifEmpty { "yes" })
        if (i.early) Quiet("This is an early build: newer than the public one, less tested, and it may have faults.")
        if (i.onEarly) Quiet("The one here is an early build. It stays until a newer one comes; nothing takes it back to an older one.")
        if (i.note.isNotEmpty()) Quiet(i.note)
    } }
}

@Composable
private fun Shots(shots: List<Picture>, host: StoreHost, onLarge: (Int) -> Unit) {
    val tv = host.device == Device.TV
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            shots.forEachIndexed { n, s ->
                val high = 360.dp
                val wide = (high * (s.width.toFloat() / s.height)).coerceAtMost(560.dp)
                Column(Modifier.width(wide).seen(tv)) {
                    val image = picture(s, host)
                    Box(Modifier.fillMaxWidth().height(high), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().aspectRatio(s.width.toFloat() / s.height).clip(EuShapes.Card)
                            .background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClickLabel = "Larger") { onLarge(n) }) {
                            if (image != null) Image(image, s.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                    Quiet(caption(s, host), Modifier.padding(top = 6.dp))
                }
            }
        }
        // a mouse has no sideways push everywhere
        if (host.device == Device.COMPUTER && (scroll.canScrollForward || scroll.canScrollBackward)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalIconButton({ scope.launch { scroll.animateScrollTo(scroll.value - 600) } }, enabled = scroll.canScrollBackward) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Earlier pictures") }
            FilledTonalIconButton({ scope.launch { scroll.animateScrollTo(scroll.value + 600) } }, enabled = scroll.canScrollForward) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Further pictures") }
        }
    }
}

private fun caption(s: Picture, host: StoreHost) =
    if (s.where == host.device.word) s.caption else "On a ${if (s.where == "tv") "TV" else s.where}: ${s.caption}"

/** One picture over everything; sideways (or the arrow keys) for the others. */
@Composable
private fun Large(shots: List<Picture>, at: Int, host: StoreHost, onClose: () -> Unit) {
    val pager = rememberPagerState(at) { shots.size }
    val scope = rememberCoroutineScope()
    val keys = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { keys.requestFocus() } }
    fun step(by: Int) { scope.launch { pager.animateScrollToPage((pager.currentPage + by).coerceIn(shots.indices)) } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).focusRequester(keys).onKeyEvent { e ->
        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
        when (e.key) { Key.DirectionLeft -> { step(-1); true }; Key.DirectionRight -> { step(1); true }; else -> false }
    }.focusable()) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { n ->
            val s = shots[n]
            Column(Modifier.fillMaxSize().clickable(onClickLabel = "Close", onClick = onClose).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    picture(s, host)?.let { Image(it, s.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: Text("This picture is not here yet.", color = MaterialTheme.colorScheme.onSurface)
                }
                Text(caption(s, host), Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                Text("${n + 1} of ${shots.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (host.device != Device.TV) IconButton(onClose, Modifier.align(Alignment.TopEnd).padding(8.dp)) { Icon(EuIcons.Close, "Close", tint = MaterialTheme.colorScheme.onSurface) }
        if (host.device == Device.COMPUTER) {
            IconButton({ step(-1) }, Modifier.align(Alignment.CenterStart).padding(8.dp), enabled = pager.currentPage > 0) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Earlier", tint = MaterialTheme.colorScheme.onSurface) }
            IconButton({ step(1) }, Modifier.align(Alignment.CenterEnd).padding(8.dp), enabled = pager.currentPage < shots.lastIndex) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Further", tint = MaterialTheme.colorScheme.onSurface) }
        }
    }
}

@Composable
private fun Words(p: StorePage, i: Item, ui: StoreUi, host: StoreHost, onApp: (String) -> Unit) {
    val tv = host.device == Device.TV
    // an update: what it brings comes first. Otherwise what is new is further down, where a newcomer does not need it
    val brings = p.news.filter { newer(it.date, i) }
    if (brings.isNotEmpty()) Part("What this update brings", tv) { brings.forEach { n -> n.items.forEach { Line(it) } } }
    if (p.about.isNotEmpty()) Copyable(tv) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { p.about.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } } }
    if (p.groups.isNotEmpty()) Folding("What it does", p.groups, i.app, tv)
    if (p.custom.isNotEmpty()) Part("Make it yours", tv, about = "${p.custom.size} ways to change it") { p.custom.forEach { Named(it) } }
    if (p.together.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        EuSection("With the rest of the family", about = "Each works alone. Where both are here, and you allow it:")
        p.together.forEach { t -> if (tv || ui.item(t.title) == null) Copyable(tv) { Named(t) } else EuNavRow(t.title, { onApp(t.title) }, about = t.text) }
    }
    Part("What it needs", tv) {
        Named(Titled("Internet", p.internet)); Named(Titled("Account", p.account)); Named(Titled("Device", p.system))
        if (p.permissions.isEmpty()) Named(Titled("Android's permissions", "None to allow.")).takeIf { "phone" in p.platforms }
        else p.permissions.forEach { Named(Titled("Permission: ${it.title}", it.text)) }
    }
    if (p.notYet.isNotEmpty()) Part("Not yet", tv, about = "Said here so you know before, not after.") { p.notYet.forEach { Line(it) } }
    if (p.news.isNotEmpty()) News(p, i, tv)
    if (!tv) {
        Spacer(Modifier.height(4.dp))
        EuSection("Open, and yours to change", about = (if (p.builtOn.isNotBlank()) p.builtOn.trimEnd('.') + ". " else "") +
            "Its source is public. Change it yourself, or hand the folder to your own AI agent and have it made to your own way of working.")
        EuNavRow("${i.name}'s source", { host.link("$SOURCE/tree/main/${p.source}") }, about = "github.com/jimbonesgit/eusuite/${p.source}")
        EuNavRow("Every release", { host.link("$SOURCE/releases") }, about = "Older versions too.")
    }
}

@Composable
private fun News(p: StorePage, i: Item, tv: Boolean) {
    var all by rememberSaveable(p.app) { mutableStateOf(false) }
    Part("What's new", tv) {
        (if (all) p.news else p.news.take(2)).forEach { n ->
            Text(day(n.date) + if (newer(n.date, i)) ", in this update" else "", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            n.items.forEach { Line(it) }
        }
    }
    if (!all && p.news.size > 2) TextButton({ all = true }, Modifier.seen(tv)) { EuLabel("Everything that changed before") }
}

/** Its groups, the first open, the others one press away: the whole range is there and the page still reads. */
@Composable
private fun Folding(title: String, groups: List<Pair<String, List<Titled>>>, app: String, tv: Boolean) {
    Spacer(Modifier.height(4.dp)); EuSection(title)
    groups.forEachIndexed { n, (name, items) ->
        var open by rememberSaveable(app, name) { mutableStateOf(n == 0) }
        Column(Modifier.seen(tv)) { EuFoldHeader(name, items.size, open) { open = !open } }
        if (open) Copyable(tv) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { items.forEach { Named(it) } } }
    }
}

@Composable
private fun Part(title: String, tv: Boolean, about: String? = null, content: @Composable () -> Unit) {
    Spacer(Modifier.height(4.dp))
    EuSection(title, about = about)
    Copyable(tv) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } }
}

@Composable
private fun Named(t: Titled) = Column {
    Text(t.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    Quiet(t.text)
}

@Composable
private fun Line(text: String) = Row { Text("•", Modifier.width(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant); Text(text, style = MaterialTheme.typography.bodyMedium) }

/** What a device's owner does with an app that is here. */
@Composable
private fun Manage(i: Item, host: StoreHost, onTakeOff: () -> Unit) {
    if (!i.installed) return
    val tv = host.device == Device.TV
    Spacer(Modifier.height(4.dp))
    EuSection("On ${host.device.here}")
    if (i.canExchange) Column {
        Quiet("This copy is your own build, as new as the public one. It takes the next public build by itself.")
        FilledTonalButton({ host.install(listOf(i.app)) }, Modifier.seen(tv)) { EuLabel("Take the public build") }
    }
    host.about?.let { EuNavRow("Storage, permissions, uninstall", { it(i.app) }, Modifier.seen(tv), about = "Android's own page about ${i.name}.") }
    if (host.remove != null && i.canRemove) EuNavRow("Take it off this computer", onTakeOff, about = "What you keep in it stays.")
}
