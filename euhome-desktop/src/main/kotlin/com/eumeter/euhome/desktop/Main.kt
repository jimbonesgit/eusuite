package com.eumeter.euhome.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.common.EuApps
import com.eumeter.desk.EuShell
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.SelfWindow
import com.eumeter.desk.TabDoor
import com.eumeter.desk.TabWire
import com.eumeter.desk.XdgPaths
import com.eumeter.desk.withoutOurLauncher
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSelectable
import com.eumeter.look.EuShapes
import com.eumeter.look.EuTheme
import com.eumeter.look.EuThemeChoice
import com.eumeter.look.EuThemeRow
import com.eumeter.look.EuTopBar
import com.eumeter.look.LocalStripExtras
import com.eumeter.look.StripExtras
import com.eumeter.look.TabItem
import com.eumeter.look.desk.EuWindowBar
import com.eumeter.look.desk.EuWindowButtons
import com.eumeter.look.desk.EuWindowEdges
import com.eumeter.look.desk.HostTabs
import com.eumeter.look.desk.HostTabsPlacing
import com.eumeter.look.desk.TabDragHelp
import com.eumeter.look.desk.euMouseBack
import com.eumeter.look.desk.familyIcon
import com.eumeter.look.desk.tabDropTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * EUHOME ON THE DESKTOP: THE HEAD OF THE FAMILY (Jim, 2026-11-29: "euhome could provide a nice holistic
 * view of euapps on desktop … when itd be so chaotic of eusuite stuff you dont want any one app to be named
 * thats euhome's job, head of family vibe"; docs/SHARED_TABS.md §14).
 *
 * A window that is no app in particular. Its strip takes any family app's tab (it lends none of its own: it
 * has nothing of its own to lend). Its home page is the family on this computer: every app, whether it runs,
 * its windows and its tabs; each window can be brought forward, each tab brought here, an app's tabs all at
 * once, or everything. Nothing of an app comes into euhome: a tab here is still its app's page, laid over
 * this window by eushell.
 */
private val door = FamilySocket("euhome", offers = listOf(TabWire.OP)) { op, req ->
    when (op) {
        "show" -> { SelfWindow.raise(); FamilySocket.ok() }
        TabWire.OP -> host?.answer(req) ?: FamilySocket.err("not now")
        else -> null
    }
}

@Volatile private var host: HostTabs? = null

fun main(args: Array<String>) {
    if (!door.start() && !SelfWindow.secondCopyAllowed) {
        FamilySocket.ask("euhome", "show")
        return
    }
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("euhome") { com.eumeter.look.EuTide.enabled = it }
    com.eumeter.look.EuTheme.keptIn(com.eumeter.desk.ThemePref.get("euhome")) { com.eumeter.desk.ThemePref.set("euhome", it) }
    application {
        remember {
            runCatching {
                val toolkit = java.awt.Toolkit.getDefaultToolkit()
                val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
                field.isAccessible = true
                field.set(toolkit, "euhome")
            }
        }
        // tabs and window buttons in one bar, as eufiles (docs/SHARED_TABS.md §7); the system's bar where there is no X server to ask
        val oneBar = com.eumeter.desk.X11.possible()
        val o = remember { com.eumeter.desk.WindowMemory.opening("euhome", 1100, 760, decorated = !oneBar) }
        val state = rememberWindowState(
            placement = if (o.maximized) WindowPlacement.Maximized else WindowPlacement.Floating,
            position = if (o.x != null && o.y != null) WindowPosition((o.x ?: 0).dp, (o.y ?: 0).dp) else WindowPosition.PlatformDefault,
            size = DpSize(o.width.dp, o.height.dp),
        )
        // closing the window closes what is in it, other programs' windows first, their questions waited for (docs/SHARED_TABS.md §25)
        val close: () -> Unit = { val h = host; val end = { com.eumeter.desk.EndSure.leaving(); h?.closing(); exitApplication() }; if (h != null) h.closeThen(end) else end() }
        // asked to quit on the family socket (euinstaller, for an update that waits): its own Quit (eu-desk FamilyQuit)
        com.eumeter.desk.FamilyQuit.way = { javax.swing.SwingUtilities.invokeLater { close() } }
        Window(onCloseRequest = close, title = "euhome", icon = painterResource("euhome-icon.png"), undecorated = oneBar, state = state, onPreviewKeyEvent = { backs.key(it) }) {
            DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "euhome"); onDispose { m.close() } }
            val extras = remember { StripExtras() }
            var settings by remember { mutableStateOf(false) }
            val pages = com.eumeter.look.rememberEuSettingsState()
            backs.Register(settings) { if (!pages.back()) settings = false }
            val kept = remember { File(XdgPaths.config, "euhome/guests.json") }
            val tabs = remember { HostTabs("euhome", extras, runCatching { kept.readText() }.getOrNull(), keep = { t -> runCatching { com.eumeter.common.SafeFile.writeText(kept, t) } }) }
            DisposableEffect(tabs) {
                host = tabs
                extras.guestDrag = { id -> with(TabDragHelp) { tabDragOutFor(tabs, extras, id) } }
                if (oneBar) { extras.bar = EuWindowBar.mover(window); extras.end = { EuWindowButtons(window, close) } }
                onDispose { if (host === tabs) host = null; tabs.stop() }
            }
            HostTabsPlacing(tabs, window)
            com.eumeter.look.EuFamily(com.eumeter.look.euDark()) {
                Surface(Modifier.fillMaxSize().euMouseBack { backs.back() }, color = MaterialTheme.colorScheme.background) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalStripExtras provides extras) {
                        Box(Modifier.fillMaxSize().tabDropTarget { d -> tabs.take(d.text()) }) {
                            Column(Modifier.fillMaxSize()) {
                                // its own tab's ✕ is the window's close, as every family strip's last tab (docs/SHARED_TABS.md §16)
                                com.eumeter.look.FamilyTabs(listOf(TabItem("home", "Family")), 0, onSelect = {}, onClose = { close() }, onNew = null)
                                Box(Modifier.weight(1f)) {
                                    if (settings) com.eumeter.look.EuSettingsPages(settingsGroups, pages, onBack = { settings = false })
                                    else Family(tabs) { settings = true }
                                }
                            }
                            if (oneBar) EuWindowEdges(window)
                        }
                    }
                }
            }
        }
    }
}

