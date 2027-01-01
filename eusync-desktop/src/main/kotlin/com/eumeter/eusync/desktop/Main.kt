@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.eumeter.eusync.desktop

import com.eumeter.eusync.core.FileState
import com.eumeter.look.EuLabel
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import com.eumeter.look.EuShapes
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import com.eumeter.look.EuFamily
import com.eumeter.look.EuIcons
import com.eumeter.look.euBarBleed
import com.eumeter.look.desk.euMouseBack
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.eumeter.eusync.core.ConflictSet
import com.eumeter.eusync.core.WriterNames
import com.eumeter.eusync.core.Revocations
import com.eumeter.eusync.core.DriveEndpoint
import com.eumeter.eusync.core.DriveRest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.InviteCodec
import com.eumeter.eusync.core.JournalDigest
import com.eumeter.eusync.core.MirrorSync
import com.eumeter.eusync.core.WebDavClient
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

// eusync desktop — the tray courier. Same invite codes as the phone; the
// recipes and the sync algorithm live once in :eusync-core.

// The family's roles (docs/FAMILY_UI.md) by name, for the places that colour
// something by hand: eu-look's EuPalette, the same values the family theme
// (EuFamilyTheme) is made of.
internal object Eu {
    val BackgroundDeep = com.eumeter.look.EuPalette.BackgroundDeep
    val SurfaceDark = com.eumeter.look.EuPalette.SurfaceDark
    val SurfaceElevated = com.eumeter.look.EuPalette.SurfaceElevated
    val AmberGlow = Color(0xFFD4860A)
    val OnSurfaceWarm = com.eumeter.look.EuPalette.OnSurfaceWarm
    val OnSurfaceMuted = com.eumeter.look.EuPalette.OnSurfaceMuted
    val OutlineSubtle = com.eumeter.look.EuPalette.OutlineSubtle
    val WarmError = com.eumeter.look.EuPalette.WarmError
}

/** A label that folds a section open and shut: the words, then the family's
 *  expand / collapse arrow (never a text glyph). */
@Composable
internal fun FoldLabel(text: String, open: Boolean, color: Color = Eu.OnSurfaceMuted) {
    EuLabel(text, color = color)
    Spacer(Modifier.width(6.dp2p()))
    Icon(if (open) EuIcons.Previous else EuIcons.Next, contentDescription = if (open) "Collapse" else "Expand",
        modifier = Modifier.size(18.dp2p()), tint = color)
}

/** IDLE, SYNCING, ERROR — and OFFLINE: no connection, so nothing is tried.
 *  Offline is not an error (nothing is wrong with the record or the
 *  account) and it is not syncing (the plane must not move: "looks like
 *  it's still trying to sync even when no connection", Jim, 2026-10-09).
 *  The icon rests; the line says the tray is waiting for a connection. */
enum class TrayKind { IDLE, SYNCING, ERROR, OFFLINE }

/** The words every offline failure carries, so one test tells them apart
 *  from a real error wherever they surface (DriveRest's fail-fast cause,
 *  syncAll's first error, the tray). */
const val OFFLINE_MARK = "No internet connection"
const val OFFLINE_NOTE = "Offline, waiting for a connection"

/** One cheap question, asked the same way everywhere: can this machine
 *  reach Google's API host right now? A bare TCP connect, 3 s at most; an
 *  unplugged cable answers in microseconds. */
fun internetReachable(): Boolean = runCatching {
    java.net.Socket().use { it.connect(java.net.InetSocketAddress("www.googleapis.com", 443), 3_000) }
    true
}.getOrDefault(false)

/** A bring-into-view spec that never scrolls — see the window root. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal val NoAutoScroll = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** How a run ended: the line to show, whether the plane rests as an X —
 *  or, when the only thing wrong was the connection, as offline. */
class Outcome(val note: String, val failed: Boolean = false, val offline: Boolean = false)

/** The tray menu's unclickable first line: what sync is doing, right now.
 *  Menus truncate long lines themselves, but an error note can be a
 *  paragraph — cap it so the menu stays a menu (the full text is in the
 *  window, selectable). */
fun trayStatusText(kind: TrayKind, status: String): String = when (kind) {
    // The live line while carrying — the same words the window shows.
    TrayKind.SYNCING -> status.ifBlank { "Syncing…" }
    TrayKind.ERROR -> ("Error: " + status.ifBlank { "sync failed" }).take(90)
    TrayKind.OFFLINE -> status.ifBlank { OFFLINE_NOTE }.take(90)
    TrayKind.IDLE -> status.ifBlank { "Idle" }.take(90)
}

