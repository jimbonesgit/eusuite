package com.eumeter.eumusic

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eumeter.euclock.ClockGrid
import com.eumeter.euclock.ClockGridState
import com.eumeter.eumusic.core.Player
import com.eumeter.eumusic.core.clockOf
import com.eumeter.look.EuChipHost
import com.eumeter.look.EuChips
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.ui.cabinet.FoldGroup
import com.eumeter.ui.cabinet.FoldRow
import com.eumeter.ui.cabinet.FoldSearchField
import com.eumeter.ui.cabinet.FoldedGroups
import com.eumeter.ui.cabinet.foldMatches
import com.eumeter.ui.grid.EditDoneButton
import com.eumeter.widgetkit.EuWidgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Back from a page is the tiles; the pages: "" the tiles, "settings", or a player's app. */
@Composable
fun MusicApp(wanted: String?, onTaken: () -> Unit) {
    val ctx = LocalContext.current
    val players = remember { Players.get(ctx) }
    val prefs = remember { Prefs(ctx) }
    val shown by players.shown.collectAsState()
    val allowed by players.allowed.collectAsState()
    val trouble by players.trouble.collectAsState()
    val chips = remember { EuChips() }
    val grid = remember { ClockGridState() }
    var page by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var one by remember { mutableStateOf(prefs.oneAtATime) }
    fun setOne(on: Boolean) { one = on; prefs.oneAtATime = on }
    fun open(id: String) { if (!players.open(ctx, id)) chips.say("${players.nameOf(id)} could not be opened.") }

    LaunchedEffect(wanted) { if (wanted != null) { page = wanted; onTaken() } }
    LaunchedEffect(trouble) {
        val id = trouble ?: return@LaunchedEffect
        players.trouble.value = null
        chips.offer("${players.nameOf(id)} did not start. It may need something chosen in it first.", "Open it") { open(id) }
    }
    BackHandler(page.isNotEmpty() || grid.arranging) { if (page.isNotEmpty()) page = "" else grid.arranging = false }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
          com.eumeter.look.EuPageMotion(page, if (page.isEmpty()) 0 else 1) { at -> Column(Modifier.fillMaxSize()) {
            val player = shown.firstOrNull { it.id == at }
            when {
                at == "settings" -> SettingsPage(allowed, one, ::setOne) { page = "" }
                player != null -> PlayerPage(player, players, { open(player.id) }) { page = "" }
                else -> {
                    EuTopBar("eumusic", onBack = null) {
                        if (grid.arranging) EditDoneButton(onDone = { grid.arranging = false })
                        else {
                            if (allowed) IconButton(onClick = { adding = true }) { Icon(EuIcons.Add, contentDescription = "Add a player") }
                            EuGearMenu(onOpenSettings = { page = "settings" }) {
                                if (shown.isNotEmpty()) Action("Arrange tiles") { grid.arranging = true }
                                if (shown.any { it.on }) Action("Pause everything") { players.pauseAll() }
                                Divider()
                                Switch("One at a time", one) { setOne(it) }
                            }
                        }
                    }
                    when {
                        !allowed -> AccessAsk()
                        shown.isEmpty() -> Empty { adding = true }
                        else -> ClockGrid(
                            items = shown, keyOf = { it.id }, labelOf = { it.app },
                            layout = remember { prefs.layout }, keep = { prefs.layout = it }, state = grid, onPhone = true,
                            modifier = Modifier.weight(1f).padding(top = 8.dp),
                            onRemove = { p -> players.takeOff(p.id); chips.offer("${p.app} taken off") { players.putBack(p.id) } },
                            span = 8, rows = 3,
                        ) { p, _ -> PlayerTile(p, players, grid.arranging) { page = p.id } }
                    }
                }
            }
          } }
        }
        EuChipHost(chips, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
    }
    if (adding) AddPlayer(players, onClose = { adding = false }) { players.putBack(it); adding = false }
}

/** The moment, twice a second while [p] plays: the bar moves without the app being asked. */
@Composable
private fun positionOf(p: Player): Long {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(p.state, p.at) { now = SystemClock.elapsedRealtime(); while (p.state == Player.State.PLAYING) { delay(500); now = SystemClock.elapsedRealtime() } }
    return p.positionAt(now)
}

