package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.DesktopTimers
import com.eumeter.desktop.store.RecentActions
import com.eumeter.look.EuLabel

/**
 * WHAT EVERY WINDOW OF THIS EUMETER SHARES (docs/SHARED_TABS.md §31). A tab of eumeter's can stand in another family
 * app's strip: it is then drawn by a second [MainScaffold] in a window of its own, over that app's page, in this same
 * program. The record is open once (one [DesktopStore], one per room folder), and so is everything a tab knows about
 * itself: the maps below are keyed by the tab, not by the window it happens to be in, so a tab goes and comes back with
 * its screen, its trail, its caret and its half-written form.
 *
 * The window with the strip ([MainScaffold] without `lent`) keeps the engines: timers, reminders, resets, routines and
 * every door of the family's. It stays composed while eumeter runs, shown or not.
 */
class Shell(val store: DesktopStore) {
    /** One store per room folder, for the session, and the name each was entered under. */
    val roomStores = mutableMapOf<String, DesktopStore>()
    val roomNames = mutableMapOf<String, String>()
    val recent = RecentActions()

    // ── a tab ("workspace"), by its number; App.kt says what each is ──
    var nextWsId = 2
    val wsTabs = mutableMapOf<Int, Tab>()
    val wsTitles = mutableStateMapOf<Int, String>()
    val wsTitleTabs = mutableStateMapOf<Int, Tab>()
    val wsRoomKeys = mutableMapOf<Int, String?>()
    val wsTrails = mutableMapOf<Int, BackTrail>()
    val wsDrawers = mutableMapOf<Int, String?>()
    val wsNotes = mutableMapOf<Int, String>()
    val wsDeep = mutableMapOf<Int, Pair<Tab, String>>()
    val wsKeeps = mutableMapOf<Int, MutableMap<String, String>>()
    /** The tab's name in the family's tab words: the same in every run, so one pinned elsewhere is found again. */
    val wsUids = mutableMapOf<Int, String>()

    /** The saveable state of every tab's screens (set by the window with the strip). */
    var tabStates: SaveableStateHolder? = null
    /** The timers' one keeper (set by the window with the strip). */
    var timers: DesktopTimers? = null

    /** The tabs standing in another app, and where in the strip each stood. */
    val lent = mutableStateListOf<Int>()
    val stoodAt = mutableMapOf<Int, Int>()
    /** The Home tab that stands in while the strip has none of its own: never written down, and gone when one comes back, unless it was used. */
    var standIn: Int? = null
    /** Which window draws a tab right now: the other waits until it has let go (a tab's saved state has one reader). */
    val drawnBy = mutableStateMapOf<Int, EuPage>()

    /** The windows up, and the one the person used last: where they are, for the family's context and the timers. */
    val pages = mutableStateListOf<EuPage>()
    var front by mutableStateOf<EuPage?>(null)

    // ── the strip's own acts, set by the window that has it ──
    /** Takes tab out of the strip (it has gone to another app); false: it isn't in it. */
    var takeOut: (Int) -> Boolean = { false }
    /** Puts a lent tab back where it stood and turns to it. */
    var putBack: (Int) -> Unit = {}
    /** A lent tab was closed where it stood. */
    var closedAway: (Int) -> Unit = {}
    /** A tab made from a link of ours ([linkOf]), not turned to; null: the link names nothing here. */
    var openFor: (EuLink) -> Int? = { null }
    /** Turns to a tab of the strip. */
    var turnTo: (Int) -> Unit = {}
    /** The open tabs are written down (a restart brings them back). */
    var persist: () -> Unit = {}
    /** Every tab there is, in the strip and lent. */
    var all: () -> List<Int> = { emptyList() }
    /** Opens a note or a cabinet in a tab of the strip without turning to it. */
    var openAside: (noteUid: String?, drawerUid: String?, title: String, roomKey: String?) -> Unit = { _, _, _, _ -> }