class SyncManager(
    /**
     * Where a room's storage is, when it is neither of the two this program knows (WebDAV, Google Drive): null for
     * the program itself. A test gives one in memory, with its settings in a folder of its own (XDG_CONFIG_HOME),
     * and so runs the real runs with no network (eusafe-desktop TravelRoomsWiringTest).
     */
    private val storage: ((DeskPrefs.Room) -> Endpoint)? = null,
    /** The one cheap question before every run ([internetReachable]). */
    private val reachable: () -> Boolean = ::internetReachable,
) {
    val rooms = MutableStateFlow(DeskPrefs.rooms())
    val status = MutableStateFlow("idle")
    val error = MutableStateFlow<String?>(null)
    val kind = MutableStateFlow(TrayKind.IDLE)
    private val activeRuns = java.util.concurrent.atomic.AtomicInteger(0)

    // ONE DOOR FOR EVERY RUN. The icon (kind) and the line (status) are two
    // views of one fact, and Jim's rule is that they can never disagree.
    // They used to be written by different code at different moments: each
    // caller set its own "syncing…" line, syncAll flipped the icon on its
    // own, and a run that ended after an earlier one had failed inherited
    // that failure — an X over "record carried"; the generic job wrapper
    // wrote "idle" under an X; runs that bypassed syncAll never moved the
    // plane at all. Now every run enters through [carry]: the plane starts
    // moving and the label goes up in one place, and when the LAST run in
    // flight ends, the icon and the line take that run's outcome together.
    // Order matters for the one frame in between: on the way in the kind
    // is written first (SYNCING shows the live line whatever it says), on
    // the way out the line is written first (the kind still reads SYNCING
    // until the note is in place), so no instant shows a resting icon
    // under a stale label.
    fun begin(label: String) {
        activeRuns.incrementAndGet()
        kind.value = TrayKind.SYNCING
        status.value = label
    }

    fun end(outcome: Outcome) {
        if (activeRuns.decrementAndGet() > 0) return // another run still owns the tray
        activeRuns.set(0)
        status.value = outcome.note
        kind.value = when {
            outcome.offline -> TrayKind.OFFLINE
            outcome.failed -> TrayKind.ERROR
            else -> TrayKind.IDLE
        }
    }

    /** Run [block] as one carry: plane + label up, outcome down. The work
     *  runs on IO and cannot be cancelled half-way — a blocking sync does
     *  not stop when its effect is re-keyed, so the bookkeeping must not
     *  either, or the plane would move forever. */
    suspend fun carry(label: String, block: suspend () -> Outcome): String =
        // BEGIN AND END IN ONE NON-CANCELLABLE REGION. The run itself was
        // already shielded, but `end()` sat AFTER the withContext — and a
        // coroutine cancelled while its run was in flight (a new request
        // restarts the LaunchedEffect that owns the carry; eumeter asks on
        // every note open and close) resumes from that suspension by
        // throwing, so `end()` never ran. The run counter leaked by one,
        // every later end() returned early, and the window and the tray
        // said "syncing…" for hours while the history filled with runs
        // that had all finished (Jim, 2026-09-22). Now nothing between
        // begin and end can be skipped.
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            // NO CONNECTION = NO RUN. Every carry used to start the plane
            // and then spend up to a minute and a half failing four times
            // per request, land as an error, and be started again by the
            // next heartbeat or follow-up — so an unplugged laptop showed
            // a sync forever in progress. Asked first, offline costs
            // nothing: the icon rests, the line says so, and the probe
            // loop asks for one quick sync the moment the connection is
            // back. A run already in flight keeps the tray.
            if (!reachable()) {
                if (activeRuns.get() == 0) {
                    error.value = null
                    status.value = OFFLINE_NOTE
                    kind.value = TrayKind.OFFLINE
                }
                return@withContext OFFLINE_NOTE
            }
            begin(label)
            val outcome = try {
                block()
            } catch (t: Throwable) {
                val offline = t.message?.contains(OFFLINE_MARK) == true
                error.value = if (offline) null else t.message
                if (offline) Outcome(OFFLINE_NOTE, failed = true, offline = true)
                else Outcome("sync failed: ${t.message}", failed = true)
            }
            end(outcome)
            outcome.note
        }



    fun refresh() {
        rooms.value = DeskPrefs.rooms()
    }

    fun driveRest(): DriveRest {
        val id = DeskPrefs.driveClientId
        val secret = DeskPrefs.driveClientSecret
        val refresh = DeskPrefs.driveRefreshToken
        if (id.isNullOrBlank() || secret.isNullOrBlank() || refresh.isNullOrBlank()) {
            throw IllegalStateException("Connect Google Drive first (Settings).")
        }
        return DriveRest(
            tokenProvider = { DriveAuth.accessToken(id, secret, refresh) },
            invalidateToken = { DriveAuth.invalidate() },
            // FAIL FAST OFFLINE, as the phone does (Net.problem): a
            // transport failure with no connection behind it is not
            // transient, so it is not retried four times with backoff.
            networkProblem = { if (internetReachable()) null else OFFLINE_MARK },
        )
    }

    // THE CHEAP LOOK ON THE COMPUTER (eusync-core CheapLook; docs/EUSYNC_SPEC.md §11): one for the Drive account in
    // use, its book in ~/.config/eusync/look.json. Null while Drive is not connected: WebDAV has no change feed.
    private var cheapWho: String? = null
    private var cheapLook: com.eumeter.eusync.core.CheapLook? = null
    /** The timed look's plan while that look runs ([syncAll]); null for every other run, which looks in the folders. */
    @Volatile private var lookPlan: com.eumeter.eusync.core.CheapLook.Plan? = null

    @Synchronized
    private fun cheap(): com.eumeter.eusync.core.CheapLook? = runCatching {
        val refresh = DeskPrefs.driveRefreshToken?.takeIf { it.isNotBlank() } ?: return null
        // a fingerprint of the sign-in, never the token: another account's feed token is not used
        val id = java.security.MessageDigest.getInstance("SHA-256").digest(refresh.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        cheapLook?.takeIf { cheapWho == id }?.let { return it }
        val book = com.eumeter.eusync.core.CheapLook.Book.parse(runCatching { DeskPrefs.lookFile.readText() }.getOrNull(), id)
        com.eumeter.eusync.core.CheapLook(com.eumeter.eusync.core.DriveFeed(driveRest()), book, save = { b ->
            runCatching { com.eumeter.common.SafeFile.writeText(DeskPrefs.lookFile, b.text()) }
        }).also { cheapLook = it; cheapWho = id }
    }.getOrNull()

    /** Has another device written in the record since the last timed look? One request of Drive's feed (CheapLook.journalsMoved). */
    fun recordMoved(): Boolean = runCatching {
        val main = DeskPrefs.rooms().firstOrNull { it.kind == "main" && it.localDir.isNotBlank() } ?: return false
        val surface = lookSurfaces().firstOrNull { it.key == main.key } ?: return false
        cheap()?.journalsMoved(surface) == true
    }.getOrDefault(false)

    private fun lookSurfaces(): List<com.eumeter.eusync.core.CheapLook.Surface> {
        val part = com.eumeter.eusync.core.CheapLook
        return DeskPrefs.rooms().filter { it.localDir.isNotBlank() }.map { room ->
            val parts = if (room.kind == "main") {
                val suite by lazy { DeskPrefs.loadSyncState(com.eumeter.eusync.core.SuitePass.stateKey(room.key)) }
                listOf(
                    com.eumeter.eusync.core.CheapLook.Part(part.RECORD) { DeskPrefs.loadSyncState(room.key) },
                    com.eumeter.eusync.core.CheapLook.Part(part.VAULT) { suite.filterKeys { com.eumeter.eusync.core.VaultPass.isVault(it) } },
                    com.eumeter.eusync.core.CheapLook.Part(part.BOOKS) { DeskPrefs.loadSyncState(com.eumeter.eusync.core.BooksPass.stateKey(room.key)) },
                    com.eumeter.eusync.core.CheapLook.Part(part.SUITE) { suite.filterKeys { !com.eumeter.eusync.core.VaultPass.isVault(it) } },
                    com.eumeter.eusync.core.CheapLook.Part(part.REFERENCES) { DeskPrefs.loadSyncState(com.eumeter.eusync.core.RefsPass.stateKey(room.key)) },
                )
            } else listOf(
                com.eumeter.eusync.core.CheapLook.Part(part.RECORD) { DeskPrefs.loadSyncState(room.key) },
                // (carried here only once eusafe's person said yes to rooms: until then the look does not name it)
                com.eumeter.eusync.core.CheapLook.Part(part.PEOPLE, here = { DeskSuite.eusafe(com.eumeter.desk.XdgPaths.data) != null }) { DeskPrefs.loadSyncState(com.eumeter.eusync.core.PeoplePass.stateKey(room.key)) },
            )
            com.eumeter.eusync.core.CheapLook.Surface(room.key, room.endpoint.optString("folderId"), room.recipe != "webdav", parts)
        }
    }

    /** Tells the change feed what a part's run took and sent, and whether it looked ([com.eumeter.eusync.core.CheapLook.done]). */
    private fun lookDone(room: DeskPrefs.Room, partName: String, stateKey: String, r: MirrorSync.Result?, looked: Boolean, ok: Boolean) {
        if (room.recipe == "webdav") return
        runCatching {
            val c = cheap() ?: return
            val agreed = DeskPrefs.loadSyncState(stateKey)
            c.done(room.key, partName, looked = looked, ok = ok,
                took = com.eumeter.eusync.core.CheapLook.refs(agreed, r?.pulledPaths.orEmpty()),
                sent = com.eumeter.eusync.core.CheapLook.refs(agreed, r?.pushedPaths.orEmpty()),
                behind = r?.listingBehind?.isNotEmpty() == true, dirs = r?.dirs.orEmpty())
        }
    }

    private fun endpointFor(room: DeskPrefs.Room): Endpoint = storage?.invoke(room) ?: when (room.recipe) {
        "webdav" -> WebDavClient(
            baseUrl = room.endpoint.optString("url"),
            user = room.endpoint.optString("user").takeIf { it.isNotBlank() },
            secret = room.endpoint.optString("secret").takeIf { it.isNotBlank() },
        )
        else -> {
            // Fixed-file rooms (eusync-core FixedRoom.kt): the record's
            // endpoint renames journal slots inside every room shared in
            // place; a joined room's own root likewise.
            val inner = DriveEndpoint(driveRest(), room.endpoint.optString("folderId"))
            val roomRefs = if (room.kind == "main") {
                DeskPrefs.rooms().filter { it.kind != "main" && it.recipe == "gdrive" && it.hosting && it.localDir.isBlank() }
                    .map { it.key }.toSet()
            } else setOf(inner.rootRef)
            com.eumeter.eusync.core.FixedRoomEndpoint(inner, roomRefs, me = eumeterWriterId())
        }
    }

    private val syncLock = Any()

    /**
     * [thorough] = the user asked for a FULL CHECK: compare every file on
     * both sides, whatever the cheap metadata check believes. Dropping the
     * prior signature is exactly what makes the walk happen — it is the
     * value that authorises a skip.
     */
    /** Journals both ways, nothing else — the phone's quick pass, ported.
     *  Returns null when the exchange can't run (no mirror yet), and the
     *  caller falls back to the proper walk. */
    private fun quickExchange(
        room: DeskPrefs.Room,
        state: MutableMap<String, FileState>,
        /** False: the change feed said nothing here moved (CheapLook, the timed look only): ours is sent, no folder is listed. */
        far: Boolean = true,
    ): MirrorSync.Result? {
        val local = folderOf(room)
        val mirror = MirrorSync(
            local, endpointFor(room),
            onCheckpoint = { DeskPrefs.saveSyncState(room.key, it) },
        )
        var pushed = 0
        var pulledOwn = 0
        val pushedPaths = mutableListOf<String>()
        var lists = 0
        var listMs = 0L
        var transferMs = 0L
        // OURS first: any local journal whose stat moved past the agreed
        // one is carried on its own — a couple of requests each, instead of
        // the recursive remote walk that made desktop quick syncs slow.
        // EVERY journal directory — the record's and each room's, nested
        // two deep — not only the root one. An in-room capture on this
        // desktop appends rooms/<r>/journal/<writer>.jsonl, and the quick
        // pass never looked there: it crossed only on the nightly walk.
        MirrorSync.journalDirs(local).flatMap { dir ->
            (File(room.localDir, dir).listFiles() ?: emptyArray())
                .filter { it.isFile && it.name.endsWith(".jsonl") }
                .map { dir to it }
        }
            .forEach { (dir, f) ->
                val rel = "$dir/" + f.name
                val known = state[rel]
                // (StatTrust: a size and time that are the agreed ones but cannot be believed yet are read once more)
                if (!com.eumeter.eusync.core.StatTrust.trusted(known, local.stat(rel), System.currentTimeMillis(), rel)) {
                    // A journal that MOVED locally and could not be carried
                    // on its own (remote moved too, or the listing failed)
                    // is a decline of the whole quick pass — never a quiet
                    // pass that reports nothing pushed and leaves the rows
                    // here. Null hands the room to the full run, which
                    // knows how to keep both sides.
                    val r = mirror.syncOnePath(state, rel) ?: run {
                        // SAY WHY. A silent decline became a full walk that
                        // looked random from outside (Jim).
                        val why = "quick pass couldn't carry $rel, running a full check"
                        status.value = why
                        Forensics.note("${room.name}: $why")
                        DeskPrefs.addSyncEvent(room.name, ok = true, note = why)
                        return null
                    }
                    pushed += r.pushed
                    pulledOwn += r.pulled
                    pushedPaths += r.pushedPaths
                    lists += r.listRequests
                    listMs += r.listMs
                    transferMs += r.transferMs
                }
            }
        // THE PLACE'S PICTURE goes out with the quick pass as well
        // (BackgroundFormat): a write-once file at the root of the record
        // and of each room folder. Chosen here, it used to wait for the
        // nightly walk. One that cannot be carried on its own is simply
        // left for the walk — a picture is no reason to decline the pass.
        (listOf("") + MirrorSync.journalDirs(local).map { it.removeSuffix(com.eumeter.app.domain.sync.Journal.DIR_NAME) })
            .distinct()
            .flatMap { dir ->
                (File(room.localDir, dir).listFiles() ?: emptyArray())
                    .filter { it.isFile && com.eumeter.app.domain.sync.BackgroundFormat.isBackgroundName(it.name) }
                    .map { dir + it.name }
            }
            .forEach { rel ->
                val known = state[rel]
                // (StatTrust: a size and time that are the agreed ones but cannot be believed yet are read once more)
                if (!com.eumeter.eusync.core.StatTrust.trusted(known, local.stat(rel), System.currentTimeMillis(), rel)) {
                    mirror.syncOnePath(state, rel)?.let { r ->
                        pushed += r.pushed
                        pulledOwn += r.pulled
                        pushedPaths += r.pushedPaths
                        lists += r.listRequests
                        listMs += r.listMs
                        transferMs += r.transferMs
                    }
                }
            }
        // THEIRS: whatever changed remotely in journal/, in one listing.
        val got = (if (far) mirror.pullRecentChanges(state, eumeterWriterId()) else MirrorSync.Result(0, 0, 0, 0, skipped = true, looked = true)) ?: run {
            val why = "quick pass couldn't list recent changes, running a full check"
            status.value = why
            Forensics.note("${room.name}: $why")
            DeskPrefs.addSyncEvent(room.name, ok = true, note = why)
            return null
        }
        val result = MirrorSync.Result(
            pulled = pulledOwn + got.pulled,
            pushed = pushed + got.pushed,
            conflicts = 0,
            deleted = 0,
            pulledPaths = got.pulledPaths,
            pushedPaths = pushedPaths,
            skipped = pulledOwn + got.pulled + pushed + got.pushed == 0,
            listRequests = lists + got.listRequests,
            listMs = listMs + got.listMs,
            transferMs = transferMs + got.transferMs,
            // what was seen in the folder and not taken is said, never a quiet run (MirrorSync.Result.untaken)
            untaken = got.untaken, looked = true, retrySoon = got.retrySoon, listingBehind = got.listingBehind,
            dirs = got.dirs,
        )
        // Only a folder that actually moved invalidates the fingerprint —
        // the quiet quick pass must leave it standing (the phone's rule).
        if (!result.skipped) DeskPrefs.setSyncSignature(room.key, null)
        return result
    }

    /**
     * eumeter-desktop's own writer id, read best-effort from its prefs
     * (~/.config/eumeter/desktop.properties). The quick pull must never
     * receive THIS machine's journal over itself: with the id unknown it
     * relied on a remote sig that never moved — and the moment another
     * device's first-sight union re-uploaded that journal, the pull wrote
     * the remote copy back over the desktop's only copy. Null when the
     * file is not there; the engine's own local-moved guard still stands.
     */
    private fun eumeterWriterId(): String? = runCatching {
        val base = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")
        val f = File(base, "eumeter/desktop.properties")
        java.util.Properties().apply { f.inputStream().use { load(it) } }
            .getProperty("writerId")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * Delete the conflict copies that never needed a person.
     *
     * A journal conflict copy is fused by line-union and written back (one
     * writer, append-only — the project rule that journals self-resolve); an
     * identical duplicate is simply removed. Anything that IS a real question
     * — differing content, or a copy whose original went missing — is left
     * exactly where it is for the Conflicts screen to settle.
     */
    private fun tidyResolvedConflicts(room: DeskPrefs.Room) {
        if (room.localDir.isBlank()) return
        val tree = FileTree(File(room.localDir))
        val items = ConflictSet.scan(tree, room.key, room.name)
        if (items.isEmpty()) return
        var cleared = 0
        for (item in items) {
            when {
                item.selfResolving -> {
                    val merged = item.resolvedText() ?: continue
                    tree.write(item.originalPath, merged.toByteArray())
                    tree.delete(item.conflictPath)
                    cleared++
                }
                item.safeToSweep -> {
                    tree.delete(item.conflictPath)
                    cleared++
                }
                else -> Unit // a real decision, or a sole survivor: leave it
            }
        }
        // The folder changed under the mirror, so the recorded signature no
        // longer describes it.
        if (cleared > 0) DeskPrefs.setSyncSignature(room.key, null)
    }

    fun syncRoom(
        room: DeskPrefs.Room, thorough: Boolean = false, quick: Boolean = false,
        /** ONE SUBTREE of this mirror (`rooms/Gym`) — a room shared in place
         *  gets its own buttons this way (MirrorSync.scope). A scoped run is
         *  partial: it never records a whole-run signature or a full-walk
         *  stamp, and it walks the subtree rather than exchanging journals. */
        scope: String? = null,
        /** A run nobody is waiting on (the heartbeat): it may carry the
         *  family's pass too when one is due (see [syncSuite]). */
        unattended: Boolean = false,
    ): String = synchronized(syncLock) {
        // Shared-in-place rooms have no local mirror of their own — they are
        // carried through the record's mirror, scoped (syncSharedRoom); a
        // mirror run against "" would write into the process's working
        // directory.
        if (room.localDir.isBlank()) return "shared in place"
        // REVOKED? The phone stood down when its record said so; the desktop
        // only ever WROTE the list and never read it — a removed laptop kept
        // carrying. Same rule here: the list in the mirror (kept current by
        // the quick pull) names this machine → say so, acknowledge, and do
        // not touch the endpoint. Fails open: an unreadable list revokes
        // nobody.
        val me = eumeterWriterId()
        val revokedText = runCatching {
            File(room.localDir, Revocations.FILE_NAME).takeIf { it.isFile }?.readText()
        }.getOrNull()
        val revocation = Revocations.entryFor(Revocations.parse(revokedText), me)
        if (revocation != null) {
            val who = revocation.byName.takeIf { it.isNotBlank() }?.let { " by $it" } ?: ""
            if (revocation.acknowledgedAt == 0L && me != null) {
                runCatching {
                    val updated = Revocations.parse(revokedText).map {
                        if (it.writerId == me) it.copy(acknowledgedAt = System.currentTimeMillis()) else it
                    }
                    // whole or not at all: half a revocation list would read as nobody revoked
                    com.eumeter.common.SafeFile.writeText(File(room.localDir, Revocations.FILE_NAME), Revocations.render(updated))
                }
            }
            throw IllegalStateException("stopped syncing: this device was removed$who")
        }
        if (room.kind != "main" && scope == null) stillThatRoom(room, far = (if (unattended && quick && !thorough) lookPlan else null)?.look(room.key, com.eumeter.eusync.core.CheapLook.RECORD) ?: true)
        carryDepth.incrementAndGet()
        com.eumeter.eusync.core.SyncInterrupt.reset()
        // EVERY STATUS LINE NAMES ITS SUBJECT, so a run over the record and
        // two rooms reads as one run with three parts, not one that keeps
        // restarting — the same rule as the phone's RoomSync.
        // a room kept inside the record has its own name on its own run (the phone's RoomSync says the same)
        val scopedRoom = if (scope != null && room.kind == "main")
            DeskPrefs.rooms().firstOrNull { it.kind != "main" && it.localDir.isBlank() && recordRoomScope(it.name) == scope } else null
        val subject = when {
            scopedRoom != null -> "Room \u201C${scopedRoom.name}\u201D"
            room.kind == "main" -> "Your record"
            else -> "Room \u201C${room.name}\u201D"
        }
        // The subject follows the file: inside a room folder the line is
        // headed by that room, never "Your record" (ChangeSummary).
        val progress: (String) -> Unit = { op ->
            status.value = com.eumeter.eusync.core.ChangeSummary.progressLine(subject, op)
        }
        // The timed look's plan (CheapLook), when this run is part of one; null: look in the folders as always.
        val plan = if (unattended && quick && !thorough && scope == null) lookPlan else null
        val part = com.eumeter.eusync.core.CheapLook
        try {
        val startedAt = System.currentTimeMillis()
        val state = DeskPrefs.loadSyncState(room.key)
        // WHERE THIS RUN'S NEWS BEGINS, per journal — the size each file
        // had at the last agreement. The digest reads only past these
        // marks: what THIS sync carried that is new, never the whole
        // journal re-counted as if it all just happened (Jim).
        val preSizes = state.mapValues { (_, f) ->
            f.localStat.substringBefore(':').toLongOrNull() ?: 0L
        }
        // Same cheap check as the phone: an untouched mirror whose remote
        // root has not moved skips the recursive listing entirely.
        // ── The QUICK pass first, when asked and no full walk is due ────
        val quickResult =
            if (scope == null && quick && !thorough &&
                !com.eumeter.eusync.core.WalkSchedule.due(DeskPrefs.lastFullWalkAt(room.key))
            ) {
                runCatching { quickExchange(room, state, far = plan?.look(room.key, part.RECORD) ?: true) }.getOrNull()
                    ?.also { DeskPrefs.saveSyncState(room.key, state) }
            } else null
        // A FULL CHECK EXCHANGES JOURNALS FIRST (same rule as the phone):
        // what was just written goes in seconds; the walk over a big
        // record follows at its own pace. Best effort. A scoped run walks
        // its one small subtree instead — the whole record's journals are
        // exactly what the press said to leave alone.
        if (quickResult == null && scope == null) {
            progress("sending and fetching recent changes first")
            runCatching { quickExchange(room, state) }
                .onSuccess { DeskPrefs.saveSyncState(room.key, state) }
        }
        val result = quickResult ?: try {
            progress("comparing every file here and in the folder")
            MirrorSync(
                folderOf(room), endpointFor(room),
                onProgress = progress,
                onCheckpoint = { DeskPrefs.saveSyncState(room.key, it) },
                scope = scope,
            ).sync(
                state,
                // Same backstop as the phone — and NIGHT-GATED the same
                // way (WalkSchedule): the daily reconciliation waits for the
                // quiet hours, because a walk in the middle of the afternoon
                // is exactly what a hand-asked quick sync gets stuck behind.
                // Hand-asked thorough still walks NOW, and a badly overdue
                // walk runs whatever the hour.
                priorSignature = if (thorough || scope != null) null else {
                    DeskPrefs.syncSignature(room.key)?.takeIf {
                        !com.eumeter.eusync.core.WalkSchedule
                            .due(DeskPrefs.lastFullWalkAt(room.key))
                    }
                },
            )
        } catch (e: com.eumeter.eusync.core.SyncInterruptedException) {
            // Stopped at a safe point by the person; every agreement made
            // so far is checkpointed, so nothing is lost.
            DeskPrefs.saveSyncState(room.key, state)
            DeskPrefs.addSyncEvent(
                room.name, ok = true,
                note = "stopped by you, nothing lost; the next run carries on",
            )
            throw e
        } catch (e: Throwable) {
            // A failure is history too — recorded here so EVERY caller is
            // covered, not just the ones that happen to catch. THROWABLE,
            // not Exception: an upgrade installed over the running tray
            // makes the next class load throw an Error, and that run then
            // left no trace at all (2026-09-14, 22 silent hours).
            DeskPrefs.saveSyncState(room.key, state)
            DeskPrefs.addSyncEvent(room.name, ok = false, note = e.message ?: e.javaClass.simpleName)
            // THE CARD SAYS IT TOO (the phone's rule). Only a carry wrote
            // the room's note, so after a failure the window's card went on
            // reading the last good run's "2 down" while the tray showed an
            // X. The note only — lastSyncAt stays the last real carry.
            runCatching {
                val offline = e.message?.contains(OFFLINE_MARK) == true
                DeskPrefs.rooms().firstOrNull { it.key == room.key }?.let {
                    DeskPrefs.putRoom(
                        it.copy(
                            lastSyncNote = if (offline) "waiting for a connection"
                            else "failed: " + (e.message ?: e.javaClass.simpleName).take(200),
                        ),
                    )
                }
            }
            Forensics.note("sync of ${room.name} failed: ${e.stackTraceToString()}")
            throw e
        }
        DeskPrefs.saveSyncState(room.key, state)
        // A SCOPED run saw one subtree: it can vouch for nothing about the
        // whole mirror (same rule as the phone) — no signature, no walk
        // stamp, and any earlier whole-run signature is dropped since the
        // subtree may have changed under it.
        if (scope == null) result.signature?.let { DeskPrefs.setSyncSignature(room.key, it) }
        else if (!result.skipped) DeskPrefs.setSyncSignature(room.key, null)
        // SWEEP WHAT RESOLVED ITSELF. The phone has done this since the
        // beginning (RoomSync.tidyResolvedConflicts); the desktop never did,
        // so a journal conflict copy or a byte-identical duplicate sat in the
        // mirror for good — invisible on the Conflicts screen, which knows
        // they need no decision, and counted forever by the room card, which
        // did not. Running it EVERY sync, not only when something moved: a
        // leftover copy from an old run is exactly the case where nothing
        // moves, and gating the sweep on movement is why the phone's own
        // copies can outlive their usefulness too.
        runCatching { tidyResolvedConflicts(room) }
            .onFailure { DeskPrefs.addSyncEvent(room.name, ok = true, note = "conflict sweep: ${it.message}") }
        // A quick exchange is NOT a full walk — it must never satisfy the
        // daily reconciliation backstop.
        if (quickResult == null && scope == null && !result.skipped) {
            DeskPrefs.setLastFullWalkAt(room.key, System.currentTimeMillis())
        }
        // WHAT actually moved, not just which files. Read after the transfer,
        // from the journals now sitting in the mirror — the same files this
        // run carried, so the digest describes exactly this run's work.
        val mirrorRoot = File(room.localDir)
        val digest = JournalDigest.of(
            root = mirrorRoot,
            paths = result.pulledPaths + result.pushedPaths,
            metricNames = JournalDigest.metricNames(mirrorRoot),
            offsets = preSizes,
        )
        // SAY WHEN A RUN IS HUGE. On 2026-09-10 a vault import grew the
        // desktop journal to 65 MB with a 204 MB archive; eusync carried it
        // for hours reporting nothing but "syncing", and the phone — which
        // re-ingests every journal byte — became unusable with no warning
        // on either device. A transfer this size is not a normal run and
        // the person must be told while it is happening, not after.
        val movedBytes = runCatching {
            (result.pulledPaths + result.pushedPaths).sumOf { p ->
                File(mirrorRoot, p).takeIf { it.isFile }?.length() ?: 0L
            }
        }.getOrDefault(0L)
        val heavy = movedBytes >= HEAVY_SYNC_BYTES
        val note = if (heavy) {
            result.note() + " · ${movedBytes / 1_048_576} MB: large transfer, " +
                "other devices will be slow until it finishes"
        } else result.note()
        DeskPrefs.putRoom(room.copy(lastSyncNote = note, lastSyncAt = System.currentTimeMillis()))
        // LOOKED, TOOK, SENT: three times kept apart (SyncNote.stampsLine), and one plain line per run in eusync.log
        // (file names and counts only), so "did this machine look in the folder, and when" has an answer afterwards.
        DeskPrefs.stamp(room.key, looked = result.looked && !result.lookFailed, took = result.pulled > 0, sent = result.pushed > 0)
        Forensics.note("run | " + com.eumeter.eusync.core.SyncNote.runLine(
            (if (unattended) "timed" else "asked") + (if (quickResult != null) " quick" else if (thorough) " full check" else " walk") + (scope?.let { " ($it)" } ?: ""),
            if (room.kind == "main") "record" else "room ${room.name}", result, System.currentTimeMillis() - startedAt,
            plan?.kind(room.key, part.RECORD),
        ))
        // The change feed is checked against every run: what was taken and sent must turn up in its next answer.
        lookDone(room, part.RECORD, room.key, result,
            looked = (plan?.look(room.key, part.RECORD) ?: true) && scope == null && result.looked && !result.lookFailed,
            ok = result.tookAll && !result.retrySoon)
        // SEEN AND NOT TAKEN for a reason that passes: looked for again in a minute, not at the next timed pass.
        lookAgainSoon(result.retrySoon)
        var said = note
        // Every run recorded, not just the latest — a success must never
        // erase the failure before it.
        // EVERY run, fast path included. Hiding the quiet ones made the
        // history lie by omission — a user checking "is it still running?"
        // saw nothing and read that as eusync being stopped. Consecutive
        // quiet runs fold into one counted row, so this stays readable.
        DeskPrefs.addSyncEvent(
            room.name, ok = true, note = note,
            pulled = result.pulledPaths,
            pushed = result.pushedPaths,
            deleted = result.deletedPaths,
            conflicts = result.conflictPaths,
            tookMs = System.currentTimeMillis() - startedAt,
            skipped = result.skipped,
            digest = digest,
        )
        // A RECORD RUN IS ALSO EVERY IN-PLACE ROOM'S RUN, AND SAYS SO ON THE ROOM (Jim, 2026-12-08; the phone's
        // RoomSync.stampInPlaceRooms). A room shared in place is a folder under the record's rooms/, exchanged by
        // every pass of the record; only a run narrowed to it stamped it, so its card read "days ago" while it had
        // crossed minutes before, and its history was empty because every event was filed under the record.
        if (room.kind == "main") {
            val now = System.currentTimeMillis()
            for (r in DeskPrefs.rooms().filter { it.kind != "main" && it.localDir.isBlank() }) {
                val own = recordRoomScope(r.name)
                if (scope != null && scope != own && !own.startsWith("$scope/")) continue
                fun mine(paths: List<String>) = paths.filter { it == own || it.startsWith("$own/") }
                val pulled = mine(result.pulledPaths); val pushed = mine(result.pushedPaths)
                val deleted = mine(result.deletedPaths); val conflicts = mine(result.conflictPaths)
                val moved = pulled.size + pushed.size + deleted.size + conflicts.size
                val roomNote = com.eumeter.eusync.core.SyncNote.summarise(
                    pulled = pulled.size, pushed = pushed.size, conflicts = conflicts.size, deleted = deleted.size,
                    skipped = moved == 0 && result.skipped, declined = result.declined,
                )
                DeskPrefs.putRoom(r.copy(lastSyncNote = roomNote, lastSyncAt = now))
                if (moved > 0 || scope == own) DeskPrefs.addSyncEvent(
                    r.name, ok = true, note = roomNote, pulled = pulled, pushed = pushed, deleted = deleted, conflicts = conflicts,
                    tookMs = now - startedAt, skipped = moved == 0 && result.skipped, digest = if (scope == own) digest else null,
                )
            }
        }
        // EUSAFE'S VAULT, WITH EVERY RUN (eusync-core VaultPass; Jim, 2026-12-20: "the vault SHOULD be synced with
        // quick sync"): quick or full, pressed, timed or a follow-up, both ways. No hourly rule and nothing this
        // machine has to know first: eusafe's folder beside the record is listed each time. A vault that could not
        // go is said: in the run's note, on the card, and by the tray (vaultProblem), never a plain success.
        // CHEAP LOOK HOOK, the one place the changes feed touches the vault's carrying: on a timed look whose feed said
        // the vault's folder did not move, and with nothing of the vault waiting on this machine, the pass is not run;
        // when it ran, the feed is told what it took and sent (lookDone).
        val vaultLook = plan == null || plan.look(room.key, part.VAULT) || runCatching {
            part.vaultWaiting(DeskSuite.vault(com.eumeter.desk.XdgPaths.data), DeskPrefs.loadSyncState(com.eumeter.eusync.core.SuitePass.stateKey(room.key)))
        }.getOrDefault(true)
        if (!vaultLook && room.kind == "main" && scope == null) Forensics.note("run | timed | eusafe's vault | " + plan!!.kind(room.key, part.VAULT) + " | nothing waits here | 0 requests")
        if (vaultLook && room.kind == "main" && scope == null) {
            val v = carryVault(room)
            lookDone(room, part.VAULT, com.eumeter.eusync.core.SuitePass.stateKey(room.key), v.result, looked = true, ok = !v.failed)
            vaultProblem = com.eumeter.eusync.core.VaultPass.problem(v)
            said = com.eumeter.eusync.core.VaultPass.withRecord(note, com.eumeter.eusync.core.VaultPass.note(v))
            if (said != note) DeskPrefs.rooms().firstOrNull { it.key == room.key }?.let { DeskPrefs.putRoom(it.copy(lastSyncNote = said)) }
        }
        // THE REST OF THE FAMILY (docs/EUSUITE.md): after the record's, in the
        // same run, on the same endpoint — the record has carried, and a
        // stood-down machine never got this far. Only on the record's whole
        // runs, never a room's scoped one. A full check always carries it;
        // non-quick and unattended runs at most hourly; a hand-asked quick
        // sync leaves it (other apps' places and settings, sealed backups:
        // it stays seconds). Its own failure never fails the run.
        if (room.kind == "main" && scope == null) {
            val due = System.currentTimeMillis() - DeskPrefs.lastSuiteAt(room.key) >=
                com.eumeter.eusync.core.SuitePass.QUICK_EVERY_MS
            // CHEAP LOOK: on a timed look the family's pass runs when the feed says one of its folders moved, and at
            // its hourly turn only if a full look is wanted (the belt, a feed not yet proven) or something of an app
            // waits here to be sent (no network). Otherwise the hour counts as kept: the feed looked.
            val suiteLook = when {
                plan == null -> due
                plan.moved(room.key, part.SUITE) -> true
                !due -> false
                plan.look(room.key, part.SUITE) -> true
                else -> runCatching {
                    val tree = com.eumeter.eusync.core.UnderTree(MirrorSync.SUITE_DIR, DeskSuite.tree(com.eumeter.desk.XdgPaths.data))
                    part.waiting(
                        tree.statAll(),
                        DeskPrefs.loadSyncState(com.eumeter.eusync.core.SuitePass.stateKey(room.key)),
                        md5 = tree::md5,
                    ) { !com.eumeter.eusync.core.BooksPass.leftOutOfSuite(it) && !com.eumeter.eusync.core.RefsPass.leftOutOfSuite(it) }
                }.getOrDefault(true).also { waits ->
                    if (!waits) { DeskPrefs.setLastSuiteAt(room.key, System.currentTimeMillis()); Forensics.note("run | timed | family apps | " + plan.kind(room.key, part.SUITE) + " | nothing waits here | 0 requests") }
                }
            }
            if (thorough || ((!quick || unattended) && suiteLook)) syncSuite(room)
            syncBooks(room, asked = !unattended, whole = thorough, far = plan?.look(room.key, part.BOOKS) ?: true)
            syncRefs(room, asked = !unattended, whole = thorough, far = plan?.look(room.key, part.REFERENCES) ?: true)
        }
        // WHAT EUSAFE SHARES WITH THE PEOPLE OF THIS ROOM (eusync-core PeoplePass; docs/EUSAFE.md §14.11): a room
        // with its own storage also carries the sealed collections eusafe put in its carry folder for it. eusync
        // opens none of it. Never on a hand-asked quick sync, and its own failure never fails the room's run.
        // CHEAP LOOK (2026-12-22): on a timed look whose feed said nothing of eusafe's moved in this room's storage,
        // and with nothing of it waiting on this machine, the pass is not run (syncPeople).
        if (room.kind != "main" && room.localDir.isNotBlank() && scope == null && (thorough || !quick || unattended)) syncPeople(room, plan)
        refresh()
        return said
        } finally {
            carryDepth.decrementAndGet()
        }
    }

    /** Why the vault did not go on the last run of the record; null when it did (or there is none). */
    @Volatile private var vaultProblem: String? = null

    /** One run's line as the tray's outcome: a run that left the vault behind is not a plain success. */
    private fun outcomeOf(line: String): Outcome {
        val why = vaultProblem ?: return Outcome(line)
        error.value = why
        return Outcome(line, failed = true, offline = OFFLINE_MARK in why)
    }

    /** The record alone ([syncRoom]), as an outcome for [carry]. */
    fun syncRecord(room: DeskPrefs.Room, thorough: Boolean, quick: Boolean): Outcome = outcomeOf(syncRoom(room, thorough = thorough, quick = quick))

    /**
     * EUSAFE'S VAULT ALONE, NOW: eusafe asked, because the person just chose to keep it with eusync or wants it brought
     * here (the family socket's `vault` op). Nothing else of the record is touched.
     */
    fun syncVaultNow(): Outcome = synchronized(syncLock) {
        val main = DeskPrefs.rooms().firstOrNull { it.kind == "main" && it.localDir.isNotBlank() } ?: return Outcome("your record isn't carried yet", failed = true)
        val me = eumeterWriterId()
        val revoked = runCatching { File(main.localDir, Revocations.FILE_NAME).takeIf { it.isFile }?.readText() }.getOrNull()
        if (Revocations.entryFor(Revocations.parse(revoked), me) != null) return Outcome("stopped syncing: this device was removed", failed = true)
        carryDepth.incrementAndGet()
        com.eumeter.eusync.core.SyncInterrupt.reset()
        try {
            val v = carryVault(main)
            vaultProblem = com.eumeter.eusync.core.VaultPass.problem(v)
            outcomeOf(com.eumeter.eusync.core.VaultPass.note(v) ?: "eusafe\u2019s vault is up to date")
        } finally { carryDepth.decrementAndGet(); refresh() }
    }

    /**
     * WHAT EUSAFE SHARES THROUGH ROOMS, NOW: eusafe asked (VaultCarry.PEOPLE), before its Travel takes that folder off
     * this computer. The people pass of every room with its own storage, looked into fully; nothing else is carried.
     */
    fun syncPeopleNow(): Outcome = synchronized(syncLock) {
        carryDepth.incrementAndGet()
        com.eumeter.eusync.core.SyncInterrupt.reset()
        try {
            for (room in DeskVault.peopleRooms()) syncPeople(room)
            Outcome(if (DeskVault.peopleWaiting()) "eusafe: something shared with people could not be sent" else "eusafe: what is shared with people is up to date", failed = DeskVault.peopleWaiting())
        } finally { carryDepth.decrementAndGet(); refresh() }
    }

    /** eusafe asked for its vault ([DeskVault.vaultRequests]): seconds, and nothing else is carried. */
    suspend fun vaultAsked() {
        val nth = DeskVault.vaultRequests.value
        val said = carry("carrying eusafe's vault\u2026") {
            syncVaultNow().also { o -> if (o.failed && DeskVault.why == null) DeskVault.why = o.note }
        }
        // (no connection: carry() ran nothing at all)
        if (said == OFFLINE_NOTE) DeskVault.why = OFFLINE_MARK
        DeskVault.vaultDone(nth)
    }

    /** eusafe asked for what it shares through rooms (its Travel; [DeskVault.peopleRequests]): the people pass of each such room, now. */
    suspend fun peopleAsked() {
        DeskVault.peopleRunning = true; DeskVault.peopleAsked = 0L
        try { carry("carrying what eusafe shares with people\u2026") { syncPeopleNow() } } finally { DeskVault.peopleRunning = false }
    }

    init {
        // a list that said "read these bytes there" and was not the app's own (docs/EUSYNC_SPEC.md §17)
        DeskSuite.onMended = { app, n ->
            Forensics.note("${app.name}: $n line(s) of a list of lent files that pointed outside its own files were removed")
            DeskPrefs.addSyncEvent(SUITE_HISTORY_ROW, ok = false, note = "${app.name}: a list in its folder pointed at $n file${if (n == 1) "" else "s"} that ${if (n == 1) "is" else "are"} not its own. It was removed, and nothing is read by it. " +
                "If you did not make it, someone else can write to the storage you sync with.")
        }
    }

    /**
     * EUSAFE'S ASKS, ANSWERED AS THEY COME, for as long as the caller lives: one collector each, conflated, never a
     * restart (asks that arrive during a run make one more run, not one each; see the record's collector in runApp).
     * The window runs this; so does the test that asks through the real socket.
     */
    suspend fun serveEusafe(): Unit = kotlinx.coroutines.coroutineScope {
        launch { DeskVault.vaultRequests.collect { if (it > 0L) vaultAsked() } }
        launch { DeskVault.peopleRequests.collect { if (it > 0L) peopleAsked() } }
    }

    /** eusafe's vault both ways ([com.eumeter.eusync.core.VaultPass]), with the family pass's own agreements. Never throws for a failure of its own; a Stop is passed on. Called under [syncLock]. */
    private fun carryVault(room: DeskPrefs.Room): com.eumeter.eusync.core.SuitePass.Outcome {
        val key = com.eumeter.eusync.core.SuitePass.stateKey(room.key)
        val state = DeskPrefs.loadSyncState(key)
        val startedAt = System.currentTimeMillis()
        val data = com.eumeter.desk.XdgPaths.data
        // ("asked" is taken down when the run eusafe asked for ends, DeskVault.vaultDone: a second ask that came meanwhile stays said)
        DeskVault.running = true; DeskVault.line = ""
        try {
        val outcome = runCatching {
            com.eumeter.eusync.core.VaultPass.run(
                DeskSuite.vault(data), FileTree(DeskSuite.elsewhereDir(data).apply { mkdirs() }), endpointFor(room), state,
                onProgress = { op -> status.value = com.eumeter.eusync.core.ChangeSummary.progressLine("eusafe\u2019s vault", op); DeskVault.line = op },
                onCheckpoint = { DeskPrefs.saveSyncState(key, it) },
            )
        }.getOrElse { e ->
            if (e is com.eumeter.eusync.core.SyncInterruptedException) throw e
            com.eumeter.eusync.core.SuitePass.Outcome(null, 0, e)
        }
        DeskPrefs.saveSyncState(key, state)
        DeskVault.why = outcome.error?.let { it.message ?: it.javaClass.simpleName }
        // (always later than the pass before: eusafe tells a new pass by its later time, and two passes that ended in
        // one millisecond read as "eusync hasn't said yet" until eusafe gave up waiting; 2026-12-25)
        // (a pass that ran while the vault had left this device looked at nothing of it, and says nothing of when)
        if (!outcome.failed && !outcome.vaultLeft) DeskPrefs.setVaultAt(room.key, maxOf(DeskPrefs.vaultAt(room.key) + 1, System.currentTimeMillis()))
        outcome.error?.let { Forensics.note("eusafe's vault was not carried: ${it.stackTraceToString()}") }
        if (outcome.moved || outcome.failed) {
            val r = outcome.result
            DeskPrefs.addSyncEvent(
                VAULT_HISTORY_ROW, ok = !outcome.failed, note = com.eumeter.eusync.core.VaultPass.note(outcome).orEmpty(),
                pulled = r?.pulledPaths.orEmpty(), pushed = r?.pushedPaths.orEmpty(),
                tookMs = System.currentTimeMillis() - startedAt,
            )
        }
        return outcome
        } finally { DeskVault.running = false }
    }

    /**
     * eubooks' places, highlights and books, both ways (eusync-core BooksPass), when it is due: a pass of its own, so a
     * library never holds the record up. Called under [syncLock] from [syncRoom]; a Stop is passed on.
     */
    private fun syncBooks(room: DeskPrefs.Room, asked: Boolean, whole: Boolean, /** False: the change feed said eubooks' folder did not move; only what waits here is a reason to run. */ far: Boolean = true) {
        // A RUN SOMEONE ASKED FOR GIVES BOOKS A MOMENT (BooksPass.BUDGET_ALONGSIDE_MS), the timed pass a few minutes,
        // and either gives way before every piece once anything else is asked: under the one sync lock, three
        // minutes of a library was three minutes in which nothing of the record could leave or arrive (2026-12-21).
        val asks = syncRequests.value.first to (recordSyncRequests.value.first to roomSyncRequests.value.first)
        val giveWay = { asks != (syncRequests.value.first to (recordSyncRequests.value.first to roomSyncRequests.value.first)) }
        val pass = com.eumeter.eusync.core.BooksPass
        val data = com.eumeter.desk.XdgPaths.data
        val tree = DeskSuite.books(data) ?: return
        val key = pass.stateKey(room.key)
        val state = DeskPrefs.loadSyncState(key)
        val startedAt = System.currentTimeMillis()
        val waiting = runCatching { pass.waiting(tree, state) }.getOrDefault(false)
        if (!far && !waiting) return
        if (!pass.due(asked || whole, waiting, DeskPrefs.booksAt(room.key), startedAt)) return
        val outcome = runCatching {
            pass.run(tree, FileTree(DeskSuite.elsewhereDir(data).apply { mkdirs() }), endpointFor(room), state,
                if (whole) pass.BUDGET_FULL_MS else if (asked) pass.BUDGET_ALONGSIDE_MS else pass.BUDGET_MS,
                onProgress = { op -> status.value = com.eumeter.eusync.core.ChangeSummary.progressLine("eubooks", op) }, onCheckpoint = { DeskPrefs.saveSyncState(key, it) },
                giveWay = giveWay)
        }.getOrElse { e ->
            if (e is com.eumeter.eusync.core.SyncInterruptedException) throw e
            com.eumeter.eusync.core.BooksPass.Outcome(com.eumeter.eusync.core.SuitePass.Outcome(null, 0, e), false)
        }
        DeskPrefs.saveSyncState(key, state)
        DeskPrefs.setBooksAt(room.key, System.currentTimeMillis())
        lookDone(room, com.eumeter.eusync.core.CheapLook.BOOKS, key, outcome.pass.result, looked = true, ok = !outcome.failed && !outcome.more)
        outcome.pass.error?.let { Forensics.note("eubooks' pass stopped: ${it.stackTraceToString()}") }
        pass.note(outcome)?.let { note ->
            DeskPrefs.addSyncEvent(SUITE_HISTORY_ROW, ok = !outcome.failed, note = note, pulled = outcome.pass.result?.pulledPaths.orEmpty(),
                pushed = outcome.pass.result?.pushedPaths.orEmpty(), tookMs = System.currentTimeMillis() - startedAt)
        }
    }

    /**
     * EUREFERENCES' PDFs (eusync-core RefsPass; docs/EUREFERENCES.md): what eureferences lends here goes to
     * `<record>/eusuite/eureferences/files/` in pieces, to be fetched one at a time by a device that asks. This
     * computer takes a piece only if its base path is in the carry folder's `.want` (absent today: it takes none).
     * A pass of its own with a limit on its time, giving way to anything asked. Called under [syncLock] from [syncRoom].
     */
    private fun syncRefs(room: DeskPrefs.Room, asked: Boolean, whole: Boolean, far: Boolean = true) {
        val asks = syncRequests.value.first to (recordSyncRequests.value.first to roomSyncRequests.value.first)
        val giveWay = { asks != (syncRequests.value.first to (recordSyncRequests.value.first to roomSyncRequests.value.first)) }
        val pass = com.eumeter.eusync.core.RefsPass
        val books = com.eumeter.eusync.core.BooksPass
        val data = com.eumeter.desk.XdgPaths.data
        val tree = DeskSuite.references(data) ?: return
        val want = DeskSuite.referencesWant(data)
        val key = pass.stateKey(room.key)
        val state = DeskPrefs.loadSyncState(key)
        val startedAt = System.currentTimeMillis()
        val waiting = runCatching { pass.waiting(tree, state) }.getOrDefault(false)
        val lacking = far && runCatching { pass.lacking(tree.statAll()?.keys ?: emptySet(), want) }.getOrDefault(false)
        if (!waiting && !lacking && !(far && books.due(asked || whole, false, DeskPrefs.refsAt(room.key), startedAt))) return
        val outcome = runCatching {
            pass.run(tree, want, FileTree(DeskSuite.elsewhereDir(data).apply { mkdirs() }), endpointFor(room), state,
                if (whole) books.BUDGET_FULL_MS else if (asked) books.BUDGET_ALONGSIDE_MS else books.BUDGET_MS,
                onProgress = { op -> status.value = com.eumeter.eusync.core.ChangeSummary.progressLine("eureferences", op) }, onCheckpoint = { DeskPrefs.saveSyncState(key, it) },
                giveWay = giveWay)
        }.getOrElse { e ->
            if (e is com.eumeter.eusync.core.SyncInterruptedException) throw e
            com.eumeter.eusync.core.RefsPass.Outcome(com.eumeter.eusync.core.BooksPass.Outcome(com.eumeter.eusync.core.SuitePass.Outcome(null, 0, e), false), emptyMap())
        }
        DeskPrefs.saveSyncState(key, state)
        DeskPrefs.setRefsAt(room.key, System.currentTimeMillis())
        lookDone(room, com.eumeter.eusync.core.CheapLook.REFERENCES, key, outcome.result, looked = true, ok = !outcome.failed && !outcome.more)
        Forensics.note("run | eureferences | sent ${outcome.result?.pushed ?: 0} piece(s), brought ${outcome.result?.pulled ?: 0}" + (if (outcome.more) ", more to carry" else "") +
            " | ${outcome.result?.listRequests ?: 0} listings, ${(System.currentTimeMillis() - startedAt) / 1000} s")
        outcome.books.pass.error?.let { Forensics.note("eureferences' pass stopped: ${it.stackTraceToString()}") }
        pass.note(outcome)?.let { note ->
            DeskPrefs.addSyncEvent(SUITE_HISTORY_ROW, ok = !outcome.failed, note = note, pulled = outcome.result?.pulledPaths.orEmpty(),
                pushed = outcome.result?.pushedPaths.orEmpty(), tookMs = System.currentTimeMillis() - startedAt)
        }
    }

    /**
     * The family apps' carry folders (DeskSuite: `~/.local/share/<app>/carry`)
     * to `<record>/eusuite/` and back, with the suite's OWN agreements. Called
     * under [syncLock] from [syncRoom]. Never throws for a failure of its own;
     * a Stop is passed on. History: one "family apps" row, only when
     * something moved or it stopped.
     */
    private fun syncSuite(room: DeskPrefs.Room) {
        val key = com.eumeter.eusync.core.SuitePass.stateKey(room.key)
        val state = DeskPrefs.loadSyncState(key)
        val startedAt = System.currentTimeMillis()
        val outcome = runCatching {
            com.eumeter.eusync.core.SuitePass(
                DeskSuite.tree(com.eumeter.desk.XdgPaths.data), endpointFor(room),
                onProgress = { op -> status.value = com.eumeter.eusync.core.ChangeSummary.progressLine("Family apps", op) },
                onCheckpoint = { DeskPrefs.saveSyncState(key, it) },
                // eubooks and eureferences have passes of their own: a library is never carried by the hour
                leaveOut = { com.eumeter.eusync.core.BooksPass.leftOutOfSuite(it) || com.eumeter.eusync.core.RefsPass.leftOutOfSuite(it) },
            ).run(state)
        }.getOrElse { e ->
            if (e is com.eumeter.eusync.core.SyncInterruptedException) throw e
            // Building the endpoint or the tree failed: the record still counted.
            com.eumeter.eusync.core.SuitePass.Outcome(null, 0, e)
        }
        DeskPrefs.saveSyncState(key, state)
        DeskPrefs.setLastSuiteAt(room.key, System.currentTimeMillis())
        lookDone(room, com.eumeter.eusync.core.CheapLook.SUITE, key, outcome.result, looked = true, ok = !outcome.failed)
        outcome.error?.let { Forensics.note("family apps' pass stopped: ${it.stackTraceToString()}") }
        if (outcome.moved || outcome.failed) {
            val r = outcome.result
            DeskPrefs.addSyncEvent(
                SUITE_HISTORY_ROW, ok = !outcome.failed, note = outcome.note(),
                pulled = r?.pulledPaths.orEmpty(), pushed = r?.pushedPaths.orEmpty(),
                deleted = r?.deletedPaths.orEmpty(), conflicts = r?.conflictPaths.orEmpty(),
                tookMs = System.currentTimeMillis() - startedAt,
                digest = outcome.digest(),
            )
        }
    }

    /** A room's people pass ([com.eumeter.eusync.core.PeoplePass]). Nothing happens while eusafe has made no carry folder here. History: a row only when something moved or it stopped. */
    private fun syncPeople(room: DeskPrefs.Room, plan: com.eumeter.eusync.core.CheapLook.Plan? = null) {
        val data = com.eumeter.desk.XdgPaths.data
        val eusafe = DeskSuite.eusafe(data) ?: run { DeskVault.forgetPeople(); return }
        val key = com.eumeter.eusync.core.PeoplePass.stateKey(room.key)
        val state = DeskPrefs.loadSyncState(key)
        // THE CHEAP LOOK (docs/EUSYNC_SPEC.md §11): the feed was asked a moment ago and named nothing of eusafe's in
        // this room's storage, no belt asks for a full look, and every collection file here is as it was agreed (sizes
        // and times, no file opened, no network): nothing is listed. Anything unclear runs the pass as before.
        if (plan != null && !plan.look(room.key, com.eumeter.eusync.core.CheapLook.PEOPLE) &&
            !runCatching { com.eumeter.eusync.core.PeoplePass.waiting(eusafe.statAll(), room.key, state, md5 = eusafe::md5) }.getOrDefault(true)) {
            Forensics.note("run | timed | eusafe, shared with people in a room | " + plan.kind(room.key, com.eumeter.eusync.core.CheapLook.PEOPLE) + " | nothing waits here | 0 requests")
            return
        }
        val startedAt = System.currentTimeMillis()
        // what the room held for eusafe past what a pass brings in (PeoplePass, bounded): said in the history
        val leftOut = ArrayList<String>()
        val outcome = com.eumeter.eusync.core.PeoplePass.carry(
            eusafe, room.key, room.name, DeskSuite.peopleElsewhere(data), { endpointFor(room) }, state,
            onProgress = { op -> status.value = com.eumeter.eusync.core.ChangeSummary.progressLine("Room \u201C${room.name}\u201D, eusafe", op) },
            onCheckpoint = { DeskPrefs.saveSyncState(key, it) },
            onRefused = { leftOut += it },
        )
        DeskPrefs.saveSyncState(key, state)
        // The feed is checked against what this pass took and sent. What was left where it is (too many, too large, more
        // than a pass brings) keeps the look owed: the next one is a full one again, as every one was before.
        lookDone(room, com.eumeter.eusync.core.CheapLook.PEOPLE, key, outcome.result, looked = true, ok = !outcome.failed && leftOut.isEmpty())
        outcome.error?.let { Forensics.note("eusafe's pass in a room stopped: ${it.stackTraceToString()}") }
        if (outcome.moved || outcome.failed || leftOut.isNotEmpty()) {
            val r = outcome.result
            DeskPrefs.addSyncEvent(
                room.name, ok = !outcome.failed, note = "eusafe, shared with people here: " + outcome.note() + leftOut.joinToString("") { ". $it" },
                pulled = r?.pulledPaths.orEmpty(), pushed = r?.pushedPaths.orEmpty(),
                deleted = r?.deletedPaths.orEmpty(), conflicts = r?.conflictPaths.orEmpty(),
                tookMs = System.currentTimeMillis() - startedAt,
            )
        }
    }

    /**
     * ONE SHARED ROOM, NOW — whichever way it is shared. A room with its
     * own mirror runs on its own. A room shared IN PLACE lives as a folder
     * inside the record's Drive folder, so "sync this room" is the
     * record's mirror scoped to that folder (rooms/<path>): the other
     * people in the room get it in seconds, and nothing else of the
     * record is touched by the press (Jim: even a room inside the
     * record folder wants its own button, to be sure it reached the
     * partners).
     */
    fun syncSharedRoom(room: DeskPrefs.Room, thorough: Boolean = false): String {
        if (room.kind == "main" || room.localDir.isNotBlank()) {
            return syncRoom(room, thorough = thorough, quick = !thorough)
        }
        val main = DeskPrefs.rooms().firstOrNull { it.kind == "main" && it.localDir.isNotBlank() }
            ?: return "\u201C${room.name}\u201D is shared in place: it travels with your record, " +
                "which eusync is not carrying here yet"
        // the run stamps the room's own row and history itself (syncRoom, in-place rooms)
        val note = syncRoom(main, thorough = thorough, scope = recordRoomScope(room.name))
        refresh()
        return note
    }

    /** Carries everything. The outcome is FAILED if ANY surface failed —
     *  a partial failure must never rest as a calm plane — and the caller
     *  hands it to [carry], which owns the tray.
     *
     *  Reports the RECORD and shared rooms separately. Counting them
     *  together produced "synced 1/1 room(s)" for someone in no rooms at
     *  all — the record is not a room, and saying so confused the one
     *  thing most people are actually here for with a feature they may
     *  never use. */
    fun syncAll(thorough: Boolean = false, quick: Boolean = false, unattended: Boolean = false): Outcome {
        // ROOMS FIRST, NEWEST FIRST, THE RECORD LAST — a shared room is
        // what another person is waiting on; the record only ever serves
        // this person's other devices. Same order as the phone's worker.
        val all = DeskPrefs.rooms().filter { it.localDir.isNotBlank() }
        val list = all.filter { it.kind != "main" }.asReversed() + all.filter { it.kind == "main" }
        if (list.isEmpty()) return Outcome("nothing set up to carry yet")
        carryDepth.incrementAndGet()
        var ok = 0
        var firstError: String? = null
        var recordOk = false
        var hasRecord = false
        var roomsOk = 0
        var roomsTotal = 0
        var stopped = false
        // THE CHEAP LOOK (CheapLook; Jim, 2026-12-21): the timed look asks Drive's changes feed once for everything
        // carried; only a part it says moved, or one of its belts asks for, has its folders listed. Every other run
        // (pressed, eumeter's, a full check, a walk that is due) looks in the folders as before.
        lookPlan = if (unattended && quick && !thorough) runCatching { cheap()?.plan(lookSurfaces()) }.getOrNull() else null
        lookPlan?.let { Forensics.note("run | timed | look | " + it.line()) }
        for (room in list) {
            if (stopped) break
            val isRecord = room.kind == "main"
            if (isRecord) hasRecord = true else roomsTotal++
            runCatching { syncRoom(room, thorough, quick, unattended = unattended) }
                .onSuccess {
                    ok++
                    if (isRecord) recordOk = true else roomsOk++
                }
                .onFailure { e ->
                    // "Stop" means the whole run, not just this surface —
                    // and it is not an error.
                    if (e is com.eumeter.eusync.core.SyncInterruptedException) stopped = true
                    else if (firstError == null) firstError = "${room.name}: ${e.message}"
                }
        }
        // The counters come down on EVERY exit, a stop included: returning
        // before them left carryDepth raised for good, so eumeter's arrow
        // saw "running" forever and the tray never came to rest.
        val failed = !stopped && ok != list.size
        lookPlan = null
        carryDepth.decrementAndGet()
        if (stopped) return Outcome("stopped by you; the next run carries on")
        // THE CONNECTION WENT mid-run: offline, not an error.
        if (failed && firstError?.contains(OFFLINE_MARK) == true) {
            error.value = null
            return Outcome(OFFLINE_NOTE, failed = true, offline = true)
        }
        error.value = firstError ?: vaultProblem?.takeIf { recordOk }
        val parts = mutableListOf<String>()
        if (hasRecord) parts += if (recordOk) "record carried" else "record FAILED"
        if (roomsTotal > 0) parts += "$roomsOk/$roomsTotal shared room" +
            (if (roomsTotal == 1) "" else "s")
        return Outcome(
            parts.joinToString(", ").ifBlank { "nothing to carry" } +
                (firstError?.let { ": $it" } ?: "") + (vaultProblem?.takeIf { recordOk }?.let { "; $it" } ?: ""),
            // the record went and the vault did not: said, and never shown as a plain success
            failed || (recordOk && vaultProblem != null),
            offline = !failed && recordOk && vaultProblem?.contains(OFFLINE_MARK) == true,
        )
    }

    /** Is what is here, and what is in the storage, the room it is carried as ([com.eumeter.eusync.core.RoomFolder])? Asked before anything goes either way. */
    private fun stillThatRoom(room: DeskPrefs.Room, far: Boolean) {
        val known = DeskPrefs.roomIs(room.key)
        try {
            val now = com.eumeter.eusync.core.RoomFolder.check(room.name, FileTree(File(room.localDir)), endpointFor(room), DeskPrefs.loadSyncState(room.key), known, room.hosting, far, keptBeside(room))
            if (now != null && now != known) DeskPrefs.setRoomIs(room.key, now)
        } catch (e: com.eumeter.eusync.core.OtherRoomException) {
            // said on the room's card and once in the history, not at every try
            DeskPrefs.rooms().firstOrNull { it.key == room.key }?.let { r ->
                if (r.lastSyncNote != e.message) {
                    // with the names of what is in the other storage too; all of them in eusync's log, the history keeps the first two hundred
                    val there = com.eumeter.eusync.core.RoomFolder.alsoThere(DeskPrefs.loadSyncState(room.key))
                    Forensics.note("room ${room.name} stopped: another room is in its folder. In the shared room's storage too, ${there.size} file(s):" + there.joinToString("") { "\n  $it" })
                    DeskPrefs.addSyncEvent(room.name, ok = false, note = e.message.orEmpty(), pushed = there); DeskPrefs.putRoom(r.copy(lastSyncNote = e.message.orEmpty())); refresh() }
            }
            throw e
        }
    }

    /** Every folder of rooms/ here, with the room it is and where that is shared. [key]: the invite's own, which is in nobody's way. */
    private fun roomsHere(key: String?): List<com.eumeter.eusync.core.RoomFolder.Here> {
        val rule = com.eumeter.eusync.core.RoomFolder; val top = DeskPrefs.roomsDir()
        val shared = DeskPrefs.rooms().filter { it.kind != "main" }; val byDir = shared.filter { it.localDir.isNotBlank() }.associateBy { File(it.localDir).absolutePath }
        val here = ArrayList<com.eumeter.eusync.core.RoomFolder.Here>()
        fun walk(dir: File, at: String, depth: Int) {
            // (a folder that cannot be listed is not an empty one)
            for (d in (dir.listFiles() ?: throw java.io.IOException("the rooms folder could not be read; nothing was joined")).filter { it.isDirectory }) {
                val path = if (at.isEmpty()) d.name else "$at/${d.name}"; val file = File(d, rule.RECORD)
                val id = rule.id(file.takeIf { it.isFile }?.readBytes())
                // one shared in place has no folder of its own on its card: it goes by its name ("A/B")
                val by = byDir[d.absolutePath] ?: shared.firstOrNull { it.localDir.isBlank() && rule.same(it.name, path.replace("/rooms/", "/")) }
                here += com.eumeter.eusync.core.RoomFolder.Here(path, id, empty = d.walkTopDown().none { it.isFile }, shared = by != null && by.localDir.isNotBlank() && by.key != key,
                    home = by?.key ?: id?.uids?.firstNotNullOfOrNull(DeskPrefs::roomHome), lives = by != null, record = { file.takeIf { it.isFile }?.readBytes() })
                File(d, "rooms").takeIf { it.isDirectory && depth < 8 }?.let { walk(it, "$path/rooms", depth + 1) }
            }
        }
        if (top.exists()) walk(top, "", 1)
        return here
    }
    /** A room's folder as a pass writes to it: no other room's record comes in (eusync-core RoomFolder.Guarded). */
    private fun folderOf(room: DeskPrefs.Room): com.eumeter.eusync.core.LocalTree = FileTree(File(room.localDir)).let {
        if (room.kind == "main") it else com.eumeter.eusync.core.RoomFolder.Guarded(room.name, it, keptBeside(room)) { DeskPrefs.roomIs(room.key) }
    }

    /** Is one of these the uid of a room kept outside [room]'s own folder? Asked only when its storage names a room it did not before. */
    private fun keptBeside(room: DeskPrefs.Room) = com.eumeter.eusync.core.RoomFolder.Kept { uids ->
        val own = room.localDir.takeIf { it.isNotBlank() }?.let { File(it).absoluteFile.toPath() }
        roomsHere(room.key).firstOrNull { h -> h.id != null && h.id!!.uids.any { it in uids } && (own == null || !File(DeskPrefs.roomsDir(), h.path).absoluteFile.toPath().startsWith(own)) }
            ?.let { h -> h.id!!.names.entries.first { it.key in uids }.value.ifBlank { h.path } }
    }

    /** Where the room of an invite is kept: its own folder if it is here already, a new one, or nowhere (an OtherRoomException says why, a SameRoomQuestion asks). */
    private fun joinedDirFor(invited: String, key: String, endpoint: Endpoint, words: String, agreed: String?): Pair<File, com.eumeter.eusync.core.RoomFolder.Id?> {
        val rule = com.eumeter.eusync.core.RoomFolder; val top = DeskPrefs.roomsDir().apply { mkdirs() }
        val record = endpoint.list(endpoint.rootRef).firstOrNull { !it.isDir && it.name == rule.RECORD }?.let { endpoint.download(it.ref) }
        return when (val p = rule.place(record, invited, roomsHere(key), com.eumeter.eusync.core.RoomFolder.From(key, words), agreed)) {
            is com.eumeter.eusync.core.RoomFolder.Place.Use -> File(top, p.path)
            is com.eumeter.eusync.core.RoomFolder.Place.Make -> File(top, p.name).apply { if (!mkdirs() && !isDirectory) throw java.io.IOException("the folder for this room could not be made; nothing was joined") }
        } to rule.id(record)
    }

    private fun mirrorDirFor(name: String): File {
        val clean = name.replace(Regex("[\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ").trim().ifBlank { "room" }
            // the name comes with an invite: "." is the folder of all rooms and ".." the record itself, never a room's
            .let { if (it.all { c -> c == '.' }) "room" else it }
        return File(DeskPrefs.roomsDir(), clean).apply { mkdirs() }
    }

    /** Drive's 404 for an unauthorised folder, said in words that name the
     *  real situation: the room exists, this account just isn't in it yet. */
    fun driveJoinBlocked(e: Throwable): String {
        val raw = e.message.orEmpty()
        return if (raw.contains("404")) {
            "eusync couldn't open that room on Drive. Being given access isn't " +
                "enough on its own: open the room's Drive link once in your " +
                "browser, with the same Google account eusync uses, then join again. " +
                "Check too that the host really shared it with this account."
        } else {
            raw.ifBlank { "Couldn't open that room on Drive." }
        }
    }

    /** [agreed]: the question ([com.eumeter.eusync.core.SameRoomQuestion]) the person said yes to. */
    fun join(payload: InviteCodec.Payload, yourName: String = "", agreed: String? = null) {
        var owner: String? = null
        val room = when (payload.recipe) {
            "webdav" -> {
                val url = payload.url ?: throw IllegalStateException("Invite has no server URL.")
                val dav = WebDavClient(url, payload.user, payload.secret)
                dav.stat(url) ?: throw IllegalStateException("Room not reachable at $url")
                val name = payload.name.ifBlank {
                    java.net.URLDecoder.decode(url.trimEnd('/').substringAfterLast('/'), "UTF-8")
                }
                DeskPrefs.Room(
                    key = url.trimEnd('/'), name = name, recipe = "webdav",
                    endpoint = JSONObject().put("url", url)
                        .put("user", payload.user ?: "").put("secret", payload.secret ?: ""),
                    localDir = "", hosting = false,
                )
            }
            else -> {
                val folderId = payload.folderId
                    ?: throw IllegalStateException("Invite has no folder id.")
                // drive.file means "files this app created" — a room folder
                // the HOST's eusync made is invisible until this Google
                // account has pointed at it once in Drive's own chooser.
                // Drive reports that as a bare 404 (the same answer it gives
                // for a folder that isn't there at all), which read as "the
                // room is gone" and taught nobody anything.
                val meta = runCatching { driveRest().getMeta(folderId) }.getOrElse { e ->
                    throw IllegalStateException(driveJoinBlocked(e), e)
                }
                owner = meta.owner
                val name = payload.name.ifBlank { meta.name }
                // The silent half of the same problem: files.list does not
                // refuse an unauthorised folder, it returns NOTHING — so a
                // room could join cleanly and then sync empty forever.
                // Tried more than once — a fresh grant can take a moment to
                // reach the listing endpoint (same as the phone).
                var entries: List<com.eumeter.eusync.core.DriveRest.RemoteFile> = emptyList()
                for (attempt in 0 until 4) {
                    entries = runCatching { driveRest().listChildren(folderId) }
                        .getOrElse { e -> throw IllegalStateException(driveJoinBlocked(e), e) }
                    if (entries.isNotEmpty()) break
                    status.value = "Waiting for Google to let eusync see inside \u201C$name\u201D\u2026"
                    Thread.sleep(2_500)
                }
                if (entries.isEmpty()) {
                    throw IllegalStateException(
                        "Google let eusync open \u201C${meta.name}\u201D but shows nothing " +
                            "inside it, after four tries over ten seconds. If the host has " +
                            "never synced this room, ask them to press Quick sync, then join " +
                            "again. If they have, this is Google's permission model: eusync " +
                            "asks only for files you pick or it creates, and that may not " +
                            "cover files the host's device put in the folder.",
                    )
                }
                DeskPrefs.Room(
                    key = folderId, name = name, recipe = "gdrive",
                    endpoint = JSONObject().put("folderId", folderId),
                    localDir = "", hosting = false,
                )
            }
        }
        val (dir, storage) = joinedDirFor(room.name, room.key, endpointFor(room), com.eumeter.eusync.core.RoomFolder.placeWords(room.key, owner), agreed)
        val named = room.copy(
            // the room's own name, where its record says one: the invite's may be from before a rename
            name = storage?.names?.values?.singleOrNull()?.takeIf { it.isNotBlank() } ?: room.name, localDir = dir.absolutePath,
            displayName = yourName.trim(),
            displayNameAt = if (yourName.isNotBlank()) System.currentTimeMillis() else 0L,
        )
        DeskPrefs.putRoom(named)
        refresh()
        syncRoom(named)
        // The first sync just filled the mirror — the room's uid is now
        // readable, so the identity file can carry the choice by uid.
        DeskPrefs.writeIdentityFile()
    }

    /** RECORD SYNC — eusync carries eumeter, not just rooms: mirror the
     *  whole local eumeter folder to a Drive folder or a WebDAV server.
     *  The merge engine's own conflict handling (per-writer journals,
     *  conflict copies it heals) is what makes a dumb mirror safe here. */
    fun setupMainSync(localDir: String, recipe: String, endpoint: org.json.JSONObject) = synchronized(syncLock) {
        // Under the sync lock: a run in flight would otherwise checkpoint
        // the OLD endpoint's agreements back over the clean slate below.
        // Changing who carries the record keeps the same key — but the
        // per-file sync state is an agreement with the OLD endpoint. Reused
        // against a new one, every local file reads as "remotely healed
        // away" and the mirror would DELETE the local record. Clean slate.
        val prev = DeskPrefs.rooms().firstOrNull { it.key == "eumeter-record" }
        if (prev != null && prev.endpoint.toString() != endpoint.toString()) {
            DeskPrefs.saveSyncState("eumeter-record", emptyMap())
        }
        DeskPrefs.putRoom(
            DeskPrefs.Room(
                key = "eumeter-record",
                name = "your eumeter record",
                recipe = recipe,
                endpoint = endpoint,
                localDir = localDir,
                hosting = true,
                kind = "main",
            ),
        )
        refresh()
    }

    /**
     * Is this room ALSO kept in the personal record? eumeter lets an unshared
     * room opt into the personal record; sharing REVOKES that, taking the
     * room's content out of personal data for good. Read from the room
     * folder's own record so the confirm step can say so.
     */
    fun roomIsInPersonalRecord(roomName: String): Boolean = runCatching {
        val clean = roomName.replace(Regex("[\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ").trim().ifBlank { "room" }
        val f = File(File(DeskPrefs.roomsDir(), clean), "data.json")
        val roomRow = JSONObject(f.readText()).optJSONArray("rooms")?.optJSONObject(0)
            ?: return false
        val cfg = JSONObject(roomRow.optString("config").ifBlank { "{}" })
        cfg.optBoolean("personalRecord") && !cfg.optBoolean("sharedLive")
    }.getOrDefault(false)

    /** STOP SHARING — the way back from an accidental share. eusync forgets
     *  the room as a shared surface; eumeter drops the shared mark through
     *  the identity file's companion channel on its next read. Everything
     *  recorded stays. */
    fun stopSharing(room: DeskPrefs.Room) {
        DeskPrefs.removeRoom(room.key)
        DeskPrefs.requestUnshare(room.name)
        refresh()
    }

    /** Jim's share flow: the rooms are ALREADY THERE — tap one, get the
     *  invite. Works when eusync carries the record on Drive: the room's
     *  folder sits under <record>/rooms/<name>, resolved automatically. */
    fun shareInPlace(roomName: String, yourName: String): DeskPrefs.Room {
        val main = DeskPrefs.rooms().firstOrNull { it.kind == "main" && it.recipe == "gdrive" }
            ?: throw IllegalStateException("Sharing in place needs the record carried on Drive.")
        val rest = driveRest()
        val recordId = main.endpoint.optString("folderId")
        fun sanitize(s: String) = s.replace(Regex("[\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ").trim().ifBlank { "room" }
        val segments = roomName.split('/').filter { it.isNotBlank() }
        // Rooms nest: walk the PATH ("A/B" = rooms/A/rooms/B). Null = not
        // on Drive yet, which is a WAIT, not an error.
        fun findOnDrive(): com.eumeter.eusync.core.DriveRest.RemoteFile? {
            var cursor = rest.listChildren(recordId)
                .firstOrNull { it.isFolder && it.name == "rooms" } ?: return null
            var target: com.eumeter.eusync.core.DriveRest.RemoteFile? = null
            segments.forEachIndexed { i, seg ->
                if (i > 0) {
                    cursor = rest.listChildren(cursor.id)
                        .firstOrNull { it.isFolder && it.name == "rooms" } ?: return null
                }
                target = rest.listChildren(cursor.id)
                    .firstOrNull { it.isFolder && it.name == sanitize(seg) } ?: return null
                cursor = target!!
            }
            return target
        }
        var found = findOnDrive()
        // NOT THERE YET IS NOT A FAILURE (same rule as the phone): a run in
        // flight is probably creating this very folder, so wait for it; if
        // the folder still isn't there, carry it up ourselves; only then
        // say anything, and in plain words.
        if (found == null && carryDepth.get() > 0) {
            status.value = "Waiting for the sync in progress to finish before sharing\u2026"
            var waited = 0L
            while (carryDepth.get() > 0 && waited < 5 * 60_000L) {
                Thread.sleep(2_000); waited += 2_000
            }
            found = findOnDrive()
        }
        if (found == null && main.localDir.isNotBlank()) {
            status.value = "Putting \u201C$roomName\u201D on Drive first\u2026"
            val rel = "rooms/" + segments.joinToString("/rooms/") { sanitize(it) }
            runCatching {
                synchronized(syncLock) {
                    val state = DeskPrefs.loadSyncState(main.key)
                    MirrorSync(
                        FileTree(File(main.localDir)), endpointFor(main),
                        onCheckpoint = { DeskPrefs.saveSyncState(main.key, it) },
                    ).syncOnePath(state, "$rel/data.json")
                    DeskPrefs.saveSyncState(main.key, state)
                }
            }
            found = findOnDrive()
        }
        val resolved = found ?: throw IllegalStateException(
            "\u201C$roomName\u201D hasn't reached Drive yet. Run a Full check on your " +
                "record, then share it again.")
        status.value = "Preparing \u201C$roomName\u201D for joiners\u2026"
        com.eumeter.eusync.core.FixedRoom.prepare(DriveEndpoint(rest, resolved.id), resolved.id)
        val room = DeskPrefs.Room(
            key = resolved.id, name = roomName, recipe = "gdrive",
            endpoint = JSONObject().put("folderId", resolved.id),
            localDir = "", hosting = true,
            lastSyncNote = "shared in place: eumeter's backup keeps it fresh",
            displayName = yourName.trim(),
            displayNameAt = if (yourName.isNotBlank()) System.currentTimeMillis() else 0L,
        )
        DeskPrefs.putRoom(room)
        refresh()
        return room
    }

    fun hostWebDav(name: String, url: String, user: String, secret: String, yourName: String = "") {
        val roomUrl = url.trim().trimEnd('/')
        val lastSeg = java.net.URLDecoder.decode(roomUrl.substringAfterLast('/'), "UTF-8")
        val dav = WebDavClient(roomUrl.substringBeforeLast('/'), user, secret)
        runCatching { dav.createDir(roomUrl.substringBeforeLast('/'), lastSeg) }
        val finalName = name.ifBlank { lastSeg }
        DeskPrefs.putRoom(
            DeskPrefs.Room(
                key = roomUrl, name = finalName, recipe = "webdav",
                endpoint = JSONObject().put("url", roomUrl)
                    .put("user", user).put("secret", secret),
                localDir = mirrorDirFor(finalName).absolutePath, hosting = true,
                lastSyncNote = "now fill the mirror from eumeter: Rooms → link this " +
                    "mirror folder (own room: Share to a folder on the phone, or link here)",
                displayName = yourName.trim(),
                displayNameAt = if (yourName.isNotBlank()) System.currentTimeMillis() else 0L,
            ),
        )
        refresh()
    }
}

private fun qrImage(text: String, size: Int): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val img = java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_RGB)
    for (x in 0 until size) for (y in 0 until size) {
        img.setRGB(x, y, if (m.get(x, y)) 0x000000 else 0xFFFFFF)
    }
    return img.toComposeImageBitmap()
}

/** freedesktop autostart entry management (GNOME/KDE both honor it). */
object Autostart {
    private val dir = File(
        (System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            ?: (System.getProperty("user.home") + "/.config")),
        "autostart",
    )
    private val entry = File(dir, "eusync.desktop")
    fun isEnabled(): Boolean = entry.exists()
    fun set(enabled: Boolean) {
        if (!enabled) { entry.delete(); return }
        dir.mkdirs()
        entry.writeText(
            "[Desktop Entry]\n" +
                "Type=Application\n" +
                "Name=eusync\n" +
                "Comment=carries shared eumeter rooms\n" +
                "Exec=/opt/eusync/bin/eusync --hidden\n" +
                "X-GNOME-Autostart-enabled=true\n",
        )
    }
    fun installed(): Boolean = File("/opt/eusync/bin/eusync").exists()
}

/**
 * Sync asked for from OUTSIDE this process — eumeter's sync button.
 *
 * A counter paired with the mode, so two identical requests are still two
 * events: (nth request, quick?). Comparing the payload alone would swallow
 * the second press of the same button.
 */
private val syncRequests = MutableStateFlow(0L to true)

/**
 * ONE atomic bump. The socket thread, the startup pass and the window all
 * asked with `value = value.first + 1 to x` — a read-modify-write that let
 * two near-simultaneous asks (eumeter's on-open ask lands at ~5s, the same
 * moment as the startup pass) compute the same counter, and StateFlow
 * dedupes an equal pair: one request simply vanished.
 */
/** A single run moving this much is abnormal — say so in the UI rather
 *  than reporting a silent "syncing" for hours (2026-09-10). */
private const val HEAVY_SYNC_BYTES = 25L * 1_048_576

/** The family's pass in the sync history (docs/EUSUITE.md). */
private const val SUITE_HISTORY_ROW = "family apps"

/** eusafe's vault in the sync history (docs/EUSUITE.md; it goes with every run). */
private const val VAULT_HISTORY_ROW = "eusafe's vault"


/** A FULL check asked for while a run is in flight must not be lost to
 *  conflation behind a later quick ask — remembered here until a run
 *  honours it. */
private val fullWanted = java.util.concurrent.atomic.AtomicBoolean(false)

/**
 * SEEN IN THE FOLDER AND NOT TAKEN (MirrorSync.Result.retrySoon): one more quick look in a minute, then two, then
 * four, and after that the timed pass has it. A run that took everything ends the count.
 */
private val lookAgainTries = java.util.concurrent.atomic.AtomicInteger(0)
private val lookAgainTimer by lazy { java.util.Timer("eusync-look-again", true) }
internal fun lookAgainSoon(owed: Boolean) {
    if (!owed) { lookAgainTries.set(0); return }
    val n = lookAgainTries.incrementAndGet()
    if (n > 3) return
    val wait = 60_000L shl (n - 1)
    Forensics.note("run | something in the folder was not taken: looking again in ${wait / 60_000} min (try $n of 3)")
    lookAgainTimer.schedule(object : java.util.TimerTask() { override fun run() { askSync(quick = true) } }, wait)
}

private fun askSync(quick: Boolean) {
    if (!quick) fullWanted.set(true)
    syncRequests.update { (n, _) -> n + 1 to quick }
}

/** What a line arriving on the instance socket asks this process to do. */
internal enum class InstanceCommand { NOTHING, SHOW_WINDOW, SYNC_QUICK, SYNC_FULL, PING, STATUS, SHARE, SYNC_ROOM, SYNC_RECORD, SYNC_RECORD_FULL, LOOK_RECORD }

/** eumeter's home arrow: the record alone, (nth request, quick?). */
internal val recordSyncRequests = MutableStateFlow(0L to true)
/** eumeter asks whether another device has written ("look-record"), one request of Drive's feed. */
internal val recordLookRequests = MutableStateFlow(0L)

/** eumeter's room banner asked for ONE room: "sync-room <name>". Carried
 *  on its own, ahead of anything else, without showing the window. */
internal val roomSyncRequests = MutableStateFlow(0L to "")

/** eumeter's "Share with eusync…" named a room: "share <name>" over the
 *  socket. The window picks it up and lands on that room's share step. */
internal val shareRequests = MutableStateFlow<String?>(null)

/** Is a carry in flight right now? Counted by [SyncManager.syncRoom] and
 *  syncAll, read by the socket thread to answer STATUS — so eumeter's sync
 *  arrow can keep spinning until the CARRY is done, not just its own write.
 *  Runs in flight — a whole syncAll counts as one, so eumeter's arrow does
 *  not see "idle" in the gap between the record and the first shared room
 *  and reload before the rooms are carried. */
internal val carryDepth = java.util.concurrent.atomic.AtomicInteger(0)
internal val carryingNow: Boolean get() = carryDepth.get() > 0

/** One caller's word: [line] null when it closed again without one. */
internal class InstanceLine(val line: String?)

/** Waits for a caller's word (one that comes late, as after the computer slept, is waited for); null when none came or the caller broke off: that is nothing. */
internal fun instanceLine(sock: java.net.Socket, waitMs: Int = 2_000): InstanceLine? = runCatching {
    sock.soTimeout = waitMs
    InstanceLine(sock.getInputStream().bufferedReader().readLine())
}.getOrNull()

/**
 * Read one socket line as a command.
 *
 * The window is shown for the word "show", and for a bare connect closed
 * without a word ([line] null): what every caller written before commands
 * existed sends, eumeter's "Open eusync" among them. A blank or unknown word
 * is NOTHING. Until 2026-12-26 it raised the window, and so did a caller
 * that was slow to speak: a window is not the answer to not understanding.
 */
internal fun parseInstanceCommand(line: String?): InstanceCommand =
    when (line?.trim()) {
        null, "show" -> InstanceCommand.SHOW_WINDOW
        "sync-quick" -> InstanceCommand.SYNC_QUICK
        "sync-full" -> InstanceCommand.SYNC_FULL
        "sync-record" -> InstanceCommand.SYNC_RECORD
        "sync-record-full" -> InstanceCommand.SYNC_RECORD_FULL
        // eumeter, while a session of the person's own runs there: has another device written? (T87)
        "look-record" -> InstanceCommand.LOOK_RECORD
        // "Are you alive?" — answered by the connect having succeeded at
        // all. It must do NOTHING visible: eumeter asks it at startup to
        // decide whether to launch the tray, and an aliveness check that
        // yanked the window up would be worse than the pgrep guess it
        // replaces.
        "ping" -> InstanceCommand.PING
        // "Are you carrying right now?" — answered with a line back.
        "status" -> InstanceCommand.STATUS
        else -> if (line?.trim()?.startsWith("share ") == true) InstanceCommand.SHARE
        else if (line?.trim()?.startsWith("sync-room ") == true) InstanceCommand.SYNC_ROOM
        else InstanceCommand.NOTHING
    }

/**
 * Does the running instance ANSWER — not merely accept a connection?
 *
 * "status" is the one command that replies with a line, so a reply within
 * the deadline is proof of a live handler; silence past [graceMs] (polled,
 * so an instance still starting up gets its second or two) means the lock
 * holder is not home.
 */
private fun instanceAnswers(portFile: File, graceMs: Long): Boolean {
    val deadline = System.currentTimeMillis() + graceMs
    while (true) {
        val answered = runCatching {
            java.net.Socket().use { sock ->
                sock.soTimeout = 1_500
                sock.connect(
                    java.net.InetSocketAddress(
                        java.net.InetAddress.getLoopbackAddress(),
                        portFile.readText().trim().toInt(),
                    ),
                    500,
                )
                sock.getOutputStream().apply { write("status\n".toByteArray()); flush() }
                sock.getInputStream().bufferedReader().readLine() != null
            }
        }.getOrDefault(false)
        if (answered) return true
        if (System.currentTimeMillis() >= deadline) return false
        runCatching { Thread.sleep(300) }
    }
}

/** "Show me the window", to a live instance. Bounded. (An older one shows it for any word it does not know.) */
private fun tapInstance(portFile: File) {
    runCatching {
        java.net.Socket().apply {
            connect(
                java.net.InetSocketAddress(
                    java.net.InetAddress.getLoopbackAddress(),
                    portFile.readText().trim().toInt(),
                ),
                500,
            )
            getOutputStream().apply { write("show\n".toByteArray()); flush() }
        }.close()
    }
}

/**
 * Stop whatever holds the single-instance lock, found by the lock it holds
 * (its open fds under /proc) — never by grepping command lines. TERM first;
 * a JVM wedged past its shutdown hooks ignores that, so KILL follows.
 * Returns true once nothing holds the lock any more.
 */
private fun stopLockHolders(lockFile: File): Boolean {
    val me = ProcessHandle.current().pid()
    fun holders(): List<Long> {
        val lock = lockFile.absolutePath
        return (File("/proc").listFiles() ?: emptyArray()).mapNotNull { dir ->
            val pid = dir.name.toLongOrNull() ?: return@mapNotNull null
            if (pid == me) return@mapNotNull null
            val fds = File(dir, "fd").listFiles() ?: return@mapNotNull null
            val holds = fds.any { fd ->
                runCatching { java.nio.file.Files.readSymbolicLink(fd.toPath()).toString() }
                    .getOrNull() == lock
            }
            if (holds) pid else null
        }
    }
    fun signal(sig: String) = holders().forEach { pid ->
        runCatching { ProcessBuilder("kill", "-$sig", pid.toString()).start().waitFor() }
    }
    if (holders().isEmpty()) return true
    signal("TERM")
    repeat(10) {
        runCatching { Thread.sleep(300) }
        if (holders().isEmpty()) return true
    }
    signal("KILL")
    repeat(10) {
        runCatching { Thread.sleep(300) }
        if (holders().isEmpty()) return true
    }
    return holders().isEmpty()
}

fun main(args: Array<String>) {
    // `--send-clipboard` / `--send-file …` (the desktop entry's action, a shortcut the person binds):
    // handed to the running eusync's Nearby over its family socket, then this copy leaves (nearby/Nearby.kt)
    com.eumeter.eusync.desktop.nearby.Nearby.cli(args)?.let { kotlin.system.exitProcess(it) }
    // Single instance, whatever launched us — autostart at login, eumeter's
    // companion launch, a manual open (Jim: TWO tray squares after a
    // restart). The lock lives for the process. A second copy doesn't die
    // silently: opening again MEANS "show me the window", so it taps the
    // running instance on the shoulder first, then leaves.
    val configDir = File(
        System.getenv("XDG_CONFIG_HOME") ?: (System.getProperty("user.home") + "/.config"),
        "eusync",
    ).apply { mkdirs() }
    // Everything this process prints goes to <config>/eusync.log — the
    // launchers discard stdio, and a wedge with no log is a guess.
    Forensics.install(configDir)
    val lockFile = File(configDir, "app.lock")
    val lockChannel = java.io.RandomAccessFile(lockFile, "rw").channel
    var instanceLock = runCatching { lockChannel.tryLock() }.getOrNull()
    val portFile = File(configDir, "instance.port")
    if (instanceLock == null) {
        // Someone holds the lock. Alive, it gets tapped on the shoulder
        // and this copy leaves. WEDGED — and a wedged instance is exactly
        // what a launch runs into after an upgrade over a running tray
        // (2026-09-13: every thread parked, the JVM not even answering
        // attach, 22 connects queued on its socket) — a bare connect is
        // no test at all: the kernel completes the handshake into the
        // backlog and reports success, the tap "works", this copy exits,
        // and "eusync does not open" is what the person sees. So the
        // instance is asked a question that needs an ANSWER, given the
        // grace a starting instance needs to bring its socket up, and
        // then stopped and replaced — the same recovery eumeter's Open
        // button already performs, done here so a plain launch is enough.
        if (instanceAnswers(portFile, graceMs = 3_000)) {
            tapInstance(portFile)
            return
        }
        if (!stopLockHolders(lockFile)) return
        instanceLock = runCatching { lockChannel.tryLock() }.getOrNull() ?: return
    }
    runCatching {
        // THE LISTENER MUST NEVER STOP ACCEPTING. On 2026-09-09 a running
        // instance sat with its accept backlog full (9 queued on a backlog
        // of 8, every connect timing out): eumeter's ping said "not
        // running", its Open button launched a second copy that tapped the
        // dead socket and exited on the lock, and the companion launch at
        // startup did the same — one wedged handler read as "eusync is
        // broken". So: the accept loop only ever accepts; every connection
        // is handled on its own short-lived thread with a hard deadline;
        // an accept failure is retried, never fatal; and the backlog is
        // wide enough to ride out a burst of pings while a handler is slow.
        val server = java.net.ServerSocket(
            0, 50, java.net.InetAddress.getLoopbackAddress(),
        )
        portFile.writeText(server.localPort.toString())
        Thread {
            while (!server.isClosed) {
                // The socket carries a COMMAND now, not just a knock.
                // eumeter's sync button is the caller that needed it: it has
                // to be able to say "carry my record, quickly" without
                // yanking this window into the foreground.
                //
                // A bare connect, closed again without a word, still means
                // "show me the window": every older caller sends that.
                // Silence, and a word nobody here knows, mean nothing.
                val sock = runCatching { server.accept() }.getOrNull()
                if (sock == null) {
                    runCatching { Thread.sleep(200) }
                    continue
                }
                Thread({
                    // Bounded: the socket is closed by a deadline no matter
                    // what the handler is doing, so a slow client or a slow
                    // command can hold this one connection, never the loop.
                    val reaper = Thread({
                        runCatching { Thread.sleep(3_000) }
                        runCatching { sock.close() }
                    }, "eusync-command-reaper").apply { isDaemon = true; start() }
                    runCatching {
                        val line = (instanceLine(sock) ?: return@runCatching).line
                        when (parseInstanceCommand(line)) {
                            InstanceCommand.SHARE -> {
                                shareRequests.value = line!!.trim().removePrefix("share ").trim()
                                Front.come(Forward.SHARE)
                            }
                            InstanceCommand.SYNC_ROOM -> {
                                val name = line!!.trim().removePrefix("sync-room ").trim()
                                roomSyncRequests.update { (n, _) -> n + 1 to name }
                            }
                            InstanceCommand.SYNC_RECORD ->
                                recordSyncRequests.update { (n, _) -> n + 1 to true }
                            InstanceCommand.SYNC_RECORD_FULL ->
                                recordSyncRequests.update { (n, _) -> n + 1 to false }
                            InstanceCommand.LOOK_RECORD -> recordLookRequests.update { it + 1 }
                            InstanceCommand.SYNC_QUICK ->
                                askSync(quick = true)
                            InstanceCommand.SYNC_FULL ->
                                askSync(quick = false)
                            InstanceCommand.SHOW_WINDOW -> Front.come(Forward.STARTED_AGAIN)
                            InstanceCommand.NOTHING -> Unit
                            InstanceCommand.PING -> Unit
                            InstanceCommand.STATUS -> runCatching {
                                sock.getOutputStream().apply {
                                    write(
                                        (if (carryingNow) "running" else "idle")
                                            .plus("\n").toByteArray(),
                                    )
                                    flush()
                                }
                            }
                        }
                    }
                    runCatching { sock.close() }
                    reaper.interrupt()
                }, "eusync-command").apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; name = "eusync-commands"; start() }
    }

    // THE FAMILY SOCKET (eu-desk) beside eusync's own instance port: hello /
    // status / show for the rest of the family. eusync's lock and its
    // wedged-instance recovery above stay the single-instance guard; eumeter's
    // EusyncCall keeps the port for now (docs/INTEGRATION_BUILD.md stage 3).
    runCatching {
        com.eumeter.desk.FamilySocket(
            "eusync", offers = com.eumeter.desk.DeskSwitches.OPS + com.eumeter.common.VaultCarry.OP + "open" + com.eumeter.desk.TabWire.OP,
            // the device link's offers come and go with its switches (docs/DEVICE_LINK.md)
            liveOffers = { com.eumeter.eusync.desktop.nearby.Nearby.desk.liveOffers() },
        ) { op, req ->
            // eumeter's "What is recorded": "Runs on its own" (DeskSwitchOffers)
            com.eumeter.desk.DeskSwitches.answer(op, req, DeskSwitchOffers.offers())?.let { return@FamilySocket it }
            // Nearby, the device link eusync owns: linkStatus / linkSend / linkFile / linkCode / linkClipboard
            com.eumeter.eusync.desktop.nearby.Nearby.desk.answer(op, req)?.let { return@FamilySocket it }
            // eusafe's own ask: carry its vault now, or how that stands (DeskVault)
            if (op == com.eumeter.common.VaultCarry.OP) return@FamilySocket DeskVault.answer(req)
            // `open {link}` (an eu://eusync/… link, eu-desk FamilyOpen): eusync is one page, so a
            // link only brings that window forward, never a second one
            if (op == com.eumeter.desk.TabWire.OP) {
                // Its page is asked for while it still waits for the tray (started quietly): the wait ends, and the answer
                // is given once there is something to draw it. (Nothing may touch a window before application{} does.)
                if (req.optString("act") in setOf("give", "take", "offer", "again")) { pageAsked = true; drawing.await(4, java.util.concurrent.TimeUnit.SECONDS) }
                return@FamilySocket pageTabs.answer(req)
            }
            if (op == "show" || op == "open") { javax.swing.SwingUtilities.invokeLater { pageTabs.needed() }; Front.come(Forward.FAMILY_ASKED); com.eumeter.desk.FamilySocket.ok() } else null
        }.start()
    }
    // NEARBY: the device link with the person's phone, when they turned it on (nearby/NearbyDesk.kt)
    com.eumeter.eusync.desktop.nearby.Nearby.showWindow = { Front.come(Forward.PAIRING) }
    runCatching { com.eumeter.eusync.desktop.nearby.Nearby.desk.start() }
    // this app's own "Tones follow the day and seasons" (eu-desk TonesPref; eumeter may set it for all)
    com.eumeter.look.EuTones.save = com.eumeter.desk.TonesPref.bind("eusync") { com.eumeter.look.EuTide.enabled = it }
    // eumeter's "Hide the clock" is followed here too (eu-desk DeskClock; docs/ROUTINES.md §11.4)
    com.eumeter.desk.DeskClock.follow()

    runApp(args)
}

/**
 * "Has this folder changed since we last looked?" — for the 20s watch poll.
 *
 * FILES, NOT DIRECTORIES. A directory's mtime moves only when an entry is
 * added or removed from it, never when a file inside it is written. So
 * watching `journal/`'s own mtime could not see the one event that matters
 * most — eumeter appending to its existing `journal/<writer>.jsonl`, which
 * is what every screen exit does. Same for a note edited in place under
 * `rooms/`. The poll therefore looked like it worked (it fires for a NEW
 * writer or a NEW room) while missing ordinary editing entirely, and every
 * such change fell through to the 10-minute timer.
 *
 * Bounded on purpose: the record's top level, every journal, and each
 * room's top level — a handful of stats on local disk, not a recursive walk
 * of the whole record. Deeper nesting is left to the timer and to eusync's
 * own daily thorough pass, which is what those exist for.
 */
private fun watchSignature(dir: File): Long {
    var sig = 0L
    fun mix(f: File) {
        // Name and size as well as mtime: a same-second rewrite of the same
        // file is common when saving, and mtime alone would miss it.
        sig = sig * 31 + f.name.hashCode()
        sig = sig * 31 + f.lastModified()
        sig = sig * 31 + f.length()
    }
    // The record's own top-level files (data.json and friends).
    (dir.listFiles() ?: emptyArray()).sortedBy { it.name }.forEach { if (it.isFile) mix(it) }
    // Every journal — where a quick push lands.
    (File(dir, "journal").listFiles() ?: emptyArray()).sortedBy { it.name }
        .forEach { if (it.isFile) mix(it) }
    // Each room's own files, one level in — AND its journal, which is where
    // an in-room capture actually lands (nested rooms two deep as well).
    fun mixRoom(room: File, depth: Int) {
        if (!room.isDirectory || depth > MirrorSync.ROOM_DEPTH) return
        sig = sig * 31 + room.name.hashCode()
        (room.listFiles() ?: emptyArray()).sortedBy { it.name }.forEach { if (it.isFile) mix(it) }
        (File(room, "journal").listFiles() ?: emptyArray()).sortedBy { it.name }
            .forEach { if (it.isFile) mix(it) }
        (File(room, "rooms").listFiles() ?: emptyArray()).sortedBy { it.name }
            .forEach { mixRoom(it, depth + 1) }
    }
    (File(dir, "rooms").listFiles() ?: emptyArray()).sortedBy { it.name }.forEach { mixRoom(it, 0) }
    // The filing cabinets (FILING_CABINET_SPEC.md §12): a note edit lands
    // in the journal, which the walk above already sees, but an imported
    // vault's own files land deep in cabinets/ — a bounded local walk of
    // those folders (top level and each room's) is a few stats more.
    fun walkCabinets(d: File, depth: Int) {
        if (depth > 12) return
        (d.listFiles() ?: return).sortedBy { it.name }.forEach { f ->
            if (f.isDirectory) { sig = sig * 31 + f.name.hashCode(); walkCabinets(f, depth + 1) } else mix(f)
        }
    }
    return sig
}

/**
 * The filing cabinets' own files, SEPARATELY and SELDOM. A note edit lands
 * in the journal, which [watchSignature] already sees; what only this walk
 * sees is an imported vault's own files deep in cabinets/. That walk is a
 * stat of every file in every cabinet — thousands, for a big vault — and
 * it ran every 20 seconds, which is exactly the "huge cabinet bogs down the
 * experience" cost (Jim). Its own signature, checked every few minutes.
 */
private fun cabinetSignature(dir: File): Long {
    var sig = 0L
    fun walkCabinets(d: File, depth: Int) {
        if (depth > 12) return
        (d.listFiles() ?: return).sortedBy { it.name }.forEach { f ->
            sig = sig * 31 + f.name.hashCode()
            if (f.isDirectory) walkCabinets(f, depth + 1)
            else { sig = sig * 31 + f.lastModified(); sig = sig * 31 + f.length() }
        }
    }
    // home/ beside cabinets/: the notes filed at home (RecordPaths, 2026-11-20)
    walkCabinets(File(dir, "cabinets"), 0)
    walkCabinets(File(dir, "home"), 0)
    (File(dir, "rooms").listFiles() ?: emptyArray()).forEach { room ->
        if (room.isDirectory) { walkCabinets(File(room, "cabinets"), 0); walkCabinets(File(room, "home"), 0) }
    }
    return sig
}

/** Its window as one tab another family app can take, and their tabs in it (docs/SHARED_TABS.md §14). Closed there = closed here: to the tray. */
private val pageTabs = com.eumeter.look.desk.OnePageTabs("eusync", closedThere = { closedThere() }, cameHome = { Front.come(Forward.TAB_HOME) })
@Volatile private var closedThere: () -> Unit = {}
/** Another app wants eusync's page: no waiting for the tray then. */
@Volatile private var pageAsked = false
/** Open once eusync can draw: its first composition is through the tray. */
private val drawing = java.util.concurrent.CountDownLatch(1)

private fun runApp(args: Array<String>) = application {
    remember { pageTabs.started(args) }
    // X11 WM_CLASS: pin to "eusync" so the dock matches the desktop entry —
    // same reflection fix as eumeter desktop, and for the same reason it
    // MUST run inside application{} (early AWT init freezes display-scale
    // detection — the tiny-text incident).
    remember {
        runCatching {
            val toolkit = java.awt.Toolkit.getDefaultToolkit()
            val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
            field.isAccessible = true
            field.set(toolkit, "eusync")
        }
    }
    val manager = remember { SyncManager() }
    // --hidden: autostarted at login — live in the tray, no window flash.
    var windowVisible by remember { mutableStateOf("--hidden" !in args) }
    val showRequest by Front.asked.collectAsState()
    LaunchedEffect(showRequest) {
        // (whoever asked, a second start by its own older way too: a page standing behind another tab elsewhere comes home)
        if (showRequest > 0) { windowVisible = true; pageTabs.needed() }
    }
    // eumeter's sync button, arriving over the instance socket. It carries
    // WITHOUT showing the window — the press happened in eumeter, and
    // stealing focus to prove it would be the opposite of a convenience.
    // ONE ROOM, from eumeter's room banner. Only that room is carried —
    // the record and the other rooms are not touched by this press.
    val roomSyncRequest by roomSyncRequests.collectAsState()
    LaunchedEffect(roomSyncRequest) {
        if (roomSyncRequest.first <= 0L) return@LaunchedEffect
        val name = roomSyncRequest.second
        val rooms = DeskPrefs.rooms().filter { it.kind != "main" }
        val room = rooms.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: rooms.firstOrNull {
                it.name.substringAfterLast('/').equals(name.substringAfterLast('/'), ignoreCase = true)
            }
        if (room == null) {
            manager.status.value = "no room called \u201C$name\u201D is carried here"
            return@LaunchedEffect
        }
        manager.carry("quick sync \u201C${room.name}\u201D\u2026") {
            Outcome(manager.syncSharedRoom(room, thorough = false))
        }
    }
    // THE RECORD ALONE, from eumeter's home arrow.
    val recordSyncRequest by recordSyncRequests.collectAsState()
    LaunchedEffect(recordSyncRequest) {
        if (recordSyncRequest.first <= 0L) return@LaunchedEffect
        val main = DeskPrefs.rooms().firstOrNull { it.kind == "main" && it.localDir.isNotBlank() }
        if (main == null) { manager.status.value = "your record isn't carried yet"; return@LaunchedEffect }
        val quick = recordSyncRequest.second
        manager.carry(if (quick) "quick sync of your record\u2026" else "full check of your record\u2026") {
            manager.syncRecord(main, thorough = !quick, quick = quick)
        }
    }
    // ONLY A LOOK, asked by eumeter every half minute while a session runs there: one small request, and a quick sync of
    // the record only if another device has written. Nothing shows until then. Not while paused or a run is going.
    LaunchedEffect(Unit) {
        recordLookRequests.collect { n ->
            if (n <= 0L || DeskPrefs.paused || carryingNow) return@collect
            if (withContext(Dispatchers.IO) { manager.recordMoved() }) recordSyncRequests.update { (k, _) -> k + 1 to true }
        }
    }
    // EUSAFE'S VAULT, and WHAT EUSAFE SHARES THROUGH ROOMS (its Travel), asked for by eusafe itself: seconds, and
    // nothing else is carried (SyncManager.serveEusafe).
    LaunchedEffect(manager) { manager.serveEusafe() }
    // ONE COLLECTOR, CONFLATED — never a restart. This used to be a
    // LaunchedEffect keyed on the request: every new ask cancelled the
    // coroutine owning the run in flight (see carry) and started another
    // behind it, so N asks during one run meant N more runs. eumeter asks
    // on every note open and close, and looking at things must cost
    // nothing (Jim). Collecting the StateFlow instead: while a run is in
    // progress, asks that arrive simply replace the pending value, and
    // when the run ends the latest one runs ONCE. A full check asked for
    // in between is remembered (fullWanted) rather than conflated away.
    // The follow-up pulls after a quick ask live in their own job so a new
    // ask cancels them without touching a run.
    LaunchedEffect(Unit) {
        var linger: kotlinx.coroutines.Job? = null
        syncRequests.collect { (n, quick) ->
            if (n <= 0L) return@collect
            linger?.cancel()
            val thorough = fullWanted.getAndSet(false) || !quick
            // SAY WHICH KIND. A bare "syncing…" reads the same for a
            // two-second journal exchange and a full walk (Jim).
            manager.carry(if (thorough) "full check…" else "quick sync…") {
                manager.syncAll(
                    thorough = thorough,
                    // true = the quick pass: journals both ways, no walk.
                    quick = !thorough,
                )
            }
            // LINGER after a hand-asked quick sync. The phone's push is not
            // instant: its eusync is WorkManager work, scheduled seconds
            // (on a bad day, tens of seconds) after eumeter asks. Two quiet
            // follow-up pulls — journals only — catch what arrives in the
            // next minute or two. A new ask cancels them, never a run.
            if (!thorough) {
                linger = launch {
                    for (wait in listOf(30_000L, 90_000L)) {
                        delay(wait)
                        manager.carry("quick sync (follow-up)…") { manager.syncAll(quick = true) }
                    }
                }
            }
        }
    }
    val status by manager.status.collectAsState()
    val kind by manager.kind.collectAsState()
    // While carrying, the trail dots fill one by one — monochrome, motion
    // says "working" instead of colour.
    // FOUR frames now (Jim): the trail builds FAR → NEAR — the way a
    // loading trail reads — and the plane itself lands as the fourth and
    // final beat. The old cycle kept the plane permanently visible and grew
    // the trail outward from it, which read backwards.
    var syncFrame by remember { mutableStateOf(1) }
    LaunchedEffect(kind) {
        if (kind == TrayKind.SYNCING) {
            while (true) {
                delay(350)
                syncFrame = syncFrame % 4 + 1
            }
        } else {
            // BACK TO THE START WHEN THE CARRY ENDS. syncFrame used to keep
            // whatever value the cancellation happened to catch — three times
            // in four a trail frame with no plane in it — and the icon lane
            // is keyed on (kind, syncFrame), so that stale frame could still
            // win the race into the lane AFTER the state had gone idle. The
            // icon then sat on dots while the tooltip said "record carried"
            // (Jim, repeatedly). Resetting means the only thing a stale
            // tick can re-send is frame 1 of an animation that is not
            // running, and the guard below repairs even that.
            syncFrame = 1
        }
    }

    // The desktop seam (Jim: eumeter writes, eusync carries — seamlessly):
    // watch each carried folder's record for changes and sync shortly after
    // eumeter saves, instead of waiting for the big timer. A cheap mtime
    // poll — a handful of stat calls — debounced one minute.
    LaunchedEffect(Unit) {
        val lastSeen = mutableMapOf<String, Long>()
        var pendingSince = 0L
        var tick = 0
        while (true) {
            delay(20_000L)
            tick++
            if (DeskPrefs.paused) continue
            var changed = false
            // The cabinet walk only every 15th tick (five minutes).
            val withCabinets = tick % 15 == 0
            for (room in DeskPrefs.rooms()) {
                if (room.localDir.isBlank()) continue
                val sig = watchSignature(File(room.localDir))
                val prev = lastSeen.put(room.key, sig)
                if (prev != null && prev != sig) changed = true
                if (withCabinets) {
                    val cab = cabinetSignature(File(room.localDir))
                    val prevCab = lastSeen.put(room.key + ":cabinets", cab)
                    if (prevCab != null && prevCab != cab) changed = true
                }
            }
            if (changed && pendingSince == 0L) pendingSince = System.currentTimeMillis()
            if (pendingSince != 0L && System.currentTimeMillis() - pendingSince > 60_000L) {
                pendingSince = 0L
                // eumeter wrote (a journal append) — the quick pass is
                // exactly what this moment needs.
                manager.carry("carrying changes…") { manager.syncAll(quick = true) }
            }
        }
    }

    // Background heartbeat — desktop has no Doze wars: a plain timer.
    // QUICK by default (journals both ways, no walk): the push already
    // carries live edits, so this is the safety tick that also picks up
    // anything another device wrote. A FULL walk runs only when
    // WalkSchedule actually says one is due — so a heavy recursive
    // reconciliation happens about daily (night-gated), never every tick
    // (Jim: 10-minute full checks were far heavier than needed).
    LaunchedEffect(Unit) {
        while (true) {
            delay(DeskPrefs.syncIntervalMin.coerceAtLeast(1) * 60_000L)
            if (DeskPrefs.paused) continue
            val walkDue = DeskPrefs.rooms().any {
                it.localDir.isNotBlank() &&
                    com.eumeter.eusync.core.WalkSchedule.due(DeskPrefs.lastFullWalkAt(it.key))
            }
            manager.carry(if (walkDue) "full check…" else "quick sync…") {
                manager.syncAll(quick = !walkDue, unattended = true)
            }
        }
    }

    // BACK ONLINE = A QUICK SYNC NOW (Jim, 2026-09-24: "make sure eusync
    // goes right to a quick sync when internet reconnects after time away,
    // doesn't just give up"). The heartbeat above would get there within
    // one interval, but after hours away "within 15 minutes" reads as
    // "gave up". Two cheap signals, checked every 20 s:
    //  · the last run FAILED and the internet was seen unreachable since —
    //    the moment a probe connects again, one quick sync;
    //  · the wall clock jumped (the laptop slept) — one quick sync on
    //    wake, the way opening the app is one.
    // The probe is a bare TCP connect to Google's API host (3 s timeout),
    // only while the tray shows an error, so a healthy tray costs nothing.
    LaunchedEffect(Unit) {
        var sawOffline = false
        var lastWall = System.currentTimeMillis()
        while (true) {
            delay(20_000L)
            val now = System.currentTimeMillis()
            val slept = now - lastWall > 120_000L
            lastWall = now
            if (DeskPrefs.paused) continue
            if (slept) { askSync(quick = true); continue }
            val kindNow = manager.kind.value
            if (kindNow != TrayKind.ERROR && kindNow != TrayKind.OFFLINE) { sawOffline = false; continue }
            // An OFFLINE tray already knows it was offline — the next
            // probe that connects is the reconnect.
            if (kindNow == TrayKind.OFFLINE) sawOffline = true
            val reachable = withContext(Dispatchers.IO) { internetReachable() }
            if (!reachable) sawOffline = true
            else if (sawOffline) { sawOffline = false; askSync(quick = true) }
        }
    }

    // STARTING UP IS AN "on-open" (the phone's own rule: opening the app
    // means other devices' recent work is wanted NOW). The heartbeat above
    // sleeps a full interval before its first tick, and the mtime watcher
    // only reacts to LOCAL writes — so a freshly booted laptop never pulled
    // what the phone had recorded until someone pressed Quick sync (Jim:
    // "several minutes and I don't see what I recorded on mobile"). One
    // quick pass shortly after launch brings the folder current; routed
    // through syncRequests so it shares the one-run-at-a-time path with
    // every other ask and never races a press.
    LaunchedEffect(Unit) {
        delay(5_000L)
        askSync(quick = true)
    }

    fun trayIconName() = trayPicture(kind, syncFrame)
    // TWO SPEEDS, because the two intentions are different — the phone's
    // own pair, same names, same meanings: "Quick sync" for "I just wrote
    // something, get it across", "Full check" for "is everything really in
    // step?". The tray menu is a submenu with room in it, so offering both
    // costs no clutter and saves opening the window to choose.
    //
    // Both routed through syncRequests rather than starting their own
    // thread, so a tray press and eumeter's own request share ONE path: one
    // run at a time, the spinner animates, and the status line updates the
    // same way whichever asked. The bare Thread this used to start raced
    // that path — two syncs could walk the same folder at once.
    //
    // The flag is inverted at the far end (thorough = !second), so `true`
    // here is the quick pass and `false` the thorough one.
    val doQuickSync = {
        askSync(quick = true)
        Unit
    }
    val doFullCheck = {
        askSync(quick = false)
        Unit
    }
    var noTrayAtAll by remember { mutableStateOf(false) }
    // the window closed by the person before eusync knew whether this desktop has a tray: with none, that close quits
    // (docs/FAMILY_UI.md §22, rule 3), where it used to bring the window back
    var closedBeforeTray by remember { mutableStateOf(false) }
    // made where it was left, so its first frame is there (eu-desk WindowMemory.opening)
    val windowState = run { val o = remember { com.eumeter.desk.WindowMemory.opening("eusync", 560, 720, decorated = true) }; rememberWindowState(placement = if (o.maximized) androidx.compose.ui.window.WindowPlacement.Maximized else androidx.compose.ui.window.WindowPlacement.Floating, position = if (o.x != null && o.y != null) androidx.compose.ui.window.WindowPosition((o.x ?: 0).dp2p(), (o.y ?: 0).dp2p()) else androidx.compose.ui.window.WindowPosition.PlatformDefault, size = androidx.compose.ui.unit.DpSize(o.width.dp2p(), o.height.dp2p())) }
    // IN THE DESKTOP'S TRAY (DeskTray.kt: the family's own tray icon). A desktop with no
    // tray at all gets Java's plain icon, and where even that cannot stand, the window:
    // at login only after a good while, because the desktop's tray may come after eusync.
    var plainTray by remember { mutableStateOf(false) }
    // the family's icon is in the tray right now (DeskTray says so each time it changes)
    var trayUp by remember { mutableStateOf(false) }
    val nearbyOn = com.eumeter.eusync.desktop.nearby.Nearby.desk.version.collectAsState().value.let { com.eumeter.eusync.desktop.nearby.Nearby.desk.home.on }
    val toggleWindow = { if (pageTabs.away) { windowVisible = true; pageTabs.needed() } else windowVisible = !windowVisible }
    val sendClipboard = { com.eumeter.eusync.desktop.nearby.NearbyActions.sendClipboard(); Unit }
    val sendFiles = { com.eumeter.eusync.desktop.nearby.NearbyActions.chooseAndSendFiles(); Unit }
    DeskTray(
        // The picture, the tooltip and the menu's first line as ONE value, from one reading of the state (DeskTray.kt, TrayFace).
        face = { trayFace(kind, status, syncFrame, nearbyOn) },
        patience = if ("--hidden" in args) 90_000L else 5_000L,
        onQuickSync = doQuickSync,
        onFullCheck = doFullCheck,
        onToggleWindow = toggleWindow,
        onQuit = { pageTabs.quit { exitApplication() } },
        onSendClipboard = sendClipboard,
        onSendFile = sendFiles,
        onNoTray = { none -> plainTray = none; trayUp = !none; if (!none) { noTrayAtAll = false; closedBeforeTray = false } },
    )
    // asked on the family socket (euinstaller, for an update that waits): what shows of it, and its own Quit (eu-desk FamilyQuit)
    remember {
        com.eumeter.desk.FamilyQuit.seen = { com.eumeter.desk.FamilyQuit.Seen(window = windowVisible && !pageTabs.aside || pageTabs.away, tray = trayUp || (plainTray && !noTrayAtAll)) }
        com.eumeter.desk.FamilyQuit.way = { javax.swing.SwingUtilities.invokeLater { pageTabs.quit { exitApplication() } } }; 0
    }
    if (plainTray) {
        // Guarded end to end (PlainTray.kt): an icon that cannot be drawn never ends eusync.
        PlainTray(
            iconResource = trayIconName(),
            tooltip = "eusync: ${trayStatusText(kind, status)}",
            statusLine = trayStatusText(kind, status),
            windowVisible = windowVisible,
            onQuickSync = doQuickSync,
            onFullCheck = doFullCheck,
            onToggleWindow = toggleWindow,
            onQuit = { pageTabs.quit { exitApplication() } },
            nearby = nearbyOn,
            onSendClipboard = sendClipboard,
            onSendFile = sendFiles,
            onNoTray = {
                noTrayAtAll = true
                if (closedBeforeTray && !windowVisible) pageTabs.quit { exitApplication() } else Front.come(Forward.NO_ICON)
            },
        )
    }

    remember { drawing.countDown() }
    // eusync's tray icon is what says it is running. Where no icon can show at all (not the family's, not Java's plain
    // one), closing the window QUITS eusync, and the window says so (Jim, 2026-12-23; until then it was minimised).
    val closeWindow: () -> Unit = {
        when (closeDoes(noTrayAtAll)) {
            WindowClose.QUIT -> pageTabs.quit { exitApplication() }
            WindowClose.TO_TRAY -> { closedBeforeTray = !trayUp; pageTabs.windowClosing { windowVisible = false } }
        }
    }
    closedThere = { javax.swing.SwingUtilities.invokeLater { closeWindow() } }
    val page: @Composable () -> Unit = {
        // The family's theme (docs/FAMILY_UI.md), shared from ui-core.
        EuFamily(dark = true) {
            // NO SNAP ON CLICK. A clickable row takes the focus, and the
            // scrollable then "brings it into view" — the list jumped the
            // moment a selection drag began (Jim). The rows are all on
            // screen when they are clicked; nothing needs bringing.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoAutoScroll,
            ) {
                Surface(Modifier.fillMaxSize().euMouseBack { eusyncBack.back() }, color = MaterialTheme.colorScheme.background) {
                    // "Clock hidden · Show the clock" while eumeter hides it (eu-look EuClockNote)
                    com.eumeter.look.EuClockNote({ com.eumeter.desk.DeskClock.showAgain() }) {
                        Column(Modifier.fillMaxSize()) {
                            // no tray icon can show here: said in the window for as long as it is so (quiet, copyable)
                            if (noTrayAtAll) androidx.compose.foundation.text.selection.SelectionContainer {
                                androidx.compose.material3.Text(NO_TRAY_WORDS, Modifier.fillMaxWidth().padding(horizontal = androidx.compose.ui.unit.Dp(16f), vertical = androidx.compose.ui.unit.Dp(8f)),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box(Modifier.weight(1f)) { EusyncWindow(manager) }
                        }
                    }
                }
            }
        }
    }
    com.eumeter.look.desk.OnePageLent(pageTabs, painterResource("eusync-tile.png"), onKey = { eusyncBack.key(it) }) { page() }
    Window(
        // close = to the tray, where its icon says it is running; with no tray icon at all, close quits (closeDoes)
        onCloseRequest = { closeWindow() },
        visible = windowVisible && !pageTabs.aside,
        state = windowState,
        title = "eusync",
        // the mark on the family's rounded dark tile, as every family app's window and launcher icon (2026-11-23)
        icon = painterResource("eusync-tile.png"),
        onPreviewKeyEvent = { eusyncBack.key(it) },
    ) {
        // the window reopens as it was left: size, place, maximised (eu-desk WindowMemory)
        androidx.compose.runtime.DisposableEffect(window) { val m = com.eumeter.desk.WindowMemory.follow(window, "eusync"); onDispose { m.close() } }
        // Raise on EVERY request, including the one that just made the
        // window visible again.
        //
        // This effect lives inside Window {}, so it does not exist while
        // the app sits hidden in the tray. Opening eusync from eumeter then
        // set windowVisible = true — composing this block for the first
        // time — and a first composition is not a CHANGE of showRequest, so
        // toFront() never ran: the window came back underneath eumeter and
        // the button looked dead. Keying on the composition itself and
        // re-raising whenever showRequest moves covers both paths.
        LaunchedEffect(Unit) {
            com.eumeter.desk.SelfWindow.front(window)
        }
        LaunchedEffect(showRequest) {
            if (showRequest > 0) {
                com.eumeter.desk.SelfWindow.front(window)
            }
        }
        com.eumeter.look.desk.OnePageStrip(pageTabs, window, close = { closeWindow() }) { page() }
    }
}

/** Back on the computer, the family's own: Escape, Alt+Left, the mouse's back button. */
private val eusyncBack = com.eumeter.look.desk.DeskBack()

@Composable
private fun EusyncWindow(manager: SyncManager) {
    val scope = rememberCoroutineScope()
    val rooms by manager.rooms.collectAsState()
    val status by manager.status.collectAsState()
    val error by manager.error.collectAsState()
    var showJoin by remember { mutableStateOf(false) }
    var showHost by remember { mutableStateOf(false) }
    /** The room eumeter asked us to share — lands on its confirm step. */
    var hostPick by remember { mutableStateOf<String?>(null) }
    var showServerForm by remember { mutableStateOf(false) }
    var davPrefillName by remember { mutableStateOf("") }
    var davYourName by remember { mutableStateOf("") }
    var nameFor by remember { mutableStateOf<DeskPrefs.Room?>(null) }
    var inviteFor by remember { mutableStateOf<DeskPrefs.Room?>(null) }
    val shareAsked by shareRequests.collectAsState()
    LaunchedEffect(shareAsked) {
        val name = shareAsked ?: return@LaunchedEffect
        shareRequests.value = null
        fun same(a: String, b: String) = a.equals(b, true) ||
            a.substringAfterLast('/').equals(b.substringAfterLast('/'), true)
        val already = DeskPrefs.rooms().firstOrNull { it.kind != "main" && same(it.name, name) }
        if (already != null) inviteFor = already
        else { hostPick = name; showHost = true }
    }
    var skippedWelcome by remember { mutableStateOf(false) }
    var newHomePath by remember { mutableStateOf<String?>(null) }
    var recordWizard by remember { mutableStateOf(0) } // 0 off · 1 local · 2 dest
    var wizardLocalDir by remember { mutableStateOf("") }
    var showConnectDrive by remember { mutableStateOf(false) }
    var showDavForm by remember { mutableStateOf(false) }

    // Through the one door like every run. A block that hands back a note
    // (or an Outcome) has it shown; anything else rests as "idle".
    fun job(label: String, block: suspend () -> Any?) {
        manager.error.value = null
        scope.launch {
            manager.carry(label) {
                when (val result = block()) {
                    is Outcome -> result
                    is String -> Outcome(result)
                    else -> Outcome("idle")
                }
            }
            manager.refresh()
        }
    }

    /** The room an invite says it is, asked about before anything is joined; its question handed back is the yes. */
    var sameRoom by remember { mutableStateOf<Triple<InviteCodec.Payload, String, com.eumeter.eusync.core.SameRoomQuestion>?>(null) }
    fun joinNow(payload: InviteCodec.Payload, yourName: String, agreed: String?) = job("joining…") {
        try { manager.join(payload, yourName, agreed) } catch (q: com.eumeter.eusync.core.SameRoomQuestion) { sameRoom = Triple(payload, yourName, q); Outcome("nothing was joined yet: eusync asks first") }
    }
    sameRoom?.let { (payload, yourName, q) ->
        // the keyboard starts on the way that joins nothing
        androidx.compose.runtime.CompositionLocalProvider(com.eumeter.look.LocalEuAskFirst provides false) { com.eumeter.look.EuConfirm(
            title = "Is this “${q.room}”?", text = q.message, confirm = "Same room, join", dismiss = "Keep them apart",
            onConfirm = { sameRoom = null; joinNow(payload, yourName, q.message) }, onDismiss = { sameRoom = null },
        ) }
    }

    fun driveReady(): Boolean =
        !DeskPrefs.driveClientId.isNullOrBlank() &&
            !DeskPrefs.driveClientSecret.isNullOrBlank() &&
            !DeskPrefs.driveRefreshToken.isNullOrBlank()

    fun finishRecordSetup(recipe: String, endpoint: org.json.JSONObject) {
        recordWizard = 0
        job("setting up record sync…") {
            manager.setupMainSync(wizardLocalDir, recipe, endpoint)
            manager.syncRoom(DeskPrefs.rooms().first { it.kind == "main" })
        }
    }

    /** Zero-thought Drive setup under drive.file: the app only ever sees the
     *  one "eumeter" folder it created itself — find it (phone-created counts:
     *  same app, same account) or make it at the Drive root. The steps are
     *  separate from the job wrapper so the connect flow can run them INSIDE
     *  its own job, after the OAuth consent actually finishes — jobs don't
     *  nest (they share one status line and tray state). */
    fun setupDriveRecordSteps() {
        val rest = manager.driveRest()
        val folderId = rest.findFoldersByName("eumeter").firstOrNull()?.id
            ?: rest.createFolder("root", "eumeter")
        manager.setupMainSync(
            wizardLocalDir, "gdrive",
            org.json.JSONObject().put("folderId", folderId),
        )
        manager.syncRoom(DeskPrefs.rooms().first { it.kind == "main" })
    }

    fun setupDriveRecord() {
        recordWizard = 0
        job("setting up your Drive folder…") { setupDriveRecordSteps() }
    }

    // ── First run: ONE question, big choices, nothing else ───────────────
    if (rooms.isEmpty() && !skippedWelcome) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(36.dp2p()),
            verticalArrangement = Arrangement.spacedBy(14.dp2p()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(20.dp2p()))
            Image(painterResource("eusync-icon.png"), null, Modifier.size(64.dp2p()))
            Text("eusync", style = MaterialTheme.typography.headlineMedium,
                color = Eu.OnSurfaceWarm)
            Text(
                "all of eumeter's backup and sync: your record across devices, " +
                    "shared rooms across people. eumeter itself never touches " +
                    "the internet; eusync is the only thing that does.",
                style = MaterialTheme.typography.bodyMedium, color = Eu.OnSurfaceMuted,
            )
            StatusLine(status, error)
            Spacer(Modifier.height(8.dp2p()))
            Text("First: connect your eumeter.", style = MaterialTheme.typography.titleMedium)
            // ONE CARD, NOT TWO: "I already use eumeter on this computer" and
            // "My record is on another device or in the cloud" opened the very
            // same wizard (walkthrough 2026-11-21) — two doors to one room read
            // as a choice that mattered. The carrier is picked next either way;
            // a record already there flows down, one here goes up.
            ChoiceCard(
                title = "I already use eumeter, here or on another device",
                sub = "eusync finds eumeter's home on this computer, then you pick " +
                    "where your record is carried: Drive or your own server. A " +
                    "record already there flows down onto this computer, one here " +
                    "goes up, and from then on both ways.",
                onClick = {
                    wizardLocalDir = DeskPrefs.ensureEumeterHome()
                    recordWizard = 2
                },
            )
            ChoiceCard(
                title = "I'm brand new to eumeter",
                sub = "Start from scratch: your eumeter home is created and the app " +
                    "opens into it. Syncing and shared rooms come whenever you're " +
                    "ready.",
                onClick = { newHomePath = DeskPrefs.ensureEumeterHome() },
            )
            Spacer(Modifier.height(4.dp2p()))
            Text(
                "Shared rooms (joining, sharing) live on the next screen, once " +
                    "you're set up.",
                style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
            )
            // No join-only side door (Jim): rooms are always in a house,
            // and the house is eumeter — set up first, rooms follow.
            // NEARBY NEEDS NOTHING ELSE: no record, no account — a quiet fold, never a step
            var nearbyOpen by remember { mutableStateOf(com.eumeter.eusync.desktop.nearby.Nearby.desk.home.on) }
            com.eumeter.eusync.desktop.nearby.NearbyPairingCard()
            TextButton(onClick = { nearbyOpen = !nearbyOpen }) { FoldLabel("Nearby: this computer and your phone", nearbyOpen) }
            if (nearbyOpen) com.eumeter.eusync.desktop.nearby.NearbySection()
        }
    } else {
        MainView(
            manager = manager, rooms = rooms, status = status, error = error,
            job = ::job,
            onSetupRecord = {
                wizardLocalDir = DeskPrefs.ensureEumeterHome()
                recordWizard = 2
            },
            onChangeCarrier = { main ->
                wizardLocalDir = main.localDir
                recordWizard = 2
            },
            onSetYourName = { nameFor = it },
            onJoin = { showJoin = true },
            onHost = { showHost = true },
            onInvite = { inviteFor = it },
        )
    }

    newHomePath?.let { path ->
        AlertDialog(
            onDismissRequest = { newHomePath = null },
            title = { Text("Ready to start") },
            text = {
                Text(
                    "Your eumeter home is ready at $path, and the eumeter app is " +
                        "pointed at it. Open it and start recording. Come back here " +
                        "whenever you want syncing or shared rooms.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    newHomePath = null
                    skippedWelcome = true
                    runCatching { ProcessBuilder("/opt/eumeter/bin/eumeter").start() }
                }) { EuLabel("Open eumeter") }
            },
            dismissButton = {
                TextButton(onClick = { newHomePath = null; skippedWelcome = true }) { EuLabel("Done") }
            },
        )
    }

    // ── Record wizard: the local home is resolved/created automatically —
    // the only question left is where it syncs.
    if (recordWizard == 2) {
        AlertDialog(
            onDismissRequest = { recordWizard = 0 },
            title = { Text("Where does your eumeter sync?") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp2p())
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp2p()),
                ) {
                    Text(
                        "Already carrying on another device? Pick the same place " +
                            "(its eusync \u201CYour record\u201D card names it) and your " +
                            "record meets itself here. First device? Either works.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FilledTonalButton(
                        onClick = {
                            if (driveReady()) setupDriveRecord() else showConnectDrive = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { EuLabel("Google Drive") }
                    // Say what actually happens next, because the honest
                    // answer is "nothing you have to do": no folder to pick,
                    // no link to paste — eusync finds the "eumeter" folder
                    // your phone already made, or makes it.
                    Text(
                        if (DeskPrefs.driveClientReady()) {
                            "Sign in and you're done: eusync finds the " +
                                "\u201Ceumeter\u201D folder your phone already made " +
                                "(or makes it) and starts carrying your record. " +
                                "It can never see anything else in your Drive."
                        } else {
                            "Unavailable in this build: it was packaged without " +
                                "a Google sign-in key. Your own server works, and " +
                                "needs no account."
                        },
                        style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                    )
                    FilledTonalButton(
                        onClick = { showDavForm = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { EuLabel("My own server (WebDAV)") }
                    var notSure by remember { mutableStateOf(false) }
                    TextButton(onClick = { notSure = !notSure }) {
                        EuLabel("Not sure?", color = Eu.OnSurfaceMuted)
                    }
                    if (notSure) {
                        Text(
                            "On your phone, open eusync: its \u201CYour record\u201D card " +
                                "says drive or server. Match it here and the two devices " +
                                "meet in the same place. Starting completely fresh? " +
                                "Either choice works: your phone can join later.",
                            style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { recordWizard = 0 }) { EuLabel("Cancel") }
            },
        )
    }
    if (showConnectDrive) {
        ConnectDriveDialog(
            job = ::job,
            onDismiss = { showConnectDrive = false },
            // Runs inside the connect job, AFTER consent stored the refresh
            // token — calling setupDriveRecord() here instead once raced the
            // still-pending browser consent and failed with "Connect Google
            // Drive first" every time.
            onConnected = { recordWizard = 0; setupDriveRecordSteps() },
        )
    }
    if (showDavForm) {
        WebDavFormDialog(
            onDismiss = { showDavForm = false },
            onConfirm = { url, user, secret ->
                showDavForm = false
                val clean = url.trimEnd('/')
                // Create the folder if it doesn't exist yet (MKCOL tolerates
                // "already exists") — pointing at a fresh path just works.
                runCatching {
                    if (clean.substringAfter("://").contains('/')) {
                        val parent = clean.substringBeforeLast('/')
                        val name = java.net.URLDecoder.decode(
                            clean.substringAfterLast('/'), "UTF-8",
                        )
                        com.eumeter.eusync.core.WebDavClient(
                            parent,
                            user.takeIf { it.isNotBlank() },
                            secret.takeIf { it.isNotBlank() },
                        ).createDir(parent, name)
                    }
                }
                finishRecordSetup(
                    "webdav",
                    org.json.JSONObject().put("url", clean)
                        .put("user", user).put("secret", secret),
                )
            },
        )
    }

    if (showJoin) {
        JoinDialog(
            defaultYourName = DeskPrefs.defaultUserName ?: "",
            onDismiss = { showJoin = false },
            onJoin = { text, yourName ->
                showJoin = false
                val payload = InviteCodec.decode(text)
                if (payload == null) manager.error.value = "That doesn't look like an invite."
                else joinNow(payload, yourName, null)
            },
        )
    }
    if (showHost) {
        // The redesigned share flow (Jim): your rooms are ALREADY THERE —
        // tap one, get the invite. Server hosting stays as the quiet
        // secondary path for self-hosters.
        val candidates = remember {
            val shared = DeskPrefs.rooms().filter { it.kind != "main" }
                .map { it.name.lowercase() }.toSet()
            runCatching {
                // Rooms nest (rooms/A/rooms/B): list by PATH so a nested
                // room is identifiable and reads as contained.
                val out = mutableListOf<String>()
                fun walk(dir: java.io.File, prefix: String, depth: Int) {
                    if (depth > 8) return
                    (dir.listFiles() ?: emptyArray()).filter { it.isDirectory }
                        .sortedBy { it.name.lowercase() }
                        .forEach { d ->
                            val path = if (prefix.isEmpty()) d.name else "$prefix/${d.name}"
                            out += path
                            java.io.File(d, "rooms").takeIf { it.isDirectory }
                                ?.let { walk(it, path, depth + 1) }
                        }
                }
                walk(DeskPrefs.roomsDir(), "", 1)
                out.toList()
            }.getOrNull().orEmpty().filter { it.lowercase() !in shared }
        }
        var yourName by remember { mutableStateOf(DeskPrefs.defaultUserName ?: "") }
        // Handed a room by eumeter: land on its confirm step directly.
        var picked by remember {
            mutableStateOf(
                hostPick?.let { want ->
                    candidates.firstOrNull {
                        it.equals(want, true) ||
                            it.substringAfterLast('/').equals(want.substringAfterLast('/'), true)
                    }
                }.also { hostPick = null },
            )
        }
        var saveAsDefault by remember { mutableStateOf(true) }
        val hadDefault = remember { !DeskPrefs.defaultUserName.isNullOrBlank() }
        val leavesPersonal = remember(picked) {
            picked?.let { manager.roomIsInPersonalRecord(it) } ?: false
        }
        val recordOnDrive = DeskPrefs.rooms()
            .any { it.kind == "main" && it.recipe == "gdrive" }
        com.eumeter.look.EuFieldBox(
            onDismissRequest = { showHost = false },
            title = if (picked == null) "Share a room" else "Share \u201C${picked}\u201D?",
            content = { _ ->
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp2p())
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp2p()),
                ) {
                    if (picked == null) {
                        if (candidates.isEmpty()) {
                            Text(
                                "No unshared rooms in your eumeter folder yet. Make the " +
                                    "room in eumeter first: it appears here by itself.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Eu.OnSurfaceMuted,
                            )
                        } else {
                            Text("Which room?", style = MaterialTheme.typography.labelSmall)
                            candidates.forEach { rn ->
                                Surface(
                                    shape = EuShapes.Small,
                                    color = Eu.SurfaceElevated,
                                    modifier = Modifier.fillMaxWidth().clickable { picked = rn },
                                ) {
                                    Text(rn, style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(10.dp2p()))
                                }
                            }
                            Text(
                                "Nothing is shared until you confirm on the next step.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Eu.OnSurfaceMuted,
                            )
                        }
                        TextButton(onClick = {
                            showHost = false
                            davPrefillName = ""
                            davYourName = yourName.trim()
                            showServerForm = true
                        }) {
                            EuLabel("On a server instead (WebDAV)",
                                style = MaterialTheme.typography.labelSmall)
                        }
                        Text("A server needs no accounts for joiners.",
                            style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
                    } else {
                        if (leavesPersonal) {
                            Text(
                                "\u201C${picked}\u201D is currently kept in your personal " +
                                    "record as well. Sharing TAKES IT OUT of your personal " +
                                    "data: from then on this room's content lives only in " +
                                    "the room, visible to everyone you share it with. " +
                                    "Nothing already recorded is deleted, but it stops " +
                                    "being part of your private record, and undoing it " +
                                    "later does not put it back automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (picked!!.contains('/')) {
                            val parentPath = picked!!.substringBeforeLast('/')
                            val leaf = picked!!.substringAfterLast('/')
                            Text(
                                "\u201C$leaf\u201D is inside \u201C$parentPath\u201D. Anyone " +
                                    "already in \u201C$parentPath\u201D can reach it already: " +
                                    "that is what being inside means. This invite ADDS " +
                                    "people who get \u201C$leaf\u201D and nothing above it.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Eu.OnSurfaceMuted,
                            )
                        } else {
                            Text(
                                "This room's folder becomes reachable by whoever you give " +
                                    "the invite to. Your record and your other rooms stay " +
                                    "private: they are never part of it. Rooms inside this " +
                                    "one come with it, the way a shared folder works.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Eu.OnSurfaceMuted,
                            )
                        }
                        com.eumeter.look.EuOutlinedTextField(yourName, { yourName = it },
                            label = { EuLabel("Your name in this room") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text(
                            if (hadDefault) {
                                "Filled in from your default name. Change it here to go " +
                                    "by something else in this room only."
                            } else {
                                "Pseudonym here, full name there: each room keeps its " +
                                    "own name for you."
                            },
                            style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                        )
                        if (!hadDefault && yourName.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                com.eumeter.look.EuSwitch(
                                    checked = saveAsDefault,
                                    onCheckedChange = { saveAsDefault = it },
                                )
                                Spacer(Modifier.width(8.dp2p()))
                                Text(
                                    "Use \u201C${yourName.trim()}\u201D as my default name",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                        if (!recordOnDrive) {
                            Text(
                                "Your record isn't carried on Drive, so rooms are shared " +
                                    "as their own server folders.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Eu.OnSurfaceMuted,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                picked?.let { rn ->
                    TextButton(onClick = {
                        showHost = false
                        if (!hadDefault && saveAsDefault && yourName.isNotBlank()) {
                            DeskPrefs.setIdentity(
                                yourName.trim(), DeskPrefs.userDeviceName ?: "",
                            )
                        }
                        if (recordOnDrive) {
                            job("sharing $rn…") {
                                inviteFor = manager.shareInPlace(rn, yourName.trim())
                            }
                        } else {
                            davPrefillName = rn
                            davYourName = yourName.trim()
                            showServerForm = true
                        }
                    }) {
                        EuLabel(
                            if (leavesPersonal) "Share: take it out of personal"
                            else "Share this room",
                            color = if (leavesPersonal) MaterialTheme.colorScheme.error
                            else Eu.AmberGlow,
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (picked != null) picked = null else showHost = false
                }) { EuLabel(if (picked != null) "Back" else "Cancel") }
            },
        )
    }
    if (showServerForm) {
        HostDialog(
            initialName = davPrefillName,
            onDismiss = { showServerForm = false },
            onConfirm = { n, u, us, sec ->
                showServerForm = false
                job("setting up…") { manager.hostWebDav(n, u, us, sec, davYourName) }
            },
        )
    }
    nameFor?.let { room ->
        var draft by remember(room.key) {
            mutableStateOf(room.displayName.ifBlank { DeskPrefs.defaultUserName ?: "" })
        }
        com.eumeter.look.EuFieldBox(
            onDismissRequest = { nameFor = null },
            title = "You in “${room.name}”",
            content = { _ ->
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp2p())
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp2p()),
                ) {
                    com.eumeter.look.EuOutlinedTextField(draft, { draft = it },
                        label = { EuLabel("Your name here") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Stamped on what you record in THIS room only: every " +
                            "room keeps its own name for you.",
                        style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    DeskPrefs.putRoom(
                        room.copy(
                            displayName = draft.trim(),
                            displayNameAt = System.currentTimeMillis(),
                        ),
                    )
                    manager.refresh()
                    nameFor = null
                }) { EuLabel("Save") }
            },
            dismissButton = { TextButton(onClick = { nameFor = null }) { Text("Cancel") } },
        )
    }
    inviteFor?.let { room ->
        val code = if (room.recipe == "webdav") {
            InviteCodec.encodeWebDav(
                room.name, room.endpoint.optString("url"),
                room.endpoint.optString("user"), room.endpoint.optString("secret"),
            )
        } else InviteCodec.encodeDrive(room.name, room.endpoint.optString("folderId"))
        com.eumeter.look.EuFieldBox(
            onDismissRequest = { inviteFor = null },
            title = "Invite: ${room.name}",
            content = { _ ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp2p())) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Image(qrImage(code, 480), "Invite QR", Modifier.size(220.dp2p()))
                    }
                    Text(
                        if (room.recipe == "webdav") {
                            "This invite doesn't expire and it CARRIES access: treat " +
                                "it like a key, not a link. Send it privately, and " +
                                "change the server password/token to revoke every one " +
                                "you've handed out."
                        } else {
                            "This invite doesn't expire, but it opens nothing by " +
                                "itself: it only names the room. Drive permissions " +
                                "decide who gets in: manage them from the phone's " +
                                "Access card.\n\nWhoever you send it to taps the room " +
                                "once in Google's own chooser (under \u201CShared with me\u201D) to finish joining; " +
                                "Google requires that and an invite can't do it for " +
                                "them."
                        },
                        style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                    )
                    // SEND THIS, not the bare code: it names the room, keeps
                    // the code intact for pasting or scanning, and carries
                    // the Drive link — which is the part a non-technical
                    // recipient actually knows what to do with.
                    val message = remember(code, room.name, room.recipe) {
                        InviteCodec.shareMessage(room.name, code, room.recipe, DeskPrefs.joinPage)
                    }
                    com.eumeter.look.EuOutlinedTextField(
                        message, {}, readOnly = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { EuLabel("Send this") },
                    )
                    TextButton(onClick = {
                        runCatching {
                            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(
                                java.awt.datatransfer.StringSelection(message), null,
                            )
                        }
                    }) { EuLabel("Copy invite") }
                }
            },
            confirmButton = { TextButton(onClick = { inviteFor = null }) { Text("Done") } },
        )
    }
}

/** The everyday screen: record, rooms, three actions — and everything else
 *  behind a collapsed Settings. Simple front, options in the back — the
 *  same philosophy as everywhere in eumeter. */
@Composable
private fun MainView(
    manager: SyncManager,
    rooms: List<DeskPrefs.Room>,
    status: String,
    error: String?,
    job: (String, suspend () -> Unit) -> Unit,
    onSetupRecord: () -> Unit,
    onChangeCarrier: (DeskPrefs.Room) -> Unit,
    onSetYourName: (DeskPrefs.Room) -> Unit,
    onJoin: () -> Unit,
    onHost: () -> Unit,
    onInvite: (DeskPrefs.Room) -> Unit,
) {
    var settingsOpen by remember { mutableStateOf(false) }
    val settingsPages = com.eumeter.look.rememberEuSettingsState()
    var historyOpen by remember { mutableStateOf(false) }

    var conflictsOpen by remember { mutableStateOf(false) }
    val kind by manager.kind.collectAsState()
    var paused by remember { mutableStateOf(DeskPrefs.paused) }
    val mainEntry = rooms.firstOrNull { it.kind == "main" }

    // ── Conflicts, scanned from the FOLDERS ──────────────────────────────
    // Not from DeskPrefs' remembered list: that list is a note of what a
    // past sync saw, and it drifts — cleared, or stale after the files were
    // sorted out elsewhere. The folder is the truth, so this walks it.
    var conflicts by remember { mutableStateOf<List<ConflictSet.Item>>(emptyList()) }
    var scanningConflicts by remember { mutableStateOf(false) }
    val scanScope = rememberCoroutineScope()
    fun rescanConflicts() {
        scanningConflicts = true
        scanScope.launch {
            val found = withContext(Dispatchers.IO) {
                rooms.filter { it.localDir.isNotBlank() }.flatMap { room ->
                    runCatching {
                        ConflictSet.scan(
                            FileTree(File(room.localDir)), room.key, room.name,
                        )
                    }.getOrDefault(emptyList())
                }
            }
            conflicts = found
            scanningConflicts = false
        }
    }

    /**
     * Write the resolved text to the ORIGINAL path and delete the copy.
     *
     * Both halves matter. Writing without deleting leaves the conflict copy
     * to be rediscovered later as if nothing had been decided — the whole
     * point of this is that a resolved conflict is GONE.
     */
    fun resolveConflict(item: ConflictSet.Item, text: String) {
        val room = rooms.firstOrNull { it.key == item.roomKey } ?: return
        // job() already runs its block on the IO dispatcher.
        job("Saving ${item.originalPath.substringAfterLast('/')}") {
            val tree = FileTree(File(room.localDir))
            tree.write(item.originalPath, text.toByteArray())
            tree.delete(item.conflictPath)
            // The file changed underneath the mirror, so its recorded
            // agreement is stale — the next run must look properly.
            DeskPrefs.setSyncSignature(room.key, null)
        }
        conflicts = conflicts.filterNot { it.conflictPath == item.conflictPath }
    }

    fun discardConflictCopy(item: ConflictSet.Item) {
        val room = rooms.firstOrNull { it.key == item.roomKey } ?: return
        val label = item.conflictPath.substringAfterLast('/')
        job(if (item.selfResolving) "Combining $label" else "Removing $label") {
            val tree = FileTree(File(room.localDir))
            // Self-resolving files are combined before the copy goes —
            // deleting one side of an append-only log would drop rows
            // that side alone had seen.
            item.resolvedText()?.let { merged ->
                tree.write(item.originalPath, merged.toByteArray())
            }
            tree.delete(item.conflictPath)
            DeskPrefs.setSyncSignature(room.key, null)
        }
        conflicts = conflicts.filterNot { it.conflictPath == item.conflictPath }
    }

    // Count them on the way in, and again whenever the rooms change (which
    // is what a finished sync looks like from here) or a run settles back
    // to idle — a walk now tidies copies as it goes, and the list must show
    // the folder as it is afterwards, not as it was on the way in. Cheap —
    // a folder walk, no network — and it is the difference between the
    // banner being informative and being decorative.
    LaunchedEffect(rooms, kind) { if (kind != TrayKind.SYNCING) rescanConflicts() }

    // ── Devices ──────────────────────────────────────────────────────────
    // Read from the MAIN record's folder. Shared rooms hold OTHER people's
    // devices, which is a different question from "what of mine is
    // connected" — the phone draws the same line.
    var roster by remember { mutableStateOf<com.eumeter.eusync.core.DeviceRoster.Roster?>(null) }
    var scanningDevices by remember { mutableStateOf(false) }
    var devicesOpen by remember { mutableStateOf(false) }
    /** "What gets synced": the record, what apps add to it, what is carried for them. */
    var whatOpen by remember { mutableStateOf(false) }
    fun rescanDevices() {
        scanningDevices = true
        scanScope.launch {
            val found = withContext(Dispatchers.IO) {
                val main = rooms.firstOrNull { it.kind == "main" && it.localDir.isNotBlank() }
                // Sorted by whose (DeviceRoster, 2026-11-26): this person's
                // own, the old ones apart, each shared room's people under
                // that room — never "your devices".
                if (main == null) null
                else runCatching {
                    com.eumeter.eusync.core.DeviceRoster.of(
                        FileTree(File(main.localDir)), DeskPrefs.eumeterWriterId(),
                    )
                }.getOrNull()
            }
            roster = found
            scanningDevices = false
        }
    }
    LaunchedEffect(rooms) { rescanDevices() }

    /**
     * Remove another device from the record.
     *
     * Writes it into the shared revocation list, which every eusync reads
     * before it syncs. Merged, never replaced: two devices revoking
     * different people at once must not clobber each other, and a dropped
     * revocation is a device that quietly keeps syncing.
     */
    fun revokeDevice(d: com.eumeter.eusync.core.DeviceRoster.Entry, wipeLocal: Boolean) {
        val main = rooms.firstOrNull { it.kind == "main" && it.localDir.isNotBlank() } ?: run {
            manager.error.value = "No record folder to write the change into."
            return
        }
        val self = DeskPrefs.eumeterWriterId()
        if (!Revocations.canRevoke(self, d.writerId)) {
            manager.error.value = "A device can't remove itself."
            return
        }
        job("Removing ${d.label}") {
            val tree = FileTree(File(main.localDir))
            val existing = Revocations.parse(
                runCatching { tree.read(Revocations.FILE_NAME)?.let { String(it) } }.getOrNull(),
            )
            val merged = Revocations.merge(
                existing,
                listOf(
                    Revocations.Entry(
                        writerId = d.writerId,
                        at = System.currentTimeMillis(),
                        byWriterId = self ?: "",
                        byName = DeskPrefs.userDeviceName ?: "this computer",
                        wipeLocal = wipeLocal,
                    ),
                ),
            )
            tree.write(Revocations.FILE_NAME, Revocations.render(merged).toByteArray())
            // The folder changed, so the cheap check must not skip the push.
            DeskPrefs.setSyncSignature(main.key, null)
            // Carry it up NOW — a revocation that sits locally has revoked
            // nobody.
            manager.syncRoom(main)
        }
    }
    val roomEntries = rooms.filter { it.kind != "main" }

    // SETTINGS ARE A PAGE, as in every family app: the gear opens them, Back (arrow, Escape, the mouse's) leaves them
    val leaveSettings = { if (!settingsPages.back()) settingsOpen = false }
    eusyncBack.Register(settingsOpen) { leaveSettings() }
    val homeScroll = rememberScrollState()
    if (settingsOpen) {
        com.eumeter.look.EuSettingsPages(settingsGroups(manager, job), settingsPages, onBack = { settingsOpen = false },
            lead = if (EumeterPage.installed()) ({ WhatIsRecorded() }) else null, leadWords = "what is recorded data eumeter tracked kept sent")
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(homeScroll).padding(20.dp2p()),
        verticalArrangement = Arrangement.spacedBy(12.dp2p()),
    ) {
        // a first Nearby link waiting on the codes, first of all (nothing shows when there is none)
        com.eumeter.eusync.desktop.nearby.NearbyPairingCard()
        com.eumeter.look.EuTopBar("eusync", onBack = null, modifier = Modifier.euBarBleed(gutter = 20.dp2p()), divider = false, start = {
            Image(painterResource("eusync-icon.png"), null, Modifier.size(28.dp2p()))
        }) {
            // SELECTABLE, like every status and error in this window: an
            // error you cannot copy cannot be searched, reported, or pasted
            // back to anyone (Jim).
            SelectionContainer {
                Text(status, style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
            }
            // STOP THIS RUN — at its next safe point, losing nothing. The
            // only "stop" before this was "stop carrying", far too strong.
            if (kind == TrayKind.SYNCING) {
                TextButton(onClick = { com.eumeter.eusync.core.SyncInterrupt.request() }) {
                    EuLabel(
                        if (com.eumeter.eusync.core.SyncInterrupt.isRequested) "Stopping\u2026" else "Stop",
                        style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                    )
                }
            }
            // THE GEAR (docs/FAMILY_UI.md §6), last at the top right as on the phone
            com.eumeter.look.EuGearMenu(onOpenSettings = { settingsOpen = true }, tint = Eu.OnSurfaceMuted) {
                if (mainEntry != null) {
                    Switch("Runs on its own", !paused) { paused = !it; DeskPrefs.paused = !it }
                    Action("Sync all", onClick = { job("sync all\u2026") { manager.syncAll() } })
                }
                Action("Sync history", onClick = { historyOpen = true })
            }
        }
        Text("all of eumeter's sync and backup", style = MaterialTheme.typography.bodySmall, color = Eu.OnSurfaceMuted)
        error?.let {
            // Neutral, not red: what lands here is usually "no network
            // right now", and red on a dark ground read as an alarm.
            SelectionContainer {
                Text(it, color = Eu.OnSurfaceWarm, style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (paused) "Paused: nothing runs on its own" else "Runs on its own",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    if (paused) "The watcher and the timer are off until you switch this back on. The buttons still work."
                    else "Carries changes as eumeter saves them, and checks in on a timer.",
                    style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                )
            }
            EuSwitch(checked = !paused, onCheckedChange = { paused = !it; DeskPrefs.paused = !it })
        }

        Text("Your record", style = MaterialTheme.typography.titleMedium,
            color = Eu.OnSurfaceWarm)
        if (mainEntry == null) {
            Text(
                "Your record stays on this computer until it's carried: set up " +
                    "where it syncs and eusync keeps it flowing in the background.",
                style = MaterialTheme.typography.bodySmall, color = Eu.OnSurfaceMuted,
            )
            TextButton(onClick = onSetupRecord) { EuLabel("Set up record sync…") }
        } else {
            RoomCard(manager, mainEntry, job, onInvite, onChangeCarrier, onSetYourName)
        }

        Text("Shared rooms", style = MaterialTheme.typography.titleMedium,
            color = Eu.OnSurfaceWarm)
        roomEntries.forEach { RoomCard(manager, it, job, onInvite, onChangeCarrier, onSetYourName) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp2p())) {
            FilledTonalButton(onClick = onJoin, Modifier.weight(1f)) { EuLabel("Join a room") }
            FilledTonalButton(onClick = onHost, Modifier.weight(1f)) { EuLabel("Share a room") }
            FilledTonalButton(
                onClick = { job("sync all…") { manager.syncAll() } },
                Modifier.weight(1f),
            ) { EuLabel("Sync all") }
        }

        // Whole buttons move to the next line when the window is narrow;
        // a label is never squeezed or broken (docs/FAMILY_UI.md §3).
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp2p())) {
            TextButton(onClick = { historyOpen = !historyOpen }) {
                FoldLabel("Sync history", historyOpen)
            }
            // Conflicts SAYS ITS COUNT in the label. A collapsed section
            // called "Conflicts" looks equally empty whether there are none
            // or nine, and the whole failing of the old design was that
            // conflicts were easy not to notice.
            val toDecide = conflicts.count { it.needsChoice || it.soleSurvivor }
            TextButton(onClick = {
                // OPENING IS NOT ASKING FOR A SCAN. The list was counted
                // when the last sync ended; the person wants to see it,
                // not start work. "Check again" is there for the re-check.
                conflictsOpen = !conflictsOpen
            }) {
                FoldLabel(
                    "Conflicts" + if (toDecide > 0) " ($toDecide)" else "",
                    conflictsOpen,
                    color = if (toDecide > 0) Eu.AmberGlow else Eu.OnSurfaceMuted,
                )
            }
            TextButton(onClick = {
                devicesOpen = !devicesOpen
                if (devicesOpen) rescanDevices()
            }) {
                FoldLabel("Devices", devicesOpen)
            }
            // The question people bring to eusync: "can it sync more than
            // my record?" One place answers it (WhatSyncedSection).
            TextButton(onClick = { whatOpen = !whatOpen }) {
                FoldLabel("What gets synced", whatOpen)
            }
        }
        if (whatOpen) {
            WhatSyncedSection(carryingRecord = mainEntry != null, onSetUpRecord = onSetupRecord)
        }
        if (devicesOpen) {
            DevicesSection(
                roster = roster,
                scanning = scanningDevices,
                myDeviceName = DeskPrefs.userDeviceName.orEmpty(),
                // /etc/hostname, never a lookup: nothing that can block runs on this thread
                myHost = remember { runCatching { File("/etc/hostname").readText().trim() }.getOrNull()?.ifBlank { null } },
                onRescan = { rescanDevices() },
                // Renaming this device is the identity surface eusync
                // already owns — send them there rather than growing a
                // second place to set the same name.
                onRename = { settingsPages.go("names", "Names & identity"); settingsOpen = true },
                onRevoke = { d, wipe -> revokeDevice(d, wipe) },
                onPurge = { d ->
                    // eumeter owns the data, so it does the removing.
                    // eusync's job was the confirmation.
                    DeskPrefs.requestPurge(d.writerId)
                    manager.status.value =
                        "eumeter will remove ${d.label}'s entries when it next opens"
                },
            )
        }
        if (conflictsOpen) {
            ConflictsSection(
                items = conflicts,
                scanning = scanningConflicts,
                onRescan = { rescanConflicts() },
                onResolve = { item, text -> resolveConflict(item, text) },
                onDiscardCopy = { discardConflictCopy(it) },
            )
        }
        // EVERY run, not just the last: a success must never erase the
        // failure before it, and the user has to be able to catch up.
        if (historyOpen) {
            val events = remember(rooms) { DeskPrefs.syncLog() }
            Surface(
                shape = EuShapes.Card, color = Eu.SurfaceDark,
                modifier = Modifier.fillMaxWidth(),
            ) {
                // COPYABLE, all of it — headings, timestamps, summaries,
                // paths (Jim: everything copyable). Clicks still expand
                // a row; a drag selects.
                SelectionContainer {
                Column(
                    Modifier.padding(14.dp2p()),
                    verticalArrangement = Arrangement.spacedBy(6.dp2p()),
                ) {
                    if (events.isEmpty()) {
                        Text(
                            "Nothing carried yet.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Eu.OnSurfaceMuted,
                        )
                    }
                    // The eumeter record and shared rooms are both carried
                    // and both logged. Group by surface so the record's own
                    // history is findable rather than interleaved with every
                    // room's timer ticks — the record is what most people
                    // opened this for.
                    val bySurface = events.groupBy { it.room }
                    val order = bySurface.keys.sortedBy { name ->
                        if (name.contains("record", ignoreCase = true)) "" else name.lowercase()
                    }
                    order.forEach { surface ->
                        val rows = bySurface[surface].orEmpty()
                        Text(
                            surface,
                            style = MaterialTheme.typography.labelMedium,
                            color = Eu.OnSurfaceMuted,
                        )
                        rows.firstOrNull()?.let { newest ->
                            Text(
                                "last checked " + java.text.SimpleDateFormat(
                                    com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), java.util.Locale.getDefault(),
                                ).format(
                                    java.util.Date(if (newest.lastAt > 0) newest.lastAt else newest.at),
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = Eu.OnSurfaceMuted,
                            )
                        }
                        rows.take(40).forEach { e ->
                        // Click to see WHICH files moved — the summary line
                        // already says how many, and repeating it is useless.
                        var open by remember(e.at) { mutableStateOf(false) }
                        Column(Modifier.fillMaxWidth().clickable { open = !open }) {
                            Text(
                                // Surface is the group heading; the row says when.
                                java.text.SimpleDateFormat(
                                    com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), java.util.Locale.getDefault(),
                                ).format(java.util.Date(e.at)) +
                                    // a row that stands for several quiet runs says from when to when (the phone's line)
                                    (if (e.repeats > 1 && e.lastAt > e.at) " to " + java.text.SimpleDateFormat(
                                        com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), java.util.Locale.getDefault(),
                                    ).format(java.util.Date(e.lastAt)) else "") +
                                    (if (e.tookMs > 0) {
                                        " · ${"%.1f".format(e.tookMs / 1000.0)}s"
                                    } else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = Eu.OnSurfaceMuted,
                            )
                            Text(
                                // From the run's counts, never a stored
                                // sentence — so this line and the expanded
                                // detail can never contradict each other.
                                e.displayNote(),
                                style = MaterialTheme.typography.bodySmall,
                                // The note already says "failed" — neutral, as
                                // on the phone (red read as an alarm, Jim).
                                color = if (e.ok) Eu.OnSurfaceWarm
                                else Eu.OnSurfaceMuted,
                            )
                            if (open) {
                                Column(Modifier.padding(start = 12.dp2p(), top = 4.dp2p())) {
                                    if (e.repeats > 1) {
                                        Text(
                                            "${e.repeats} consecutive runs with the same " +
                                                "result, most recently " +
                                                java.text.SimpleDateFormat(
                                                    com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd"), java.util.Locale.getDefault(),
                                                ).format(
                                                    java.util.Date(
                                                        if (e.lastAt > 0) e.lastAt else e.at,
                                                    ),
                                                ) + ". Runs that carried something are " +
                                                "never folded together.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Eu.OnSurfaceMuted,
                                        )
                                    }
                                    // Headline count from the run's counter,
                                    // list from the stored paths. They can
                                    // legitimately differ (paths are capped;
                                    // old entries have none), so say which
                                    // rather than letting an empty list read
                                    // as "nothing happened".
                                    // WHAT IT WAS, before which files it was
                                    // in. A file list answers a question
                                    // about the transport; this answers the
                                    // one the user actually asked, and it
                                    // costs nothing to say because the
                                    // journals were already carried.
                                    e.digest?.let { d ->
                                        Text(
                                            "Changes",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Eu.OnSurfaceMuted,
                                        )
                                        Text(
                                            d,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Eu.OnSurfaceWarm,
                                        )
                                        Spacer(Modifier.height(6.dp2p()))
                                    }
                                    listOf(
                                        Triple("Brought down", e.pulled, e.pulledCount),
                                        Triple("Sent up", e.pushed, e.pushedCount),
                                        Triple("Removed", e.deleted, e.deletedCount),
                                        Triple("Both versions kept", e.conflicts, e.conflictCount),
                                    ).forEach { (label, paths, count) ->
                                        val shown = if (count >= 0) count else paths.size
                                        if (shown == 0 && paths.isEmpty()) return@forEach
                                        Text(
                                            "$label ($shown)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Eu.OnSurfaceMuted,
                                        )
                                        paths.take(60).forEach { p ->
                                            // WHAT it was, then the path — a
                                            // journal is named by an install
                                            // id, so the path alone says
                                            // nothing (the phone's view).
                                            Text(
                                                com.eumeter.eusync.core.ChangeSummary.describePath(p),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Eu.OnSurfaceWarm,
                                            )
                                            Text(
                                                p,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Eu.OnSurfaceMuted,
                                            )
                                        }
                                        val extra = when {
                                            paths.size > 60 ->
                                                "+ ${paths.size - 60} more not listed"
                                            shown > paths.size && paths.isNotEmpty() ->
                                                "+ ${shown - paths.size} more: the list is " +
                                                    "capped at 200 per run"
                                            shown > 0 && paths.isEmpty() ->
                                                "File names weren't kept for this run"
                                            else -> null
                                        }
                                        if (extra != null) {
                                            Text(
                                                extra,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Eu.OnSurfaceMuted,
                                            )
                                        }
                                    }
                                    if (e.ok) {
                                        val storedPaths = e.pulled.size + e.pushed.size +
                                            e.deleted.size + e.conflicts.size
                                        val why = if (e.hasCounts) {
                                            com.eumeter.eusync.core.SyncNote.missingPathsReason(
                                                e.pulledCount, e.pushedCount, e.conflictCount,
                                                e.deletedCount, storedPaths, e.skipped,
                                            )
                                        } else if (storedPaths == 0) {
                                            "This entry predates file-level history. The " +
                                                "summary is what it stored: \u201C${e.note}\u201D"
                                        } else null
                                        if (why != null) {
                                            Text(
                                                why,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Eu.OnSurfaceMuted,
                                            )
                                        }
                                        if (e.hasCounts) {
                                            Text(
                                                // The phone's words: files whose
                                                // size and time still match are
                                                // never opened, so "every file was
                                                // compared" was no longer true.
                                                if (e.skipped) {
                                                    "Nothing to do: the folder's fingerprint and the " +
                                                        "server's listing both matched the last run, so " +
                                                        "no listing was needed at all."
                                                } else {
                                                    "Checked this computer and the folder. Only files " +
                                                        "that had changed were opened" + (
                                                        if (e.movedCount > 0) {
                                                            ": ${e.movedCount} needed carrying."
                                                        } else "; none had."
                                                        )
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Eu.OnSurfaceMuted,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        }
                        Spacer(Modifier.height(4.dp2p()))
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun RoomCard(
    manager: SyncManager,
    room: DeskPrefs.Room,
    job: (String, suspend () -> Unit) -> Unit,
    onInvite: (DeskPrefs.Room) -> Unit,
    onChangeCarrier: (DeskPrefs.Room) -> Unit,
    onSetYourName: (DeskPrefs.Room) -> Unit,
) {
    var confirmRemove by remember(room.key) { mutableStateOf(false) }
    var confirmStopShare by remember(room.key) { mutableStateOf(false) }
    Surface(
        shape = EuShapes.Card, color = Eu.SurfaceDark,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp2p()), verticalArrangement = Arrangement.spacedBy(6.dp2p())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(room.name, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f))
                Text(
                    (if (room.recipe == "webdav") "server" else "drive") +
                        when {
                            room.kind == "main" -> " · your record"
                            room.hosting -> " · hosting"
                            else -> " · joined"
                        },
                    style = MaterialTheme.typography.labelSmall, color = Eu.AmberGlow,
                )
            }
            // WHEN, then WHAT — the phone's line, word for word
            // (SyncNote.lastCarriedLine). A bare note with no time could not
            // say whether "already in step" was ten minutes or ten days old.
            if (room.lastSyncNote.isNotBlank() || room.lastSyncAt > 0L) {
                val nowTick by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
                    while (true) { delay(30_000); value = System.currentTimeMillis() }
                }
                SelectionContainer {
                    Text(
                        com.eumeter.eusync.core.SyncNote.lastCarriedLine(
                            room.lastSyncAt, room.lastSyncNote, nowTick,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = Eu.OnSurfaceMuted,
                    )
                }
                // LOOKED, TOOK, SENT: three times, said apart (the phone's line; Jim, 2026-12-21).
                val stamps = remember(nowTick, room.lastSyncAt) {
                    com.eumeter.eusync.core.SyncNote.stampsLine(DeskPrefs.lookedAt(room.key), DeskPrefs.tookAt(room.key), DeskPrefs.sentAt(room.key), nowTick)
                }
                if (stamps.isNotBlank()) SelectionContainer {
                    Text(stamps, style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
                }
            }
            if (room.localDir.isNotBlank()) {
                SelectionContainer {
                Text(
                    (if (room.kind == "main") "folder: " else "mirror: ") + room.localDir,
                    style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                )
                }
            }
            if (room.kind != "main" && room.displayName.isNotBlank()) {
                Text("you here: " + room.displayName,
                    style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
            }
            // Both versions of a file were kept — say so, and point at the
            // one place that can actually settle it.
            //
            // This used to list the paths here with a "Done with these"
            // button, which only cleared eusync's remembered list: the files
            // stayed on disk, the next sync put the list straight back, and
            // in the meantime the user had been told it was handled. Naming
            // the count and sending them to Conflicts is honest, and that
            // screen resolves the file for real.
            // THE SAME PREDICATE THE CONFLICTS SCREEN USES.
            //
            // This counted scan().size — every conflict copy on disk, with no
            // predicate at all — while the Conflicts badge, the phone's
            // banner, the section header and the screen itself all count only
            // `needsChoice || soleSurvivor`. Journals self-resolve, a
            // data.json copy is healed by the merge engine, and a byte-
            // identical duplicate is nothing at all: none of them are ever
            // listed, and none of them can be "settled" by going there. So a
            // pair of them meant this card said "2" and the screen it points
            // at said "Nothing to sort out" — permanently, because on desktop
            // nothing sweeps a settled copy either (Jim: "been this way
            // ages"). A number that sends you somewhere with nothing to do is
            // worse than no number.
            val conflictCount = remember(room.key, room.lastSyncNote) {
                if (room.localDir.isBlank()) 0
                else runCatching {
                    ConflictSet.scan(
                        FileTree(File(room.localDir)), room.key, room.name,
                    ).count { it.needsChoice || it.soleSurvivor }
                }.getOrDefault(0)
            }
            if (conflictCount > 0) {
                Text(
                    if (conflictCount == 1) {
                        "Both versions of a file were kept. See Conflicts below."
                    } else {
                        "Both versions of $conflictCount files were kept: " +
                            "see Conflicts below."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Eu.AmberGlow,
                )
            }
            // Whole buttons wrap to the next line; none is squeezed.
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp2p())) {
                // TWO SPEEDS, the same pair as the tray and the phone:
                // "get my change across" and "compare everything". The
                // window only offering a nameless "Sync now" while the
                // tray offered both was the two surfaces disagreeing
                // about what this app can do. EVERY shared room has them,
                // shared in place included — that one is carried through
                // the record's mirror, scoped to its folder.
                if (room.localDir.isNotBlank() || room.kind != "main") {
                    TextButton(onClick = {
                        job("quick sync ${room.name}…") { manager.syncSharedRoom(room, thorough = false) }
                    }) { EuLabel("Quick sync") }
                    TextButton(onClick = {
                        job("full check ${room.name}…") {
                            manager.syncSharedRoom(room, thorough = true)
                        }
                    }) { EuLabel("Full check") }
                }
                if (room.kind != "main" && (room.recipe == "webdav" || room.hosting)) {
                    TextButton(onClick = { onInvite(room) }) { EuLabel("Invite") }
                }
                if (room.kind != "main") {
                    TextButton(onClick = { onSetYourName(room) }) { EuLabel("Your name…") }
                }
                // The way back from an accidental share — yours to un-share
                // only if you host it (a joined room is left, not un-shared).
                if (room.kind != "main" && room.hosting) {
                    TextButton(onClick = {
                        if (confirmStopShare) {
                            confirmStopShare = false
                            manager.stopSharing(room)
                        } else {
                            confirmStopShare = true
                        }
                    }) {
                        EuLabel(
                            if (confirmStopShare) "Sure? Room becomes private again"
                            else "Stop sharing…",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                if (room.kind == "main") {
                    TextButton(onClick = { onChangeCarrier(room) }) { EuLabel("Change carrier…") }
                }
                TextButton(onClick = {
                    if (confirmRemove) {
                        confirmRemove = false
                        DeskPrefs.removeRoom(room.key)
                        manager.refresh()
                    } else {
                        confirmRemove = true
                    }
                }) {
                    EuLabel(
                        when {
                            confirmRemove && room.kind == "main" ->
                                "Sure? Stops syncing only: your record stays"
                            confirmRemove -> "Sure? Stops carrying only"
                            room.kind == "main" -> "Stop carrying"
                            else -> "Remove"
                        },
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

/** The settings as the family's pages, in the phone's order: what runs, Nearby, names and places, appearance. */
private fun settingsGroups(manager: SyncManager, job: (String, suspend () -> Unit) -> Unit): List<com.eumeter.look.EuSettingsGroup> {
    fun s(label: String, words: String = "") = com.eumeter.look.EuSetting(label, words)
    return listOf(
        com.eumeter.look.EuSettingsGroup(
            "runs", "How it runs", "How often it looks for changes, starting at login.", Icons.Outlined.Refresh,
            listOf(s("Look for other devices' changes", "interval minutes every often"), s("Start in background at login", "autostart tray")),
        ) { HowItRuns() },
        com.eumeter.look.EuSettingsGroup(
            "nearby", "Nearby", "This computer and your phone, over Bluetooth: links, clipboard, files.", EuIcons.Share,
            // found by what is on the page, never by the page's own name again
            listOf(s("Link with your phone", "bluetooth pair code"), s(com.eumeter.eusync.desktop.nearby.PHONE_AUDIO_LABEL, "audio music speaker headphones bluetooth")) +
                com.eumeter.common.LinkFrames.CHANNELS.map { s(com.eumeter.common.LinkFrames.label(it), "nearby bluetooth phone") },
            // one page, said once: the codes of a first link, then the link itself (no heading under the bar's "Nearby")
        ) { com.eumeter.eusync.desktop.nearby.NearbySettingsPage() },
        com.eumeter.look.EuSettingsGroup(
            "names", "Names and places", "Your name and this computer's, the Google account.", Icons.Outlined.Person,
            listOf(s("Names & identity", "your name rooms device name"), s("Google Drive", "account sign in disconnect diagnostics")),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp2p())) {
                com.eumeter.look.EuSettingAnchor("Names & identity") { NamesCard() }
                com.eumeter.look.EuSettingAnchor("Google Drive") { DriveCard(manager, job) }
            }
        },
        com.eumeter.look.EuSettingsGroup(
            "appearance", "Appearance", "Colour tones.", Icons.Outlined.Build,
            listOf(s("Appearance", "colour tones theme day seasons")),
        ) { AppearanceCard() },
    )
}

@Composable
private fun WhatIsRecorded() {
    // eumeter's "What is recorded" (docs/TRACKED.md), first as it is in eumeter; only when eumeter is on this computer
    com.eumeter.look.EuNavRow(
        "What is recorded",
        onClick = { EumeterPage.open(com.eumeter.common.EuLink(com.eumeter.common.EuApps.EUMETER.name, "page", "tracked")) },
        about = "In eumeter: every kind of data the eu apps keep or send, each with its switch.",
    )
}

@Composable
private fun NamesCard() {
    Surface(shape = EuShapes.Card, color = Eu.SurfaceDark,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp2p()), verticalArrangement = Arrangement.spacedBy(8.dp2p())) {
            Text("Names & identity", style = MaterialTheme.typography.titleMedium)
            Text(
                "Names live here in eusync: eumeter itself stays nameless. " +
                    "The default name is what rooms suggest; every room can " +
                    "override it with its own.",
                style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
            )
            var userDraft by remember { mutableStateOf(DeskPrefs.defaultUserName ?: "") }
            var deviceDraft by remember { mutableStateOf(DeskPrefs.userDeviceName ?: "") }
            com.eumeter.look.EuOutlinedTextField(userDraft, { userDraft = it },
                label = { EuLabel("Your name (default for rooms)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            com.eumeter.look.EuOutlinedTextField(deviceDraft, { deviceDraft = it },
                label = { EuLabel("Device name (shown on your other devices)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = { DeskPrefs.setIdentity(userDraft, deviceDraft) }) {
                EuLabel("Save names")
            }
        }
    }
}

@Composable
private fun DriveCard(manager: SyncManager, job: (String, suspend () -> Unit) -> Unit) {
    Surface(shape = EuShapes.Card, color = Eu.SurfaceDark,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp2p()), verticalArrangement = Arrangement.spacedBy(8.dp2p())) {
            Text("Google Drive", style = MaterialTheme.typography.titleMedium)
            val connected = !DeskPrefs.driveRefreshToken.isNullOrBlank()
            Text(
                when {
                    connected -> "Connected. eusync sees only the " +
                        "\u201Ceumeter\u201D folder it created, nothing else in " +
                        "your Drive."
                    // A keyless build must not promise a wizard that will
                    // dead-end the moment it's opened.
                    !DeskPrefs.driveClientReady() ->
                        "Not available in this build: it was packaged " +
                            "without a Google sign-in key. Syncing to your own " +
                            "server works and needs no account."
                    else -> "Only needed when something syncs via Drive: " +
                        "you'll be asked at the moment it's required, and " +
                        "signing in is the whole step."
                },
                style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
            )
            if (connected) {
                // Google can kill a stored token behind our back (revoked
                // at myaccount.google.com, password change, the Testing-
                // status 7-day expiry). Recovery must not require
                // Disconnect first — that path also looked like "start
                // over" to a user who did nothing wrong. Sign in again
                // just replaces the refresh token; folder id and per-file
                // sync state are untouched.
                var showReconnect by remember { mutableStateOf(false) }
                Row {
                    TextButton(onClick = { showReconnect = true }) {
                        EuLabel("Sign in again")
                    }
                    TextButton(onClick = {
                        DeskPrefs.driveRefreshToken = null
                        DriveAuth.invalidate()
                    }) { EuLabel("Disconnect") }
                }
                if (showReconnect) {
                    ConnectDriveDialog(
                        job = job,
                        onDismiss = { showReconnect = false },
                        onConnected = { DriveAuth.invalidate() },
                    )
                }
            }
            // FACT 4 of the Drive sharing experiment (phone: ShareTest.kt):
            // does this desktop — a different OAuth client in the same
            // Google project, same account — inherit a pick made on the
            // phone? Paste a picked file's id and read it.
            // A developer's experiment, so FOLDED under Diagnostics at the
            // card's foot — never a field everyone sees (walkthrough 2026-11-21).
            var testId by remember { mutableStateOf("") }
            var testSaid by remember { mutableStateOf<String?>(null) }
            var diagnosticsOpen by remember { mutableStateOf(false) }
            if (connected) {
                com.eumeter.look.EuFoldHeader("Diagnostics", count = 1, isOpen = diagnosticsOpen) {
                    diagnosticsOpen = !diagnosticsOpen
                }
            }
            if (connected && diagnosticsOpen) {
                com.eumeter.look.EuOutlinedTextField(testId, { testId = it },
                    label = { EuLabel("Drive sharing test: a file id picked on the phone") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = {
                    val id = testId.trim()
                    if (id.isNotBlank()) job("reading\u2026") {
                        testSaid = runCatching {
                            val text = String(manager.driveRest().download(id), Charsets.UTF_8)
                            "Reads: \u201C$text\u201D \u2192 FACT 4 (the desktop inherits the phone's pick): YES"
                        }.getOrElse {
                            "Failed: ${it.message} \u2192 FACT 4: NO: each device must pick for itself"
                        }
                    }
                }) { EuLabel("Read it here") }
                testSaid?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.labelSmall) } }
            }
        }
    }
}

@Composable
private fun HowItRuns() {
    Surface(shape = EuShapes.Card, color = Eu.SurfaceDark,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp2p()), verticalArrangement = Arrangement.spacedBy(8.dp2p())) {
            var interval by remember { mutableStateOf(DeskPrefs.syncIntervalMin.toString()) }
            Text(
                "Rooms live inside your eumeter folder (rooms/): they appear " +
                    "in the eumeter app by themselves.",
                style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
            )
            com.eumeter.look.EuOutlinedTextField(interval, {
                interval = it
                it.toIntOrNull()?.let { v -> DeskPrefs.syncIntervalMin = v }
            // The tick is the QUICK pass (DeskPrefs.syncIntervalMin); the
            // full walk is about daily, night-gated (WalkSchedule) — the
            // old label promised a full check this often.
            }, label = { EuLabel("Look for other devices' changes every (minutes)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            var autostart by remember { mutableStateOf(Autostart.isEnabled()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Start in background at login",
                        style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (Autostart.installed()) "Starts hidden in the tray when you log in."
                        else "Takes effect once eusync is installed (the deb).",
                        style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                    )
                }
                com.eumeter.look.EuSwitch(
                    checked = autostart,
                    onCheckedChange = { on -> Autostart.set(on); autostart = Autostart.isEnabled() },
                )
            }
        }
    }
}

@Composable
private fun AppearanceCard() {
    Surface(shape = EuShapes.Card, color = Eu.SurfaceDark,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp2p()), verticalArrangement = Arrangement.spacedBy(8.dp2p())) {
            Text("Appearance", style = MaterialTheme.typography.titleMedium)
            com.eumeter.look.EuTonesRow()
        }
    }
}

/** eumeter on this computer, for a link into one of its pages (eu://eumeter/…). */
private object EumeterPage {
    private val exe = File("/opt/eumeter/bin/eumeter")

    fun installed(): Boolean = exe.exists()

    /** The running eumeter opens [link] (over the family socket) and comes forward; a closed one starts at it. */
    fun open(link: com.eumeter.common.EuLink) {
        // the family's one way (eu-desk FamilyOpen): a new tab in eumeter's open window, else eumeter starts at it
        com.eumeter.desk.FamilyOpen.openAsync(link)
    }
}

/** Google connection, asked for ONLY when a Drive choice needs it.
 *
 *  Two audiences, two dialogs. When the build carries its own Drive app
 *  credentials (resources/drive-client.properties) NOBODY sees a field:
 *  Connect opens the browser and that is the entire step. Only a build
 *  that shipped without them falls through to the setup path, and that
 *  path names itself as unfinished packaging rather than asking a person
 *  who just wanted their notes on two devices to go read a spec. */
@Composable
private fun ConnectDriveDialog(
    job: (String, suspend () -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onConnected: () -> Unit,
) {
    val baked = DeskPrefs.driveClientReady()
    var clientId by remember { mutableStateOf(DeskPrefs.driveClientId ?: "") }
    var clientSecret by remember { mutableStateOf(DeskPrefs.driveClientSecret ?: "") }
    var showSetup by remember { mutableStateOf(false) }

    fun connect() {
        val id = clientId.trim().ifBlank { DeskPrefs.driveClientId ?: "" }
        val secret = clientSecret.trim().ifBlank { DeskPrefs.driveClientSecret ?: "" }
        if (id.isBlank() || secret.isBlank()) return
        if (DeskPrefs.driveClientId != id) DeskPrefs.driveClientId = id
        if (DeskPrefs.driveClientSecret != secret) DeskPrefs.driveClientSecret = secret
        // One job for the whole flow: authorize BLOCKS on the browser
        // redirect, so everything after the consent — including
        // [onConnected] — belongs behind it.
        onDismiss()
        job("waiting for Google consent in your browser…") {
            DeskPrefs.driveRefreshToken = DriveAuth.authorize(id, secret)
            onConnected()
        }
    }

    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = if (baked) "Connect Google Drive" else "This build can't open Google Drive yet",
        content = { _ ->
            Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp2p())
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp2p()),
                ) {
                if (baked) {
                    Text(
                        "Your browser will open. Sign in with the same Google " +
                            "account your phone uses, and press Allow.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    // No "stays connected from then on" promise: while the
                    // consent screen sits in Testing, Google expires the
                    // token after 7 days — a promise the app can't keep is
                    // worse than saying nothing.
                    Text(
                        "That's the whole step. Google may warn that the app " +
                            "is unverified; that's expected, choose Advanced " +
                            "and continue. If Google ever signs this computer " +
                            "out, Settings → Names and places → Google Drive → Sign in again " +
                            "reconnects it.",
                        style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                    )
                    Text(
                        "eusync only ever sees the one \u201Ceumeter\u201D folder it " +
                            "creates itself, never the rest of your Drive.",
                        style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                    )
                } else {
                    // Not the user's mistake, and not something they can be
                    // walked through — say so plainly and offer the door that
                    // needs nothing (WebDAV) before the door that needs Google.
                    Text(
                        "Whoever packaged this copy of eusync left out its Google " +
                            "sign-in key, so the Drive button can't work here. " +
                            "Nothing you did, and nothing you can fix from inside " +
                            "the app.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "What you can do now: go back and choose \u201CMy own " +
                            "server\u201D, which needs no Google account at all, or " +
                            "ask whoever gave you eusync for a build with Drive " +
                            "switched on.",
                        style = MaterialTheme.typography.bodySmall, color = Eu.OnSurfaceMuted,
                    )
                    TextButton(onClick = { showSetup = !showSetup }) {
                        EuLabel(
                            if (showSetup) "Hide setup key" else "I package eusync: paste the key",
                            color = Eu.OnSurfaceMuted,
                        )
                    }
                    if (showSetup) {
                        Text(
                            "Google Cloud console \u2192 same project as the Android " +
                                "client \u2192 Credentials \u2192 Create OAuth client ID \u2192 " +
                                "type \u201CDesktop app\u201D. Paste it here to try it " +
                                "once; bake it into the build " +
                                "(eusync-desktop/src/main/resources/" +
                                "drive-client.properties) so no user ever sees this " +
                                "screen again. Details in eusync/README.md.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Eu.OnSurfaceMuted,
                        )
                        com.eumeter.look.EuOutlinedTextField(clientId, { clientId = it },
                            label = { Text("Client id") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth())
                        com.eumeter.look.EuOutlinedTextField(clientSecret, { clientSecret = it },
                            label = { Text("Client secret") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            // A dead Connect button is worse than no button: it only appears
            // when pressing it can actually reach Google.
            val canConnect = baked ||
                (clientId.isNotBlank() && clientSecret.isNotBlank())
            if (canConnect) {
                TextButton(onClick = { connect() }) {
                    EuLabel(if (baked) "Open browser and sign in" else "Connect")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { EuLabel(if (baked) "Cancel" else "Go back") }
        },
    )
}

/** A real Drive folder PICKER — browse, create, select. No link-pasting. */
@Composable
private fun DriveFolderBrowser(
    manager: SyncManager,
    job: (String, suspend () -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSelect: (folderId: String) -> Unit,
) {
    var stack by remember { mutableStateOf(listOf("root" to "My Drive")) }
    var entries by remember { mutableStateOf<List<DriveRest.RemoteFile>?>(null) }
    var newName by remember { mutableStateOf("") }

    LaunchedEffect(stack) {
        entries = null
        job("listing Drive folders…") {
            entries = manager.driveRest().listChildren(stack.last().first)
                .filter { it.isFolder }.sortedBy { it.name.lowercase() }
        }
    }

    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = stack.last().second,
        content = { _ ->
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp2p()),
            ) {
                Text(
                    "Open the folder your phone backs up to (usually \"eumeter\"), " +
                        "then press Use this folder.",
                    style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                )
                if (stack.size > 1) {
                    TextButton(onClick = { stack = stack.dropLast(1) }) {
                        Icon(EuIcons.Back, contentDescription = null, modifier = Modifier.size(18.dp2p()))
                        Spacer(Modifier.width(6.dp2p()))
                        EuLabel("Back")
                    }
                }
                when (val list = entries) {
                    null -> Text("…", color = Eu.OnSurfaceMuted)
                    else -> list.forEach { f ->
                        TextButton(onClick = { stack = stack + (f.id to f.name) }) {
                            EuLabel(f.name)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.eumeter.look.EuOutlinedTextField(newName, { newName = it },
                        label = { Text("New folder") }, singleLine = true,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val n = newName.trim()
                        if (n.isNotEmpty()) {
                            val parent = stack.last().first
                            newName = ""
                            job("creating $n…") {
                                val id = manager.driveRest().createFolder(parent, n)
                                stack = stack + (id to n)
                            }
                        }
                    }) { EuLabel("Create") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSelect(stack.last().first) }) { EuLabel("Use this folder") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun WebDavFormDialog(
    onDismiss: () -> Unit,
    onConfirm: (url: String, user: String, secret: String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "Your server",
        content = { _ ->
            Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp2p())
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp2p()),
                ) {
                com.eumeter.look.EuOutlinedTextField(url, { url = it },
                    label = { Text("Folder URL (https://…/eumeter)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                com.eumeter.look.EuOutlinedTextField(user, { user = it }, label = { EuLabel("Username (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                com.eumeter.look.EuOutlinedTextField(secret, { secret = it },
                    label = { Text("Password / token (optional)") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {   // filled: "Use this server" (FAMILY_UI §10)
                if (url.isNotBlank()) onConfirm(url.trim(), user.trim(), secret.trim())
            }) { EuLabel("Use this server") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

@Composable
private fun ChoiceCard(title: String, sub: String, onClick: () -> Unit) {
    Surface(
        shape = EuShapes.Card, color = Eu.SurfaceDark,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(16.dp2p()), verticalArrangement = Arrangement.spacedBy(4.dp2p())) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = Eu.OnSurfaceWarm)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
        }
    }
}

@Composable
private fun StatusLine(status: String, error: String?) {
    if (status != "idle") {
        SelectionContainer {
            Text(status, style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted)
        }
    }
    error?.let {
        SelectionContainer {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** The system's own folder dialog, through the family's one call (eu-desk FilePick). */
fun pickDirNative(): String? = com.eumeter.desk.FilePick.folder("Choose your eumeter folder")?.absolutePath

internal fun Int.dp2p() = androidx.compose.ui.unit.Dp(this.toFloat())

@Composable
internal fun JoinDialog(
    defaultYourName: String,
    onDismiss: () -> Unit,
    onJoin: (invite: String, yourName: String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var yourName by remember { mutableStateOf(defaultYourName) }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "Join a shared room",
        content = { _ ->
            Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp2p())
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp2p()),
                ) {
                Text(
                    "Paste the invite: a eusync code, a Drive folder link, or a " +
                        "server URL all work.",
                    style = MaterialTheme.typography.bodySmall,
                )
                com.eumeter.look.EuOutlinedTextField(text, { text = it }, label = { EuLabel("Invite") },
                    modifier = Modifier.fillMaxWidth())
                com.eumeter.look.EuOutlinedTextField(yourName, { yourName = it },
                    label = { EuLabel("Your name in this room") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(
                    "Pseudonym here, full name there: this room keeps its own " +
                        "name for you.",
                    style = MaterialTheme.typography.labelSmall, color = Eu.OnSurfaceMuted,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onJoin(text, yourName.trim()) }) { EuLabel("Join") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun HostDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String) -> Unit,
    initialName: String = "",
) {
    val existing = remember {
        runCatching {
            DeskPrefs.roomsDir().listFiles()?.filter { it.isDirectory }
                ?.mapNotNull { it.name }?.sorted()
        }.getOrNull() ?: emptyList()
    }
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = "Host a room on a server",
        content = { _ ->
            Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp2p())
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp2p()),
                ) {
                Text(
                    "Any WebDAV folder works (Nextcloud, most storage providers). " +
                        "The folder is created if it doesn't exist; joiners need " +
                        "nothing but the invite.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (existing.isNotEmpty()) {
                    Text("Which of your rooms?", style = MaterialTheme.typography.labelSmall)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp2p()),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        existing.forEach { rn ->
                            FilterChip(selected = name == rn, onClick = { name = rn }, label = { EuLabel(rn) })
                        }
                    }
                } else {
                    com.eumeter.look.EuOutlinedTextField(name, { name = it }, label = { EuLabel("Room name") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                com.eumeter.look.EuOutlinedTextField(url, { url = it },
                    label = { EuLabel("Folder URL (https://…/rooms/my-room)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                com.eumeter.look.EuOutlinedTextField(user, { user = it }, label = { EuLabel("Username (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                com.eumeter.look.EuOutlinedTextField(secret, { secret = it },
                    label = { Text("Password / token (optional)") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (url.isNotBlank()) onConfirm(name.trim(), url.trim(), user.trim(), secret.trim())
            }) { EuLabel("Set up") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** `rooms/A/rooms/B` for a room path "A/B" — the record folder's own
 *  nesting, with the same name cleaning the mirror uses. */
internal fun recordRoomScope(roomPath: String): String =
    "rooms/" + roomPath.split('/').filter { it.isNotBlank() }.joinToString("/rooms/") {
        it.replace(Regex("[\\/:*?\"<>|]"), " ").replace(Regex("\\s+"), " ").trim().ifBlank { "room" }
    }