/** A player's tile: what is on, where it stands, its buttons; less of it as the tile gets smaller. */
@Composable
private fun PlayerTile(p: Player, players: Players, arranging: Boolean, onOpen: () -> Unit) {
    val art by players.art.collectAsState()
    val c = MaterialTheme.colorScheme
    val muted = c.onSurfaceVariant
    Surface(Modifier.fillMaxSize(), shape = RoundedCornerShape(12.dp), color = if (p.on) c.surfaceContainerHigh else c.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxSize().clickable(enabled = !arranging, onClick = onOpen)) {
            val third = maxWidth / 3; val wide = maxWidth >= 210.dp; val tall = maxHeight >= 96.dp; val tiny = maxHeight < 60.dp || maxWidth < 100.dp
            val picture = art[p.id]
            val where = positionOf(p)
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth().padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (wide && picture != null) {
                        Image(picture.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.padding(vertical = 10.dp).widthIn(max = third).fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(8.dp)))
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        if (!tiny) Text(p.app, style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.title.ifBlank { if (tiny) p.app else if (p.state == Player.State.AWAY) "Ready" else "Playing" },
                            style = MaterialTheme.typography.bodyLarge, color = c.onSurface, maxLines = if (tall && p.artist.isBlank()) 2 else 1, overflow = TextOverflow.Ellipsis)
                        if (tall && p.artist.isNotBlank()) Text(p.artist, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Buttons(p, players, if (wide) 44.dp else 40.dp, skips = wide, enabled = !arranging)
                }
                if (p.duration > 0 && !tiny) LinearProgressIndicator(progress = { where.toFloat() / p.duration }, modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = if (p.on) c.primary else muted, trackColor = c.surfaceContainerHighest, drawStopIndicator = {})
            }
        }
    }
}

@Composable
private fun Buttons(p: Player, players: Players, size: Dp, skips: Boolean, enabled: Boolean = true) {
    if (skips && Player.Can.PREVIOUS in p.can) IconButton(onClick = { players.previous(p.id) }, enabled = enabled, modifier = Modifier.size(size)) {
        Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous in ${p.app}")
    }
    FilledTonalIconButton(onClick = { players.toggle(p.id) }, enabled = enabled, modifier = Modifier.size(size)) {
        Icon(if (p.on) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = if (p.on) "Pause ${p.app}" else "Play ${p.app}")
    }
    if (skips && Player.Can.NEXT in p.can) IconButton(onClick = { players.next(p.id) }, enabled = enabled, modifier = Modifier.size(size)) {
        Icon(Icons.Filled.SkipNext, contentDescription = "Next in ${p.app}")
    }
}

