package com.eumeter.desktop.ui

import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Flag
import com.eumeter.look.EuLabel
import com.eumeter.desktop.model.renderId

import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import com.eumeter.look.EuShapes
import com.eumeter.look.desk.euMouseBack
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Refresh
import com.eumeter.desktop.store.EusyncCall
import androidx.compose.animation.core.animateFloat
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import com.eumeter.ui.note.LabelTooltip
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.key
import kotlin.math.roundToInt
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.metricLabel
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.EusyncIdentity
import com.eumeter.desktop.store.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Directory picker via the DESKTOP'S OWN dialog (zenity on GNOME, kdialog on
 * KDE; Swing's chooser only as the last resort), through the family's one
 * call (eu-desk FilePick).
 */
fun pickFolderNative(): String? = com.eumeter.desk.FilePick.folder("Choose your eumeter folder")?.absolutePath

/**
 * Files to open, through the family's one chooser (eu-desk FilePick: eufiles
 * where the person put it in GNOME Files' place, else the desktop's own
 * picker). [patterns] like "*.zip"; empty list = cancelled.
 */
fun pickFilesNative(title: String, patterns: List<String>, multiple: Boolean): List<String> =
    com.eumeter.desk.FilePick.open(title, several = multiple, filter = patterns.takeIf { it.isNotEmpty() }?.let { com.eumeter.desk.FilePick.Filter(title.removePrefix("Choose ").replaceFirstChar { c -> c.uppercase() }, it) })
        .map { it.absolutePath }

// The workspace tabs' width is the family's (eu-look EuTabs.WIDTH, 120 dp: at
// 160 three tabs already filled a phone-width window and the strip read as a
// row of slabs — Jim: "too wide to start").

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.GridView),
    LOG("Log", Icons.Outlined.History),
    QUICK_NOTES("Quick notes", Icons.Outlined.StickyNote2),
    STANDING("Standing notes", Icons.Outlined.Description),
    CABINETS("Cabinets", Icons.Outlined.Inventory2),
    METRICS("Metrics", Icons.Outlined.Checklist),
    REMINDERS("Reminders", Icons.Outlined.NotificationsNone),
    SURVEYS("Surveys", Icons.Outlined.Assignment),
    PULSE("Pulse", Icons.Outlined.RadioButtonChecked),
    TAGS("Tags", Icons.Outlined.Label),
    // Manage goals (Jim, 2026-12-04), beside the other "manage" screens. After Tags, so no Ctrl+digit moves.
    GOALS("Goals", Icons.Outlined.Flag),
    ROOMS("Rooms", Icons.Outlined.MeetingRoom),
    SETTINGS("Settings", Icons.Outlined.Settings),
}

@Composable
fun Root() = TextFocusTracker { RootContent() }

@Composable
private fun RootContent() {
    var folderPath by remember { mutableStateOf(Prefs.folderPath) }
    val folder = folderPath?.let(::File)
    if (folder == null || !folder.isDirectory) {
        FolderPicker(onPicked = { picked ->
            Prefs.folderPath = picked
            folderPath = picked
        })
    } else {
        val store = remember(folderPath) {
            // Names authored in eusync win when newer — identity lives with
            // the carrier now; Prefs stays the fallback editing surface.
            val identUser = com.eumeter.desktop.store.EusyncIdentity.userName()
                ?.takeIf { it.second > Prefs.userNameStamp() }
            val identDev = com.eumeter.desktop.store.EusyncIdentity.deviceName()
                ?.takeIf { it.second > Prefs.deviceNameStamp() }
            DesktopStore(
                folder, Prefs.writerId,
                identDev?.first ?: Prefs.deviceName(),
                identDev?.second ?: Prefs.deviceNameStamp(),
                userUid = Prefs.userUid,
                userName = identUser?.first ?: Prefs.userName(),
                userNameStamp = identUser?.second ?: Prefs.userNameStamp(),
                onUserUidAdopted = { Prefs.setUserUid(it) },
                // Captures happen on the UI thread; the data.json rewrite
                // must not (tap latency). Journals still land synchronously.
                deferSnapshots = true,
            )
        }
        var loaded by remember(store) { mutableStateOf(false) }
        LaunchedEffect(store) {
            // THE WINDOW IS SEEN BEFORE THE WHOLE APP IS LAID OUT (Jim, 2026-12-28: "load what's visible and light
            // quick"; docs/DESKTOP_START.md). eu-desk uncovers a new window a moment after its first picture. A record
            // read sooner than that had the whole of eumeter laid out first, on the window's own thread, and the window
            // stayed unseen for all of it (measured: seen at 1.5 s, with Home; now at 0.75 s, Home at the same moment
            // as before). At most 400 ms after the first picture, where no window is uncovered at all.
            val seen = launch {
                androidx.compose.runtime.withFrameNanos { }
                kotlinx.coroutines.withTimeoutOrNull(400) { while (!com.eumeter.desk.WindowMemory.shown) kotlinx.coroutines.delay(20) }
            }
            withContext(Dispatchers.IO) { store.load() }
            seen.join()
            // eubrowser's rows (only if the person opted in, in Settings): bring
            // its outbox up to date and seal the finished days into the record.
            // Its own coroutine — a slow export must not hold the first paint.
            launch(Dispatchers.IO) {
                runCatching {
                    if (!store.roomMode && com.eumeter.desktop.store.BrowserUseFiles.choice().any) {
                        com.eumeter.desktop.store.BrowserUseFiles.sync(store)
                    }
                }
            }
            // eusync may have asked to STOP SHARING a room while we were
            // closed: drop the shared mark so the room is private again.
            // Everything recorded stays; the personal-record opt-in is NOT
            // restored automatically — that is the user's own choice.
            withContext(Dispatchers.IO) {
                runCatching {
                    val names = com.eumeter.desktop.store.EusyncIdentity.takeUnshareRequests()
                    for (n in names) {
                        val room = store.rows("rooms").firstOrNull {
                            it.optString("name").equals(n, true) && it.isLive
                        } ?: continue
                        store.editRow("rooms", room.optString("uid")) {
                            val cfg = runCatching {
                                org.json.JSONObject(optString("config").ifBlank { "{}" })
                            }.getOrDefault(org.json.JSONObject())
                            cfg.remove("sharedLive")
                            put("config", cfg.toString())
                        }
                    }
                }
            }
            // eusync may have asked to PURGE A WRITER while we were closed —
            // eumeter owns the data, so eumeter does the removing (the same
            // split as the phone, where eusync hands over the writer id).
            withContext(Dispatchers.IO) {
                runCatching {
                    for (wid in com.eumeter.desktop.store.EusyncIdentity.takePurgeRequests()) {
                        store.purgeWriter(wid)
                    }
                }
            }
            store.startWatching()
            loaded = true
            // ON-OPEN PULL — the phone's rule (MainActivity's "on-open"):
            // opening eumeter means other devices' recent work is wanted
            // NOW, not at the carrier's next heartbeat. eusync's launch does
            // its own startup pass, but eusync may already have been running
            // for hours when THIS window opens — this ask covers that case.
            // A quick pass; the folder watcher reloads whatever it brings.
            // No-op (returns false) when eusync isn't installed — local-only
            // use stays untouched.
            withContext(Dispatchers.IO) {
                runCatching { EusyncCall.requestSync(thorough = false) }
            }
        }
        if (!loaded) {
            CenteredMessage("reading your record…")
        } else {
            MainScaffold(store, onRelink = {
                Prefs.folderPath = null
                folderPath = null
            })
        }
    }
}