/** Back on the computer, the family's own: Escape, Alt+Left, the mouse's back button. */
private val backs = com.eumeter.look.desk.DeskBack()

/** The few settings euhome has here: how it looks. */
private val settingsGroups = listOf(
    com.eumeter.look.EuSettingsGroup(
        "appearance", "Appearance", "Theme, colour tones.", Icons.Outlined.Build,
        listOf(com.eumeter.look.EuSetting("Theme", "dark light computer"), com.eumeter.look.EuSetting(com.eumeter.look.EuTones.LABEL, "colour tones day seasons")),
    ) {
        Column {
            com.eumeter.look.EuSettingAnchor("Theme") { EuThemeRow(device = "computer") }
            com.eumeter.look.EuSettingAnchor(com.eumeter.look.EuTones.LABEL) { com.eumeter.look.EuTonesRow() }
        }
    },
)

/** One app of the family as this computer has it now. */
private data class Member(val app: EuApps.App, val installed: Boolean, val running: Boolean, val windows: List<EuShell.Win>, val tabs: List<Tab>)
private data class Tab(val id: String, val title: String, val host: String?)

/** The family apps with a window on a computer, in the family's own order. */
private val MEMBERS = EuApps.ALL.filter { it.desktopProgram != null }

private fun look(): List<Member> {
    val windows = EuShell.windows()
    return MEMBERS.map { app ->
        val running = FamilySocket.isRunning(app.name, 300)
        val tabs = if (!running) emptyList() else
            FamilySocket.ask(TabDoor.socket(app.name), JSONObject().put("op", TabWire.OP).put("v", TabWire.VERSION).put("act", "list"), 800)
                ?.optJSONArray("tabs")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.map { Tab(it.optString("tab"), it.optString("title"), it.optString("host").takeIf { h -> h.isNotEmpty() && h != "null" }) } }
                .orEmpty()
        Member(app, installed = FamilyOpen.program(app.desktopProgram ?: app.name) != null || running, running = running || windows.any { it.app == app.name },
            windows = windows.filter { it.app == app.name }, tabs = tabs)
    }
}

/** [tab] of [owner] brought into euhome's strip (the owner hands it over, as its own "Move to euhome"). */
private fun bringHere(owner: String, tab: String): Boolean =
    FamilySocket.ask(TabDoor.socket(owner), JSONObject().put("op", TabWire.OP).put("v", TabWire.VERSION).put("act", "give").put("tab", tab).put("host", "euhome"), 9_000)?.optBoolean("ok") == true

