package com.eumeter.eusync.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.eumeter.desk.FamilyTray
import com.eumeter.desk.PanelTone
import com.eumeter.desk.Pixmap
import com.eumeter.desk.TrayMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import javax.swing.SwingUtilities
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * EUSYNC IN THE TRAY: the family's tray icon (eu-desk FamilyTray, as
 * euweather's), so the desktop draws the icon and its menu in its own look.
 *
 * Until 2026-12-20 this was dorkbox's library over libayatana. It looked the
 * desktop over first by running `ps x` and waiting for it to END before
 * reading what it said; on a computer with many programs running that text is
 * longer than the pipe holds, so `ps` never ended and the thread that draws
 * the window stood still until the library gave up, a minute later. Every
 * start, and so every time another app started eusync. With the library went
 * its ghost icon, the twin-named pictures and the wait for the desktop's tray
 * at login: FamilyTray takes its place by itself whenever a tray appears.
 *
 * Menu-only, as eusync's always was: one click opens it.
 *
 * [onNoTray] hears, true or false, whether this desktop has no tray. It is
 * said only after [patience] without one, because at login the desktop's tray
 * can be later than eusync, and after [goneMs] once the icon has been there.
 *
 * A LOCKED SCREEN IS NOT A TRAY THAT WENT. GNOME takes its tray away at every
 * lock and gives it back at the unlock (eu-desk ScreenLock), and eusync, which
 * did not ask, brought its window up at every unlock (Jim, 2026-12-26; since
 * 2026-12-20, when it took the family's tray icon). Only time with the screen
 * unlocked counts (eu-desk TrayGone, the rule euweather, eumessages and eusafe
 * already kept).
 */
@Composable
internal fun DeskTray(
    /** Everything the tray shows, as one value ([trayFace]); read again whenever the state it is made of changes. */
    face: () -> TrayFace,
    patience: Long,
    onQuickSync: () -> Unit,
    onFullCheck: () -> Unit,
    onToggleWindow: () -> Unit,
    onQuit: () -> Unit,
    onSendClipboard: () -> Unit,
    onSendFile: () -> Unit,
    onNoTray: (Boolean) -> Unit,
    goneMs: Long = 20_000,
    lookMs: Long = 1_000,
    locked: () -> Boolean = com.eumeter.desk.ScreenLock::locked,
    /** A bus address; null = the session bus (tests give a private one). */
    address: String? = null,
) {
    val now by rememberUpdatedState(face)
    val quick by rememberUpdatedState(onQuickSync)
    val full by rememberUpdatedState(onFullCheck)
    val toggle by rememberUpdatedState(onToggleWindow)
    val quit by rememberUpdatedState(onQuit)
    val sendClip by rememberUpdatedState(onSendClipboard)
    val sendFile by rememberUpdatedState(onSendFile)
    val told by rememberUpdatedState(onNoTray)
    var state by remember { mutableStateOf(FamilyTray.State.STARTING) }
    // the desktop's call comes on a thread of its own; the window's state belongs to the window's
    val tray = remember {
        FamilyTray("eusync", "eusync", note = Forensics::note, onState = { s -> SwingUtilities.invokeLater { state = s } }, address = address)
    }

    val lane = remember(tray) {
        TrayLane(tray) { f ->
            trayMenu(
                f.statusLine, f.nearby,
                onQuickSync = { quick() }, onFullCheck = { full() },
                onSendClipboard = { sendClip() }, onSendFile = { sendFile() },
                onToggleWindow = { SwingUtilities.invokeLater { toggle() } },
                onQuit = { SwingUtilities.invokeLater { quit() } },
            )
        }
    }

    DisposableEffect(tray) { onDispose { tray.close() } }

    // ONE LANE, IN ORDER, FOR THE PICTURE AND THE WORDS TOGETHER ([TrayLane]): each face is
    // handed over whole before the next is looked at, and the newest always comes last. Until
    // 2026-12-24 the picture went down this lane and the words down another of their own.
    LaunchedEffect(tray) {
        withContext(Dispatchers.IO) {
            guarded { lane.show(now()) }
            guarded { tray.start() }
        }
        snapshotFlow { now() }.collect { f ->
            withContext(Dispatchers.IO) { guarded { lane.show(f) } }
        }
    }

    // a desktop that forgot the icon without a word is given it again
    LaunchedEffect(tray) {
        while (isActive) { delay(60_000L); withContext(Dispatchers.IO) { guarded { tray.look() } } }
    }

    val gone = remember { com.eumeter.desk.TrayGone(patience, goneMs, lookMs) }
    LaunchedEffect(state) {
        when (state) {
            FamilyTray.State.UP -> { gone.step(hidden = true, up = true, locked); told(false) }
            FamilyTray.State.NO_TRAY -> {
                do delay(lookMs) while (!withContext(Dispatchers.IO) { gone.step(hidden = true, up = false, locked) })
                told(true)
            }
            FamilyTray.State.STARTING -> Unit
        }
    }
}

/**
 * EVERYTHING THE TRAY SHOWS, AS ONE VALUE: the picture's name and the words (the tooltip and the menu's first line),
 * made together from one reading of the state ([trayFace]). Jim's rule: the icon and every status text are one state
 * and never disagree.
 */
internal data class TrayFace(val picture: String, val statusLine: String, val nearby: Boolean = false)

/** The state's picture; [frame] (1..4) counts only while a sync is under way. At rest it is the whole mark, or the X. */
internal fun trayPicture(kind: TrayKind, frame: Int): String = when (kind) {
    TrayKind.SYNCING -> "tray-sync-$frame.png"
    TrayKind.ERROR -> "tray-error.png"
    TrayKind.IDLE, TrayKind.OFFLINE -> "tray-idle.png"
}

internal fun trayFace(kind: TrayKind, status: String, frame: Int, nearby: Boolean = false): TrayFace =
    TrayFace(trayPicture(kind, frame), trayStatusText(kind, status), nearby)

/**
 * Hands each face to the tray whole: its picture (only when it is another one), its tooltip and its menu, in that
 * one step, so the tray is never given the words of one state beside the picture of another. What is given last is
 * what stands: the tray tells the desktop again at rest (eu-desk FamilyTray, `settle`), because Ubuntu's tray only
 * notes a change that comes while it is still asking about the one before, and that left a frame of the animation
 * up under "record carried" (Jim, 2026-12-24).
 */
internal class TrayLane(private val tray: FamilyTray, private val menu: (TrayFace) -> List<FamilyTray.Item>) {
    private var picture: String? = null

    @Synchronized fun show(face: TrayFace) {
        if (face.picture != picture) TrayPictures.of(face.picture)?.let { tray.setIcon(it); picture = face.picture }
        tray.setTooltip("eusync: ${face.statusLine}")
        tray.setMenu(menu(face))
    }
}

/** What closing eusync's window does. */
internal enum class WindowClose { TO_TRAY, QUIT }

/**
 * eusync lives in the tray, and its icon is what tells the person it is running (docs/FAMILY_UI.md §22). So closing
 * the window puts it there; but where no tray icon can show at all ([noTrayAtAll]: neither the family's icon nor
 * Java's plain one stands), closing QUITS: nothing goes on that cannot be seen (Jim, 2026-12-23).
 */
internal fun closeDoes(noTrayAtAll: Boolean): WindowClose = if (noTrayAtAll) WindowClose.QUIT else WindowClose.TO_TRAY

/** Said in the window while no tray icon can show. */
internal const val NO_TRAY_WORDS = "No tray icon can show on this desktop, so eusync stops when this window is closed. On GNOME, the AppIndicator extension shows tray icons."

private val troubleTold = java.util.concurrent.atomic.AtomicBoolean(false)

/** A carrier must not stop carrying because of an icon: whatever goes wrong here is written down (once) and goes no further. */
private fun guarded(act: () -> Unit) {
    try { act() } catch (e: Throwable) {
        if (troubleTold.compareAndSet(false, true)) Forensics.note("tray: ${e.javaClass.simpleName}: ${e.message}")
    }
}

/** The menu, top to bottom: what is up (unclickable) first, then what can be done. */
internal fun trayMenu(
    statusLine: String,
    nearby: Boolean,
    onQuickSync: () -> Unit,
    onFullCheck: () -> Unit,
    onSendClipboard: () -> Unit,
    onSendFile: () -> Unit,
    onToggleWindow: () -> Unit,
    onQuit: () -> Unit,
): List<FamilyTray.Item> = buildList {
    add(FamilyTray.Item.Line(statusLine))
    add(FamilyTray.Item.Action("Quick sync", run = onQuickSync))
    add(FamilyTray.Item.Action("Full check", run = onFullCheck))
    if (nearby) {
        add(FamilyTray.Item.Action("Send clipboard to phone", run = onSendClipboard))
        add(FamilyTray.Item.Action("Send a file to phone\u2026", run = onSendFile))
    }
    add(FamilyTray.Item.Action("Show / hide window", run = onToggleWindow))
    add(FamilyTray.Item.Action("Quit", run = onQuit))
}

/**
 * The state pictures as the desktop takes them, each made once. They are white on
 * nothing already, so they go as they are, soft edges and all. (The family's bitone, TrayMark.pixmaps, is for solid marks; at a
 * bar's 16 points it breaks the plane's thin lines into specks.) Black on a light panel.
 */
internal object TrayPictures {
    private val made = java.util.concurrent.ConcurrentHashMap<String, List<Pixmap>>()

    fun of(name: String, light: Boolean = PanelTone.light()): List<Pixmap>? =
        made[name + light] ?: TrayMark.resource("/$name", TrayPictures::class.java)?.let { img ->
            TrayMark.SIZES.map { TrayMark.pixmap(fitted(img, it, light)) }
        }?.also { made[name + light] = it }

    /** [img] at [size], every point the average of what it covers: scaled by the desktop itself, the plane came out jagged. */
    private fun fitted(img: BufferedImage, size: Int, light: Boolean): BufferedImage {
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val side = img.width.toDouble() / size
        for (ty in 0 until size) for (tx in 0 until size) {
            var cover = 0.0
            for (y in (ty * side).toInt() until minOf(img.height, ceil((ty + 1) * side).toInt())) for (x in (tx * side).toInt() until minOf(img.width, ceil((tx + 1) * side).toInt())) {
                val w = (minOf(x + 1.0, (tx + 1) * side) - maxOf(x.toDouble(), tx * side)) * (minOf(y + 1.0, (ty + 1) * side) - maxOf(y.toDouble(), ty * side))
                cover += w * (img.getRGB(x, y) ushr 24)
            }
            out.setRGB(tx, ty, ((cover / (side * side)).roundToInt().coerceIn(0, 255) shl 24) or if (light) 0 else 0xFFFFFF)
        }
        return out
    }
}