/** One player, large: the picture, the words (copyable), moving along it, what comes next where the app says so. */
@Composable
private fun PlayerPage(p: Player, players: Players, onOpenApp: () -> Unit, onBack: () -> Unit) {
    val art by players.art.collectAsState()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    EuTopBar(p.app, onBack = onBack) { TextButton(onClick = onOpenApp) { EuLabel("Open ${p.app}", Modifier.widthIn(max = 180.dp)) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        art[p.id]?.let { b ->
            Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio((b.width.toFloat() / b.height).coerceIn(0.5f, 2f)).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.height(16.dp))
        }
        SelectionContainer {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(p.title.ifBlank { if (p.state == Player.State.AWAY) "Nothing open in ${p.app}" else "${p.app} does not say what is on" }, style = MaterialTheme.typography.titleLarge)
                listOf(p.artist, p.album).filter { it.isNotBlank() && it != p.title }.distinct().forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = muted) }
            }
        }
        if (p.duration > 0) {
            val where = positionOf(p)
            var held by remember(p.title) { mutableFloatStateOf(-1f) }
            Slider(value = if (held >= 0) held else where.toFloat() / p.duration, enabled = Player.Can.SEEK in p.can, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                onValueChange = { held = it }, onValueChangeFinished = { if (held >= 0) players.seek(p.id, (held * p.duration).toLong()); held = -1f })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(clockOf(if (held >= 0) (held * p.duration).toLong() else where), style = MaterialTheme.typography.bodySmall, color = muted)
                Text(clockOf(p.duration), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        } else if (p.position > 0 && p.state != Player.State.AWAY) Text(clockOf(positionOf(p)), style = MaterialTheme.typography.bodySmall, color = muted)
        Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { Buttons(p, players, 56.dp, skips = true) }
        if (p.queue.isNotEmpty()) {
            EuSection("Queue in ${p.app}")
            val from = p.queue.indexOfFirst { it.id == p.queueAt }.coerceAtLeast(0)
            p.queue.drop(from).forEach { q ->
                val here = q.id == p.queueAt
                Column(Modifier.fillMaxWidth().clickable(enabled = Player.Can.QUEUE in p.can) { players.playQueued(p.id, q.id) }.padding(vertical = 8.dp)) {
                    Text(q.title, style = MaterialTheme.typography.bodyMedium, color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (q.subtitle.isNotBlank()) Text(q.subtitle, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Empty(onAdd: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Play something in any app and it appears here.", style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        FilledTonalButton(onClick = onAdd) { EuLabel("Add a player") }
    }
}

/** What Android must be told, why, and the way there. */
@Composable
private fun AccessAsk() {
    val ctx = LocalContext.current
    var stuck by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("See what plays, and steer it", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text("Android shows an app the other apps' players only with notification access. eumusic uses it for that alone: it reads no notification, writes down nothing you play, and has no internet.",
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        FilledTonalButton(onClick = { askAccess(ctx) }) { EuLabel("Open Android's setting") }
        TextButton(onClick = { stuck = !stuck }) { EuLabel("The switch is grey") }
        if (stuck) {
            Text("Android holds this back for apps that did not come from a store. Open eumusic's app info, then the three dots, then Allow restricted settings, and try again.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) } }) { EuLabel("Open app info") }
        }
    }
}

private fun askAccess(ctx: Context) {
    val mine = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(ctx, AccessService::class.java).flattenToString())
    if (Build.VERSION.SDK_INT >= 30 && runCatching { ctx.startActivity(mine) }.isSuccess) return
    runCatching { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
}

@Composable
private fun AddPlayer(players: Players, onClose: () -> Unit, onPick: (String) -> Unit) {
    var offers by remember { mutableStateOf<List<Players.Offer>?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { offers = withContext(Dispatchers.IO) { players.offers() } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Add a player") },
        text = {
            Column {
                FoldSearchField(query, { query = it }, placeholder = "Find an app")
                val found = offers
                if (found != null) FoldedGroups(
                    groups = Players.Kind.entries.map { k -> FoldGroup(k.name, k.title, found.filter { it.kind == k && foldMatches(query, it.name) }, startsOpen = k == Players.Kind.SOUND) },
                    query = query, itemKey = { it.id }, emptyText = "Every app here that plays already has a tile.",
                ) { o -> FoldRow(o.name, onClick = { onPick(o.id) }) }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { EuLabel("Close") } },
    )
}

@Composable
private fun SettingsPage(allowed: Boolean, one: Boolean, setOne: (Boolean) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    EuTopBar("Settings", onBack = onBack)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        EuSwitchRow("One at a time", one, setOne,
            about = if (one) "Starting one here pauses the others, each where it is"
            else "eumusic pauses nothing. Most apps still pause by themselves when another starts: that is between them and Android.")
        Spacer(Modifier.height(16.dp))
        com.eumeter.look.EuThemeRow(device = "phone")
        com.eumeter.look.EuTonesRow()
        Spacer(Modifier.height(16.dp))
        if (EuWidgets.canPin(ctx)) EuNavRow("Put the players on the home screen", onClick = { EuWidgets.pin(ctx, PlayersWidget::class.java) }, about = "A widget with each player's buttons")
        EuNavRow("Notification access", onClick = { askAccess(ctx) }, about = if (allowed) "Given. It lets eumusic see and steer the players, nothing else" else "Not given: eumusic cannot see any player")
    }
}