@Composable
private fun Family(tabs: HostTabs, onSettings: () -> Unit) {
    var family by remember { mutableStateOf<List<Member>>(emptyList()) }
    var note by remember { mutableStateOf<String?>(null) }
    var ask by remember { mutableStateOf(0) }
    LaunchedEffect(ask) { while (true) { family = withContext(Dispatchers.IO) { runCatching { look() }.getOrDefault(family) }; delay(3_000) } }
    val shell = EuShell.seen
    val all = family.flatMap { m -> m.tabs.filter { it.host == null }.map { m.app.name to it.id } }
    fun gather() = Thread({ val n = all.count { (o, t) -> bringHere(o, t) }; note = if (n == all.size) null else "${all.size - n} of the tabs stayed where they were."; ask++ }, "euhome-gather").start()
    Column(Modifier.fillMaxSize()) {
    // the family's bar, as every app's home: the name at the left, the gear last at the right
    EuTopBar("euhome", onBack = null, start = { Image(painterResource("euhome-icon.png"), null, Modifier.size(28.dp)) }) {
        if (all.isNotEmpty()) FilledTonalButton(onClick = { gather() }) { EuLabel("Bring every tab here") }
        EuGearMenu(onOpenSettings = onSettings, tint = MaterialTheme.colorScheme.onSurfaceVariant) {
            Theme()
        }
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SelectionContainer(Modifier.padding(top = 12.dp)) {
                Text(if (shell) "Any app's tab can be brought here, or dragged out of its strip onto any family window."
                    else "Tabs come here and go between the apps once eushell, the family's GNOME extension, is on.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            note?.let { SelectionContainer { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) } }
        }
        items(family, key = { it.app.name }) { m -> MemberCard(m) { ask++ } }
        item { Spacer(Modifier.padding(12.dp)) }
    }
    }
}

@Composable
private fun MemberCard(m: Member, changed: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = EuShapes.Card, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                familyIcon(m.app.name)?.let { Image(it, null, Modifier.size(28.dp)); Spacer(Modifier.width(12.dp)) }
                EuSelectable(Modifier.weight(1f)) {
                    Column {
                        Text(m.app.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            when {
                                !m.installed -> "Not on this computer"
                                !m.running -> m.app.what
                                else -> listOfNotNull(
                                    m.windows.size.takeIf { it > 0 }?.let { if (it == 1) "1 window" else "$it windows" },
                                    m.tabs.size.takeIf { it > 0 }?.let { if (it == 1) "1 tab" else "$it tabs" },
                                ).joinToString(" · ").ifEmpty { "Running" }
                            },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (m.installed) TextButton(onClick = {
                    Thread({ open(m) ; changed() }, "euhome-open").start()
                }) { EuLabel(if (m.running) "Show" else "Open") }
                val here = m.tabs.filter { it.host == null }
                if (here.size > 1) TextButton(onClick = { Thread({ here.forEach { bringHere(m.app.name, it.id) }; changed() }, "euhome-bring").start() }) { EuLabel("Bring its tabs here") }
            }
            for (w in m.windows) Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                EuSelectable(Modifier.weight(1f)) {
                    Text((if (w.minimized) "Minimised · " else "") + w.title.ifBlank { "Window" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
                TextButton(onClick = { Thread({ EuShell.raise(w.id) }, "euhome-raise").start() }) { EuLabel("Show") }
            }
            for (t in m.tabs) Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                EuSelectable(Modifier.weight(1f)) {
                    Text(t.title.ifBlank { "Tab" } + (t.host?.let { " · in $it" } ?: ""), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (t.host != "euhome") TextButton(onClick = { Thread({ bringHere(m.app.name, t.id); changed() }, "euhome-bring").start() }) { EuLabel("Bring here") }
            }
        }
    }
}

/** The app comes forward when it runs; started when it doesn't. */
private fun open(m: Member) {
    if (m.running) {
        if (FamilySocket.ask(m.app.name, "show") != null) return
        m.windows.firstOrNull()?.let { EuShell.raise(it.id); return }
    }
    val bin = FamilyOpen.program(m.app.desktopProgram ?: m.app.name) ?: return
    runCatching { ProcessBuilder(bin.absolutePath).withoutOurLauncher().redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start() }
}