    fun uidOf(ws: Int): String = wsUids.getOrPut(ws) { "t-" + java.util.UUID.randomUUID().toString().replace("-", "").take(24) }
    fun wsOf(uid: String): Int? = wsUids.entries.firstOrNull { it.value == uid }?.key

    /** What a tab is called: its screen's own title, else its room, else the screen's name. */
    fun titleOf(ws: Int): String {
        val t = wsTabs[ws] ?: Tab.HOME
        return wsTitles[ws]?.takeIf { wsTitleTabs[ws] == null || wsTitleTabs[ws] == t }
            ?: wsRoomKeys[ws]?.let { roomNames[it] } ?: t.label
    }

    /** A tab as a family link: what opens the same again ([openFor]) where the tab itself is gone. */
    fun linkOf(ws: Int): String {
        val t = wsTabs[ws] ?: Tab.HOME
        val room = wsRoomKeys[ws]?.let { roomStores[it]?.roomUid }?.takeIf { it.isNotBlank() }
        val note = wsNotes[ws]?.takeIf { t == Tab.STANDING }
        val drawer = wsDrawers[ws]?.takeIf { t == Tab.HOME }
        return EuLink(
            EuApps.EUMETER.name,
            kind = if (note != null) "note" else if (drawer != null) KIND_CABINET else KIND_SCREEN,
            id = note ?: drawer ?: t.name.lowercase(),
            params = if (room != null) mapOf(ROOM to room) else emptyMap(),
        ).format()
    }

    companion object {
        const val KIND_CABINET = "cabinet"
        const val KIND_SCREEN = "screen"
        const val ROOM = "room"
    }
}

/** One window of eumeter's: the one with the strip, or a lent tab's. */
class EuPage(val lent: Int?, val keys: WindowKeys) {
    /** The room open in it, as it changes. */
    var room by mutableStateOf<OpenRoomHandle?>(null)
    var goTo: (Tab) -> Unit = {}
    /** Leaves the room [uid], if it stands in it (the room was deleted or left). */
    var leaveIf: (String) -> Unit = {}
    /** Opens an eumeter link in the tab it is in (the home grid's; eumeter's own link tiles). */
    @Volatile var openLink: ((EuLink) -> Boolean)? = null
}

/** The window this is drawn in; null outside eumeter's shell (a test's lone screen). */
val LocalEuPage = staticCompositionLocalOf<EuPage?> { null }

/**
 * A NOTE IS OPEN FOR WRITING ONCE. Two tabs may name the same note; in one window only the tab in front draws its
 * editor, and with a tab in another app both could. Two editors over one note would each save over the other's words,
 * so the second says where the note is and offers to go there.
 */
object WrittenIn {
    internal val at = mutableStateMapOf<String, EuPage>()
}

@Composable
fun WrittenOnce(key: String, content: @Composable () -> Unit) {
    val me = LocalEuPage.current ?: return content()
    val holder = WrittenIn.at[key]
    if (holder == null || holder === me) {
        DisposableEffect(key, me) {
            if (WrittenIn.at[key] == null) WrittenIn.at[key] = me
            onDispose { if (WrittenIn.at[key] === me) WrittenIn.at.remove(key) }
        }
        // (two windows asking in one frame: the first to be there has it)
        content()
        return
    }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("This note is open in another of your tabs.", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(onClick = {
            val away = holder.lent
            if (away != null) com.eumeter.desktop.FamilyDoor.bringHome(away) else com.eumeter.desktop.FamilyDoor.comeForward()
        }) { EuLabel(if (holder.lent != null) "Bring it back here" else "Go to it") }
    }
}

/** A tab of eumeter's in another family app's strip: its page, over that app's. */
@Composable
fun LentPage(shell: Shell, ws: Int, keys: WindowKeys) {
    androidx.compose.runtime.CompositionLocalProvider(LocalWindowKeys provides keys) {
        EumeterTheme { TextFocusTracker { MainScaffold(shell.store, onRelink = {}, shell = shell, lent = ws) } }
    }
}
