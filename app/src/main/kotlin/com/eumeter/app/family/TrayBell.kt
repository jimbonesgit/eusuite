package com.eumeter.app.family

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import com.eumeter.app.data.launcher.Euhome
import com.eumeter.common.NotifBell
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * THE BELL (Jim, 2026-11-18): a history of notifications as a drop-down
 * on tap, never forced — across eumeter, room or not.
 *
 * ONE OWNER PER PART (Jim, 2026-11-20: "why is it being controlled in both
 * eumessages and eumeter by different switches — that's exactly the
 * nonsensical redundancy we are trying to trim"):
 *  - EVERY SWITCH is here, in eumeter: Settings › Notifications ("The bell
 *    keeps", "Emails count as messages", "Notifications only in the bell")
 *    and the bell's own Messages / Everything choice. Device behaviour, not
 *    the record: kept in this phone's prefs, never synced.
 *  - THE LISTENING is euhome's (eumeter holds no special access, ever): its
 *    notification listener keeps the bell and takes down what shows only in
 *    the bell. eumeter pushes the switches to euhome's HOME_SEAM provider on
 *    every change AND on every read, so euhome always has the latest and
 *    acts on them while eumeter isn't running. A room's "only in the bell"
 *    reaches euhome by FamilyAnnouncer's broadcast — no second switch.
 *  - eumeter reads the bell as a WINDOW (euhome's `bell`): shown, kept
 *    nowhere in eumeter — eumeter still reads no notification itself.
 *
 * AT THE TOP BAR, BUT ONLY WHILE IN USE (Jim, 2026-11-22: "only show it
 * when anything that might use it is on, otherwise it's just dead ass space
 * wasted"; 2026-11-19 it was always there): it takes no space at all unless
 * it keeps or holds something, a room asks for it, or it still holds what
 * came (ui-core BellState.shows). Red,
 * with the way to fix it, when euhome is missing, too old, has no
 * notification access or isn't hearing — while the bell is in use. Asking
 * every few seconds is also the watchdog: euhome asks Android to bind its
 * listener again when it has been let go.
 */
object TrayBellModel {
    data class Item(val id: Long, val pkg: String, val app: String, val title: String, val text: String, val at: Long)

    /** Why the bell can't hear. */
    enum class Problem { NO_EUHOME, OLD_EUHOME, NO_ACCESS, NOT_LISTENING }

    data class State(
        val settings: NotifBell.Settings, val onlyInBell: Boolean, val since: Long, val room: String,
        val items: List<Item>, val problem: Problem?,
    ) {
        /** The bell keeps nothing now. */
        val off: Boolean get() = settings.keep == NotifBell.KEEP_OFF && !onlyInBell
    }

    /** euhome's "what came while you were in Work" opens the drop-down (MainActivity sets it). */
    const val EXTRA_OPEN_BELL = "com.eumeter.app.OPEN_BELL"
    val openRequest = MutableStateFlow(false)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("family-bell", Context.MODE_PRIVATE)
    /** When the bell was last opened on this phone: the count is what came after. */
    fun seenAt(ctx: Context): Long = prefs(ctx).getLong("seenAt", 0L)
    fun markSeen(ctx: Context) {
        val now = System.currentTimeMillis()
        prefs(ctx).edit().putLong("seenAt", now).apply()
        // euhome too: what was looked over here is not brought back one by one when holding ends (euhome Bell.afterward)
        val app = ctx.applicationContext
        Thread { runCatching { app.contentResolver.call(Euhome.NOTIFS_URI, "bellSeen", now.toString(), null) } }.start()
    }

    // ── the switches (this phone's) ───────────────────────────────────────

    private val _settings = MutableStateFlow<NotifBell.Settings?>(null)

    /** The switches as they stand, for Compose. */
    fun settingsFlow(ctx: Context): StateFlow<NotifBell.Settings?> { settings(ctx); return _settings }

    fun settings(ctx: Context): NotifBell.Settings =
        _settings.value ?: NotifBell.Settings.parse(prefs(ctx).getString("settings", null)).also { _settings.value = it }

    /** Saved here and told to euhome at once (off the main thread). */
    fun setSettings(ctx: Context, s: NotifBell.Settings) {
        prefs(ctx).edit().putString("settings", s.format()).apply()
        _settings.value = s
        val app = ctx.applicationContext
        Thread { push(app) }.start()
    }

    /** Blocking: tells euhome the switches. False when euhome can't be told (absent, too old). */
    fun push(ctx: Context): Boolean = runCatching {
        ctx.contentResolver.call(Euhome.NOTIFS_URI, "bellSettings", settings(ctx).format(), null) != null
    }.getOrDefault(false)

    // ── the window ────────────────────────────────────────────────────────

    private val labels = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun label(ctx: Context, pkg: String): String = labels.getOrPut(pkg) {
        runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    /** Blocking: the bell now — read from euhome, the switches told on the way. Never throws. */
    fun read(ctx: Context): State {
        val s = settings(ctx)
        val roomAsks = FamilyAnnouncer.latest.onlyInBellNow
        fun absent(p: Problem) = State(s, NotifBell.onlyInBell(s, roomAsks), 0L, "", emptyList(), p)
        if (!Euhome.installed(ctx)) return absent(Problem.NO_EUHOME)
        val b = runCatching { ctx.contentResolver.call(Euhome.NOTIFS_URI, "bell", s.format(), null) }.getOrNull()
            ?: return absent(Problem.OLD_EUHOME)      // a new euhome always answers, granted or not
        val items = runCatching {
            val a = JSONArray(b.getString("items") ?: "[]")
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                val pkg = o.optString("pkg")
                Item(o.optLong("id"), pkg, label(ctx, pkg), o.optString("title"), o.optString("text"), o.optLong("at"))
            }
        }.getOrDefault(emptyList())
        val problem = when {
            !b.getBoolean("granted", true) -> Problem.NO_ACCESS
            !b.getBoolean("listening", true) -> Problem.NOT_LISTENING
            else -> null
        }
        return State(s, b.getBoolean("onlyInBell"), b.getLong("since"), b.getString("room").orEmpty(), items, problem)
    }

    /** Hands one to euhome, which opens it where it came from (explicit, HOME_SEAM only). */
    fun open(ctx: Context, id: Long) = runCatching {
        ctx.startActivity(Intent().setClassName(Euhome.PACKAGE, "com.eumeter.euhome.BellOpenActivity")
            .putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    fun clear(ctx: Context) { runCatching { ctx.contentResolver.call(Euhome.NOTIFS_URI, "bellClear", null, null) } }

    /** The way to fix [p], when there is one: euhome's grant, or its screen. */
    fun fix(ctx: Context, p: Problem): Boolean = when (p) {
        Problem.NO_EUHOME -> false
        Problem.NO_ACCESS -> Euhome.askQuickGrant(ctx, "notifs")
        Problem.OLD_EUHOME, Problem.NOT_LISTENING -> Euhome.open(ctx)
    }

    fun problemText(p: Problem): String = when (p) {
        Problem.NO_EUHOME -> "The bell needs euhome, the small family app that holds notification access for eumeter. It isn't installed."
        Problem.OLD_EUHOME -> "euhome is too old to keep the bell. Install the new euhome."
        Problem.NO_ACCESS -> "euhome has no notification access, so nothing reaches the bell. Tap to allow it."
        Problem.NOT_LISTENING -> "euhome isn't hearing notifications right now. Tap to open it, which usually wakes it."
    }
}

private fun TrayBellModel.State.shared(ctx: Context) = com.eumeter.ui.bell.BellState(
    settings, onlyInBell, since, room,
    items.map { com.eumeter.ui.bell.BellItem(it.id, it.pkg, it.app, it.title, it.text, it.at) },
    problem?.let { TrayBellModel.problemText(it) },
    problem?.let { fixLabel(it) },
)

private fun fixLabel(p: TrayBellModel.Problem): String? = when (p) {
    TrayBellModel.Problem.NO_EUHOME -> null
    TrayBellModel.Problem.NO_ACCESS -> "Allow"
    else -> "Open euhome"
}

/** The bell on home's header and the room banner: ui-core's shared bell, read from euhome. */
@Composable
fun TrayBell(tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, size: Dp = 48.dp) {
    val ctx = LocalContext.current
    var state by remember { mutableStateOf<TrayBellModel.State?>(null) }
    var poke by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val told by FamilyAnnouncer.told.collectAsState()
    LaunchedEffect(poke, told.onlyInBellNow) {
        // read while eumeter is in front: every few seconds, cheaply
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                state = withContext(Dispatchers.IO) { TrayBellModel.read(ctx) }
                delay(4_000)
            }
        }
    }
    // before the first answer: the switches as they stand, nothing wrong said yet
    val s = state ?: TrayBellModel.State(TrayBellModel.settings(ctx), false, 0L, "", emptyList(), null)
    var open by remember { mutableStateOf(false) }
    val asked by TrayBellModel.openRequest.collectAsState()
    LaunchedEffect(asked) { if (asked) { TrayBellModel.openRequest.value = false; open = true; poke++; TrayBellModel.markSeen(ctx) } }
    var seenAt by remember { mutableStateOf(TrayBellModel.seenAt(ctx)) }
    // red only while the bell is in use (or a room asks for it) and can't hear
    val inUse = !s.off || FamilyAnnouncer.latest.onlyInBellNow
    com.eumeter.ui.bell.BellButton(
        state = s.shared(ctx),
        seenAt = seenAt,
        inUse = inUse,
        open = open,
        onOpen = { open = true; poke++; TrayBellModel.markSeen(ctx) },
        onDismiss = { open = false; seenAt = TrayBellModel.seenAt(ctx) },
        onKeep = { k ->
            val next = s.settings.copy(keep = k)
            state = s.copy(settings = next)
            TrayBellModel.setSettings(ctx, next); poke++
        },
        onOrb = { on ->
            val next = s.settings.copy(orb = on)
            state = s.copy(settings = next)
            TrayBellModel.setSettings(ctx, next)
        },
        onItem = { open = false; TrayBellModel.open(ctx, it.id); poke++ },
        onClear = {
            open = false
            state = s.copy(items = emptyList())
            Thread { TrayBellModel.clear(ctx) }.start()
        },
        onFix = { open = false; s.problem?.let { TrayBellModel.fix(ctx, it) } },
        ago = { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() },
        clock = { clock(ctx, it) },
        tint = tint, size = size,
    )
}

/**
 * SETTINGS › NOTIFICATIONS: ui-core's shared section, kept in this phone's
 * prefs and told to euhome.
 */
@Composable
fun NotificationsSettings() {
    val ctx = LocalContext.current
    val s by TrayBellModel.settingsFlow(ctx).collectAsState()
    val now = s ?: TrayBellModel.settings(ctx)
    val problem by produceState<TrayBellModel.Problem?>(null, now) {
        value = withContext(Dispatchers.IO) { TrayBellModel.read(ctx).problem }
    }
    val p = problem
    com.eumeter.ui.bell.BellSettingsSection(
        now = now,
        onSet = { TrayBellModel.setSettings(ctx, it) },
        intro = "The bell is the one quiet place for notifications you don't want popping up: from any app, of any kind. " +
            "It sits at the top of home only while something here is on, and stays quiet unless you ask it for a count. " +
            "What it holds stays on this phone, two weeks at most; clear it from the bell. euhome does the listening; eumeter reads no notification itself.",
        onlyAbout = "Nothing pops up or makes a sound: every notification is taken down as it comes and held in the bell, and the phone is kept on do-not-disturb. " +
            "Ringing calls and alarms are never held: they ring as your do-not-disturb allows. Media, navigation and timers stay where they are. " +
            "When it ends, one notification says what came. A room can ask for this during its sessions, in its own settings.",
        problem = p?.let { TrayBellModel.problemText(it) },
        fixLabel = p?.let { fixLabel(it) },
        onFix = { p?.let { TrayBellModel.fix(ctx, it) } },
    )
}

private fun clock(ctx: Context, t: Long): String = com.eumeter.look.EuClock.phrase(android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(t)))