@Composable
fun CenteredMessage(text: String) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text, style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun FolderPicker(onPicked: (String) -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(48.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("eumeter", style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.primary)
            Text("know thyself", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.padding(16.dp))

            // If eusync already set the record up on this computer, DON'T
            // ask again — offer the answer it already knows. Being made to
            // redo in a file dialog what you just finished next door is the
            // whole complaint.
            val eusyncDir = remember { EusyncIdentity.recordDirFromEusync() }
            if (eusyncDir != null) {
                Text(
                    "eusync is already carrying your record on this computer.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    eusyncDir,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.padding(8.dp))
                FilledTonalButton(onClick = { onPicked(eusyncDir) }) { EuLabel("Use it") }
                Spacer(Modifier.padding(16.dp))
                Text(
                    "Somewhere else instead? Choose a folder below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.padding(8.dp))
            } else if (com.eumeter.desktop.store.EusyncCall.installed()) {
                // Only where eusync IS installed (Jim: never pushed on
                // someone who doesn't use it — the sentence showed to all).
                Text(
                    "Have a record on your phone (or elsewhere)? Open the eusync app: " +
                        "it brings your record to this computer and points eumeter at it " +
                        "automatically; come back here and you're in.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.padding(8.dp))
                run {
                    val openScope = rememberCoroutineScope()
                    FilledTonalButton(onClick = {
                        openScope.launch(Dispatchers.IO) {
                            runCatching { com.eumeter.desktop.store.EusyncCall.open() }
                        }
                    }) { EuLabel("Open eusync") }
                    Spacer(Modifier.padding(8.dp))
                }
            }
            Text(
                "Starting fresh here, or your folder already exists on this computer? " +
                    "Choose (or create) it: \u201Ceumeter\u201D in your home folder is a " +
                    "good default.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.padding(8.dp))
            val pickScope = rememberCoroutineScope()
            FilledTonalButton(onClick = {
                pickScope.launch {
                    val picked = withContext(Dispatchers.IO) { pickFolderNative() }
                    if (picked != null) onPicked(picked)
                }
            }) { EuLabel("Choose folder") }
        }
    }
}

/** A room opened as a workspace: full parity — the data tabs record into
 *  the room's own store (its folder = its sole record) while Home/Rooms/
 *  Settings stay on the main record. */
class OpenRoomHandle(val name: String, val store: DesktopStore)

/**
 * Turning, for a sync icon while something is carried. Asked for only then: an endless animation has the window drawn
 * again at every picture of the screen for as long as it exists, seen or not (docs/DESKTOP_START.md).
 */
@Composable
internal fun turning(): Modifier {
    val angle = androidx.compose.animation.core.rememberInfiniteTransition(label = "sync-spin").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(1100, easing = androidx.compose.animation.core.LinearEasing),
        ),
        label = "sync-angle",
    )
    return Modifier.graphicsLayer { rotationZ = angle.value }
}

@Composable
fun MainScaffold(
    store: DesktopStore,
    onRelink: () -> Unit,
    /** What all of eumeter's windows share (Shell.kt). */
    shell: Shell = remember(store) { Shell(store) },
    /** The one tab this window is for: it stands in another family app's strip (docs/SHARED_TABS.md §31). Null: the window with the strip. */
    lent: Int? = null,
) {
    val keys = LocalWindowKeys.current
    val page = remember { EuPage(lent, keys) }
    var tab by remember { mutableStateOf(lent?.let { shell.wsTabs[it] } ?: Tab.HOME) }
    // Every tab keeps its remembered-saveable state across switches (editor
    // text + caret, compound positions, scrolls) — keyed per surface so a
    // room's Home and the main Home never share state.
    // (one for every window: a tab that goes to another app takes its state along, Shell.kt)
    val ownStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    if (lent == null) remember(ownStates) { shell.tabStates = ownStates; ownStates }
    val tabStateHolder = shell.tabStates ?: ownStates
    val scope = rememberCoroutineScope()
    // Where we have BEEN. The rules live in BackTrail (and are tested
    // there); this only feeds it and acts on what it says.
    var trail by remember { mutableStateOf(lent?.let { shell.wsTrails[it] } ?: BackTrail()) }
    // Re-read after every navigation so the back button appears and hides
    // with the trail — a plain class holds no snapshot state of its own.
    var trailDepth by remember { mutableStateOf(trail.size) }
    // Rooms are addressed by FOLDER PATH in the trail: the handle is a new
    // object on every entry, so identity would make "the same room" look
    // like a different place each time.
    val roomKeyOf = { r: OpenRoomHandle? -> r?.store?.folder?.absolutePath }
    // One store per room folder, kept for the session, plus the name each
    // was entered under — walking back INTO a room has to name it again,
    // and the folder name is not always what the room is called.
    val roomStores = shell.roomStores
    val roomNames = shell.roomNames
    val rev by store.revision.collectAsState()
    var openRoom by remember {
        mutableStateOf(lent?.let { shell.wsRoomKeys[it] }?.let { k -> roomStores[k]?.let { OpenRoomHandle(roomNames[k] ?: "room", it) } })
    }
    // Which of eumeter's windows the person used last: where they are, for everything that asks it once for the program.
    androidx.compose.runtime.SideEffect { page.room = openRoom }
    androidx.compose.runtime.DisposableEffect(page) {
        shell.pages += page
        onDispose { shell.pages -= page; if (shell.front === page) shell.front = shell.pages.firstOrNull { it.lent == null } }
    }
    val roomNow = (shell.front ?: page).let { if (it === page) openRoom else it.room }
    // WHERE THE PERSON IS, told to the family (FamilyDoor, stage 6): the open
    // room's uid, name, session and house rules — never its content.
    if (lent == null) run {
        val roomRev = roomNow?.store?.revision?.collectAsState()?.value
        val enteredAt = remember(roomNow) { System.currentTimeMillis() }
        // Joining (or starting) moves what this computer follows; a session
        // followed here holds its room's rules even with no room open — the
        // phone's "hold until session ends" (docs/SESSIONS_ACROSS_DEVICES.md).
        val followRev by com.eumeter.desktop.store.SessionsHere.followRev.collectAsState()
        var sessionsTick by remember { mutableStateOf(0) }
        val said by com.eumeter.ui.room.SessionSwitches.said.collectAsState()
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                runCatching {
                    com.eumeter.desktop.store.SessionsHere.seedIfNeeded(
                        com.eumeter.desktop.store.SessionsHere.runningByRoom(store).values.toList(), store.writerId,
                    )
                }
            }
            while (true) { kotlinx.coroutines.delay(20_000L); sessionsTick++ }
        }
        // ENTERING A ROOM asks for what the other devices wrote, as opening a note does (coalesced, EusyncCall.requestSync).
        LaunchedEffect(roomNow) {
            if (roomNow != null) withContext(Dispatchers.IO) { runCatching { EusyncCall.requestSync(thorough = false, launch = false) } }
        }
        // A SESSION OF THE PERSON'S OWN is going, here or on their phone (T87): every half minute eusync is asked for one
        // small look, and carries only if another device has written.
        LaunchedEffect(Unit) {
            while (true) {
                kotlinx.coroutines.delay(30_000L)
                withContext(Dispatchers.IO) { runCatching { if (com.eumeter.desktop.store.SessionsHere.inPersonalRoom(store)) EusyncCall.requestLook() } }
            }
        }
        androidx.compose.runtime.LaunchedEffect(roomNow, roomRev, followRev, sessionsTick, said) {
            val h = roomNow
            // A RUNNING SESSION'S ROOM comes first, as on the phone (FamilyAnnouncer): its rules hold while another room,
            // or none, is open. Only one this computer follows; running before paused, then the newest.
            val here = h?.let { o -> runCatching { com.eumeter.desktop.store.Ops.activeSession(o.store) }.getOrNull() }
                ?.takeIf { com.eumeter.desktop.store.SessionsHere.follows(it, h.store.writerId) }
            // (could not be read: what holds stays as it is, the next look is in a moment)
            val held = (withContext(Dispatchers.IO) { runCatching { com.eumeter.desktop.store.SessionsHere.runningByRoom(store) }.getOrNull() } ?: return@LaunchedEffect)
                .filter { com.eumeter.desktop.store.SessionsHere.follows(it.value, store.writerId) && it.key != h?.store?.roomUid }
                .let { m -> if (here != null) m + (h!!.store.roomUid to here) else m }
            com.eumeter.ui.room.SessionSwitches.settle(held.values.map { it.optString("uid") }.toSet())
            val picked = held.entries.sortedWith(compareBy<Map.Entry<String, org.json.JSONObject>> { it.value.isNull("pauseStartedAt") }.thenBy { it.value.optLong("startedAt") }).lastOrNull()
            fun roomRow(uid: String) = (if (uid == h?.store?.roomUid) h.store.row(com.eumeter.desktop.model.T.ROOMS, uid) else store.row(com.eumeter.desktop.model.T.ROOMS, uid))?.takeIf { it.isLive }
            val sessionRoom = picked?.let { roomRow(it.key) }
            val open = h?.let { roomRow(it.store.roomUid) }
            com.eumeter.desktop.FamilyDoor.setContext(
                if (picked != null && sessionRoom != null) com.eumeter.common.FamilyContext(picked.key, sessionRoom.optString("name"),
                    inSession = true, rulesOn = true, since = picked.value.optLong("startedAt"),
                    rules = com.eumeter.ui.room.SessionSwitches.rules(com.eumeter.common.HouseRules.of(sessionRoom.optString("config")), said[picked.value.optString("uid")]))
                else if (h == null || open == null) com.eumeter.common.FamilyContext.NONE
                else {
                    // a room without sessions keeps its rules while the person is in it
                    val rulesOn = !runCatching { org.json.JSONObject(open.optString("config")).optBoolean("requireSession", true) }.getOrDefault(true)
                    com.eumeter.common.FamilyContext(h.store.roomUid, h.name, inSession = false, rulesOn = rulesOn,
                        since = if (rulesOn) enteredAt else 0L, rules = com.eumeter.common.HouseRules.of(open.optString("config")))
                },
            )
        }
    }
    // The drawer whose surface the home grid is showing (null = the grid
    // itself). Travels with the trail so back walks out of a drawer the
    // way it went in.
    var openDrawer by remember { mutableStateOf(lent?.let { shell.wsDrawers[it] }) }
    // Set when a home panel asks for a specific standing note, so the
    // editor opens on THAT note rather than whatever was last selected.
    var openStandingUid by remember { mutableStateOf(lent?.takeIf { tab == Tab.STANDING }?.let { shell.wsNotes[it] }) }
    // A survey panel on the home grid opens that survey to be TAKEN.
    var openSurveyId by remember { mutableStateOf<Long?>(null) }
    /** "+ New survey" from Home or Metrics: the Surveys tab opens its builder. */
    var openSurveyBuilder by remember { mutableStateOf(false) }
    /** The open room's settings (the banner's gear). */
    var roomSettingsOpen by remember { mutableStateOf(false) }
    // A panel double-tapped on the home grid asks for that metric's history.
    var openDataUid by remember { mutableStateOf<String?>(null) }
    // The data view's "Timeline": the Log, narrowed to that metric.
    var logMetricUid by remember { mutableStateOf<String?>(null) }
    // A tag tapped in Tags: the Log, on the entries that carry it.
    var logTag by remember { mutableStateOf<String?>(null) }
    // A room's past sessions, asked for from its door or the nudge: "" the list, else one's uid.
    var logSessions by remember { mutableStateOf<String?>(null) }
    val sessionGate = remember { SessionGate() }
    var railExpanded by remember { mutableStateOf(Prefs.railExpanded()) }

    // ── WORKSPACE TABS (Jim: REAL tabs — "new tab" lands on Home, open
    // a note there, keep something else in the next one). Each workspace
    // owns its place (screen + room), its own back trail, and — through
    // the workspace-prefixed saveable key below — its own screen state,
    // editor caret included. Switching stashes one and restores the other.
    val workspaces = remember { mutableStateListOf(lent ?: 1) }
    /** What the window adds to the strip (other apps' tabs, docs/SHARED_TABS.md §13), and the tabs closed in it. */
    val guestExtras = remember { com.eumeter.look.StripExtras() }
    var activeWs by remember { mutableStateOf(lent ?: 1) }
    val wsTabs = shell.wsTabs
    // What each workspace's tab should CALL itself when the screen it holds
    // has something more specific to say than its own name — the open
    // standing note, today. Snapshot-backed so the strip repaints when the
    // note changes; a plain map would not.
    val wsTitles = shell.wsTitles
    val wsRoomKeys = shell.wsRoomKeys
    val wsTrails = shell.wsTrails
    val wsDrawers = shell.wsDrawers
    /** The standing note open in each workspace, so a restart reopens it. */
    val wsNotes = shell.wsNotes
    /** WHICH SCREEN each title belongs to. A title is shown only while its
     *  workspace is on that screen — it is never cleared by a screen being
     *  torn down, which happens on every workspace switch and used to erase
     *  the name of the tab just left (Jim, 2026-09-24: tabs said
     *  "Standing notes" instead of the note). */
    val wsTitleTabs = shell.wsTitleTabs
    /** What is OPEN inside each workspace's screen beyond the screen itself
     *  — a metric's history, an editor, a reminder manager, a survey — as
     *  (screen, token), so a restart reopens it and not just the tab. */
    val wsDeep = shell.wsDeep
    /** WHERE EACH WORKSPACE'S SCREENS STOOD (TabKeep: list scrolls, the home's page), so a restart reopens them
     *  there and not at the top (Jim, 2026-11-27). Positions only. */
    val wsKeeps = shell.wsKeeps
    var keepMoved by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    /** Set once the saved strip has been read back at start. */
    var wsRestored by remember { mutableStateOf(lent != null) }
    /** The token the active screen should reopen once (restart/switch). */
    var pendingDeep by remember { mutableStateOf(lent?.let { shell.wsDeep[it] }?.takeIf { it.first == tab }?.second) }
    fun setTitle(ws: Int, onTab: Tab, name: String?) {
        if (name == null) { if (wsTitleTabs[ws] == onTab) { wsTitles.remove(ws); wsTitleTabs.remove(ws) } }
        else { wsTitles[ws] = name; wsTitleTabs[ws] = onTab }
    }

    /**
     * REMEMBERED ACROSS RESTARTS (Jim: reopening should bring back the
     * size, the place, and ideally the open tabs). Every workspace's tab,
     * room, drawer and open note, in strip order, plus which was active —
     * written whenever any of it changes, read once at start.
     */
    /** One workspace as it stands: what a restart, and a closed tab brought back (Ctrl+Shift+T), reopen it from. */
    fun workspaceJson(id: Int): org.json.JSONObject {
        val active = id == activeWs
        return org.json.JSONObject()
            .put("tab", (if (active) tab else wsTabs[id] ?: Tab.HOME).name)
            .put("room", (if (active) roomKeyOf(openRoom) else wsRoomKeys[id]) ?: "")
            .put("roomName", (if (active) roomKeyOf(openRoom) else wsRoomKeys[id])
                ?.let { roomNames[it] } ?: "")
            .put("drawer", (if (active) openDrawer else wsDrawers[id]) ?: "")
            .put("note", wsNotes[id] ?: "")
            .put("title", wsTitles[id] ?: "")
            .put("titleTab", wsTitleTabs[id]?.name ?: "")
            .put("deepTab", wsDeep[id]?.first?.name ?: "")
            .put("deep", wsDeep[id]?.second ?: "")
            .put("keep", org.json.JSONObject((wsKeeps[id] ?: emptyMap<String, String>()) as Map<*, *>))
            .put("active", active)
            .put("uid", shell.uidOf(id))
    }
    fun persistWorkspaces() {
        // NOTHING IS WRITTEN BEFORE THE RESTORE has read the saved strip:
        // a screen reporting its state in the first frames would otherwise
        // overwrite every saved tab with the single default one.
        if (!wsRestored) return
        if (lent != null) { shell.persist(); return }
        runCatching {
            val arr = org.json.JSONArray()
            // a tab standing in another app is still one of eumeter's: a restart finds it where it stood in the strip
            val ids = workspaces.filter { it != shell.standIn || com.eumeter.desktop.FamilyDoor.windowWanted.value }.toMutableList()
            shell.lent.forEach { id -> ids.add((shell.stoodAt[id] ?: ids.size).coerceIn(0, ids.size), id) }
            ids.forEach { id -> arr.put(workspaceJson(id)) }
            Prefs.setWorkspacesJson(arr.toString())
        }
    }

    /**
     * Go somewhere, remembering where we stood. Navigating to the place you
     * are already in is not a move, so it never grows the trail — otherwise
     * clicking the current tab would make back do nothing visible.
     *
     * The trail is capped: it exists to walk back a few steps, not to hold a
     * session's entire wandering.
     */
    fun goTo(next: Tab, room: OpenRoomHandle? = openRoom, drawer: String? = null) {
        val from = BackTrail.Place(tab, roomKeyOf(openRoom), openDrawer)
        val to = BackTrail.Place(next, roomKeyOf(room), drawer)
        if (!trail.push(from, to)) return
        trailDepth = trail.size
        tab = next
        openRoom = room
        openDrawer = drawer
    }

    // A screen that is showing a SUB-SCREEN of its own (a metric's history,
    // a survey being taken) publishes how to leave it here. Back then means
    // "out of this inner view" before it means "to the previous tab" —
    // which is what a back button means everywhere else, and what the phone
    // does. Without it, backing out of a metric's history would jump to
    // another tab while that history stayed open underneath.
    // Held WITH the tab that published it. On a tab switch Compose composes
    // the new screen before disposing the old one, so a bare slot would be
    // cleared by the departing screen's onDispose right after the arriving
    // one filled it — and back would silently do the wrong thing. Tagging
    // the tab makes a stale report identifiable and ignorable.
    var innerBack by remember { mutableStateOf<Pair<Tab, () -> Unit>?>(null) }
    val activeInnerBack = innerBack?.takeIf { it.first == tab }?.second

    /** Forget any deep-open request — it belongs to the screen being left. */
    fun clearDeepOpens() {
        openStandingUid = null
        openSurveyId = null
        openDataUid = null
    }

    /** Put us in [place], reopening its room if it had one. */
    fun land(place: BackTrail.Place) {
        tab = place.tab
        openRoom = place.roomKey?.let { key ->
            // Same handle as before when the room is still open; otherwise
            // the one cached for that folder. A key with no store left is
            // treated as the main record rather than as a broken room.
            if (roomKeyOf(openRoom) == key) openRoom
            else roomStores[key]?.let { OpenRoomHandle(roomNames[key] ?: "room", it) }
        }
        openDrawer = place.drawerUid
        trailDepth = trail.size
        // Carrying a deep-open backwards would re-open the note or survey we
        // just backed out of, so back would refuse to move.
        clearDeepOpens()
    }

    // THE SYNC ACT, in one place. Two buttons offer it — the top strip's
    // (reachable from every tab) and the home row's (so the four controls
    // match the phone's) — and both must be the same act, spin the same
    // way, and never run twice at once.
    var syncing by remember { mutableStateOf(false) }
    // THE ARROW IS SYNC STATUS (Jim) — including carries eusync starts on
    // its own (its timer, the capture poke, another device's push). A cheap
    // 3s status ping to eusync's socket; not installed/closed answers false.
    val eusyncCarrying by androidx.compose.runtime.produceState(false) {
        while (true) {
            // ON IO, ALWAYS: produceState runs on the composition's (main)
            // dispatcher, and this is socket work. Even with a bounded
            // connect it has no business on the UI thread.
            value = withContext(Dispatchers.IO) {
                runCatching { com.eumeter.desktop.store.EusyncCall.carrying() }
                    .getOrDefault(false)
            }
            kotlinx.coroutines.delay(3_000)
        }
    }
    // The home controls live in the greeting strip (one row of icons, as on
    // the phone) but act on the home GRID, which owns their state. The strip
    // raises a flag; LayoutGridScreen lowers it once acted on.
    var openNewMetric by remember { mutableStateOf(false) }
    // HOME AS A CABINET (§17.6): the strip's magnifier raises a whole-record search.
    var openSearch by remember { mutableStateOf(false) }
    // HOME MEANS HOME. Back from a note opened out of the search returns
    // to the search — that is what back is for. The Home button is the
    // other promise: the home grid itself, search folded away. It bumps
    // this and HomeScreen closes its search on the bump (Jim, 2026-10-18).
    var homeResetTick by remember { mutableStateOf(0) }
    var openLayoutMenu by remember { mutableStateOf(false) }
    // EDIT MODE'S DONE IS IN THIS STRIP, as on the phone's header (FAMILY_UI §13): Home
    // reports its edit mode here, and the strip's Done bumps the tick that leaves it.
    var homeEditing by remember { mutableStateOf(false) }
    var homeEditDone by remember { mutableStateOf(0) }
    var homeOrganise by remember { mutableStateOf(0) }
    // One list for the whole window: the capture strip writes into it, the
    // home grid shows it. Two instances would mean captures acknowledged
    // nowhere.
    val recent = shell.recent
    fun doSync() {
        if (syncing) return
        syncing = true
        scope.launch {
            withContext(Dispatchers.IO) {
                val thorough = Prefs.syncMode() == "full"
                // Hand eusync everything written so far, then let it carry.
                // save() defers the data.json rewrite; a carry wants the
                // snapshot current too, so flush it here (off the UI thread).
                runCatching { store.save() }
                runCatching { store.flushSnapshot() }
                // The home arrow asks for the RECORD's surface alone; a room's
                // banner arrow asks for that room.
                val asked = EusyncCall.requestRecordSync(thorough)
                // THE ARROW IS SYNC STATUS (Jim): people read it as "is my
                // change across yet", so it must spin until the CARRY ends,
                // not just until our own write did. Follow eusync's status
                // until it reports idle — capped, so a wedged carry cannot
                // pin the arrow forever — then read the folder back so
                // whatever arrived is on screen for THIS press.
                if (asked) {
                    kotlinx.coroutines.delay(1200)
                    val deadline = System.currentTimeMillis() +
                        if (thorough) 15 * 60_000L else 3 * 60_000L
                    while (System.currentTimeMillis() < deadline &&
                        runCatching { EusyncCall.carrying() }.getOrDefault(false)
                    ) {
                        kotlinx.coroutines.delay(500)
                    }
                }
                runCatching { store.load() }
            }
            syncing = false
        }
    }

    /** One step back: out of an inner view first, otherwise to where we were. */
    fun goBack() {
        // read anew at each press: the keys' handler is made once and would hold the inner view of that moment
        innerBack?.takeIf { it.first == tab }?.second?.let { it(); return }
        land(trail.pop() ?: return)
    }

    /**
     * LEAVE THE ROOM, back to whatever was on screen before the door.
     *
     * Not "go to Home": you may have walked in from the Rooms list, or from
     * a home grid that carried the door, and dropping you on the main home
     * grid instead of where you came from is the exact complaint the phone
     * does not have. So this WINDS THE TRAIL BACK past every place that was
     * inside the room — tab-hopping within a room leaves entries too, and
     * popping only one would just move you to another room tab.
     *
     * If the trail somehow holds nothing outside the room (a session that
     * began inside one), main Home is the honest fallback.
     */
    fun leaveRoom() {
        land(trail.popOutOfRoom() ?: BackTrail.Place(Tab.HOME, null))
    }
    // TIMERS. One keeper for the whole app: a run belongs to this machine,
    // not to whichever screen started it. It looks for a run's timer in the
    // room on screen first, then the main record.
    // (and for every window of it: a tab standing in another app uses the strip's window's, Shell.kt)
    val openRoomStoreNow = androidx.compose.runtime.rememberUpdatedState(openRoom?.store)
    val timers = remember(store) {
        shell.timers?.takeIf { lent != null } ?: com.eumeter.desktop.store.DesktopTimers(
            stores = { (listOfNotNull(shell.front?.room?.store, openRoomStoreNow.value) + shell.pages.mapNotNull { it.room?.store } + store).distinct() },
            scope = scope,
        ).also { shell.timers = it }
    }
    if (lent == null) OneEngine(store, shell, timers, roomNow) { uid -> DesktopRoutineOpen.uid = uid; com.eumeter.desktop.FamilyDoor.comeForward(); goTo(Tab.SETTINGS) }
    // COMING BACK TO THE WINDOW re-reads the folder if it moved — the
    // watcher usually catches this, but a machine back from suspend, or a
    // watch that missed an event, must not sit on stale rows.
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (!windowFocused) return@LaunchedEffect
        shell.front = page
        withContext(Dispatchers.IO) {
            runCatching { store.reloadIfChanged() }
            roomStores.values.toList().forEach { runCatching { it.reloadIfChanged() } }
        }
    }
    /** Open (or reuse) a room folder's store — WITHOUT navigating. The
     *  add-to-room drop writes into a room's arrangement from the home
     *  grid; entering the room is a separate act. */
    fun acquireRoomStore(dir: File, name: String): DesktopStore =
        roomStores.getOrPut(dir.absolutePath) {
            DesktopStore(
                dir, Prefs.writerId, store.deviceName, store.deviceNameStamp,
                userUid = store.userUid, userName = store.userName,
                userNameStamp = store.userNameStamp, roomMode = true,
                deferSnapshots = true,
            ).also { s ->
                s.load()
                s.roomUid = s.rows("rooms").firstOrNull()?.optString("uid") ?: ""
                // "You in this room" (set in eusync): this room's edits are
                // stamped with the room's own name — pseudonym here,
                // identity there. Never touches the main record's name.
                com.eumeter.desktop.store.EusyncIdentity.roomName(s.roomUid, name)
                    ?.let { (n, at) ->
                        s.userName = n
                        s.userNameStamp = maxOf(at, s.userNameStamp)
                    }
                s.startWatching()
            }
        }

    // EUFILES ASKS (rename, move, archive, unarchive, delete, restore —
    // docs/EUFILES_RECORD_OPS.md §5): planned against eumeter's own rows,
    // worded by eumeter, and done only on the person's yes (FamilyRecordDesk).
    // One prompt, whichever way a delete was asked; what came of it is said
    // in a chip, with its Undo where there is one.
    val askChips = remember { com.eumeter.look.EuChips() }
    var recordAsk by remember { mutableStateOf<com.eumeter.desktop.store.FamilyRecordDesk.Plan?>(null) }
    if (lent == null) androidx.compose.runtime.DisposableEffect(store) {
        val handler: (com.eumeter.ui.files.core.RecordAsk.Request) -> String? = { r ->
            FamilyAsking.answer(
                busy = { recordAsk != null },
                find = {
                    com.eumeter.desktop.store.FamilyRecordDesk.plan(
                        store, r,
                        recordOf = { roomUid -> if (roomUid.isNullOrBlank()) store else roomFolderFor(store, roomUid)?.let { acquireRoomStore(it, "") } ?: store },
                        shared = { uid, name -> com.eumeter.desktop.store.RoomOps.looksShared(store, uid) || EusyncCall.carryOf(name) != null },
                        doorStoreOf = { row -> row.optString("parentRoomUid").ifBlank { null }?.let { roomFolderFor(store, it) }?.let { acquireRoomStore(it, "") } ?: store },
                        afterRoomGone = { uid -> shell.pages.toList().forEach { it.leaveIf(uid) } },
                    )
                },
                show = { recordAsk = it },
            )
        }
        com.eumeter.desktop.FamilyDoor.onRecordAsk = handler
        onDispose { if (com.eumeter.desktop.FamilyDoor.onRecordAsk === handler) com.eumeter.desktop.FamilyDoor.onRecordAsk = null }
    }
    fun recordAnswered(plan: com.eumeter.desktop.store.FamilyRecordDesk.Plan, forGood: Boolean) {
        recordAsk = null
        val done = runCatching { plan.run(forGood) }.getOrNull() ?: return
        done.undo?.let { u -> askChips.offer(done.said) { u() } } ?: askChips.say(done.said)
    }
    if (askChips.notes.isNotEmpty()) androidx.compose.ui.window.Popup(Alignment.BottomCenter) {
        com.eumeter.look.EuChipHost(askChips, Modifier.padding(bottom = 32.dp), lifeMs = 10_000)
    }
    recordAsk?.let { plan ->
        com.eumeter.look.EuConfirm(
            title = plan.ask.title,
            text = plan.ask.body,
            confirm = plan.ask.confirm,
            destructive = plan.ask.destructive,
            onConfirm = { recordAnswered(plan, forGood = false) },
            other = plan.ask.forGood, onOther = { recordAnswered(plan, forGood = true) },
            onDismiss = { recordAsk = null },
        )
    }

    fun openRoomDir(dir: File, name: String) {
        val rs = acquireRoomStore(dir, name)
        // A room is a ROOM, not its history. Entering one lands on that
        // room's own home grid — the arrangement its participants made —
        // exactly as walking into it does on the phone. Previously this
        // forced Tab.LOG, so every door opened onto a list of past entries
        // instead of the room itself.
        //
        // Through goTo, so backing out of a room returns to the screen the
        // door was on — the Rooms list, or the home grid that carried it.
        roomNames[dir.absolutePath] = name
        goTo(Tab.HOME, OpenRoomHandle(name, rs))
    }

    // ── Workspace switching ──────────────────────────────────────────────
    fun stashActiveWorkspace() {
        wsTabs[activeWs] = tab
        wsRoomKeys[activeWs] = roomKeyOf(openRoom)
        wsTrails[activeWs] = trail
        wsDrawers[activeWs] = openDrawer
    }
    // a lent tab's window keeps what is known of its tab current: the strip's window reads it when the tab comes home
    if (lent != null) androidx.compose.runtime.SideEffect { if (lent in shell.lent) stashActiveWorkspace() }
    fun restoreWorkspace(id: Int) {
        activeWs = id
        tab = wsTabs[id] ?: Tab.HOME
        openRoom = wsRoomKeys[id]?.let { k ->
            roomStores[k]?.let { st -> OpenRoomHandle(roomNames[k] ?: "room", st) }
        }
        trail = wsTrails.getOrPut(id) { BackTrail() }
        openDrawer = wsDrawers[id]
        trailDepth = trail.size
        clearDeepOpens()
        // A workspace restored from disk has never been composed, so its
        // note is asked for explicitly; one composed before simply keeps
        // its own saveable selection (this is the same note, so no-op).
        if (tab == Tab.STANDING) wsNotes[id]?.let { openStandingUid = it }
        // Same for whatever else it held open — only for the screen that
        // opened it.
        pendingDeep = wsDeep[id]?.takeIf { it.first == tab }?.second
        persistWorkspaces()
    }
    fun switchWorkspace(id: Int) {
        if (id == activeWs || id !in workspaces) return
        stashActiveWorkspace()
        restoreWorkspace(id)
    }
    fun newWorkspace() {
        stashActiveWorkspace()
        val id = shell.nextWsId++
        workspaces.add(id)
        wsTabs[id] = Tab.HOME
        wsRoomKeys[id] = null
        wsTrails[id] = BackTrail()
        restoreWorkspace(id)
    }
    /**
     * OPEN ASIDE — a middle-click's new tab, the browser way: the new
     * workspace is made and placed at the end of the strip, holding the
     * note or drawer and this workspace's room, but the strip does NOT
     * switch to it. A workspace never composed is exactly what restore
     * handles (a restart's tabs come back the same way), so clicking it
     * later lands on the note.
     */
    fun openAside(noteUid: String?, drawerUid: String?, title: String, roomKey: String? = roomKeyOf(openRoom)) {
        // (from a tab standing in another app: a new tab of eumeter's strip)
        if (lent != null) { shell.openAside(noteUid, drawerUid, title, roomKey); return }
        val id = shell.nextWsId++
        workspaces.add(id)
        wsTabs[id] = if (noteUid != null) Tab.STANDING else Tab.HOME
        wsRoomKeys[id] = roomKey
        wsTrails[id] = BackTrail()
        wsDrawers[id] = drawerUid
        if (noteUid != null) wsNotes[id] = noteUid
        wsTitles[id] = title
        wsTitleTabs[id] = wsTabs[id] ?: Tab.HOME
        persistWorkspaces()
    }
    /** Remembers a closing tab as it stands, for Ctrl+Shift+T ([at]: its place in the strip), then forgets it. */
    fun rememberAndForget(id: Int, at: Int) {
        guestExtras.closed.push(com.eumeter.look.ClosedTabs.Own(at, workspaceJson(id).toString()))
        val closedNote = wsNotes[id]
        val closedInMain = wsRoomKeys[id] == null
        wsTabs.remove(id); wsRoomKeys.remove(id); wsTrails.remove(id); wsTitles.remove(id)
        wsNotes.remove(id); wsTitleTabs.remove(id); wsDeep.remove(id); wsKeeps.remove(id); wsDrawers.remove(id)
        shell.wsUids.remove(id)?.let { com.eumeter.desktop.FamilyDoor.gone(it) }
        // Closing the tab is leaving its note: an empty untitled one goes, unless
        // another tab holds it. Main record only (a room's note settles in its room).
        if (closedNote != null && closedInMain && closedNote !in wsNotes.values) {
            runCatching { com.eumeter.desktop.store.CabinetOps.finishUntitled(store, closedNote) }
        }
    }
    fun closeWorkspace(id: Int) {
        if (workspaces.size <= 1) return
        val idx = workspaces.indexOf(id)
        if (idx < 0) return
        workspaces.remove(id)
        rememberAndForget(id, idx)
        if (id == activeWs) restoreWorkspace(workspaces[(idx - 1).coerceAtLeast(0)])
        else persistWorkspaces()
    }
    /** Drag a tab left or right past its neighbour. */
    fun moveWorkspace(id: Int, by: Int) {
        val idx = workspaces.indexOf(id)
        val to = idx + by
        if (idx < 0 || to < 0 || to > workspaces.lastIndex) return
        workspaces.add(to, workspaces.removeAt(idx))
        persistWorkspaces()
    }
    /** A workspace never composed takes what [workspaceJson] wrote of it (a restart; a closed tab brought back). */
    fun readWorkspace(id: Int, o: org.json.JSONObject) {
        o.optString("uid").takeIf { com.eumeter.desk.TabWire.isTab(it) && shell.wsOf(it) == null }?.let { shell.wsUids[id] = it }
        wsTabs[id] = runCatching { Tab.valueOf(o.optString("tab")) }.getOrDefault(Tab.HOME)
        wsTrails[id] = BackTrail()
        // EACH TAB ON ITS OWN. A room folder that fails to open, or
        // a title lookup that throws, used to abandon the loop: the
        // tabs after it were gone and the active one never restored
        // — so the first tab sat on Home and was SAVED that way.
        runCatching {
            val roomPath = o.optString("room").takeIf { it.isNotBlank() }
            val dir = roomPath?.let { File(it) }?.takeIf { it.isDirectory }
            wsRoomKeys[id] = dir?.let { d ->
                val name = o.optString("roomName").ifBlank { d.name }
                roomNames[d.absolutePath] = name
                acquireRoomStore(d, name)
                d.absolutePath
            }
            wsDrawers[id] = o.optString("drawer").takeIf { it.isNotBlank() }
            o.optString("note").takeIf { it.isNotBlank() }?.let { wsNotes[id] = it }
            // THE TAB'S NAME COMES BACK WITH IT. Titles were not saved,
            // so every restored notes tab said "Standing notes" until it
            // was opened (Jim). Saved now; an older save without a
            // title takes the note's name from the record.
            val savedTitle = o.optString("title").takeIf { it.isNotBlank() }
                ?: wsNotes[id]?.let { uid ->
                    store.rows(com.eumeter.desktop.model.T.METRICS)
                        .firstOrNull { it.optString("uid") == uid }?.metricLabel()
                }
            // Older saves have no titleTab: a title then belongs to
            // the tab the workspace was on.
            val titleTab = runCatching { Tab.valueOf(o.optString("titleTab")) }.getOrNull()
                ?: wsTabs[id] ?: Tab.HOME
            savedTitle?.let { wsTitles[id] = it; wsTitleTabs[id] = titleTab }
            val deepTab = runCatching { Tab.valueOf(o.optString("deepTab")) }.getOrNull()
            val deep = o.optString("deep").takeIf { it.isNotBlank() }
            if (deepTab != null && deep != null) wsDeep[id] = deepTab to deep
            o.optJSONObject("keep")?.let { k ->
                val into = wsKeeps.getOrPut(id) { mutableMapOf() }
                k.keys().forEach { key -> into[key] = k.optString(key) }
            }
        }
    }

    // ── A CLOSED TAB COMES BACK (Ctrl+Shift+T; Jim, 2026-12-14: "make sure actually recovers last tab as it was") ──
    // Closing a tab remembers it as a restart would have found it: its screen, its room, its drawer, its open note,
    // what was open inside (deep token), where its lists stood (TabKeep), its title, and its place in the strip. The
    // stack is the strip's one stack (eu-look ClosedTabs, shared with other apps' tabs shown here; docs/SHARED_TABS.md
    // §30), kept in Prefs beside the open tabs, so the way back survives a restart too.
    fun persistClosedTabs() {
        if (wsRestored) runCatching { Prefs.setClosedTabsJson(com.eumeter.look.desk.HostTabs.writeClosed(guestExtras.closed) { it as? String }) }
    }
    /** The tab closed last, back at its old place and in front. False: it cannot come back (its note is gone). */
    fun reopenWorkspace(e: com.eumeter.look.ClosedTabs.Own): Boolean {
        val o = runCatching { org.json.JSONObject(e.what as String) }.getOrNull() ?: return false
        // an untitled note left empty went when its tab closed (closeWorkspace): there is no such tab to bring back,
        // and a bare notes list in its name would be a wrong thing
        val note = o.optString("note").takeIf { it.isNotBlank() }
        if (note != null && o.optString("room").isBlank() &&
            store.rows(com.eumeter.desktop.model.T.METRICS).none { it.optString("uid") == note }) return false
        stashActiveWorkspace()
        val id = shell.nextWsId++
        workspaces.add(e.at.coerceIn(0, workspaces.size), id)
        readWorkspace(id, o)
        restoreWorkspace(id)
        return true
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        guestExtras.ownReopen = { reopenWorkspace(it) }
        guestExtras.closed.changed = { persistClosedTabs() }
        onDispose { guestExtras.closed.changed = {} }
    }

    // Keep the saved strip current as the active workspace moves about.
    // NOT BEFORE THE RESTORE. This effect ran first on every launch — with
    // the single default tab — and overwrote the saved strip before the
    // restore below had read it, so every restart came up with one tab
    // (Jim: "reinstalling/rebooting and tabs are lost").
    fun recordDeep(ws: Int, onTab: Tab, token: String?) {
        val before = wsDeep[ws]
        if (token == null) { if (before?.first == onTab) wsDeep.remove(ws) else return }
        else wsDeep[ws] = onTab to token
        // Never before the restore has read the saved strip — writing
        // first would overwrite it with the single default tab.
        if (wsDeep[ws] != before && wsRestored) persistWorkspaces()
    }
    androidx.compose.runtime.LaunchedEffect(tab, openRoom, openDrawer, activeWs, wsRestored) {
        if (wsRestored) persistWorkspaces()
    }
    // a scroll moved (TabKeep): written a moment after it settles, not at every frame of it
    androidx.compose.runtime.LaunchedEffect(keepMoved) {
        if (keepMoved == 0 || !wsRestored) return@LaunchedEffect
        kotlinx.coroutines.delay(700)
        persistWorkspaces()
    }
    // ── A TAB STANDING IN ANOTHER FAMILY APP (docs/SHARED_TABS.md §31) ── The strip's window hands it over and takes it
    // back; the tab's own window (a MainScaffold with `lent`) draws it meanwhile.
    fun takeOut(id: Int): Boolean {
        val idx = workspaces.indexOf(id)
        if (idx < 0) return false
        if (id == activeWs) stashActiveWorkspace()
        val last = workspaces.size == 1
        shell.stoodAt[id] = idx
        shell.lent += id
        if (last) {
            // eumeter has nothing of its own left to show: its window goes out of sight, its engines stay
            newWorkspace(); shell.standIn = activeWs
            com.eumeter.desktop.FamilyDoor.windowWanted.value = false
        }
        workspaces.remove(id)
        if (id == activeWs) restoreWorkspace(workspaces[(idx - 1).coerceAtLeast(0)]) else persistWorkspaces()
        return true
    }
    fun putBack(id: Int) {
        if (!shell.lent.remove(id)) return
        stashActiveWorkspace()
        val unused = shell.standIn?.takeIf { it in workspaces && wsTabs[it] == Tab.HOME && wsRoomKeys[it] == null && wsDrawers[it] == null && (wsTrails[it]?.size ?: 0) == 0 }
        shell.standIn = null
        workspaces.add((shell.stoodAt.remove(id) ?: workspaces.size).coerceIn(0, workspaces.size), id)
        unused?.let { workspaces.remove(it); wsTabs.remove(it); wsTrails.remove(it); shell.wsUids.remove(it) }
        restoreWorkspace(id)
        com.eumeter.desktop.FamilyDoor.comeForward()
    }
    fun openFor(link: com.eumeter.common.EuLink): Int? {
        val roomUid = link.params[Shell.ROOM]
        val roomKey = roomUid?.let { uid ->
            val dir = roomFolderFor(store, uid) ?: return null
            val name = store.row(com.eumeter.desktop.model.T.ROOMS, uid)?.optString("name").orEmpty().ifBlank { "room" }
            acquireRoomStore(dir, name); roomNames.getOrPut(dir.absolutePath) { name }
            dir.absolutePath
        }
        val rows = roomKey?.let { roomStores[it] } ?: store
        val note = link.id.takeIf { link.kind == "note" }
        val drawer = link.id.takeIf { link.kind == Shell.KIND_CABINET }
        val screen = when {
            note != null -> Tab.STANDING.takeIf { rows.rows(com.eumeter.desktop.model.T.METRICS).any { it.optString("uid") == note && it.isLive } }
            drawer != null -> Tab.HOME.takeIf { com.eumeter.desktop.store.CabinetOps.drawersLive(rows).any { it.optString("uid") == drawer } }
            link.kind == Shell.KIND_SCREEN -> Tab.entries.firstOrNull { it.name.equals(link.id, ignoreCase = true) }
            else -> null
        } ?: return null
        val id = shell.nextWsId++
        workspaces.add(id)
        wsTabs[id] = screen; wsRoomKeys[id] = roomKey; wsTrails[id] = BackTrail(); wsDrawers[id] = drawer
        if (note != null) wsNotes[id] = note
        persistWorkspaces()
        return id
    }
    if (lent == null) androidx.compose.runtime.SideEffect {
        shell.takeOut = ::takeOut; shell.putBack = ::putBack; shell.openFor = ::openFor; shell.turnTo = ::switchWorkspace; shell.persist = ::persistWorkspaces
        shell.closedAway = { id -> if (shell.lent.remove(id)) { rememberAndForget(id, shell.stoodAt.remove(id) ?: workspaces.size); persistWorkspaces() } }
        shell.openAside = { n, d, t, r -> openAside(n, d, t, r) }
        shell.all = { if (wsRestored) workspaces.toList() + shell.lent else emptyList() }
    }
    androidx.compose.runtime.SideEffect {
        page.goTo = { goTo(it) }
        page.leaveIf = { uid -> if (openRoom?.store?.roomUid == uid) leaveRoom() }
    }
    // what the tab in front is, for its name and its link (titleOf, linkOf), in either kind of window
    if (wsRestored) { wsTabs[activeWs] = tab; wsRoomKeys[activeWs] = roomKeyOf(openRoom); wsDrawers[activeWs] = openDrawer }
    if (lent == null) androidx.compose.runtime.DisposableEffect(shell) {
        com.eumeter.desktop.FamilyDoor.shell.value = shell
        onDispose { if (com.eumeter.desktop.FamilyDoor.shell.value === shell) com.eumeter.desktop.FamilyDoor.shell.value = null }
    }
    // the family knows each tab by its name and link, and the app a tab stands in shows the name as it changes
    val known = if (!wsRestored) emptyList() else (if (lent != null) listOf(lent) else workspaces.toList()).map { Triple(shell.uidOf(it), shell.linkOf(it), shell.titleOf(it)) }
    androidx.compose.runtime.LaunchedEffect(known) { withContext(Dispatchers.IO) { known.forEach { (id, link, title) -> com.eumeter.desktop.FamilyDoor.known(id, link, title) } } }

    // RESTORE ONCE, at start. Rooms come back through the same store cache
    // a click would have used; a room whose folder is gone lands on Home.
    if (lent == null) androidx.compose.runtime.LaunchedEffect(Unit) {
        // the tabs closed in the last run can still come back
        guestExtras.closed.set(com.eumeter.look.desk.HostTabs.readClosed(Prefs.closedTabsJson()) { it })
        val json = Prefs.workspacesJson() ?: run { wsRestored = true; return@LaunchedEffect }
        try { runCatching {
            val arr = org.json.JSONArray(json)
            if (arr.length() == 0) return@LaunchedEffect
            var activeId = 1
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = if (i == 0) 1 else shell.nextWsId++
                if (i > 0) workspaces.add(id)
                readWorkspace(id, o)
                if (o.optBoolean("active")) activeId = id
            }
            restoreWorkspace(activeId)
        } } finally { wsRestored = true }
    }
    // A LINK FROM OUTSIDE OPENS A NEW TAB (FAM-9; Jim, 2026-11-23: "we don't like new windows always prefer new
    // tab"): another family app, a second launch, the desktop's eu:// handler. The new tab lands on the home, whose
    // grid takes the link (FamilyDoor.handed) and opens it as its own links open. Only once the saved tabs are back,
    // so the restore can't overwrite it.
    if (lent == null) androidx.compose.runtime.DisposableEffect(wsRestored) {
        if (!wsRestored) return@DisposableEffect onDispose { }
        val open: (com.eumeter.common.EuLink) -> Unit = { link ->
            // one of our own tabs' links (Shell.linkOf) names a screen, a cabinet or a place in a room: that, in a tab
            val ours = link.kind == Shell.KIND_SCREEN || link.kind == Shell.KIND_CABINET || Shell.ROOM in link.params
            val made = if (ours) shell.openFor(link) else null
            if (made != null) switchWorkspace(made) else { newWorkspace(); com.eumeter.desktop.FamilyDoor.handed.value = link }
        }
        com.eumeter.desktop.FamilyDoor.newTab = open
        onDispose { if (com.eumeter.desktop.FamilyDoor.newTab === open) com.eumeter.desktop.FamilyDoor.newTab = null }
    }

    // THE COMPOSE BUTTON (FILING_CABINET_SPEC.md §16): a standing note
    // without the form — made, filed where loose notes go (the drawer
    // you stand in, else Unsorted or your chosen place), its panel
    // placed, and the editor opened on it. Ctrl+N and the icon in the
    // header both land here.
    fun newLooseNote() {
        val roomTabs = listOf(Tab.HOME, Tab.LOG, Tab.QUICK_NOTES, Tab.STANDING, Tab.METRICS, Tab.PULSE)
        val target = openRoom?.takeIf { tab in roomTabs }?.store ?: store
        val made = runCatching {
            com.eumeter.desktop.store.CabinetOps.createLooseNote(target, if (tab == Tab.HOME) openDrawer else null)
        }.getOrNull() ?: return
        com.eumeter.desktop.store.Prefs.markCabinetOpened("note:" + made.optString("uid"))
        openStandingUid = made.optString("uid")
        goTo(Tab.STANDING)
    }
    // ── Keyboard shortcuts ────────────────────────────────────────────────
    val escapeFocus = androidx.compose.ui.platform.LocalFocusManager.current
    // Ctrl+1..9,0 jump to a tab · Ctrl+PageUp/PageDown cycle tabs ·
    // Ctrl+F find in what is open, F3 the next match ·
    // Ctrl+R / F5 refresh from the folder. Field-level commits (Ctrl+Enter,
    // Ctrl+S) live on their editors.
    androidx.compose.runtime.DisposableEffect(store) {
        val digitKeys = listOf(
            androidx.compose.ui.input.key.Key.One,
            androidx.compose.ui.input.key.Key.Two,
            androidx.compose.ui.input.key.Key.Three,
            androidx.compose.ui.input.key.Key.Four,
            androidx.compose.ui.input.key.Key.Five,
            androidx.compose.ui.input.key.Key.Six,
            androidx.compose.ui.input.key.Key.Seven,
            androidx.compose.ui.input.key.Key.Eight,
            androidx.compose.ui.input.key.Key.Nine,
            // Ctrl+0 is the tenth tab, the way a browser reads 0 as "the
            // last one" — the row of digits runs out before the tabs do.
            androidx.compose.ui.input.key.Key.Zero,
        )
        fun refresh() {
            scope.launch { withContext(Dispatchers.IO) { store.load() } }
        }
        keys.handler = handler@{ e ->
            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@handler false
            if (e.key == androidx.compose.ui.input.key.Key.F5) {
                refresh(); return@handler true
            }
            // Alt+Left goes back, the gesture every browser and file manager
            // on this desktop already answers to. Not Ctrl+Left: inside a
            // note that is word-wise cursor movement, and taking it would
            // break editing on the screen the button matters most on.
            if (e.isAltPressed && e.key == androidx.compose.ui.input.key.Key.DirectionLeft) {
                goBack(); return@handler true
            }
            // An open find, from wherever the focus is (FindTargets).
            if (e.key == androidx.compose.ui.input.key.Key.F3) return@handler keys.finds.step(!e.isShiftPressed)
            if (e.key == androidx.compose.ui.input.key.Key.Escape) return@handler keys.finds.close()
            if (!e.isCtrlPressed) return@handler false
            val digit = digitKeys.indexOf(e.key)
            when {
                digit in Tab.entries.indices -> { goTo(Tab.entries[digit]); true }
                e.key == androidx.compose.ui.input.key.Key.R -> { refresh(); true }
                e.key == androidx.compose.ui.input.key.Key.F && !e.isAltPressed && !e.isShiftPressed -> keys.finds.open()
                e.key == androidx.compose.ui.input.key.Key.N -> { newLooseNote(); true }
                // a tab standing in another app: Ctrl+W closes it there too; making, reopening and cycling tabs is the strip's
                lent != null && e.key == androidx.compose.ui.input.key.Key.W -> { com.eumeter.desktop.FamilyDoor.closeLent(lent); true }
                lent != null && (e.key == androidx.compose.ui.input.key.Key.T || e.key == androidx.compose.ui.input.key.Key.Tab) -> false
                // Ctrl+Shift+T: the tab closed last comes back, where it was and as it was
                e.key == androidx.compose.ui.input.key.Key.T -> { if (e.isShiftPressed) guestExtras.reopenClosed() else newWorkspace(); true }
                e.key == androidx.compose.ui.input.key.Key.W -> { closeWorkspace(activeWs); true }
                e.key == androidx.compose.ui.input.key.Key.Tab -> {
                    val i = workspaces.indexOf(activeWs)
                    val n = workspaces.size
                    val next = if (e.isShiftPressed) (i - 1 + n) % n else (i + 1) % n
                    switchWorkspace(workspaces[next]); true
                }
                e.key == androidx.compose.ui.input.key.Key.PageDown -> {
                    goTo(Tab.entries[(tab.ordinal + 1) % Tab.entries.size]); true
                }
                e.key == androidx.compose.ui.input.key.Key.PageUp -> {
                    goTo(Tab.entries[(tab.ordinal + Tab.entries.size - 1) % Tab.entries.size]); true
                }
                else -> false
            }
        }
        // Escape, when nothing else took it: one step back (EscapeBack), the way Back is on the phone.
        keys.after = after@{ e ->
            if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || e.key != androidx.compose.ui.input.key.Key.Escape) return@after false
            if (e.isCtrlPressed || e.isAltPressed || e.isShiftPressed) return@after false
            val atHome = tab == Tab.HOME && openRoom == null && openDrawer == null
            when (EscapeBack.step(keys.textInputActive, innerBack?.first == tab, trailDepth > 0, atHome)) {
                EscapeBack.Step.NOTHING -> false
                EscapeBack.Step.LEAVE_FIELD -> { escapeFocus.clearFocus(); true }
                EscapeBack.Step.BACK -> { goBack(); true }
                EscapeBack.Step.HOME -> { land(BackTrail.Place(Tab.HOME, null)); true }
            }
        }
        onDispose { keys.handler = null; keys.after = null }
    }
    // THE PLACE'S PICTURE BEHIND THE WHOLE COLUMN (Jim, 2026-11-08): the
    // home grid reports its backdrop while it stands (LayoutGridScreen's
    // onBackdrop) and the shell draws it under the greeting strip, the tab
    // strip and the grid alike, so the picture no longer stops dead at the
    // tabs. Null while any other tab is up, or the grid is a list or a search.
    var shellBackdrop by remember { mutableStateOf<java.io.File?>(null) }
    // THE TOP CHROME KEEPS THE PICTURE ON EVERY TAB (Jim, 2026-11-09: the
    // strip going "from background image toned on home to black elsewhere"
    // was jarring): home's picture stays behind the greeting and the tab
    // strip whichever tab is up — the same top section, never re-rendered
    // — and the page area below it is each tab's own. On Home the grid's
    // report still paints the whole column.
    val chromeBackdrop by store.backgroundFile.collectAsState()
    var chromeBottomPx by remember { mutableStateOf(0f) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxSize().euMouseBack { if (activeInnerBack == null && trail.isEmpty()) false else { goBack(); true } }) {
            // Hidden means HIDDEN. An icon-only rail is barely narrower
            // than a labelled one, so it gave back almost none of the
            // window — the point of collapsing is to leave the record
            // alone, so the rail goes away entirely and one small button
            // brings it back.
            if (railExpanded) {
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    // Scrolls: on a short window the lower tabs were simply
                    // unreachable, with nothing indicating they existed.
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    IconButton(
                        onClick = { Prefs.setRailExpanded(false); railExpanded = false },
                        modifier = Modifier.padding(top = 6.dp).size(36.dp),
                    ) {
                        Icon(
                            Icons.Outlined.ChevronLeft,
                            contentDescription = "Hide menu",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Tab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = tab == t,
                            onClick = { goTo(t) },
                            // a pointer's row, not a thumb's: Material's 56 dp items left the lower tabs
                            // below a laptop window's fold (2026-11-28, eu-look EuDesk)
                            modifier = Modifier.height(50.dp),
                            icon = { Icon(t.icon, contentDescription = t.label) },
                            label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                    Spacer(Modifier.padding(bottom = 6.dp))
                }
            }
            Box(Modifier.fillMaxSize()) {
            // ONE IMAGE, NEVER SWAPPED (Jim, 2026-11-09: the bar was
            // "regenerating every tab change and flashing black"): the same
            // HomeBackdrop stays in the tree across tabs — the bitmap is
            // decoded once — and only the CLIP moves, read at draw time: the
            // whole column while Home's grid reports its backdrop, the top
            // chrome otherwise.
            (shellBackdrop ?: chromeBackdrop)?.let { file ->
                Box(
                    Modifier.fillMaxSize().drawWithContent {
                        if (shellBackdrop != null) drawContent()
                        else clipRect(bottom = chromeBottomPx) { this@drawWithContent.drawContent() }
                    },
                ) { HomeBackdrop(file, shown = true) }
            }
            Column(Modifier.fillMaxSize()) {
                // A LIGHT top strip. It carries the greeting — the app's
                // gentle way in belongs at the very top, not wedged above
                // the panels — plus the sync control. No divider and no
                // surface of its own: a heavy bar sitting over the grid as
                // it scrolls makes the chrome feel primary, when the record
                // underneath is the thing that matters.
                Row(
                    // Some air, but not a toolbar's worth: the strip should
                    // read as the page beginning, not as chrome sitting on
                    // top of it.
                    Modifier.fillMaxWidth().padding(
                        start = if (railExpanded) 16.dp else 8.dp,
                        end = 8.dp, top = 8.dp, bottom = 4.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!railExpanded) {
                        IconButton(
                            onClick = { Prefs.setRailExpanded(true); railExpanded = true },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Menu,
                                contentDescription = "Show menu",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        // HOME, findable. The eumeter logo in the rail is
                        // the home button, but with the rail collapsed
                        // people look for home up here beside back — so it
                        // is up here beside back. Hidden while already on
                        // Home with nothing to leave: a lit control that
                        // does nothing teaches people controls do nothing.
                        // A ROOM IS NOT HOME: inside one, Home is shown and
                        // takes you out to the main home screen (Jim).
                        if (tab != Tab.HOME || activeInnerBack != null || openRoom != null || openDrawer != null) {
                            IconButton(
                                onClick = {
                                    // Out of any inner view first, and the
                                    // search with it — already on Home with
                                    // the search up, goTo() has nowhere to go.
                                    activeInnerBack?.invoke()
                                    clearDeepOpens()
                                    homeResetTick++
                                    goTo(Tab.HOME, room = null, drawer = null)
                                    // HOME IS THE ROOT (Jim, 2026-11-09: back "from
                                    // home then goes forward to where you were"): the
                                    // trail ends here, so Back on home is inert.
                                    trail.clear()
                                    trailDepth = 0
                                },
                                modifier = Modifier.size(36.dp).handCursor(),
                            ) {
                                Icon(
                                    Icons.Outlined.Home,
                                    contentDescription = "Home",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    // BACK — one step, to wherever you actually came from.
                    // Subtle by design: it is a way out, not a thing to
                    // look at, so it wears the quiet variant tint and only
                    // appears once there is somewhere behind you. On the
                    // first screen of a session there is nothing to undo,
                    // and an always-visible dead arrow is worse than none.
                    if (trailDepth > 0 || activeInnerBack != null) {
                        IconButton(
                            onClick = { goBack() },
                            modifier = Modifier.size(36.dp).handCursor(),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    // The phone's greeting, verbatim: date BELOW the
                    // message, titleLarge over bodyMedium, same colours. I
                    // had reflowed it onto one line at smaller sizes to save
                    // height — which is the reinvention Jim keeps having
                    // to point out. The phone's version is the design.
                    // THE GREETING OPENS THE CALENDAR (Jim, 2026-09-30: a
                    // tap on it "does nothing now, might as well bring up a
                    // cute elegant calendar"). The words are the target, not
                    // the empty strip beside them; the card hangs below them
                    // and any click elsewhere puts it away.
                    Box(Modifier.weight(1f)) {
                        var calendarOpen by remember { mutableStateOf(false) }
                        Column(
                            Modifier
                                .clip(EuShapes.Small)
                                .handCursor()
                                .clickable { calendarOpen = !calendarOpen },
                        ) {
                            Text(
                                timeAwareGreeting(com.eumeter.desktop.store.RecordSettings.dayChangeTime(store)),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                todayDateString(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (calendarOpen) com.eumeter.ui.time.CalendarGlancePopup(
                            onDismiss = { calendarOpen = false },
                            weekStartsOn = com.eumeter.desktop.store.RecordSettings.weekStartCalendar(store),
                            // eucalendar's days and "Open eucalendar", only where eucalendar is; else the card as it was (CalendarLink)
                            events = remember { com.eumeter.desktop.CalendarLink.glance() },
                        )
                    }
                    // No last-read time here. When the sync worked there is
                    // nothing to say, and Settings already reports it for
                    // the times you actually want to check — the phone does
                    // the same.
                    //
                    // ONE ROW OF ICONS, as on the phone: + · note · sync · gear,
                    // all beside the greeting. They used to be split across
                    // two rows — sync here, + and gear on the grid's own
                    // header — which drew the sync circle twice and cost the
                    // home area a second band of chrome.
                    //
                    // THE SAME FOUR, IN THE SAME ORDER AS THE PHONE: + · note ·
                    // sync · gear (§16). The history button is the desktop's
                    // own, so it stands BEFORE the group rather than inside
                    // it — it used to sit between + and the note, which made
                    // the two rows read in different orders.
                    //
                    // WHAT JUST HAPPENED — behind a small history icon,
                    // not face-forward. The standing list used to unroll
                    // right over the top of the grid the moment anything
                    // was recorded (Jim: too in-your-face, covering
                    // valuable stuff). Same lines, same Edit/Undo/clear —
                    // they just open on click now.
                    //
                    // ON A PICTURE THE ICONS SIT ON A WELL — the phone's
                    // HomeHeader pill, verbatim (CircleShape, surface at
                    // 0.78): the strip has no surface of its own, so over a
                    // backdrop the buttons need their own quiet ground to
                    // stay visible (Jim, 2026-11-09: "buttons at top need
                    // the pill to still be visible").
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = if (shellBackdrop != null || chromeBackdrop != null) Modifier
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))
                            .padding(horizontal = 2.dp)
                        else Modifier,
                    ) {
                    // ARRANGING, THE WHOLE ROW GIVES WAY to Organise and Done, as on the phone's
                    // header (FAMILY_UI §13): what the strip does on every other occasion waits.
                    val arranging = tab == Tab.HOME && homeEditing
                    if (tab == Tab.HOME && !arranging) {
                        var recentOpen by remember { mutableStateOf(false) }
                        Box {
                            LabelTooltip("Recent captures") {
IconButton(
                                onClick = { recentOpen = true },
                                modifier = Modifier.size(32.dp).handCursor(),
                            ) {
                                Icon(
                                    Icons.Outlined.History,
                                    contentDescription = "Recent captures",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
}
                            com.eumeter.look.EuMenu(
                                expanded = recentOpen,
                                onDismissRequest = { recentOpen = false },
                            ) {
                                val recentEntries by recent.entries.collectAsState()
                                Column(
                                    Modifier
                                        .width(340.dp)
                                        .heightIn(max = 420.dp)
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp),
                                ) {
                                    if (recentEntries.isEmpty()) {
                                        Text(
                                            "Nothing recorded in the last while.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(vertical = 8.dp),
                                        )
                                    } else {
                                        RecentActionsStrip(recent)
                                    }
                                }
                            }
                        }
                    }
                    // + and the gear are HOME'S controls (a new metric, this
                    // grid's layout), so they appear only on Home; sync is
                    // every tab's and always shows.
                    if (tab == Tab.HOME && !homeEditing) {
                        LabelTooltip("New metric") {
IconButton(
                            onClick = { openNewMetric = true },
                            modifier = Modifier.size(32.dp).handCursor(),
                        ) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = "New metric",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
}
                    }
                    if (!arranging) {
                    // THE BELL: here only while in use, no space otherwise (ui-core BellState.shows;
                    // Jim, 2026-11-22), as on the phone's header; what eumessages
                    // desktop keeps, every switch in Settings › Notifications (DesktopBell).
                    DesktopTrayBell(size = 32.dp)
                    // SYNC — the one control eumeter keeps for the carrying.
                    // It writes what is pending, asks eusync to carry (quick
                    // by default; Settings can make it a full check), then
                    // reads the folder back so anything that arrived is on
                    // screen. eusync owns the schedule; this is "do it now".
                    // NEW NOTE, before sync: the daily act (§16).
                    LabelTooltip("New note (Ctrl+N)") {
IconButton(
                        onClick = { newLooseNote() },
                        modifier = Modifier.size(32.dp).handCursor(),
                    ) {
                        Icon(
                            Icons.Outlined.EditNote,
                            contentDescription = "New note (Ctrl+N)",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
}
                    // SEARCH EVERYTHING: home as a cabinet (§17.6) — the one
                    // cabinet control that earns a place on the strip; the
                    // list view stays behind the gear. ON EVERY TAB (Jim,
                    // 2026-11-18: "search button on top bar across more
                    // screens … to quickly jump somewhere else in a tab you
                    // might be done with"): from another tab it goes to this
                    // record's Home with the search open, and Back returns.
                    run {
                        LabelTooltip("Search everything") {
IconButton(
                            onClick = {
                                if (tab != Tab.HOME) goTo(Tab.HOME, openRoom, null)
                                openSearch = true
                            },
                            modifier = Modifier.size(32.dp).handCursor(),
                        ) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = "Search everything",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
}
                    }
                    LabelTooltip("Sync now") {
IconButton(
                        onClick = { doSync() },
                        modifier = Modifier.size(32.dp).handCursor(),
                    ) {
                        Icon(
                            Icons.Outlined.Sync,
                            contentDescription =
                                if (Prefs.syncMode() == "full") "Full check" else "Quick sync",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                                .then(if (syncing || eusyncCarrying) turning() else Modifier),
                        )
                    }
}
                    }
                    // GEAR LAST — the row's escape hatch, where a hand
                    // reaches for it. Opens the grid's own menu (layout
                    // import, then Settings), which is anchored under here.
                    if (arranging) {
                        // ARRANGING: the row gives way to Organise and Done — the phone header's own pair:
                        // the layer's organiser (ui-core's OrganiseSheet) and ui-core's EditDoneButton.
                        LabelTooltip("Organise") {
IconButton(
                            onClick = { homeOrganise++ },
                            modifier = Modifier.size(32.dp).handCursor(),
                        ) {
                            Icon(
                                Icons.Outlined.Category,
                                contentDescription = "Organise",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
}
                        com.eumeter.ui.grid.EditDoneButton(
                            onDone = { homeEditDone++ },
                            modifier = Modifier.padding(start = 4.dp).handCursor(),
                        )
                    } else if (tab == Tab.HOME) {
                        LabelTooltip("Quick settings") {
IconButton(
                            onClick = { openLayoutMenu = true },
                            modifier = Modifier.size(32.dp).handCursor(),
                        ) {
                            Icon(
                                Icons.Outlined.Settings,
                                contentDescription = "Quick settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
}
                    }
                    }
                }
                // (a tab standing in another app has that app's strip over it)
                if (lent == null) {
                // REAL TABS (Jim): each one its own workspace. "+"
                // opens a fresh tab at Home; open a note there and switch
                // away — coming back lands exactly where it stood, caret
                // and all. Ctrl+T new, Ctrl+W close, Ctrl+Tab cycle.
                //
                // ONE WIDTH FOR EVERY TAB. A tab sized to its label grew and
                // shrank as notes opened and closed, and the whole strip
                // shuffled under the pointer with it (Jim). Fixed slots
                // also make dragging honest: a slot is a known distance, so
                // the dragged tab can follow the pointer and swap places the
                // moment it crosses a neighbour's middle.
                // THE FAMILY'S STRIP (eu-look FamilyTabs, 2026-11-27: one tab
                // style for every app — tester: "consistency is bigger than any
                // existing one being prioritized"). Everything below is what this
                // window gives it: its tabs' own colours, the cut-out over a home
                // picture, its tooltips and the X11 side buttons.
                val tabScroll = rememberScrollState()
                val tabDensity = androidx.compose.ui.platform.LocalDensity.current
                val slotPx = with(tabDensity) { (com.eumeter.look.EuTabs.WIDTH + com.eumeter.look.EuTabs.GAP).toPx() }
                // A BAND, NOT A BLOB. The selected tab used to be a lighter
                // grey box sitting on the same colour as the page beneath it
                // — a floating slab with nothing to belong to (Jim: "ugly
                // floating grey"). Browser tabs work the other way round:
                // the STRIP is the different colour, and the active tab is
                // the page's own colour continuing up into it, so it reads
                // as attached to what it shows. Room tabs still wear the
                // room's colour on top of the band.
                // OVER THE PICTURE (Jim, 2026-11-08: the tabs' hard edge on
                // the picture "feels a bit rough"; 2026-11-09: "other tabs
                // grey/black as now but the home tab has background image
                // colour"): the band keeps its plain colour, and the active
                // tab is CUT OUT of it (Offscreen layer + Clear), so the
                // washed picture — the page's own ground — shows through
                // that one tab and the page visibly continues up into the
                // strip, as it does in plain colours. Room tabs still wear
                // the room's colour on top.
                val overPicture = shellBackdrop != null
                val stripTabs = workspaces.map { id ->
                    val sel = id == activeWs
                    val wsTab = if (sel) tab else (wsTabs[id] ?: Tab.HOME)
                    val wsRoom = if (sel) roomKeyOf(openRoom) else wsRoomKeys[id]
                    // The screen's own title wins over the tab's generic
                    // name: three "Standing notes" tabs are three tabs
                    // you have to click through to tell apart (Jim).
                    val label = wsTitles[id]?.takeIf { wsTitleTabs[id] == null || wsTitleTabs[id] == wsTab }
                        ?: wsRoom?.let { roomNames[it] } ?: wsTab.label
                    // A ROOM'S TAB WEARS THE ROOM'S COLOUR (Jim) — the
                    // banner colour from its own record, read off the
                    // room store's cached rows.
                    val roomColour: androidx.compose.ui.graphics.Color? = wsRoom?.let { key ->
                        roomStores[key]?.let { rs ->
                            rs.rows(com.eumeter.desktop.model.T.ROOMS)
                                .firstOrNull { it.optString("uid") == rs.roomUid }
                                ?.let { row ->
                                    runCatching { org.json.JSONObject(row.optString("config").ifBlank { "{}" }) }
                                        .getOrNull()?.optString("bannerColorHex")
                                }
                                ?.takeIf { it.isNotBlank() }
                                ?.let { hex -> com.eumeter.ui.util.parseColorOrDefault(hex, MaterialTheme.colorScheme.primary) }
                        }
                    }
                    com.eumeter.look.TabItem(
                        id = id.toString(),
                        title = label,
                        // The tab is the page continuing upward, so it
                        // wears the colour of what sits under it: the
                        // note editor's paper for a notes tab, the
                        // ground for everything else.
                        fill = roomColour ?: if (wsTab == Tab.STANDING) com.eumeter.ui.theme.notePaperColor() else null,
                        idleFill = roomColour?.copy(alpha = 0.35f),
                        content = if (roomColour != null && sel) com.eumeter.ui.util.contrastingContentColor(roomColour) else null,
                        // The cutout: the plain active tab over a picture.
                        cutout = overPicture && sel && roomColour == null && wsTab != Tab.STANDING,
                    )
                }
                // OTHER FAMILY APPS' TABS IN THIS STRIP (docs/SHARED_TABS.md §13): a browser page, a folder, a file,
                // laid over eumeter's page by eushell while its tab is the one open. Nothing of them comes into eumeter:
                // each stays its own program. The guests kept pinned are a file of eumeter's own settings, never the record.
                var moveFailed by remember { mutableStateOf<String?>(null) }
                moveFailed?.let { h ->
                    com.eumeter.look.EuConfirm(title = "The tab stays here", text = "$h didn't take it. It may be closed, or busy with a question of its own.", confirm = "OK", onConfirm = { moveFailed = null }, onDismiss = { moveFailed = null })
                }
                val guestHost = remember {
                    val f = java.io.File(com.eumeter.desk.XdgPaths.config, "eumeter/guests.json")
                    com.eumeter.look.desk.HostTabs("eumeter", guestExtras, runCatching { f.readText() }.getOrNull(),
                        keep = { t -> runCatching { com.eumeter.common.SafeFile.writeText(f, t) } })
                }
                androidx.compose.runtime.DisposableEffect(guestHost) {
                    com.eumeter.desktop.FamilyDoor.tabs = guestHost
                    // eumeter's own tabs go to other family apps too: dragged out of the strip, or "Move to …" (docs/SHARED_TABS.md §31)
                    guestExtras.ownLink = { i -> workspaces.getOrNull(i)?.let { shell.linkOf(it) to shell.titleOf(it) } }
                    guestExtras.ownDrag = { i ->
                        with(com.eumeter.look.desk.TabDragHelp) {
                            tabDragOutOwn("own${workspaces.getOrNull(i)}", "eumeter", guestExtras) {
                                workspaces.getOrNull(i)?.let { com.eumeter.desktop.FamilyDoor.owner.drag(shell.uidOf(it), shell.linkOf(it), shell.titleOf(it)) }
                            }
                        }
                    }
                    guestExtras.ownMenu = { i ->
                        val id = workspaces.getOrNull(i)
                        if (id == null) emptyList()
                        else com.eumeter.desktop.FamilyDoor.owner.hosts.map { h ->
                            "Move to $h" to { com.eumeter.desktop.FamilyDoor.owner.moveTo(shell.uidOf(id), shell.linkOf(id), shell.titleOf(id), h) { moveFailed = h } }
                        }
                    }
                    guestExtras.guestDrag = { id -> Modifier.then(with(com.eumeter.look.desk.TabDragHelp) { tabDragOutFor(guestHost, guestExtras, id) }) }
                    onDispose { if (com.eumeter.desktop.FamilyDoor.tabs === guestHost) com.eumeter.desktop.FamilyDoor.tabs = null; guestHost.closing(); guestHost.stop() }
                }
                com.eumeter.desktop.FamilyDoor.window?.let { com.eumeter.look.desk.HostTabsPlacing(guestHost, it) }
                androidx.compose.runtime.CompositionLocalProvider(com.eumeter.look.LocalStripExtras provides guestExtras) {
                com.eumeter.look.FamilyTabs(
                    tabs = stripTabs,
                    selected = workspaces.indexOf(activeWs),
                    onSelect = { i -> workspaces.getOrNull(i)?.let { switchWorkspace(it) } },
                    // the last tab's ✕ closes the window, as the window's own close does (docs/SHARED_TABS.md §16)
                    onClose = { i -> if (workspaces.size <= 1) com.eumeter.desktop.FamilyDoor.closeWindow() else workspaces.getOrNull(i)?.let { closeWorkspace(it) } },
                    onNew = { newWorkspace() },
                    // DRAG TO REARRANGE (Jim): one neighbour at a time.
                    onMove = { from, to -> workspaces.getOrNull(from)?.let { moveWorkspace(it, to - from) } },
                    tabModifier = { Modifier.handCursor() },
                    scroll = tabScroll,
                    hint = { words, content -> LabelTooltip(words) { content() } },
                    closeHint = "Close tab (Ctrl+W)",
                    newHint = "New tab (Ctrl+T)",
                    modifier = Modifier
                        .onGloballyPositioned { chromeBottomPx = it.positionInParent().y + it.size.height }
                        .then(
                            if (overPicture) Modifier.graphicsLayer {
                                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                            } else Modifier,
                        )
                        // A SIDEWAYS PUSH SCROLLS A SIDEWAYS STRIP (Jim): on
                        // this hardware it arrives as button 4/5 presses (X11's
                        // 6/7 renumbered by AWT), which no scroll handler sees.
                        // One press = half a slot, same as one wheel notch (the
                        // wheel itself is the strip's own).
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                    val button = (ev.nativeEvent as? java.awt.event.MouseEvent)?.button
                                    if (button == 4 || button == 5) {
                                        if (ev.type == androidx.compose.ui.input.pointer.PointerEventType.Press) {
                                            scope.launch { tabScroll.scrollBy((if (button == 5) 1f else -1f) * slotPx / 2f) }
                                        }
                                        ev.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        },
                )
                }
                }
                // A GENTLE NUDGE when the carrier is closed. eusync does
                // all the carrying, and it being shut is the one quiet state
                // where everything still LOOKS fine while nothing travels.
                // Not an error — just a small line at the top of Home with
                // the one-click fix, for whoever didn't know.
                if (tab == Tab.HOME) {
                    // It starts from what was seen last: from "true", the line came a moment after every return home
                    // and pushed every tile down (Jim, 2026-12-17: "weirdly jumpy").
                    val eusyncUp by androidx.compose.runtime.produceState(LastSeen.eusyncUp) {
                        while (true) {
                            // "Closed" = installed but not listening. Not
                            // installed is Settings' story, not a nag here.
                            // ON IO: this ping ran on the UI thread, and
                            // when eusync wedged, its unbounded connect
                            // froze eumeter whole (the Sept-7 hang).
                            value = withContext(Dispatchers.IO) {
                                runCatching {
                                    !com.eumeter.desktop.store.EusyncCall.installed() ||
                                        com.eumeter.desktop.store.EusyncCall.available()
                                }.getOrDefault(true)
                            }
                            LastSeen.eusyncUp = value
                            kotlinx.coroutines.delay(5_000)
                        }
                    }
                    if (!eusyncUp) {
                        // ONE quiet line. A TextButton's minimum touch
                        // height turned this into a band of chrome for a
                        // sentence (Jim: massive banner for one line) —
                        // an inline text link says the same thing at text
                        // height, still plainly visible, still one click.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 1.dp),
                        ) {
                            // The sentence takes what is left and wraps; the
                            // link is one unbreakable phrase — it was being
                            // squeezed into "Open / eusync" on narrow windows.
                            Text(
                                "eusync isn't running: what you record stays " +
                                    "on this machine until it carries it.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(10.dp))
                            val openScope = rememberCoroutineScope()
                            Text(
                                "Open eusync",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .handCursor()
                                    .clickable {
                                        // Off the UI thread: open() may stop a
                                        // wedged instance and wait for a fresh one.
                                        openScope.launch(Dispatchers.IO) {
                                            runCatching { com.eumeter.desktop.store.EusyncCall.open() }
                                        }
                                    },
                            )
                        }
                    }
                }
                // A pre-sync warning is real and must not be silent, but it
                // only appears when there IS one.
                if (store.uidlessRows > 0) {
                    Text(
                        "${store.uidlessRows} pre-sync rows hidden: run a backup on the phone with the current app",
                        style = MaterialTheme.typography.labelSmall,
                        color = WarmError,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
                // Data tabs speak the OPEN ROOM's store when one is active —
                // the room folder is the room's sole record (spec §10);
                // Home/Rooms/Settings always speak the main record.
                // HOME joins the data tabs while a room is open: inside a
                // room, the grid you see is THAT room's interior — the same
                // renderer, reading the room folder's own layout rows.
                val dataTabs =
                    listOf(Tab.HOME, Tab.LOG, Tab.QUICK_NOTES, Tab.STANDING, Tab.METRICS, Tab.PULSE)
                val room = openRoom
                val inRoom = room != null && tab in dataTabs
                val contentStore = if (inRoom) room!!.store else store
                val roomRev = openRoom?.store?.revision?.collectAsState()?.value ?: 0L
                if (inRoom) androidx.compose.runtime.CompositionLocalProvider(LocalSessionGate provides sessionGate) {
                    RoomModeHeader(
                        store = room!!.store,
                        mainStore = store,
                        roomName = room.name,
                        onExit = { leaveRoom() },
                        onGear = { roomSettingsOpen = true },
                    )
                    if (roomSettingsOpen) {
                        // The room's settings from inside it — the phone's
                        // banner gear. Rows live in the MAIN record; the door
                        // hangs on the main home or a parent room's grid.
                        val roomUid = room.store.roomUid
                        val roomRow = store.row(com.eumeter.desktop.model.T.ROOMS, roomUid)
                        if (roomRow == null) {
                            roomSettingsOpen = false
                        } else {
                            val parentUid = roomRow.optString("parentRoomUid").ifBlank { null }
                            val doorStore = parentUid
                                ?.let { roomFolderFor(store, it) }
                                ?.let { acquireRoomStore(it, "") } ?: store
                            RoomSettingsDialog(
                                store = store,
                                room = roomRow,
                                roomStore = room.store,
                                isShared = com.eumeter.desktop.store.RoomOps.looksShared(store, roomUid) ||
                                    com.eumeter.desktop.store.EusyncCall.carryOf(roomRow.optString("name")) != null,
                                onCreateSurvey = { roomSettingsOpen = false; openSurveyBuilder = true; goTo(Tab.SURVEYS) },
                                onSaved = { roomSettingsOpen = false },
                                onDismiss = { roomSettingsOpen = false },
                                onArchive = {
                                    com.eumeter.desktop.store.RoomOps.archiveRoom(store, roomUid, doorStore)
                                    leaveRoom()
                                },
                                onDelete = {
                                    com.eumeter.desktop.store.RoomOps.deleteRoom(store, roomUid, doorStore)
                                    leaveRoom()
                                },
                            )
                        }
                    }
                }
                // weight(1f): the tab content takes the space that is left
                // AFTER the capture strip, rather than filling the window and
                // pushing the strip off the bottom edge.
                androidx.compose.runtime.CompositionLocalProvider(LocalSessionGate provides sessionGate) {
                Box(Modifier.weight(1f)) {
                val tabKeep = if (!wsRestored) null else remember(activeWs, openRoom?.store?.folder?.absolutePath, tab) {
                    TabKeep(wsKeeps.getOrPut(activeWs) { mutableMapOf() },
                        (openRoom?.store?.folder?.absolutePath ?: "main") + ":" + tab.name + ":") { keepMoved++ }
                }
                // rev is read so every store change recomposes the content.
                // a tab on its way between two windows is drawn by the second once the first has let go of it
                if (shell.drawnBy[activeWs].let { it == null || it === page }) androidx.compose.runtime.key(activeWs) {
                androidx.compose.runtime.DisposableEffect(Unit) {
                    val ws = activeWs
                    shell.drawnBy[ws] = page
                    onDispose { if (shell.drawnBy[ws] === page) shell.drawnBy.remove(ws) }
                }
                androidx.compose.runtime.CompositionLocalProvider(LocalEuPage provides page) {
                tabStateHolder.SaveableStateProvider(
                    "$activeWs:" +
                        (openRoom?.store?.folder?.absolutePath ?: "main") + ":" + tab.name,
                ) {
                // THE WORKSPACE THIS CONTENT BELONGS TO, by value. The
                // screens below report their open note and title through
                // callbacks that wrote to `activeWs` — read at CALL time.
                // A screen's dispose runs after a tab switch has already
                // moved activeWs, so leaving note tab A erased the note and
                // title recorded for tab B, the one just switched TO; and
                // at exit the active tab's own note was erased and saved
                // that way (2026-09-23: note tabs came back on the wrong
                // note). The key above changes with activeWs, so this
                // content is remade per workspace and the value is stable.
                val ownerWs = activeWs
                // where the screen stood at the last run (TabKeep): only once the saved strip is read
                androidx.compose.runtime.CompositionLocalProvider(LocalTabKeep provides tabKeep) {
                Revisioned(rev + roomRev) {
                    ProvideDesktopTimers(timers, contentStore, rev + roomRev) {
                    when (tab) {
                        Tab.HOME -> LayoutGridScreen(
                            store,
                            roomStore = if (inRoom) room!!.store else null,
                            drawerUid = openDrawer,
                            onBackdrop = { shellBackdrop = it },
                            onInnerBackChange = { cb ->
                                if (cb != null) innerBack = Tab.HOME to cb
                                else if (innerBack?.first == Tab.HOME) innerBack = null
                            },
                            // Entering a drawer or opening a note is an OPEN for
                            // the classic view's Opened column (device-local).
                            onEnterDrawer = { uid ->
                                com.eumeter.desktop.store.Prefs.markCabinetOpened("drawer:$uid")
                                goTo(Tab.HOME, openRoom, uid)
                            },
                            onCreateSurvey = { openSurveyBuilder = true; goTo(Tab.SURVEYS) },
                            onLeaveDrawer = { trail.pop()?.let { land(it) } ?: goTo(Tab.HOME, openRoom, null) },
                            // Home skips the whole trail: straight to this
                            // record's own grid, however deep the cabinet.
                            onGoHome = { goTo(Tab.HOME, openRoom, null) },
                            onOpenTitleChanged = { name -> setTitle(ownerWs, Tab.HOME, name) },
                            onDeepChanged = { d -> recordDeep(ownerWs, Tab.HOME, d) },
                            initialDeep = pendingDeep,
                            onConsumedDeep = { pendingDeep = null },
                            onEnterRoom = { roomUid, name ->
                                com.eumeter.desktop.store.Prefs.markCabinetOpened("room:$roomUid")
                                roomFolderFor(contentStore, roomUid)
                                    ?.let { openRoomDir(it, name) }
                            },
                            onOpenNote = { metricUid ->
                                com.eumeter.desktop.store.Prefs.markCabinetOpened("note:$metricUid")
                                openStandingUid = metricUid
                                goTo(Tab.STANDING)
                            },
                            onOpenNoteAside = { metricUid, name ->
                                com.eumeter.desktop.store.Prefs.markCabinetOpened("note:$metricUid")
                                openAside(metricUid, null, name)
                            },
                            onEnterDrawerAside = { uid, name ->
                                com.eumeter.desktop.store.Prefs.markCabinetOpened("drawer:$uid")
                                openAside(null, uid, name)
                            },
                            onTakeSurvey = { surveyId ->
                                openSurveyId = surveyId
                                goTo(Tab.SURVEYS)
                            },
                            onViewMetric = { metricUid ->
                                openDataUid = metricUid
                                goTo(Tab.METRICS)
                            },
                            onOpenSettings = { goTo(Tab.SETTINGS) },
                            openNewMetric = openNewMetric,
                            onNewMetricHandled = { openNewMetric = false },
                            openSearch = openSearch,
                            onSearchHandled = { openSearch = false },
                            homeResetTick = homeResetTick,
                            openLayoutMenu = openLayoutMenu,
                            onLayoutMenuHandled = { openLayoutMenu = false },
                            onEditModeChange = { homeEditing = it },
                            editDoneTick = homeEditDone,
                            organiseTick = homeOrganise,
                            recent = recent,
                            onResolveRoomStore = { roomUid, roomName ->
                                roomFolderFor(contentStore, roomUid)
                                    ?.let { acquireRoomStore(it, roomName) }
                            },
                            // Reading a room's record means opening THAT ROOM'S
                            // folder — under full physical separation the room
                            // folder is the sole record of its room, so the main
                            // record has nothing about it to show. Entering and
                            // reading therefore start the same way; they differ
                            // in where they land, which is the Log.
                            onViewRoomData = { roomUid ->
                                roomFolderFor(contentStore, roomUid)?.let { dir ->
                                    val name = contentStore.rows(com.eumeter.desktop.model.T.ROOMS)
                                        .firstOrNull { it.optString("uid") == roomUid }
                                        ?.optString("name").orEmpty().ifBlank { "room" }
                                    openRoomDir(dir, name)
                                    if (acquireRoomStore(dir, name).rows(com.eumeter.desktop.model.T.SESSIONS).any { it.isLive }) logSessions = ""
                                    tab = Tab.LOG
                                }
                            },
                        )
                        Tab.LOG -> LogScreen(
                            contentStore,
                            initialMetricUid = logMetricUid,
                            initialTag = logTag,
                            initialSessions = logSessions,
                            onConsumedInitial = { logMetricUid = null; logTag = null; logSessions = null },
                            onResolveRoomStore = { roomUid, roomName -> roomFolderFor(contentStore, roomUid)?.let { acquireRoomStore(it, roomName) } },
                        )
                        Tab.QUICK_NOTES -> QuickNotesScreen(contentStore)
                        Tab.STANDING -> StandingNotesScreen(
                            contentStore,
                            mainStore = store,
                            initialUid = openStandingUid,
                            onConsumedInitial = { openStandingUid = null },
                            onResolveRoomStore = { roomUid, roomName ->
                                roomFolderFor(contentStore, roomUid)
                                    ?.let { acquireRoomStore(it, roomName) }
                            },
                            onOpenNoteChanged = { name -> setTitle(ownerWs, Tab.STANDING, name) },
                            // Null here means "no note selected" while the
                            // screen is up — never "the screen went away":
                            // a tab still on its note at exit keeps it.
                            onOpenNoteUidChanged = { uid ->
                                val left = wsNotes[ownerWs]
                                if (uid == null) wsNotes.remove(ownerWs) else wsNotes[ownerWs] = uid
                                // This tab really left [left] (another note, or the list) while
                                // the screen is up: settle it, an empty one deleted, unless
                                // another tab still has it open.
                                if (left != null && left != uid && left !in wsNotes.values) {
                                    runCatching { com.eumeter.desktop.store.CabinetOps.finishUntitled(contentStore, left) }
                                }
                                persistWorkspaces()
                            },
                            // Settings → Notes: Save can also mean "back
                            // to where I was", as it always does on the
                            // phone. Off by default here.
                            onSavedByHand = { if (Prefs.saveReturnsBack()) goBack() },
                            onInnerBackChange = { cb ->
                                if (cb != null) innerBack = Tab.STANDING to cb
                                else if (innerBack?.first == Tab.STANDING) innerBack = null
                            },
                        )
                        Tab.METRICS -> MetricsScreen(
                            contentStore,
                            recent = recent,
                            onCreateSurvey = { openSurveyBuilder = true; goTo(Tab.SURVEYS) },
                            // The panels in this list are the real thing, so
                            // they go the same places the grid's panels go.
                            onOpenNote = { metricUid ->
                                openStandingUid = metricUid
                                goTo(Tab.STANDING)
                            },
                            onTakeSurvey = { surveyId ->
                                openSurveyId = surveyId
                                goTo(Tab.SURVEYS)
                            },
                            onEnterRoom = { roomUid, name ->
                                roomFolderFor(contentStore, roomUid)
                                    ?.let { openRoomDir(it, name) }
                            },
                            onViewRoomData = { roomUid ->
                                roomFolderFor(contentStore, roomUid)?.let { dir ->
                                    val name = contentStore.rows(com.eumeter.desktop.model.T.ROOMS)
                                        .firstOrNull { it.optString("uid") == roomUid }
                                        ?.optString("name").orEmpty().ifBlank { "room" }
                                    openRoomDir(dir, name)
                                    if (acquireRoomStore(dir, name).rows(com.eumeter.desktop.model.T.SESSIONS).any { it.isLive }) logSessions = ""
                                    tab = Tab.LOG
                                }
                            },
                            initialDataUid = openDataUid,
                            onConsumedInitial = { openDataUid = null },
                            onDeepChanged = { d -> recordDeep(ownerWs, Tab.METRICS, d) },
                            initialDeep = pendingDeep,
                            onConsumedDeep = { pendingDeep = null },
                            onOpenTimeline = { uid -> logMetricUid = uid; goTo(Tab.LOG) },
                            onInnerBackChange = { cb ->
                                // Only ever overwrite our OWN entry: a
                                // departing screen clearing the slot must
                                // not wipe what the arriving one just set.
                                if (cb != null) innerBack = Tab.METRICS to cb
                                else if (innerBack?.first == Tab.METRICS) innerBack = null
                            },
                        )
                        Tab.SURVEYS -> SurveysScreen(
                            contentStore,
                            initialSurveyId = openSurveyId,
                            onConsumedInitial = { openSurveyId = null },
                            onDeepChanged = { d -> recordDeep(ownerWs, Tab.SURVEYS, d) },
                            initialDeep = pendingDeep,
                            onConsumedDeep = { pendingDeep = null },
                            openBuilder = openSurveyBuilder,
                            onConsumedBuilder = { openSurveyBuilder = false },
                            onInnerBackChange = { cb ->
                                // Only ever overwrite our OWN entry: a
                                // departing screen clearing the slot must
                                // not wipe what the arriving one just set.
                                if (cb != null) innerBack = Tab.SURVEYS to cb
                                else if (innerBack?.first == Tab.SURVEYS) innerBack = null
                            },
                        )
                        Tab.PULSE -> PulseScreen(contentStore)
                        Tab.CABINETS -> CabinetsScreen(
                            contentStore,
                            onEnterDrawer = { uid -> goTo(Tab.HOME, drawer = uid) },
                            onEnterDrawerAside = { uid, name -> openAside(noteUid = null, drawerUid = uid, title = name) },
                        )
                        Tab.REMINDERS -> RemindersScreen(
                            contentStore,
                            onDeepChanged = { d -> recordDeep(ownerWs, Tab.REMINDERS, d) },
                            initialDeep = pendingDeep,
                            onConsumedDeep = { pendingDeep = null },
                        )
                        // The vocabulary is the MAIN record's, never a
                        // room's: a room folder has no tag registry of its
                        // own, and offering to edit one there would write
                        // tags into a record that cannot hold them.
                        Tab.TAGS -> TagsScreen(store, onSeeTag = { tag -> logTag = tag; goTo(Tab.LOG) })
                        // A simple goal is changed in the metric's own editor: the Metrics tab opens it.
                        Tab.GOALS -> GoalsScreen(contentStore, onOpenMetric = { uid -> pendingDeep = "editor:$uid"; goTo(Tab.METRICS) })
                        Tab.ROOMS -> RoomsScreen(store, openRoom?.store?.folder?.absolutePath) { dir, name -> openRoomDir(dir, name) }
                        Tab.SETTINGS -> SettingsScreen(store, onRelink, onInnerBackChange = { cb ->
                            // a group's page or a search: Back steps out of it first (EuSettings)
                            if (cb != null) innerBack = Tab.SETTINGS to cb
                            else if (innerBack?.first == Tab.SETTINGS) innerBack = null
                        })
                    }
                    }
                } }
                }
                } }
                // the phone's nudge, over the page the tile was pressed on
                room?.takeIf { inRoom }?.let { r ->
                    SessionNudgeHere(sessionGate, r.store, onLast = { uid -> logSessions = uid; goTo(Tab.LOG) },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp, start = 24.dp, end = 24.dp))
                }
                }
                }
                // The capture strip lives BELOW the tab content and outside
                // the tab switch, so pulse/hue/word/note are reachable from
                // every screen — the phone's root-level overlay, in the shape
                // a desktop window wants. It records into contentStore, so a
                // capture made inside a room lands in that room.
                // Another family app asking to add (DesktopCapture): the main record's.
                // (in the strip's window, or, while that is out of sight, in the tab the person is using)
                val asksHere = if (com.eumeter.desktop.FamilyDoor.windowWanted.value) lent == null else lent != null && (shell.front ?: shell.pages.firstOrNull { it.lent != null }) === page
                if (asksHere) CaptureAskHost(store)
                // A routine's Ask waiting here (DesktopRoutineEngine): the main record's, never a room's.
                if (asksHere) RoutineAskHost(
                    store,
                    onTakeSurvey = { id -> openSurveyId = id; goTo(Tab.SURVEYS, room = null) },
                    onOpenNote = { uid -> openStandingUid = uid; goTo(Tab.STANDING, room = null) },
                )
                CaptureBar(
                    contentStore,
                    roomName = if (inRoom) room?.name else null,
                    overPicture = shellBackdrop != null,
                    // HOME means the record's home, not the room's. Inside
                    // a room OR a drawer the logo leaves it as well as
                    // returning to the grid — "take me home" should not
                    // strand you one level in. Only at the top-level home
                    // itself (no room, no drawer — the drawer's search view
                    // lives under the drawer, so it closes with it) does
                    // the button fall back to its resting meaning.
                    onGoHome = if (tab != Tab.HOME || inRoom || openDrawer != null) {
                        { goTo(Tab.HOME, room = null) }
                    } else null,
                    recent = recent,
                )
            }
            }
        }
    }
}

/** What a screen asked of the world the last time it stood: where it starts from the next time, so nothing arrives late. */
internal object LastSeen {
    @Volatile var eusyncUp = true
    private val sessions = java.util.WeakHashMap<DesktopStore, Map<String, org.json.JSONObject>>()
    @Synchronized fun sessionsOf(store: DesktopStore): Map<String, org.json.JSONObject> = sessions[store] ?: emptyMap()
    @Synchronized fun sawSessions(store: DesktopStore, m: Map<String, org.json.JSONObject>) { sessions[store] = m }

    private val layouts = java.util.WeakHashMap<DesktopStore, Pair<Long, org.json.JSONObject?>>()
    fun layout(store: DesktopStore, revision: Long, make: () -> org.json.JSONObject?): org.json.JSONObject? {
        synchronized(this) { layouts[store] }?.let { if (it.first == revision) return it.second }
        return make().also { synchronized(this) { layouts[store] = revision to it } }
    }

    private class Home(val revision: Long, val at: Long, val panels: List<com.eumeter.ui.model.PanelWithContent>)
    private val homes = java.util.WeakHashMap<DesktopStore, Home>()
    /** The home's tiles as worked out last, while the record has not changed and a minute has not passed (periods turn
     *  with the clock). Working them out reads every entry of the record. */
    fun tiles(store: DesktopStore, revision: Long, make: () -> List<com.eumeter.ui.model.PanelWithContent>): List<com.eumeter.ui.model.PanelWithContent> {
        val now = System.currentTimeMillis()
        synchronized(this) { homes[store] }?.let { if (it.revision == revision && now - it.at in 0..60_000) return it.panels }
        val made = make()
        synchronized(this) { homes[store] = Home(revision, now, made) }
        return made
    }
}

@Composable
private fun Revisioned(rev: Long, content: @Composable () -> Unit) {
    // Content depends on the store revision: referencing it here forces
    // recomposition whenever the store changes (edits, watcher reloads).
    @Suppress("UNUSED_EXPRESSION") rev
    content()
}
