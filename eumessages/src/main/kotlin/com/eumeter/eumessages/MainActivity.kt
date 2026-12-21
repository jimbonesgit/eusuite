package com.eumeter.eumessages

import com.eumeter.look.EuMenuItem
import com.eumeter.look.EuDeleteIcon
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSection
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSwitchRow
import com.eumeter.eumessages.signal.SignalLink
import com.eumeter.eumessages.signal.SignalWords
import com.eumeter.eumessages.web.WaWeb
import com.eumeter.look.EuTopBar
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.MoveToInbox
import androidx.compose.material.icons.outlined.Palette
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.rememberEuSettingsState
import androidx.compose.material.icons.outlined.Share
import com.eumeter.look.EuViewPick
import com.eumeter.look.EuViewRow
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Badge
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.eumeter.common.Reactions
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.Date

/** "Go to what is unread": what a round's notification asks for. */
private const val ROUND = -2L

class MainActivity : ComponentActivity() {
    /** Notification access, re-read every time the app comes forward (the grant is given in system settings). */
    private val access = mutableStateOf(false)
    /**
     * What another app shared in, until it is dealt with. Held for the process, not the activity: turning the
     * phone while picking where a shared picture goes used to drop it without a word.
     */
    private val shared get() = sharedIn
    /** The conversation a tapped notification asks for, until the screen has gone there. */
    private val goTo = mutableStateOf(-1L)
    /** What a long press on the icon asked for ("new", "search"), until the screen has gone there. */
    private val want = mutableStateOf("")
    /** The words after an act — the family's chip (eu-look EuChip), with its Undo where there is one. */
    private val chips = com.eumeter.look.EuChips()

    /**
     * ONE BACK = ONE STEP (2026-11-18, the fix eufiles found first). Android
     * hands Back to the window as a key; Compose reads an unconsumed Back key
     * as "move focus out" (Key.Back -> FocusDirection.Exit), so while anything
     * on screen held keyboard focus (a text field after its keyboard closed, a
     * focusable list) the first Back only dropped that focus. Back goes
     * straight to the back handlers here. A showing soft keyboard still takes
     * Back first: the IME sees the key before the window does.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.eumeter.look.euBarsAtStart(this)
        super.onCreate(savedInstanceState)
        val store = Store.get(this)
        Notifier.attach(this)
        Look.load(this)
        Later.arm(this)
        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            val look by Look.state.collectAsState()
            // the clock and battery at the top follow the app's own dark or light, not the phone's
            val dark = isDark(look)
            // the bars' icons follow the app's own dark or light from the first frame (eu-look EuBars)
            com.eumeter.look.EuBars(this@MainActivity, dark)
            EuTheme(look) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // the family's own status bar while the clock is hidden (eu-look/android EuClockBar)
                    com.eumeter.look.EuClockBar(window) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalChips provides chips) {
                        App(store, access.value, ::askAccess, shared.value, { shared.value = it }, goTo.value, want.value, { want.value = "" }) { goTo.value = -1 }
                    }
                    }
                }
            }
        }
        if (savedInstanceState == null) takeShare(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeShare(intent) }

    @Suppress("DEPRECATION")
    private fun takeShare(intent: Intent?) {
        intent?.getLongExtra(Notifier.EXTRA_CONV, -1)?.takeIf { it >= 0 }?.let { goTo.value = it; return }
        // A FAMILY LINK to a conversation (eu://eumessages/thread/<pkg>|<key>): from a
        // tile on eumeter's home, a note, another app. By the app's own key, so a
        // link made on one device finds the same person on another.
        com.eumeter.seam.EuSeam.linkOf(intent, com.eumeter.common.EuApps.EUMESSAGES)?.let { link ->
            if (link.kind == LINK_THREAD) {
                val store = Store.get(this)
                lifecycleScope.launch {
                    val id = withContext(Dispatchers.IO) {
                        val (pkg, key) = link.id.split('|', limit = 2).let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
                        store.convByKey(pkg, key)?.id
                    }
                    if (id != null) goTo.value = id
                    else chips.say("${link.title()} isn't in eumessages on this phone yet")
                }
            }
            return
        }
        if (intent?.getBooleanExtra(Notifier.EXTRA_ROUND, false) == true) { goTo.value = ROUND; return }
        // a long press on the icon (res/xml/shortcuts.xml): New message, Unread, Search
        when (intent?.action) {
            ACTION_NEW -> { want.value = "new"; return }
            ACTION_SEARCH -> { want.value = "search"; return }
            ACTION_UNREAD -> { goTo.value = ROUND; return }
        }
        // "Text this number" from anywhere (sms:/smsto: — the SMS app answers these): its conversation, the words as its draft
        val scheme = intent?.data?.scheme?.lowercase()
        if ((intent?.action == Intent.ACTION_SENDTO || intent?.action == Intent.ACTION_VIEW) && scheme in setOf("sms", "smsto", "mms", "mmsto")) {
            val to = intent!!.data!!.schemeSpecificPart.substringBefore('?').split(',', ';').firstOrNull()?.trim().orEmpty()
            val body = intent.getStringExtra("sms_body") ?: intent.getStringExtra(Intent.EXTRA_TEXT)
            if (to.isNotEmpty()) {
                val store = Store.get(this)
                lifecycleScope.launch {
                    val id = withContext(Dispatchers.IO) {
                        val id = Sms.convFor(this@MainActivity, store, to)
                        if (!body.isNullOrBlank()) store.conv(id)?.let { c -> store.setDraft(id, listOf(c.draft, body).filter { it.isNotBlank() }.joinToString("\n")) }
                        id
                    }
                    goTo.value = id
                }
            }
            return
        }
        val uris: List<Uri> = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> return
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        // shared straight to one of eumessages' own conversation shortcuts: the words become that conversation's draft
        val target = Notifier.convOfShortcut(intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID))
        if (target >= 0 && text != null && uris.isEmpty()) {
            val store = Store.get(this)
            lifecycleScope.launch {
                withContext(Dispatchers.IO) { store.conv(target)?.let { c -> store.setDraft(target, listOf(c.draft, text).filter { it.isNotBlank() }.joinToString("\n")) } }
                goTo.value = target
            }
            return
        }
        if (uris.isEmpty()) { shared.value = text?.let { Shared.Text(it) }; return }
        shared.value = Shared.Reading
        val store = Store.get(this)
        lifecycleScope.launch {
            // A chat an app exported is brought in. Anything else that was shared (a picture, a video, a file) is
            // something to SEND: the person picks the conversation and it is handed to that conversation's app.
            // (A shared photo used to end in "Not a chat export".)
            shared.value = withContext(Dispatchers.IO) {
                runCatching { readExport(applicationContext, store, uris) }.getOrNull()
                    ?: Pictures.hold(applicationContext, uris).takeIf { it.isNotEmpty() }?.let { Shared.Files(it, text) }
            } ?: text?.let { Shared.Text(it) } ?: Shared.NotAnExport
        }
    }

    override fun onStart() {
        super.onStart()
        HomeOpened.times.value++
    }

    override fun onResume() {
        super.onResume()
        access.value = InboxService.enabled(this)
        InboxService.wake(this)
        com.eumeter.eumessages.signal.SignalLink.wake(this)
    }

    private fun askAccess() {
        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            .onFailure { chips.say("Android's notification access page didn't open. It is in the phone's Settings: search there for “notification access”.") }
    }

    companion object {
        private val sharedIn = mutableStateOf<Shared?>(null)
        const val ACTION_NEW = "com.eumeter.eumessages.NEW"
        const val ACTION_UNREAD = "com.eumeter.eumessages.UNREAD"
        const val ACTION_SEARCH = "com.eumeter.eumessages.SEARCH"
    }
}

// ── the app: home (list or grid) → thread, settings ─────────────────────────

/** Where the person is. Each screen is drawn from its own value, so one can fade out while the next comes in. */
private sealed interface Scr {
    data object Reading : Scr
    data class Import(val shared: Shared.Export) : Scr
    /** [shared]: words ([Shared.Text]) or files ([Shared.Files]) on their way to a conversation the person picks. */
    data class Pick(val shared: Shared) : Scr
    data class Thread(val id: Long) : Scr
    data object Settings : Scr
    data object Compose : Scr
    data object Mirror : Scr
    /** WhatsApp's own web page (web/WaWebScreen), at conversation [id]; -1 = at its list. */
    data class WaPage(val id: Long) : Scr
    data object Home : Scr
}

@Composable
private fun App(store: Store, access: Boolean, askAccess: () -> Unit, shared: Shared?, setShared: (Shared?) -> Unit, goTo: Long, want: String, wanted: () -> Unit, wentThere: () -> Unit) {
    var threadId by rememberSaveable { mutableStateOf(-1L) }
    /** What the thread opens AT: the words of the search that led to it ("" = its newest message), and which opening this is. */
    var threadFind by rememberSaveable { mutableStateOf("") }
    var threadOpening by rememberSaveable { mutableStateOf(0) }
    val thread = threadId
    /** …or the one message it opens at (Sent, Reactions, Pictures…; -1 = none). */
    var threadAt by rememberSaveable { mutableStateOf(-1L) }
    /** Every way into a thread comes through here, so an earlier search never follows a later opening. */
    fun openThread(id: Long, find: String = "", at: Long = -1) { threadFind = find; threadAt = at; threadOpening++; threadId = id }
    var settings by rememberSaveable { mutableStateOf(false) }
    /** Where Settings opens when the setup card sent the person there: 0 = its top, 1 = Text messages, 2 = Signal, 3 = WhatsApp's own page. */
    var settingsAt by rememberSaveable { mutableStateOf(0) }
    var composing by rememberSaveable { mutableStateOf(false) }
    var mirror by rememberSaveable { mutableStateOf(false) }
    /** WhatsApp's page over whatever is open: -2 = not shown, -1 = its list, else the conversation it is at. */
    var waPage by rememberSaveable { mutableStateOf(-2L) }
    /** On the Email side (when mail shows as two sides); New there writes a mail. */
    var emailSide by rememberSaveable { mutableStateOf(false) }
    var newMail by rememberSaveable { mutableStateOf(false) }
    var showUnread by remember { mutableStateOf(0) }
    LaunchedEffect(goTo) {
        if (goTo != -1L) waPage = -2
        if (goTo >= 0) { settings = false; composing = false; openThread(goTo); wentThere() }
        else if (goTo == ROUND) { settings = false; composing = false; threadId = -1; showUnread++; wentThere() }      // a round's notification: what is unread
    }
    // a long press on the icon: New message, Search
    var startSearch by remember { mutableStateOf(0) }
    LaunchedEffect(want) {
        if (want == "new") { settings = false; threadId = -1; newMail = false; composing = true }
        else if (want == "search") { settings = false; composing = false; threadId = -1; startSearch++ }
        if (want.isNotEmpty()) wanted()
    }
    val chips = LocalChips.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val look = LocalLook.current
    val holder = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize()) {
        // the person's picture behind everything, dimmed towards the theme's background so text stays readable
        if (look.wallpaperAt != 0L) {
            val wall by produceState<ImageBitmap?>(null, look.wallpaperAt) { value = withContext(Dispatchers.IO) { decode(Look.wallpaper(context), 2200) } }
            wall?.let {
                Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background.copy(alpha = look.wallpaperDim)))
            }
        }
        val scr: Scr = when {
            shared is Shared.Reading -> Scr.Reading
            shared is Shared.Export -> Scr.Import(shared)
            shared is Shared.Text || shared is Shared.Files -> Scr.Pick(shared)
            waPage >= -1 -> Scr.WaPage(waPage)
            thread >= 0 -> Scr.Thread(thread)
            mirror -> Scr.Mirror
            settings -> Scr.Settings
            composing -> Scr.Compose
            else -> Scr.Home
        }
        val body: @Composable (Scr) -> Unit = { s -> androidx.compose.runtime.CompositionLocalProvider(com.eumeter.eumessages.web.LocalWaPage provides { waPage = it }) {
            // what a screen remembers (its filters, where it was scrolled) is kept while the person is elsewhere
            holder.SaveableStateProvider(when (s) { is Scr.Thread -> "thread${s.id}"; is Scr.Import -> "import"; is Scr.Pick -> "pick"; is Scr.WaPage -> "wapage"; else -> s.toString() }) {
                when (s) {
                    Scr.Reading -> Quiet("Reading what was shared…", waiting = true)
                    is Scr.Import -> ImportScreen(store, s.shared) { id -> setShared(null); if (id != null) { settings = false; openThread(id) } }
                    is Scr.Pick -> Inbox(store, access, askAccess, { id ->
                        val what = s.shared
                        scope.launch {
                            if (what is Shared.Text) {
                                // the shared words join whatever was already being written there
                                withContext(Dispatchers.IO) { store.setDraft(id, listOf(store.conv(id)?.draft.orEmpty(), what.text).filter { it.isNotBlank() }.joinToString("\n")) }
                                setShared(null); openThread(id)
                            } else if (what is Shared.Files) {
                                // FILES: handed to the conversation's own app, attached; said either way, and what was
                                // shared is kept (the picker stays) when that app did not open
                                val conv = withContext(Dispatchers.IO) { store.conv(id) } ?: return@launch
                                val app = Pictures.targetOf(context, conv)?.let { appLabel(context, it) }
                                if (app == null) chips.say("eumessages is this phone's SMS app and can't send pictures by text yet. Pick a conversation in another app.")
                                else if (Pictures.handOff(context, conv, what.files, what.text.orEmpty())) {
                                    withContext(Dispatchers.IO) { Sending.handed(store, id, Pictures.handedLine(what.files, what.text.orEmpty())) }
                                    chips.say("Opened $app with it attached. Send it there.")
                                    setShared(null); openThread(id)
                                } else chips.say("$app didn't open, so nothing was sent. Pick again, or another conversation.")
                            }
                        }
                    }, {}, picking = { setShared(null) },
                        pickNote = if (s.shared is Shared.Files) "Pick a conversation: its own app opens with ${(s.shared as Shared.Files).files.let { f -> if (f.size == 1) "“${f[0].name}”" else "the ${f.size} files" }} attached, and you send it there." else null)
                    is Scr.Thread -> Thread(store, s.id, threadFind, threadAt, threadOpening, { openThread(it) }) { threadId = -1 }
                    Scr.Settings -> SettingsScreen(store, access, askAccess, { mirror = true }, at = settingsAt) { settings = false; settingsAt = 0 }
                    is Scr.WaPage -> {
                        val c by produceState<Conv?>(null, s.id) { value = withContext(Dispatchers.IO) { store.conv(s.id) } }
                        if (s.id < 0 || c != null) com.eumeter.eumessages.web.WaPage(c) { waPage = -2 }
                    }
                    Scr.Mirror -> Mirror(store, open = { openThread(it) }) { mirror = false }
                    Scr.Compose -> NewMessage(store, { composing = false; openThread(it) }, startWithMail = newMail) { composing = false }
                    Scr.Home -> Inbox(
                        store, access, askAccess, { openThread(it) }, { settings = true }, openAt = { id, msg -> openThread(id, at = msg) },
                        openFound = { id, q -> openThread(id, q) }, startSearch = startSearch,
                        openSettingsAt = { settingsAt = it; settings = true },
                        compose = {
                            // on the Email side New writes a mail: in eumail when it is here, else in eumessages' own mail window
                            val mailSide = emailSide && Eumail.effective(context, store) == MailView.Shows.TWO_SIDES
                            if (!(mailSide && Eumail.on(context) && Eumail.compose(context))) { newMail = mailSide; composing = true }
                        },
                        showUnread = showUnread, emailSide = emailSide, setSide = { emailSide = it },
                    )
                }
            }
        } }
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (look.motion) AnimatedContent(
                scr, label = "screen",
                transitionSpec = {
                    // going in slides from the right, coming home from the left; a short way, mostly a fade
                    val from = if (targetState is Scr.Home) -1 else 1
                    (fadeIn(tween(200)) + slideInHorizontally(tween(240)) { from * it / 10 }) togetherWith fadeOut(tween(110))
                },
            ) { body(it) } else body(scr)
        }
        // THE FAMILY'S CHIP, where eumeter shows it: bottom centre, 80 dp up (clear of a composer), above the keyboard
        com.eumeter.look.EuChipHost(
            LocalChips.current,
            lifeMs = HeldReads.HOLD_MS,
            modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(start = 16.dp, end = 16.dp, bottom = 80.dp),
        )
    }
    if (shared is Shared.NotAnExport) AlertDialog(
        onDismissRequest = { setShared(null) },
        title = { Text("That couldn't be read") },
        text = { Text("What was shared gave eumessages nothing it could open. It takes shared words, pictures and files (to send on to a conversation), and the chat file an app's own “Export chat” writes.") },
        confirmButton = { TextButton({ setShared(null) }) { EuLabel("OK") } },
    )
}

/**
 * Reads off the main thread, again whenever the store says something changed.
 *
 * [keep] names what is read so that the last answer is KEPT IN MEMORY for the next time the screen is drawn
 * (Jim, 2026-11-23: "responsiveness and like calm flows"). Every screen is composed afresh when it is come
 * back to, and each read used to start again from [initial]: coming home from a conversation the list was blank
 * for a moment, the chips arrived row by row and pushed it down, and a conversation opened onto an empty page.
 * With [keep] the screen draws at once with what it showed last, and the fresh read (as quick as before)
 * replaces it. Nothing is written anywhere: it is gone with the process, and with "Delete everything kept here".
 */
@Composable
internal fun <T> loaded(store: Store, vararg keys: Any?, initial: T, keep: String? = null, read: () -> T): T {
    val v by store.version.collectAsState()
    @Suppress("UNCHECKED_CAST")
    val start = if (keep != null && Kept.has(keep)) Kept.get(keep) as T else initial
    val state by produceState(start, v, *keys) {
        val r = withContext(Dispatchers.IO) { read() }
        if (keep != null) Kept.put(keep, r)
        value = r
    }
    return state
}

/** What the screens last showed ([loaded]'s keep): a few dozen answers, the least lately used dropped first. Memory only. */
internal object Kept {
    private val held = object : LinkedHashMap<String, Any?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any?>?) = size > 48
    }
    @Synchronized fun has(key: String) = held.containsKey(key)
    @Synchronized fun get(key: String): Any? = held[key]
    @Synchronized fun put(key: String, value: Any?) { held[key] = value }
    @Synchronized fun clear() = held.clear()
}

/** Counts each time eumessages comes to the front: the home works its apps' order out anew then, and not in between. */
internal object HomeOpened { val times = kotlinx.coroutines.flow.MutableStateFlow(0) }

/** Work that must finish though the screen that asked has gone (a draft written as a conversation is left). */
private val afterScreen = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

private val appLabels = java.util.concurrent.ConcurrentHashMap<String, String>()

// ── home ────────────────────────────────────────────────────────────────────

@Composable
private fun Inbox(
    store: Store, access: Boolean, askAccess: () -> Unit, open: (Long) -> Unit, openSettings: () -> Unit,
    picking: (() -> Unit)? = null, compose: () -> Unit = {}, showUnread: Int = 0,
    emailSide: Boolean = false, setSide: (Boolean) -> Unit = {},
    /** Settings at one of its parts (1 = Text messages, 2 = Signal, 3 = WhatsApp's own page): where the setup card's rows lead. */
    openSettingsAt: ((Int) -> Unit)? = null,
    /** A conversation a search found by a message: opened AT that message ([ThreadFind]). */
    openFound: (Long, String) -> Unit = { id, _ -> open(id) },
    /** Counts up when a long press on the icon asked for Search. */
    startSearch: Int = 0,
    /** While picking where something shared goes: what picking will do, said under the bar. */
    pickNote: String? = null,
    /** A conversation opened at one of its messages (a picture, something sent, a reaction). */
    openAt: (Long, Long) -> Unit = { id, _ -> open(id) },
) {
    val context = LocalContext.current
    val look = LocalLook.current
    val scope = rememberCoroutineScope()
    var chosenSource by rememberSaveable { mutableStateOf<String?>(null) }
    var archived by rememberSaveable { mutableStateOf(false) }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var later by rememberSaveable { mutableStateOf(false) }
    var space by rememberSaveable { mutableStateOf<String?>(null) }
    var content by rememberSaveable { mutableStateOf<String?>(null) }
    var communities by rememberSaveable { mutableStateOf(false) }
    /** Communities shown with every group (shared/Communities.kt). */
    var openedCommunities by rememberSaveable { mutableStateOf(listOf<String>()) }
    // HOW MAIL SHOWS (Settings, MailView.Shows): one place, two sides (this screen is one of them), or not here.
    val shows = loaded(store, initial = MailView.DEFAULT, keep = "shows") { Eumail.effective(context, store) }
    val onEmailSide = emailSide && shows == MailView.Shows.TWO_SIDES
    /** What eumessages itself holds that this list shows: messages, mail ([Rules.EMAILS]) or both (null). */
    val kind = MailView.kindFor(shows, onEmailSide)
    // THE HOME'S PLACES (shared/Places.kt): each app for itself, the shared inbox where it is on, All apps; the strip
    // at the top goes between them. Not while picking where something shared goes, nor on the Email side.
    val appRows = loaded(store, kind, initial = null as List<ByApp.Row>?, keep = "apps$kind") { Frame.rows(context, store, kind) }
    // the order by real use: worked out as eumessages comes to the front and then left alone, so that nothing moves
    // under the hand (ByApp.still); a place set by hand shows at once
    val opened by HomeOpened.times.collectAsState()
    @Suppress("UNCHECKED_CAST")
    val uses by produceState(Kept.get("uses$kind$opened") as? List<ByApp.Use>, kind, opened) {
        // (what was there stays on screen while the new order is read)
        val k = "uses$kind$opened"
        if (!Kept.has(k)) Kept.put(k, withContext(Dispatchers.IO) { store.uses(store.lastByApp(kind).map { it.pkg to it.time }) })
        value = Kept.get(k) as? List<ByApp.Use>
    }
    var hand by remember { mutableStateOf(store.byAppHand) }
    val order = remember(uses, hand, appRows) { val u = uses; val r = appRows; if (u == null || r == null) null else ByApp.still(ByApp.order(u, hand), r.map { it.pkg }) }
    val placesOn = picking == null && !onEmailSide
    /** The strip is there: there is at least one app to stand in it. */
    val stripOn = placesOn && order != null && (order.shown.isNotEmpty() || order.others.isNotEmpty())
    /** Not known yet which place this is: nothing is drawn under the bar for that moment (never the wrong place first). */
    val placing = placesOn && order == null
    var want by rememberSaveable { mutableStateOf(store.place) }
    val place = if (stripOn) Places.at(want, order!!, look.inbox) else Places.INBOX
    /** All apps is the place. */
    val byApp = place == Places.APPS
    /** The app whose own place this is. */
    val inApp = place.takeIf { Places.isApp(it) }
    /** One app's conversations: the app whose place this is; while picking, a chip of the list. */
    val source = inApp ?: chosenSource.takeIf { !stripOn }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // what the list searches: the typed words once typing pauses (each search reads every message; one per key
    // pressed piled up behind each other on a long history). Clearing is at once.
    var asked by remember { mutableStateOf(query) }
    LaunchedEffect(query) { if (query.isBlank()) asked = query else { delay(250); asked = query } }
    LaunchedEffect(startSearch) { if (startSearch > 0) searching = true }
    // "Unread" asked from outside (the widget, a notification): the shared inbox's unread where it is on; without it, All apps, whose orbs say where they are
    LaunchedEffect(showUnread) { if (showUnread > 0) { archived = false; later = false; space = null; chosenSource = null; content = null; communities = false; unreadOnly = look.inbox; want = if (look.inbox) Places.INBOX else Places.APPS } }
    val spaces = loaded(store, initial = emptyList(), keep = "spaces") { store.spaces() }
    // the groups the person made have a chip each; the communities, which the apps name, share one
    val ownSpaces = loaded(store, initial = emptyList(), keep = "ownSpaces") { store.spaces(own = true) }
    val hasCommunities = loaded(store, initial = false, keep = "hasCommunities") { store.hasCommunities() }
    val allSources = loaded(store, initial = emptyList(), keep = "sources") { store.sources() }
    // a mail app has a chip only while mail shows here by itself (Settings › Mail): it would list nothing otherwise
    val mailAlone = loaded(store, initial = false, keep = "mailAlone") { store.showEmails }
    val sources = allSources.filter { it.lastTime > 0 && (mailAlone || it.kind != Rules.EMAILS) }
    // an app that lately posted a message with its name and content held back, and has shown nothing since
    val hiding = allSources.filter { it.included && it.hiddenAt > it.lastTime && System.currentTimeMillis() - it.hiddenAt < DateUtils.DAY_IN_MILLIS }
    val archivedCount = loaded(store, initial = -1, keep = "archivedCount") { store.archivedCount() }
    val laterCount = loaded(store, initial = 0, keep = "laterCount") { store.laterCount() }
    val carried = loaded(store, initial = emptyMap(), keep = "carried") { store.contentCounts() }
    val carriedIn = loaded(store, inApp, initial = emptyMap()) { if (inApp == null) emptyMap() else store.contentCounts(inApp) }
    val held = loaded(store, initial = 0) { if (Later.holding(store)) store.held else 0 }
    val nextRound = loaded(store, initial = null as Long?) { if (Later.holding(store)) Later.nextRound(store.rounds, System.currentTimeMillis()) else null }
    // a search reaches everything eumessages holds, whichever side it was typed on (search is shared)
    // (the plain list is kept for the next drawing, and each of its conversations for its own opening: [loaded])
    val plainList = source == null && asked.isBlank() && !archived && !unreadOnly && space == null && !later && !communities
    val allHits = loaded(store, source, asked, archived, unreadOnly, space, later, kind, communities, initial = null as List<Hit>?, keep = if (plainList) "hits$kind" else null) {
        store.conversations(source, asked, archived, unreadOnly, space, later, if (asked.isNotBlank()) null else kind, communities)
            // "Unread N" opens the N it counted: a muted conversation is out of that total (Store.unreadCount), so it is
            // out of this list too. It keeps its grey count on its row in the inbox.
            .let { found -> if (unreadOnly && asked.isBlank()) found.filter { !it.conv.quiet } else found }
            .also { hs -> for (h in hs) Kept.put("conv${h.conv.id}", true to h.conv) }
    }
    // deleted and still within its chip's Undo: out of the list at once (Deleting)
    val deleting by Deleting.hidden.collectAsState()
    val heldHits = remember(allHits, deleting) { if (deleting.isEmpty()) allHits else allHits?.filter { it.conv.id !in deleting } }
    // conversations holding a message that did not go: said on the row, not only inside the thread
    val unsent = loaded(store, initial = emptySet<Long>(), keep = "unsent") { store.unsentConvs() }
    val setupPutAway = loaded(store, initial = true, keep = "setupPutAway") { store.setupPutAway }
    val chips = LocalChips.current
    // eumail's threads, asked over the seam when this list shows mail (nothing of them is kept here)
    val wantsMail = picking == null && (shows == MailView.Shows.ONE_PLACE || onEmailSide || query.isNotBlank()) &&
        source == null && !archived && !later && space == null && !communities
    // eumail's inbox, asked once whenever this side lists mail: the list's rows and the unread count both read it
    val mailCounted = picking == null && MailView.listsMail(shows, onEmailSide)
    // (asked over the seam only when eumail may have changed, not at every change here: askedOfEumail)
    val inboxAsIs = askedOfEumail(mailCounted, initial = emptyList<MailView.Thread>(), keep = if (mailCounted) "inboxMail" else null) { if (mailCounted) Eumail.inboxAsIs(context)?.first.orEmpty() else emptyList() }
    // a Mark all read waiting for its Undo shows its threads read at once (HeldRead): laid over what eumail said, no asking
    val inboxMail = loaded(store, inboxAsIs, initial = inboxAsIs) { Eumail.heldAsRead(context, inboxAsIs) }
    val searchedMail = askedOfEumail(wantsMail, asked, initial = emptyList<MailView.Thread>()) { if (wantsMail && asked.isNotBlank()) Eumail.search(context, asked) else emptyList() }
    val inboxShown = remember(inboxMail, unreadOnly) { inboxMail.filter { !unreadOnly || it.unread > 0 } }
    val mail = when {
        !wantsMail -> emptyList()
        asked.isNotBlank() -> searchedMail
        else -> inboxShown
    }
    // NO MAIL TWICE (both of Settings › Mail's switches on): a conversation taken from a mail app's notifications
    // steps aside where eumail's own row of that mail is listed (MailView.withoutDoubles; nothing is deleted)
    val doublesOf = when { !wantsMail -> emptyList(); asked.isNotBlank() -> searchedMail; else -> inboxMail }
    // the accounts eumail shows here: a notification that names another account is mail eumail cannot have, and stays
    val heldAccounts = askedOfEumail(mailCounted || wantsMail, initial = null as Set<String>?, keep = if (mailCounted || wantsMail) "heldAccounts" else null) { if (mailCounted || wantsMail) Eumail.heldAddresses(context) else null }
    val hits = remember(heldHits, doublesOf, heldAccounts) { heldHits?.let { h -> MailView.withoutDoubles(h, doublesOf, heldAccounts) { MailView.captured(it.conv) } } }
    // THE UNREAD COUNT FOR WHAT IS SELECTED: the Messages side counts messages, the Email side mail, one place both
    val unreadCount = loaded(store, shows, onEmailSide, inboxMail, heldAccounts, initial = 0, keep = "unread$shows$onEmailSide") {
        val doubles = if (inboxMail.isEmpty() || !mailCounted) 0 else store.conversations(null, "", archived = false, unreadOnly = true, kind = Rules.EMAILS)
            .count { !it.conv.quiet && MailView.captured(it.conv)?.let { c -> MailView.doubled(c, inboxMail, heldAccounts) } == true }
        MailView.unreadShown(shows, onEmailSide, store::unreadCount, inboxMail, doubles)
    }
    val hasEumail = loaded(store, initial = false, keep = "hasEumail") { Eumail.on(context) }
    // WHERE MAIL IS: the Email side, or the one place. The gear there has "Stop showing mail here" (both of
    // Settings › Mail's switches off, Undo in the chip), and whoever's mail was kept on from before mail became
    // off by default is told so once, with that same act beside it (Eumail.takeKeptHint).
    val mailHere = picking == null && (onEmailSide || shows == MailView.Shows.ONE_PLACE)
    var keptHint by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Eumail.noteKept(context, store) } }
    LaunchedEffect(mailHere) { if (mailHere && withContext(Dispatchers.IO) { Eumail.takeKeptHint(context, store) }) keptHint = true }
    // the Email side's order: the same bar and choices as the desktop (shared MailSortBar), kept in this app's prefs
    val mailSort = rememberMailSort(remember { Eumail.listMemory(context) })
    val shownMail = remember(mail, mailSort.value, onEmailSide, query) { if (onEmailSide && query.isBlank()) sortThreads(mail, mailSort.value) else mail }
    // one place: put together when the conversations or the mail change, not at every drawing of the list
    val mixed = remember(hits, mail, shows) { if (shows == MailView.Shows.ONE_PLACE && hits != null) MailView.mix(hits, mail) else emptyList() }
    // COMMUNITIES: each one's groups together under its name, where its newest group stands; a pinned group keeps its place on top
    fun community(h: Hit) = h.conv.takeIf { it.community && !it.pinned }?.let { it.pkg to it.space }
    val hitBlocks = remember(hits) { Communities.arrange(hits.orEmpty(), ::community) }
    val mixedBlocks = remember(mixed) { Communities.arrange(mixed) { r -> (r as? MailView.Row.Conv)?.let { community(it.item) } } }
    fun toggleCommunity(id: String) { openedCommunities = if (id in openedCommunities) openedCommunities - id else openedCommunities + id }
    val deliver = loaded(store, initial = false, keep = "deliver") { store.deliver }
    val roundsOn = loaded(store, initial = false, keep = "roundsOn") { store.roundsOn && store.roundTimes.isNotBlank() }
    val filtered = (source != null && inApp == null) || archived || unreadOnly || later || space != null || content != null || communities
    fun clear() { chosenSource = null; communities = false; archived = false; unreadOnly = false; later = false; space = null; content = null }
    /** To another place of the home: kept, so that eumessages opens where it was left. What narrowed the old place stays behind. */
    fun go(p: String) { if (p != place) clear(); want = p; store.place = p }
    // (the places stand side by side in the strip: Back takes off what narrows one, then leaves eumessages)
    BackHandler(picking != null || searching || filtered) {
        when { picking != null && !searching -> picking(); searching -> { searching = false; query = "" }; else -> clear() }
    }
    // SEVERAL AT ONCE: a long press on a row picks it (Selecting.kt); Back leaves the selection first
    // conversations and eumail's threads alike (Picks): every row of the list can be picked
    val selection = com.eumeter.look.rememberEuSelection<String>()
    BackHandler(selection.active) { selection.clear() }
    LaunchedEffect(hits, mail) { hits?.let { h -> selection.keepOnly(Picks.all(h, { it.conv.id }, mail)) } }
    LaunchedEffect(picking != null) { if (picking != null) selection.clear() }
    val pick: (String) -> Unit = { key -> selection.toggle(key) }
    if (archived && archivedCount == 0) archived = false
    if (unreadOnly && unreadCount == 0 && hits?.isEmpty() == true) unreadOnly = false
    if (later && laterCount == 0 && hits?.isEmpty() == true) later = false
    if (space != null && space !in spaces && hits?.isEmpty() == true) space = null
    if (communities && !hasCommunities && hits?.isEmpty() == true) communities = false
    /** All apps itself is on screen: not a search's finds. */
    val apps = byApp && !filtered && query.isBlank()
    val inRow = inApp?.let { a -> appRows?.firstOrNull { it.pkg == a } }
    var arrangingApps by remember { mutableStateOf(false) }
    var othersOpen by rememberSaveable { mutableStateOf(false) }
    if (!apps && arrangingApps) arrangingApps = false
    BackHandler(arrangingApps) { arrangingApps = false }
    /** The opened app's own page is here (WhatsApp's, linked); [keptHere] = the conversations eumessages holds of it instead. */
    val ownPage = loaded(store, inApp, initial = false) { inApp != null && Frame.page(context, inApp) }
    var keptHere by rememberSaveable(inApp) { mutableStateOf(false) }
    val onPage = ownPage && inApp != null && !keptHere && !searching
    fun openItself(pkg: String) { if (!Frame.open(context, pkg)) chips.say("${appLabel(context, pkg)} isn't on this phone, so it can't be opened.") }
    fun linkApp(pkg: String) { openSettingsAt?.invoke(if (pkg == SIGNAL) 2 else 3) }
    fun setView(v: Int) { Look.set(context) { it.copy(home = v) }; clear() }
    val lacks = loaded(store, inApp, inRow?.reach, initial = null as String?) { if (inApp == null || inRow == null) null else ByApp.lacks(inRow.name, inRow.reach, Frame.own(context, inApp)) }
    // WHERE A TAP IN THE SHARED INBOX GOES (Places.tap): here where it can be answered here; else its own app at that
    // very chat; and here after all where the app can't be opened at it. In an app's own place, always here.
    val onPhone = remember { HashMap<String, Boolean>() }
    // (asked once per conversation for each state of the list: every message arriving draws the list anew)
    val answered = remember(hits) { HashMap<Long, Boolean>() }
    fun leaves(c: Conv) = stripOn && place == Places.INBOX && asked.isBlank() && !look.tapHere &&
        Places.tap(answered.getOrPut(c.id) { InboxService.canReply(c.pkg, c.key) }, onPhone.getOrPut(c.pkg) { Frame.there(context, c.pkg) || c.pkg == Sms.PKG }, false) == Places.Tap.ITS_APP
    fun openConv(c: Conv) {
        if (!leaves(c)) { open(c.id); return }
        scope.launch {
            if (withContext(Dispatchers.IO) { runCatching { InboxService.openChat(context, c.pkg, c.key) }.getOrDefault(false) }) withContext(Dispatchers.IO) { store.noteUse(c.id, ByApp.OPENED) }
            else open(c.id)
        }
    }
    val grid = look.home == HomeView.GRID && picking == null && !filtered && !searching && !onEmailSide && place == Places.INBOX
    // the grid's edit mode and picker, shared with this bar: Done stands here, where eumeter's home header has it
    val gridState = remember { GridHomeState() }
    // EACH SIDE ITS OWN SCROLL (Messages | Email, and a search's finds): one list shared by them took the place one had
    // been read to into the other, and back (Jim, 2026-11-27: "jumping between tabs … jumps between scroll levels")
    val sideLists = List(3) { androidx.compose.foundation.lazy.rememberLazyListState() }
    if (!grid && gridState.arranging) gridState.arranging = false

    Column(Modifier.fillMaxSize()) {
        if (selection.active) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            InboxSelectionBar(store, selection, hits.orEmpty().map { it.conv }, roomy = maxWidth >= 520.dp, shownMail = mail) { c, expanded, dismiss -> ConvMenu(store, c, expanded, dismiss) }
        } else Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (!searching && (picking != null || archived || later || space != null || communities)) 0.dp else 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (searching) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, shape = RoundedCornerShape(26.dp),
                    placeholder = { Text(if (inApp != null) "Search in ${appLabel(context, inApp)}" else "Search names and messages") }, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { searching = false; query = "" }) { Icon(Icons.Outlined.Close, "Close search") }
            } else {
                // anything but the whole inbox has its way back at the left, like every page (2026-12-20)
                if (picking != null) IconButton(onClick = picking) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                else if (archived || later || space != null || communities) IconButton(onClick = { clear() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                else { EuMark(28.dp); Spacer(Modifier.width(10.dp)) }
                Text(
                    when { picking != null -> "Send to…"; archived -> "Archived"; later -> "To answer"; space != null -> space!!; communities -> "Communities"; else -> "eumessages" },
                    style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
                // ARRANGING THE GRID: eumeter's edit-mode header — the bar's buttons give way to one way in
                // (eumeter: Organise; here: who goes on the grid) and eumeter's tonal Done
                if (grid && gridState.arranging) {
                    IconButton(onClick = { gridState.adding = true }, modifier = Modifier.size(38.dp)) { Icon(Icons.Outlined.Add, "Add to the grid") }
                    com.eumeter.ui.grid.EditDoneButton(onDone = { gridState.arranging = false }, modifier = Modifier.padding(end = 12.dp))
                } else if (arrangingApps) {
                    com.eumeter.ui.grid.EditDoneButton(onDone = { arrangingApps = false }, modifier = Modifier.padding(end = 12.dp))
                } else {
                IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, "Search") }
                if (picking == null) {
                    IconButton(onClick = compose) { Icon(Icons.Outlined.Add, "New") }
                    // the gear: the few things flipped often, then the way to everything else
                    EuGearMenu(onOpenSettings = openSettings) {
                        // every conversation this list shows (side, filter, search), each read by its own route; the
                        // chip after it has Undo. In the menu, never a bar button: one stray tap read everything.
                        MarkAllRead(store, hits?.map { it.conv }, mail, enabled = content == null, scope = scope)
                        if (mailHere) Action(MailView.STOP_TITLE) { keptHint = false; stopShowingMail(context, store, chips) }
                        Divider()
                        if (placesOn && place == Places.INBOX && look.inbox) View(homeViews(), look.home, label = Places.VIEW_LABEL) { setView(it) }
                        if (grid) Action("Arrange tiles") { gridState.arranging = true }
                        if (stripOn) Action("Arrange apps") { go(Places.APPS); arrangingApps = true }
                        // each app for itself is the home; the shared inbox is one more place, by this switch
                        if (placesOn) Switch(Places.INBOX_SWITCH, look.inbox) { on -> Look.set(context) { it.copy(inbox = on) }; if (on) go(Places.INBOX) else clear() }
                        Divider()
                        Switch("eumessages notifies", deliver) { on ->
                            // switching it on may need Android's own permission, which is asked on the settings page
                            if (!on) store.deliver = false else if (Notifier.allowed(context)) store.deliver = true else openSettings()
                        }
                        Switch("Rounds", roundsOn, enabled = deliver) { on ->
                            if (on && store.roundTimes.isBlank()) store.rounds = "08:30,13:00,18:30" else store.roundsOn = on
                            Later.arm(context)
                        }
                    }
                }
                }
            }
        }
        // TWO SIDES: Messages | Email — the same tabs eumeter's Manage screen uses (TabRow + Tab + EuLabel)
        if (shows == MailView.Shows.TWO_SIDES && !searching) TabRow(selectedTabIndex = if (onEmailSide) 1 else 0) {
            Tab(selected = !onEmailSide, onClick = { if (onEmailSide) { clear(); keptHint = false; setSide(false) } }, text = { EuLabel("Messages") })
            Tab(selected = onEmailSide, onClick = { if (!onEmailSide) { clear(); setSide(true) } }, text = { EuLabel("Email") })
        }
        // said once to whoever's mail was kept on from before: one quiet line, the act beside it (never a dialog)
        if (keptHint && mailHere && !searching) Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(MailView.KEPT_LINE, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { keptHint = false; stopShowingMail(context, store, chips) }) { EuLabel(MailView.STOP_TITLE) }
        }
        if (pickNote != null) Text(pickNote, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // a round in waiting: how many are held, and when they come
        if (held > 0 && nextRound != null && picking == null) Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            // the clock hidden (eu-look EuClock; docs/FAMILY_UI.md §15): held, without the round's time
            Text(if (com.eumeter.look.EuClock.hidden) "$held held for the next round" else "$held held for ${clock(context, nextRound)}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { scope.launch(Dispatchers.IO) { Later.bringRound(context, store) }; unreadOnly = true }) { EuLabel("Open now") }
        }
        // THE STRIP: the home's one navigator. The shared inbox where it is on, each app used, All apps.
        if (stripOn && appRows != null && !arrangingApps && !(grid && gridState.arranging)) AppStrip(
            stripEntries(order!!, appRows, place, look.inbox, unreadCount), place, homeLook(), ::go,
            hold = { go(Places.APPS); arrangingApps = true },
        )
        // AN APP'S OWN PLACE: what can be done with it here, what is not here, and the one way to the app itself
        if (inRow != null && !searching) AppHead(
            inRow, lacks, { openItself(inRow.pkg) }, { linkApp(inRow.pkg) }, { store.noLink = store.noLink + inRow.pkg },
        ) { if (onPage) IconButton(onClick = { com.eumeter.eumessages.web.WaWeb.again(context) }) { Icon(Icons.Outlined.Refresh, "Load the page again") } }
        // an app with a page of its own here: the page, or the conversations eumessages keeps of it
        if (ownPage && inApp != null && !searching) TabRow(selectedTabIndex = if (onPage) 0 else 1) {
            Tab(selected = onPage, onClick = { clear(); keptHere = false }, text = { EuLabel("Its own page") })
            Tab(selected = !onPage, onClick = { keptHere = true }, text = { EuLabel("Kept here") })
        }
        if (!onPage && !byApp && !placing && (hits?.isNotEmpty() == true || filtered)) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            // THE SHARED INBOX'S VIEWS: the list (newest first) or the grid the person arranged
            // (the family's one view control, eu-look EuViewPick; an app's place and the Email side have the list)
            if (placesOn && place == Places.INBOX && (look.inbox || !stripOn)) EuViewPick(homeViews(), look.home, { setView(it) })
            if (filtered) Chip("All", null, false) { clear() }
            val unreadHere = if (inApp == null) unreadCount else appRows?.firstOrNull { it.pkg == inApp }?.unread ?: 0
            if (unreadHere > 0 || unreadOnly) Chip("Unread $unreadHere", null, unreadOnly) { val v = !unreadOnly; clear(); unreadOnly = v }
            if ((laterCount > 0 && inApp == null) || later) Chip("To answer $laterCount", null, later) { val v = !later; clear(); later = v }
            if (hasCommunities && inApp == null || communities) Chip("Communities", null, communities) { val v = !communities; clear(); communities = v }
            if (inApp == null) for (sp in ownSpaces) Chip(sp, null, space == sp) { val v = if (space == sp) null else sp; clear(); space = v }
            // (the strip has the apps themselves: their chips never stand beside it; they are for picking, which has no strip)
            if (sources.size > 1 && !stripOn) for (s in sources) Chip(appLabel(context, s.pkg), s.pkg, source == s.pkg) { val v = if (source == s.pkg) null else s.pkg; clear(); chosenSource = v }
            if (archivedCount > 0) Chip("Archived", null, archived) { val v = !archived; clear(); archived = v }
        }
        // by what messages carry: only the kinds there are any of
        val carriedKinds = Kinds.all.filter { ((if (inApp == null) carried else carriedIn)[it.first] ?: 0) > 0 || content == it.first }
        if (carriedKinds.isNotEmpty() && picking == null && !searching && !onPage && !byApp && !placing) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { for ((k, label) in carriedKinds) Chip(label, null, content == k, small = true) { val v = if (content == k) null else k; clear(); content = v } }
        when {
            placing -> {}
            onPage -> com.eumeter.eumessages.web.WaPage(null, bar = false) { keptHere = true }
            content != null -> FoundList(store, content!!, inApp, ::linkApp, openAt)
            grid -> GridHome(store, gridState, open) { sp -> space = sp }
            apps && hits?.isEmpty() != true -> Column(Modifier.fillMaxSize()) {
                if (!access) AccessLost(askAccess, smsApp = Sms.isDefault(context))
                for (s in hiding) HeldBack(s)
                val now = appRows; val used = uses
                if (now != null && used != null) ByAppView(
                    now, remember(used, hand, now) { ByApp.still(ByApp.order(used, hand), now.map { it.pkg }) }, hand, arrangingApps, homeLook(),
                    ByAppActs(
                        open = { go(it) }, openItself = ::openItself, link = ::linkApp, noLink = { store.noLink = store.noLink + it },
                        hand = { hand = it; store.byAppHand = it }, arrange = { arrangingApps = it },
                    ),
                    Modifier.weight(1f), othersOpen, { othersOpen = it },
                )
            }
            hits == null -> {}
            hits.isEmpty() && mail.isEmpty() && onEmailSide && query.isBlank() -> Quiet(
                if (hasEumail) MailView.EMPTY_WITH_EUMAIL else MailView.EMPTY_ALONE,
                waiting = false,
            )
            // NOTHING YET: the ways messages get here, each with how it stands and its one tap — offered, never a
            // wall (docs/USABILITY_2026-11-21.md U23). "Not now" puts it away; the plain empty page brings it back.
            hits.isEmpty() && mail.isEmpty() && picking == null && query.isBlank() && !filtered && hiding.isEmpty() && !setupPutAway && openSettingsAt != null ->
                Setup(store, access, askAccess, deliver, openSettingsAt, compose) { store.setupPutAway = true }
            hits.isEmpty() && mail.isEmpty() && (hiding.isEmpty() || picking != null || query.isNotBlank()) -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                // an empty page says what would fill it, and has the next step on it
                Box(Modifier.weight(1f)) {
                    Quiet(
                        when {
                            query.isNotBlank() -> Places.nothingHolds(query)
                            filtered -> Places.NOTHING_HERE
                            picking != null -> "No conversations yet to send this to."
                            !access && !Sms.isDefault(context) -> "Nothing is arriving yet: eumessages has no way in to your messages."
                            else -> "Messages appear here as they arrive."
                        },
                        waiting = query.isBlank() && !filtered,
                    )
                }
                when {
                    query.isNotBlank() -> TextButton(onClick = { query = "" }) { EuLabel(Places.CLEAR_SEARCH) }
                    filtered -> TextButton(onClick = { clear() }) { EuLabel(Places.SHOW_EVERYTHING) }
                    picking != null -> TextButton(onClick = picking) { EuLabel("Cancel") }
                    openSettingsAt != null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { store.setupPutAway = false }) { EuLabel("Set up") }
                        TextButton(onClick = compose) { EuLabel("New message") }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
            // (a list per side, keyed: a state swapped under one list while a fling still ran could spin)
            else -> androidx.compose.runtime.key(if (query.isNotBlank()) 2 else if (onEmailSide) 1 else 0) { LazyColumn(Modifier.fillMaxSize(), state = sideLists[if (query.isNotBlank()) 2 else if (onEmailSide) 1 else 0]) {
                if (!access) item("access") { AccessLost(askAccess, smsApp = Sms.isDefault(context)) }
                if (picking == null) items(hiding, key = { "hid" + it.pkg }) { s -> HeldBack(s) }
                if (shows == MailView.Shows.ONE_PLACE && query.isBlank()) {
                    // ONE PLACE: chats and eumail's threads in one list, newest first
                    withCommunities(mixedBlocks, { r -> if (r is MailView.Row.Conv) r.item.conv.id.toString() else "mail" + (r as MailView.Row.Mail).thread.id }, openedCommunities.toSet(), ::toggleCommunity, { p -> if (source == null) appLabel(context, p) else null }) { r ->
                        when (r) {
                            is MailView.Row.Conv -> ConvRow(store, r.item, showSource = source == null, selection, picking == null, pick, unsent = r.item.conv.id in unsent, leaves = leaves(r.item.conv)) { openConv(r.item.conv) }
                            is MailView.Row.Mail -> MailThreadRow(r.thread, showSource = true, selection, picking == null, pick)
                        }
                    }
                } else {
                    // a side (or a search): eumail's threads first, then what eumessages itself holds
                    if (mail.isNotEmpty() && query.isNotBlank()) item("mailHead") { ListHead("In eumail") }
                    if (onEmailSide && query.isBlank() && mail.isNotEmpty()) item("mailSort") { MailSortBar(mailSort, Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) }
                    items(shownMail, key = { "mail" + it.id }) { t -> MailThreadRow(t, showSource = query.isNotBlank(), selection, picking == null, pick) }
                    if (mail.isNotEmpty() && hits.isNotEmpty() && onEmailSide && query.isBlank()) item("capturedHead") { ListHead("From mail apps' notifications") }
                    withCommunities(hitBlocks, { it.conv.id }, openedCommunities.toSet(), ::toggleCommunity, { p -> if (source == null) appLabel(context, p) else null }, all = asked.isNotBlank()) { h ->
                        // found by a message: the thread opens at it; found by its name (or not searching): at its newest
                        ConvRow(store, h, showSource = source == null, selection, picking == null, pick, unsent = h.conv.id in unsent, leaves = leaves(h.conv)) { if (h.snippet != null && asked.isNotBlank()) openFound(h.conv.id, asked) else openConv(h.conv) }
                    }
                }
            } }
        }
    }
}

/** An app's message whose notification held its name and words back: said, with the way to it. */
@Composable
private fun HeldBack(s: Source) {
    val context = LocalContext.current; val chips = LocalChips.current
    val app = appLabel(context, s.pkg)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { if (!InboxService.open(context, s.pkg, "")) chips.say("$app didn't open.") }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(s.pkg, 26); Spacer(Modifier.width(10.dp))
        Text("$app has a message it isn't showing here: its notification held the name and words back (a locked chat, or $app's own notification setting).", style = MaterialTheme.typography.bodySmall)
    }
}

/** A list's section head (docs/FAMILY_UI.md §8): labelMedium SemiBold, muted, over a hairline, in the page gutter. */
@Composable
private fun ListHead(title: String) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

@Composable
internal fun Chip(label: String, pkg: String?, on: Boolean, small: Boolean = false, onClick: () -> Unit) {
    // THE FAMILY'S FILTER (Jim 2026-11-20: "family style always"): Material's FilterChip with EuLabel, as
    // eumeter's log filters are; an app's icon, where it names one, is the chip's leading icon. ([small] is kept
    // for the callers; the family chip has one size.)
    FilterChip(
        selected = on, onClick = onClick, label = { EuLabel(label) },
        leadingIcon = pkg?.let { p -> { AppIcon(p, 18) } },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConvRow(
    store: Store, h: Hit, showSource: Boolean,
    selection: com.eumeter.look.EuSelection<String>? = null, canPick: Boolean = false, pick: (String) -> Unit = {},
    /** It holds a message that did not go (Sending): said in place of the last line's "You:". */
    unsent: Boolean = false,
    /** A tap leaves for the conversation's own app, which is where it is answered ([Places.tap]): said by a small glyph. */
    leaves: Boolean = false,
    onOpen: () -> Unit,
) {
    val c = h.conv
    val context = LocalContext.current
    val look = LocalLook.current
    var menu by remember { mutableStateOf(false) }
    val unread = c.unread > 0
    val colors = MaterialTheme.colorScheme
    val own = parseColor(c.color)
    val selecting = canPick && selection?.active == true
    val picked = selecting && Picks.conv(c.id) in selection!!
    Box {
        Row(
            Modifier.fillMaxWidth()
                // picked: the family's selected ground; while anything is picked a tap picks, else it opens
                .background(if (picked) colors.secondaryContainer else Color.Transparent)
                .combinedClickable(
                    onClick = { if (selecting) pick(Picks.conv(c.id)) else onOpen() },
                    onLongClick = { if (canPick && selection != null) pick(Picks.conv(c.id)) else menu = true },
                ).padding(start = 16.dp, end = if (!selecting && canPick) 4.dp else 16.dp).padding(vertical = if (look.compact) 5.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // a conversation with a colour of its own wears it as a ring round its face
            Box(if (own != null) Modifier.border(2.dp, own, CircleShape).padding(3.dp) else Modifier) { Face(store, c, if (look.compact) 38 else 46, badge = showSource) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        c.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.titleMedium, fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (c.pinned) { Spacer(Modifier.width(6.dp)); Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(14.dp), tint = colors.onSurfaceVariant) }
                    if (c.quiet) { Spacer(Modifier.width(6.dp)); Icon(Icons.Outlined.NotificationsOff, "Muted", Modifier.size(14.dp), tint = colors.onSurfaceVariant) }
                }
                when {
                    h.snippet != null -> Text(h.snippet.replace('\n', ' '), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    c.remindAt > 0 -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Schedule, null, Modifier.size(14.dp), tint = colors.primary); Spacer(Modifier.width(4.dp))
                        Text(listOf(momentLabel(context, c.remindAt), c.remindNote).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                    }
                    c.draft.isNotBlank() -> Row {
                        Text("Draft: ", style = MaterialTheme.typography.bodyMedium, color = colors.primary)
                        Text(c.draft.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant)
                    }
                    unsent && c.lastOut -> Row {
                        Text("Not sent: ", style = MaterialTheme.typography.bodyMedium, color = colors.error)
                        Text(c.lastText.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    }
                    else -> {
                        val who = when { c.lastOut -> "You: "; c.group && c.lastSender.isNotEmpty() -> c.lastSender + ": "; else -> "" }
                        Text(
                            // a message that did not go further up the thread is still said here
                            (if (unsent) "A message wasn't sent · " else "") + who + c.lastText.replace('\n', ' '), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium, color = if (unread && !c.quiet) colors.onSurface else colors.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (leaves) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Opens in ${appLabel(context, c.pkg)}", Modifier.size(13.dp), tint = colors.onSurfaceVariant); Spacer(Modifier.width(4.dp)) }
                    Text(shortWhen(context, c.lastTime), style = MaterialTheme.typography.labelMedium, color = if (unread && !c.quiet) colors.primary else colors.onSurfaceVariant)
                }
                if (unread) {
                    Spacer(Modifier.height(4.dp))
                    // a MUTED conversation keeps its count, in grey: it raised nothing, and it is not lost either
                    Box(Modifier.clip(CircleShape).then(if (c.quiet) Modifier.background(colors.surfaceVariant) else Modifier.background(accentBrush())).padding(horizontal = 7.dp, vertical = 1.dp)) {
                        Text(c.unread.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (c.quiet) colors.onSurfaceVariant else onAccent())
                    }
                }
            }
            // THE ROW'S MENU, in sight (docs/FAMILY_UI.md §11: a ⋮ on every row): a long press picks the row; what
            // can be done with this one conversation was reachable only through that pick and its bar's More.
            if (!selecting && canPick) IconButton(onClick = { menu = true }, modifier = Modifier.padding(start = 2.dp).size(36.dp)) {
                Icon(Icons.Outlined.MoreVert, "More for ${c.title}", Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
        }
        ConvMenu(store, c, menu, { menu = false })
    }
}

/** What can be done with a conversation — the same list from the inbox row and from inside the thread. */
@Composable
private fun ConvMenu(store: Store, c: Conv, expanded: Boolean, dismiss: () -> Unit, onGone: () -> Unit = {}, person: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // an open ask or small editor (and what was typed in it) stays through a rotation
    var askDelete by rememberSaveable(c.id) { mutableStateOf(false) }
    var grouping by rememberSaveable(c.id) { mutableStateOf(false) }
    var details by remember { mutableStateOf<String?>(null) }
    var more by remember { mutableStateOf(false) }
    var laterOpen by rememberSaveable(c.id) { mutableStateOf(false) }
    var colouring by rememberSaveable(c.id) { mutableStateOf(false) }
    var notifying by rememberSaveable(c.id) { mutableStateOf(false) }
    val tile by produceState<Tile?>(null, expanded, c.id) { if (expanded) value = withContext(Dispatchers.IO) { store.tiles().firstOrNull { it.kind == "conv" && it.ref == c.id.toString() } } }
    LaunchedEffect(expanded) { if (!expanded) more = false }
    fun io(block: () -> Unit) { dismiss(); scope.launch(Dispatchers.IO) { block() } }
    val contactActions by produceState(emptyList<ContactAction>(), expanded, c.addr) {
        if (expanded && person && !c.group) value = withContext(Dispatchers.IO) { Contacts.actions(context, c.addr) }
    }
    val chips = LocalChips.current
    val app = appLabel(context, c.pkg)
    // MUTE says what it does and does not silence: eumessages raises nothing for it; whether the phone still
    // sounds is the source app's doing, unless eumessages carries these messages itself.
    val muteLine by produceState("", expanded, c.id, c.notify) {
        if (expanded) value = withContext(Dispatchers.IO) { muteWords(c.quiet, app, own = OwnRoutes.owns(c.pkg, c.key) && OwnRoutes.canSend(c.pkg, c.key), takenDown = store.deliver && store.takeOver) }
    }
    val toWaPage = com.eumeter.eumessages.web.LocalWaPage.current
    DropdownMenu(expanded = expanded, onDismissRequest = dismiss) {
        if (person && WaWeb.canSend(c.pkg)) DropdownMenuItem(
            {
                Column {
                    Text("See the whole chat")
                    Text("WhatsApp's own page, here", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            { dismiss(); toWaPage(c.id) },
        )
        EuMenuItem({ EuLabel(if (c.pinned) "Unpin" else "Pin to top") }, { io { store.setPinned(c.id, !c.pinned) } })
        // WHERE IT GOES, said under it (ReadReach): "Also in Signal" / "Here only · WhatsApp stays unread there"
        val reachLine by produceState("", expanded, c.id, c.unread) {
            if (expanded) value = withContext(Dispatchers.IO) {
                if (c.unread > 0) Reading.reach(context, store, c).let { (told, stays) -> ReadReach.readLine(told, stays) }
                else ReadReach.unreadLine(Reading.unreachTold(context, c))
            }
        }
        DropdownMenuItem(
            {
                Column {
                    Text(if (c.unread > 0) "Mark read" else "Mark unread")
                    if (reachLine.isNotEmpty()) Text(reachLine, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            { io { if (c.unread > 0) Reading.markRead(context, store, c) else Reading.markUnread(context, store, c) }; if (c.unread == 0) onGone() },
        )
        EuMenuItem({ EuLabel(if (c.remindAt > 0) "To answer ${momentLabel(context, c.remindAt)}" else "Answer later…") }, { dismiss(); laterOpen = true })
        // MUTE, on the first level (it was ⋮ › More… › Notifications… › Quiet): messages still arrive and are counted in grey
        DropdownMenuItem(
            {
                Column {
                    Text(if (c.quiet) "Unmute" else "Mute")
                    if (muteLine.isNotEmpty()) Text(muteLine, Modifier.widthIn(max = 240.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            },
            { io { store.setNotify(c.id, if (c.quiet) 0 else 1) } },
        )
        if (!more) {
            EuMenuItem({ EuLabel(if (c.archived) "Unarchive" else "Archive") }, { io { store.setArchived(c.id, !c.archived) }; if (!c.archived) onGone() })
            // the plain things above; everything else behind one More
            EuMenuItem({ EuLabel("More…") }, { more = true })
        }
        if (more && InboxService.canMarkReadThere(c.pkg, c.key)) EuMenuItem({ EuLabel("Mark read in $app") }, {
            if (!InboxService.markReadThere(context, c.pkg, c.key)) chips.say("$app's own “mark as read” has gone with its notification: read here only.")
            io { store.markRead(c.id) }
        })
        if (more) {
            EuMenuItem({ EuLabel(when (c.notify) { 1 -> "Notifications: muted"; 2 -> "Notifications: always through"; else -> "Notifications…" }) }, { dismiss(); notifying = true })
            EuMenuItem({ EuLabel("Colour…") }, { dismiss(); colouring = true })
            EuMenuItem({ EuLabel(if (tile != null) "Take off the grid" else "Put on the grid") }, { val t = tile; io { if (t != null) store.removeTile(t.id) else store.addTile("conv", c.id.toString()) } })
            // the family's ways onto a grid (eu-seam EuPin.ways): "Put on home" where eumeter is the home app (or absent);
            // "Add to eumeter" AND "Add to home" where eumeter is installed but another launcher is the home
            for (way in com.eumeter.seam.EuPin.ways(context)) EuMenuItem({ EuLabel(way.label) }, {
                dismiss()
                com.eumeter.seam.EuPin.ask(context, way, threadLink(c), c.title, R.mipmap.ic_launcher)
            })
        }
        if (more && person && c.addr.isNotEmpty() && !c.group) {
            if ('@' !in c.addr) EuMenuItem({ EuLabel("Call ${c.addr}") }, { dismiss(); if (!dial(context, c.addr)) chips.say("No app on this phone took the call to ${c.addr}.") })
            EuMenuItem({ EuLabel("Add to contacts") }, { dismiss(); if (!addToContacts(context, c.title, c.addr)) chips.say("The phone's contacts didn't open.") })
        }
        if (more) EuMenuItem({ EuLabel(if (c.space.isEmpty()) "Group under…" else "Grouped under ${c.space}") }, { dismiss(); grouping = true })
        // a mail row's own way out of mail altogether (both of Settings › Mail's switches off; the chip has Undo)
        if (more && c.kind == Rules.EMAILS) EuMenuItem({ EuLabel(MailView.STOP_TITLE) }, { dismiss(); stopShowingMail(context, store, chips); onGone() })
        // what WhatsApp and Signal hang on this person's contact: their chat in the other app, a voice call, a video call
        if (more) for (a in contactActions) if (!(a.chat && a.pkg == c.pkg)) EuMenuItem({ EuLabel(a.label) }, { dismiss(); runCatching { context.startActivity(a.intent) }.onFailure { chips.say("“${a.label}” didn't open.") } })
        if (more && person) EuMenuItem({ EuLabel("Details") }, {
            dismiss()
            scope.launch {
                details = withContext(Dispatchers.IO) {
                    val sc = if (c.key.startsWith("t:")) null else Launcher.shortcuts(context, c.pkg).firstOrNull { it.id == c.key }
                    store.raw(c.id) + (sc?.let { "shortcut label: ${it.label}\nshortcut long label: ${it.longLabel}\nshortcut categories: ${it.categories}\n" } ?: "")
                }
            }
        })
        if (more) EuMenuItem({ EuLabel(if (c.archived) "Unarchive" else "Archive") }, { io { store.setArchived(c.id, !c.archived) }; if (!c.archived) onGone() })
        if (more) { HorizontalDivider(); EuMenuItem({ EuLabel("Delete…", color = MaterialTheme.colorScheme.error) }, { dismiss(); askDelete = true }) }
    }
    if (grouping) GroupDialog(store, c) { grouping = false }
    if (laterOpen) LaterDialog(store, c) { laterOpen = false }
    if (colouring) ColourDialog(store, c) { colouring = false }
    if (notifying) AlertDialog(
        onDismissRequest = { notifying = false },
        title = { Text("Notifications") },
        text = {
            Column {
                for ((state, label, what) in listOf(
                    Triple(0, "As usual", "Notified like everything else: at once, or at the next round if you keep rounds."),
                    Triple(2, "Always through", "Notified at once, even between rounds — and while notifications show only in eumeter's bell (a room, a session, or always)."),
                    Triple(1, "Muted", "Its messages arrive and wait in the inbox, counted in grey. eumessages raises nothing for them."),
                )) Column(Modifier.fillMaxWidth().clickable { notifying = false; scope.launch(Dispatchers.IO) { store.setNotify(c.id, state) } }.padding(vertical = 9.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = if (c.notify == state) FontWeight.Bold else FontWeight.Normal, color = if (c.notify == state) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    Text(what, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton({ notifying = false }) { EuLabel("Close") } },
    )
    details?.let { raw ->
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text("What ${appLabel(context, c.pkg)} sent") },
            text = {
                // how the app described this conversation in its latest notification; all of it can be selected and copied
                SelectionContainer {
                    Text(
                        (if (c.addr.isNotEmpty()) "address: ${c.addr}\n" else "") + raw.ifBlank { "Nothing kept yet: this fills in with the conversation's next notification." },
                        Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = { TextButton({ details = null }) { EuLabel("Close") } },
        )
    }
    if (askDelete) AlertDialog(
        onDismissRequest = { askDelete = false },
        title = { Text("Delete this conversation?") },
        text = { Text(deleteWords(listOf(c.title), c.pkg == Sms.PKG, from = appLabel(context, c.pkg))) },
        // gone from the list at once, and the chip that says so has Undo for its few seconds (Deleting)
        confirmButton = { TextButton({ askDelete = false; onGone(); Deleting.delete(store, chips, listOf(c)) }) { EuLabel("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askDelete = false }) { EuLabel("Cancel") } },
    )
}

/**
 * Filing a conversation under a group of the person's own naming — a
 * community's groups together, "family", "work". The inbox then offers the
 * group as a chip. (A community an app names in its notification is filed by
 * itself, shared/Communities.kt; Android has no field for one, so for the rest
 * the person says it once.)
 */
@Composable
private fun GroupDialog(store: Store, c: Conv, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val spaces = loaded(store, initial = emptyList()) { store.spaces() }
    var name by rememberSaveable(c.id) { mutableStateOf("") }
    fun put(space: String) { close(); scope.launch(Dispatchers.IO) { store.setSpace(c.id, space) } }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Group under") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (sp in spaces) Row(Modifier.fillMaxWidth().clickable { put(sp) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(sp, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (sp == c.space) FontWeight.Bold else FontWeight.Normal)
                }
                OutlinedTextField(name, { name = it }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp), placeholder = { Text("A new group's name") })
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { put(name) }) { EuLabel("Add") } },
        dismissButton = { if (c.space.isNotEmpty()) TextButton({ put("") }) { EuLabel("Take out of ${c.space}") } else TextButton(close) { EuLabel("Cancel") } },
    )
}

/**
 * What muting does and does not silence, for the line under Mute. [own] = eumessages carries this conversation
 * itself (texts as the SMS app, a linked Signal one-to-one): nothing else announces it. [takenDown] = eumessages
 * delivers the notifications and takes the apps' own down.
 */
internal fun muteWords(muted: Boolean, app: String, own: Boolean, takenDown: Boolean): String = when {
    muted -> "Muted: counted in grey, nothing raised"
    own -> "No sound, no notification; a grey count"
    takenDown -> "eumessages stays silent. $app's own sound comes first: mute it there too"
    else -> "eumessages stays silent. $app itself may still sound: mute it there too"
}

/**
 * THE EMPTY INBOX'S SETUP CARD (docs/USABILITY_2026-11-21.md U23, F4). The ways messages reach eumessages, each a
 * row with how it stands NOW and the one tap that changes it. Nothing is forced and nothing is a wall: any row
 * can be left, "Not now" puts the card away, and the plain empty page offers it again. The tone is the family's:
 * what each does, no urging.
 */
@Composable
private fun Setup(store: Store, access: Boolean, askAccess: () -> Unit, deliver: Boolean, openSettingsAt: (Int) -> Unit, compose: () -> Unit, putAway: () -> Unit) {
    val context = LocalContext.current
    val chips = LocalChips.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // read again whenever the person comes back from Android's own pages (the role, a permission)
    val v by store.version.collectAsState()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var back by remember { mutableStateOf(0) }
    DisposableEffect(lifecycle) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) back++ }
        lifecycle.addObserver(watch); onDispose { lifecycle.removeObserver(watch) }
    }
    val smsPossible = remember { Sms.roleAvailable(context) }
    val smsApp = remember(back) { Sms.isDefault(context) }
    val signalHere = remember { context.packageManager.getLaunchIntentForPackage(SIGNAL) != null }
    val signalLinked by produceState(false, v, back) { value = withContext(Dispatchers.IO) { com.eumeter.eumessages.signal.SignalLink.linked(context) } }
    val mayNotify = remember(back, v) { Notifier.allowed(context) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) store.deliver = true
        else chips.say("Android didn't allow eumessages to notify. It can be allowed in the phone's Settings › Apps › eumessages.")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        EuMark(72.dp)
        Spacer(Modifier.height(14.dp))
        Text("All your messages, one place", style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            "Nothing is here yet. These are the ways messages get in; use any, in any order, or none for now. What eumessages keeps stays on this phone.",
            style = MaterialTheme.typography.bodyMedium, color = muted, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)).padding(vertical = 4.dp)) {
            SetupRow(
                "Read other apps' messages", if (access) "On" else "Off",
                "WhatsApp, Signal and the rest, read from the notifications they show; replies go back through them. Needs Android's notification access.",
                if (access) null else "Allow", askAccess,
            )
            HorizontalDivider(Modifier.padding(horizontal = 14.dp))
            SetupRow(
                "Notify through eumessages", when { deliver && mayNotify -> "On"; deliver -> "On, but Android blocks it"; else -> "Off" },
                "One notification per message, from eumessages; a tap opens it here. Off: the other apps notify as they always did.",
                when { deliver && mayNotify -> null; deliver -> "Allow"; else -> "Turn on" },
            ) {
                // the switch IS the consent: turning it on asks Android's own permission where that is still missing
                if (mayNotify) store.deliver = true
                else if (Build.VERSION.SDK_INT >= 33) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                else runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    .onFailure { chips.say("Android's notification settings didn't open. They are under Settings › Apps › eumessages.") }
            }
            if (smsPossible) {
                HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                SetupRow(
                    "Be the SMS app", if (smsApp) "On" else "Off",
                    "Texts arrive and go from here directly. Not yet: picture and group texts, so keep your SMS app if you rely on those.",
                    if (smsApp) null else "See how",
                ) { openSettingsAt(1) }
            }
            if (signalHere || signalLinked) {
                HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                SetupRow(
                    "Link Signal", if (signalLinked) "Linked" else "Not linked",
                    "eumessages as one of your Signal devices: one-to-one messages arrive and go from here at any time. What the link carries is listed before you link.",
                    if (signalLinked) null else "See how",
                ) { openSettingsAt(2) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = compose) { EuLabel("New message") }
            TextButton(onClick = putAway) { EuLabel("Not now") }
        }
    }
}

/** One way in on the setup card: its name, how it stands (in the accent when on), what it does, and its one act. */
@Composable
private fun SetupRow(title: String, state: String, about: String, act: String?, onAct: () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                EuLabel(state, style = MaterialTheme.typography.labelMedium, color = if (act == null) c.primary else c.onSurfaceVariant)
            }
            Text(about, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        if (act != null) { Spacer(Modifier.width(8.dp)); TextButton(onClick = onAct) { EuLabel(act) } }
    }
}

@Composable
private fun AccessLost(askAccess: () -> Unit, smsApp: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = askAccess).padding(14.dp),
    ) {
        Text(
            if (smsApp) "Notification access is off: texts still arrive (eumessages is the SMS app), other apps' messages do not. Tap to allow it."
            else "Notification access is off, so new messages are not arriving here. Tap to allow it.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
internal fun Quiet(text: String, waiting: Boolean) {
    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (waiting) { EuMark(72.dp); Spacer(Modifier.height(16.dp)) }
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ── thread ──────────────────────────────────────────────────────────────────

private sealed interface Line {
    data class Day(val label: String) : Line
    /** [first]/[last] of a run from one sender: the name sits over the first, the clock under the last. */
    /** [reactions] = the lines that told of reactions to this message: shown as chips under it, each line kept as it came. */
    /** [faceOf] = in a group, the conversation whose sender faces stand beside the other side's bubbles (GroupFaces); -1 = none. */
    data class Bubble(val m: Msg, val showSender: Boolean, val first: Boolean, val last: Boolean, val reactions: List<Msg> = emptyList(), val faceOf: Long = -1) : Line
    val key: Any get() = when (this) { is Day -> "d$label"; is Bubble -> m.id }
}

/**
 * What can be done towards a reaction from here (Jim 2026-11-18, "sending reacts in eumessages?"). Android
 * gives a listener a notification's reply door, which carries TEXT only; a reaction is not text. So: the
 * notification's own reaction buttons where an app has them ([own]); otherwise reacting is not possible, and
 * the menu says so. An emoji is NEVER sent as a message in a reaction's place (Jim 2026-11-18: "absolutely
 * not the same"). Replying to one particular message isn't possible either: the reply door answers the
 * conversation as a whole — also said.
 */
private class ReactDoors(val app: String, val canReply: Boolean, val own: List<String>, val pressOwn: (String) -> Unit, val linked: LinkedDoors? = null)

/** What a linked Signal adds for one message (signal/SignalLink.About): all of it goes as Signal's own. */
private class LinkedDoors(val react: (Msg, String, Boolean) -> Unit, val answer: (Msg) -> Unit, val edit: (Msg) -> Unit, val unsend: (Msg) -> Unit)

private val linkPattern = Regex("""(https?://\S+|www\.\S+)""")

/** The message's words with any web addresses in them made tappable, and the words being looked for ([find]) marked. */
private fun linked(text: String, color: Color, find: String = "", mark: Color = Color.Unspecified): AnnotatedString = buildAnnotatedString {
    append(text)
    if (find.isNotBlank()) for ((from, to) in ThreadFind.spans(text, find)) addStyle(SpanStyle(background = mark), from, to)
    for (m in linkPattern.findAll(text)) {
        val url = m.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
        addLink(
            LinkAnnotation.Url(if (url.startsWith("www.")) "https://$url" else url, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))),
            m.range.first, m.range.first + url.length,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thread(store: Store, id: Long, find: String, at: Long, opening: Int, openOther: (Long) -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    // read, then looked at: "not read yet" and "not there" are different things
    // (known already from the list it was opened from, or from last time: the page is there on the first frame)
    val got = loaded(store, id, initial = null as Pair<Boolean, Conv?>?, keep = "conv$id") { true to store.conv(id) } ?: return
    val conv = got.second
    if (conv == null) {
        // A notification, a link or a tile for a conversation since deleted here used to open a blank screen:
        // it says so and lands on the inbox.
        val chips = LocalChips.current
        LaunchedEffect(id) { chips.say("That conversation is no longer in eumessages: it was deleted here."); back() }
        return
    }
    // the conversation in its own colour, if it has one — as a room is in eumeter
    Tinted(conv.color.ifEmpty { null }) { ThreadBody(store, conv, find, at, opening, openOther, back) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadBody(store: Store, conv: Conv, found: String, at: Long, opening: Int, openOther: (Long) -> Unit, back: () -> Unit) {
    val id = conv.id
    val context = LocalContext.current
    val look = LocalLook.current
    val scope = rememberCoroutineScope()
    val version by store.version.collectAsState()
    val pending = loaded(store, id, initial = emptyList(), keep = "pending$id") { store.pending(id) }
    val elsewhere = loaded(store, id, initial = emptyList(), keep = "elsewhere$id") { store.conv(id)?.let { store.samePerson(it) }.orEmpty() }
    // Being looked at IS being read HERE. In the app it came from it stays unread — the other side is told
    // nothing — unless the person presses "mark read there" or has chosen that as the rule.
    // …and only while it IS looked at: with the app left (Home, another app, the screen off) this conversation is
    // not open, so what arrives then counts and notifies like any other. (It used to stay "open" until the screen
    // was disposed: a text for the thread last read came in without a sound.)
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var inFront by remember { mutableStateOf(lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) }
    DisposableEffect(id, lifecycle) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> inFront = true
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> { inFront = false; if (store.openConv == id) store.openConv = -1 }
                else -> Unit
            }
        }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch); if (store.openConv == id) store.openConv = -1 }
    }
    LaunchedEffect(id, inFront) { if (inFront) { store.openConv = id; Notifier.cancel(context, id); withContext(Dispatchers.IO) { store.noteUse(id, ByApp.OPENED) } } }
    LaunchedEffect(id, conv.unread, inFront) {
        if (inFront && conv.unread > 0) {
            // what eumessages carries itself is read where the app keeps it; anything else only by the person's rule (Reading)
            withContext(Dispatchers.IO) { Reading.markRead(context, store, conv) }
        }
    }
    val app = remember(conv.pkg) { appLabel(context, conv.pkg) }
    val canReply = remember(version, conv.key) { InboxService.canReply(conv.pkg, conv.key) }
    // a message from here would go through WhatsApp's page: it starts opening now, so Send does not wait for it
    val byPage = remember(version, conv.key) { WaWeb.canSend(conv.pkg) && !InboxService.canAnswer(conv.pkg, conv.key) }
    LaunchedEffect(byPage, inFront) { if (byPage && inFront) WaWeb.wake(context) }
    val toWaPage = com.eumeter.eumessages.web.LocalWaPage.current
    val unreadThere = remember(version, conv.key) { InboxService.canMarkReadThere(conv.pkg, conv.key) }
    val suggestions = remember(version, conv.key) { InboxService.suggestions(conv.pkg, conv.key) }
    val ownReacts = remember(version, conv.key) { InboxService.reactButtons(conv.pkg, conv.key) }
    var draft by rememberSaveable(id) { mutableStateOf(conv.draft) }
    // "that didn't go" stays said through a rotation (it was lost with the screen)
    var failed by rememberSaveable(id) { mutableStateOf(false) }
    /** A send on its way to its route: Send waits for it, so one message never goes twice from two quick taps. */
    var going by remember { mutableStateOf(false) }
    // FINDING IN THIS CONVERSATION (ThreadFind): opened from a search it starts with those words, at the newest
    // message that holds them; the magnifier in the bar opens the same bar empty. Kept per opening, not per thread.
    var finding by rememberSaveable(id, opening) { mutableStateOf(found.isNotBlank()) }
    var find by rememberSaveable(id, opening) { mutableStateOf(found) }
    var findAt by rememberSaveable(id, opening) { mutableStateOf(0) }
    // A SCREENFUL, THEN FURTHER BACK AS IT IS SCROLLED (MSG-1; Jim, 2026-11-23: "responsiveness and like calm
    // flows"). The thread used to read every message it holds at every change anywhere in eumessages. Now it reads
    // its newest [THREAD_PAGE] messages, more as the list nears its oldest, and reads again only when this
    // conversation's messages changed (Store.msgsTick), the day turned (Today / Yesterday), or more were asked for.
    // Looking for words in it reads it all, so every match is found.
    var wanted by remember(id) { mutableStateOf(THREAD_PAGE) }
    val everything = finding && find.isNotBlank()
    val msgsTick = remember(version, id) { store.msgsTick(id) }
    val today = remember(version) { dayOf(System.currentTimeMillis()) }
    val group = conv.group
    // WHAT WHATSAPP'S OWN PAGE SHOWS OF THIS CHAT (WaWeb.read, WaPage): where the page is linked, read on opening and
    // as messages come (at most every 20 s): what the person wrote in WhatsApp itself, pictures, reactions, ticks, and
    // whether WhatsApp still has it unread. A chat unread there is not opened on the page unless the person chose
    // "also mark read in other apps": opening it there shows the other side it was read.
    val readsPage = remember(version, conv.pkg, conv.key) { WaWeb.canSend(conv.pkg) && !OwnRoutes.owns(conv.pkg, conv.key) }
    LaunchedEffect(readsPage, inFront, msgsTick) { if (readsPage && inFront) withContext(Dispatchers.IO) { WaWeb.read(context, conv, store.markReadThere) } }
    @Suppress("UNCHECKED_CAST")
    val shownPage by produceState((Kept.get("lines$id") as? ThreadPage) ?: ThreadPage(emptyList(), false, 0), msgsTick, today, group, wanted, everything) {
        val asked = if (everything) Int.MAX_VALUE else wanted
        val r = withContext(Dispatchers.IO) { threadPage(context, store.page(id, asked), group, asked, id) }
        Kept.put("lines$id", r)
        value = r
    }
    val lines = shownPage.lines
    // a file picked to send, waiting for the person's yes (it leaves through the conversation's own app)
    var attaching by remember { mutableStateOf<List<Pictures.Held>?>(null) }
    var menu by remember { mutableStateOf(false) }
    var sendMenu by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<File?>(null) }
    // a backup's picture, full size from WhatsApp's own folder (wabackup/WaMedia)
    var shownThere by remember { mutableStateOf<android.net.Uri?>(null) }
    var picked by remember { mutableStateOf(-1L) }
    var laterOpen by remember { mutableStateOf(false) }
    // THE CHAT STAYS AT ITS END: after sending, and when a message arrives while the end was in view. (Newest is
    // item 0 of a reversed list; a new item put in front of the one in view would otherwise leave the view where it
    // was, one message short of the end.) Reading further up is left alone.
    val listState = rememberLazyListState()
    var newestSeen by remember(id) { mutableStateOf<Any?>(null) }
    LaunchedEffect(lines.firstOrNull()?.key) {
        val newest = lines.firstOrNull() ?: return@LaunchedEffect
        val before = newestSeen
        newestSeen = newest.key
        if (before == null || before == newest.key) return@LaunchedEffect
        val added = lines.indexOfFirst { it.key == before }.let { if (it < 0) lines.size else it }
        val mine = (newest as? Line.Bubble)?.m?.out == true
        if (mine || listState.firstVisibleItemIndex <= added) listState.scrollToItem(0)
    }
    // OPENED AT ONE MESSAGE (Sent, Reactions, Pictures…): read back as far as it, shown there, marked for a moment
    var wentTo by rememberSaveable(id, opening) { mutableStateOf(at < 0) }
    var marked by remember(id, opening) { mutableStateOf(if (wentTo) -1L else at) }
    LaunchedEffect(id, opening) { if (!wentTo) { val n = withContext(Dispatchers.IO) { store.countFrom(id, at) }; if (n == 0) wentTo = true else wanted = maxOf(wanted, n + 20) } }
    LaunchedEffect(lines, wentTo) {
        if (wentTo) return@LaunchedEffect
        val i = lines.indexOfFirst { (it as? Line.Bubble)?.m?.id == at }
        if (i >= 0) { listState.scrollToItem(i, -(listState.layoutInfo.viewportSize.height / 3)); wentTo = true }
    }
    LaunchedEffect(wentTo) { if (wentTo && marked >= 0) { delay(4000); marked = -1 } }
    // nearing the oldest message read so far: the page before it (once the last one asked for has come)
    LaunchedEffect(listState, shownPage) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (shownPage.more && shownPage.asked == wanted && last >= shownPage.lines.size - 15) wanted += THREAD_PAGE_MORE
        }
    }
    // Typed text is kept as it is typed (quietly), and the inbox is told when the thread is left.
    LaunchedEffect(draft) { delay(400); withContext(Dispatchers.IO) { store.setDraft(id, draft) } }
    val latestDraft by rememberUpdatedState(draft)
    // (written off the main thread: this runs as Back is pressed, and a write there held the way home up)
    DisposableEffect(id) { onDispose { val text = latestDraft; afterScreen.launch { runCatching { store.setDraft(id, text) }; store.bump() } } }
    // a clock that ticks only while something is counting down
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(pending.any { !it.waiting && it.due - System.currentTimeMillis() < 90_000 }) {
        while (pending.any { !it.waiting && it.due - System.currentTimeMillis() < 90_000 }) { now = System.currentTimeMillis(); delay(500) }
    }

    val chips = LocalChips.current
    /**
     * Out by the one door (Sending): the row is written with how it stands, and the composer is emptied only once
     * the words were taken. [after] = what to do when they were (a waiting message is taken off the list then,
     * never before: it used to be removed first and was lost when the send failed).
     */
    fun goNow(text: String, fromBox: Boolean = true, after: () -> Unit = {}) {
        if (going) return
        going = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Sending.send(context, store, conv, text) }.getOrDefault(false) }
            going = false
            if (ok) { if (fromBox && draft.trim() == text) draft = ""; failed = false; after() }
            else if (fromBox) { failed = true; store.bump() }
            else chips.say("That didn't go from here: the reply path for this conversation has closed. It is still waiting below.")
        }
    }
    /** Handed to the conversation's own app with the words ready: a line that says so (never "sent"), and only once the app opened. */
    fun handOver(text: String, after: () -> Unit = {}) {
        if (InboxService.handOff(context, conv.pkg, conv.key, text)) {
            if (text.isNotBlank()) scope.launch(Dispatchers.IO) { Sending.handed(store, id, text) }
            if (draft.trim() == text) draft = ""
            after()
        } else chips.say("$app didn't open, so nothing was sent. Your words are still here.")
    }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val held = withContext(Dispatchers.IO) { Pictures.hold(context, uris) }
            if (held.isEmpty()) chips.say("That file couldn't be read, so there is nothing to send.") else attaching = held
        }
    }
    fun goAt(text: String, due: Long) {
        draft = ""; failed = false
        scope.launch(Dispatchers.IO) { store.addPending(id, text, due); Later.arm(context) }
    }
    fun send(text: String) { if (look.holdSeconds > 0) goAt(text, System.currentTimeMillis() + look.holdSeconds * 1000L) else goNow(text) }
    // where the words asked for stand in the list (newest first), and the one being looked at
    val matches = remember(lines, find, finding) { if (finding) ThreadFind.matches(lines.map { (it as? Line.Bubble)?.m?.text }, find) else emptyList() }
    val current = matches.getOrNull(findAt.coerceIn(0, (matches.size - 1).coerceAtLeast(0)))
    LaunchedEffect(current, finding) { if (finding && current != null) listState.scrollToItem(current) }
    BackHandler(finding) { finding = false; find = "" }
    // ANSWERING OR EDITING ONE MESSAGE (a linked Signal): which one, and whether its words are being changed. What was
    // being written when an edit began is put back when it ends.
    var aboutId by rememberSaveable(id) { mutableStateOf(-1L) }
    var aboutEdit by rememberSaveable(id) { mutableStateOf(false) }
    var aside by rememberSaveable(id) { mutableStateOf("") }
    val about = remember(aboutId, lines) { lines.firstNotNullOfOrNull { (it as? Line.Bubble)?.m?.takeIf { m -> m.id == aboutId } } }
    fun stopAbout() { if (aboutId >= 0 && aboutEdit) draft = aside; aboutId = -1; aboutEdit = false; aside = "" }
    fun sayAbout(m: Msg, what: SignalLink.About, failed: String, went: () -> Unit = {}) =
        SignalLink.say(context, conv, m, what) { ok -> scope.launch { if (ok) went() else chips.say(failed) } }
    BackHandler(aboutId >= 0) { stopAbout() }
    /** Send, whatever is being written: a message, an answer to one, or new words for one. */
    fun sendBox() {
        val text = draft.trim(); val m = about
        when {
            m == null -> send(text)
            !aboutEdit -> { aboutId = -1; draft = SignalLink.answering(m, text); send(draft) }
            text == m.text -> stopAbout()
            else -> { going = true; sayAbout(m, SignalLink.About.Edit(text), "The edit didn't go: Signal couldn't be reached. Your words are still here.") { stopAbout() }; scope.launch { delay(400); going = false } }
        }
    }
    val doors = ReactDoors(
        app, canReply, ownReacts,
        pressOwn = { label ->
            if (!InboxService.pressReaction(context, conv.pkg, conv.key, label))
                chips.say("That button went with $app's notification.")
        },
        linked = if (!com.eumeter.eumessages.signal.SignalLink.owns(conv.pkg, conv.key) || !canReply) null else LinkedDoors(
            react = { m, emoji, remove -> sayAbout(m, SignalLink.About.React(emoji, remove), if (remove) "The reaction wasn't taken back: Signal couldn't be reached." else "The reaction didn't go: Signal couldn't be reached.") },
            answer = { m -> stopAbout(); aboutId = m.id; aboutEdit = false },
            edit = { m -> stopAbout(); aside = draft; draft = m.text; aboutId = m.id; aboutEdit = true },
            unsend = { m -> sayAbout(m, SignalLink.About.Unsend, "It wasn't taken back: Signal couldn't be reached.") },
        ),
    )

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Face(store, conv, 36, badge = true)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                // the family's bar (docs/FAMILY_UI.md §5): the title in titleLarge, the quiet second line in bodySmall
                Text(conv.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                // …and the community (or group of the person's) it is filed under, so a community's group says whose it is
                Text(listOf(app, conv.context, conv.space).filter { it.isNotBlank() }.distinctBy { it.trim().lowercase() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { finding = !finding; if (!finding) find = "" }) { Icon(Icons.Outlined.Search, "Search in this conversation") }
            if (!OwnRoutes.owns(conv.pkg, conv.key)) IconButton(onClick = { if (!InboxService.open(context, conv.pkg, conv.key)) { if (WaWeb.canSend(conv.pkg)) toWaPage(id) else chips.say("$app didn't open.") } }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "Open in $app") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                ConvMenu(store, conv, menu, { menu = false }, onGone = back, person = true)
            }
        }
        // the find bar: the words, which match of how many, older / newer, close
        if (finding) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = find, onValueChange = { find = it; findAt = 0 }, singleLine = true, shape = RoundedCornerShape(26.dp),
                placeholder = { Text("Search in this conversation") }, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            EuLabel(if (find.isBlank()) "" else ThreadFind.label(if (matches.isEmpty()) -1 else findAt.coerceIn(0, matches.size - 1), matches.size), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // the list runs newest first: one further on is one older
            IconButton(enabled = matches.size > 1, onClick = { findAt = ThreadFind.step(findAt, matches.size, 1) }) { Icon(Icons.Outlined.KeyboardArrowUp, "Older match") }
            IconButton(enabled = matches.size > 1, onClick = { findAt = ThreadFind.step(findAt, matches.size, -1) }) { Icon(Icons.Outlined.KeyboardArrowDown, "Newer match") }
            IconButton(onClick = { finding = false; find = "" }) { Icon(Icons.Outlined.Close, "Close search") }
        }
        // the same person, reached through other apps: one tap across
        if (elsewhere.isNotEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Also in", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (o in elsewhere) Chip(appLabel(context, o.pkg), o.pkg, false) { openOther(o.id) }
        }
        // a WhatsApp conversation while the backup is read: which backup its history is from, said plainly (MSG-3)
        val fromBackup = loaded(store, conv.pkg, initial = 0L, keep = "waBackup${conv.pkg}") {
            if (com.eumeter.eumessages.wabackup.WaBackup.on(context) && com.eumeter.eumessages.wabackup.WaBackup.pkg(context) == conv.pkg) com.eumeter.eumessages.wabackup.WaBackup.lastBackup(context) else 0L
        }
        if (fromBackup > 0) Text(
            com.eumeter.eumessages.wabackup.backupLine(fromBackup), Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // read here, not there: said plainly, with the one button that changes it
        // what WhatsApp's page last said: read there (0) puts the line away; unread there (n) says it even with no button
        val waUnread by WaWeb.unreadThere.collectAsState()
        val knownThere = waUnread[conv.id]
        if ((unreadThere && knownThere != 0) || (knownThere ?: 0) > 0) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Still unread in $app: reading here tells nobody.", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (unreadThere) TextButton(onClick = { if (!InboxService.markReadThere(context, conv.pkg, conv.key)) chips.say("$app's own “mark as read” has gone with its notification."); store.bump() }) { EuLabel("Mark read there") }
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, reverseLayout = true, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
            items(lines.size, key = { i -> lines[i].key }) { i ->
                when (val l = lines[i]) {
                    is Line.Day -> Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        // the day, said quietly between its messages
                        Text(l.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // a call: one line with its app's door, never a bubble (shared/Calls.kt)
                    is Line.Bubble -> if (l.m.call != null) CallRow(store, conv, l.m)
                    // a reaction to a message that isn't held: its line as it came, between the messages, never a message's bubble
                    else if (l.m.react != null) ReactionLine(l.m.react!!, l.m.text, if (com.eumeter.look.EuClock.hidden) "" else clock(context, l.m.time), ring = marked == l.m.id || (finding && current == i))
                    else BubbleRow(
                        store, l, picked == l.m.id, { picked = if (picked == l.m.id) -1 else l.m.id }, doors,
                        find = if (finding) find else "", found = (finding && current == i) || marked == l.m.id,
                        retry = {
                            // by the same route, in the same row; a route that has closed is said, and the words stay
                            scope.launch { if (!withContext(Dispatchers.IO) { Sending.retry(context, store, conv, l.m) }) chips.say(if (conv.pkg == Sms.PKG) "eumessages is no longer this phone's SMS app, so it can't send this. Copy it, or put it back in the box." else "The link this went by is closed, so it can't go from here now. Copy it, or put it back in the box.") }
                        },
                        putBack = {
                            // the words return to the composer (joined to what is there) and the line goes: nothing is lost
                            draft = listOf(draft, l.m.text).filter { it.isNotBlank() }.joinToString("\n")
                            scope.launch(Dispatchers.IO) { store.deleteMsg(l.m.id) }
                        },
                        remove = { scope.launch(Dispatchers.IO) { store.deleteMsg(l.m.id) } },
                        showThere = { shownThere = it },
                    ) { shown = it }
                }
            }
        }
        // written and waiting: for its time, or for the seconds in which it can still be taken back
        for (p in pending) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), horizontalAlignment = Alignment.End) {
            Text(
                p.text, Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 7.dp),
                style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val left = ((p.due - now) / 1000).coerceAtLeast(0)
                Text(
                    when { p.waiting -> "Its time came, and it could not go from here"; left < 90 -> "Goes in $left s"; else -> "Goes ${momentLabel(context, p.due)}" },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (p.waiting) TextButton(onClick = { handOver(p.text) { scope.launch(Dispatchers.IO) { store.removePending(p.id) } } }) { EuLabel("Send in $app") }
                // taken off the waiting list only once it has gone: a "Send now" that fails leaves it waiting, and says so
                else if (left >= 90) TextButton(enabled = !going, onClick = {
                    if (canReply) goNow(p.text, fromBox = false) { scope.launch(Dispatchers.IO) { store.removePending(p.id); Later.arm(context) } }
                    else handOver(p.text) { scope.launch(Dispatchers.IO) { store.removePending(p.id); Later.arm(context) } }
                }) { EuLabel(if (canReply) "Send now" else "Send in $app") }
                TextButton(onClick = {
                    // taken back: the words return to the composer if it is empty, and are never lost otherwise
                    if (draft.isBlank()) draft = p.text
                    scope.launch(Dispatchers.IO) { store.removePending(p.id); Later.arm(context) }
                }) { EuLabel(if (!p.waiting && left < 90) "Undo" else "Take back") }
            }
        }
        if (conv.remindAt > 0) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Schedule, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(6.dp))
            Text(
                listOf("To answer " + momentLabel(context, conv.remindAt), conv.remindNote).filter { it.isNotBlank() }.joinToString(": "),
                Modifier.weight(1f).clickable { laterOpen = true }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            )
            TextButton(onClick = { scope.launch(Dispatchers.IO) { store.setRemind(id, 0); Later.arm(context) } }) { EuLabel("Dealt with") }
        }
        if (failed) Text(
            "That didn't go from here: the reply path for this conversation has closed. Your words are kept.",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        )
        if (canReply && suggestions.isNotEmpty() && draft.isEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { for (s in suggestions) Chip(s, null, false) { draft = s } }
        if (about != null) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                EuLabel(if (aboutEdit) "Editing your message" else "Answering", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(SignalLink.quoteOf(about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { stopAbout() }) { Icon(Icons.Outlined.Close, if (aboutEdit) "Stop editing" else "Don't answer this one") }
        }
        // Writing is always possible. With the notification's reply path live the words go straight out;
        // without it they are handed to the app's own composer for this chat, ready to send there.
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.Bottom) {
            // ATTACH: a picture or a file. eumessages' own routes carry words only, so it is handed to the
            // conversation's own app, attached — after saying so (the dialog below).
            IconButton(onClick = { runCatching { pickFiles.launch("*/*") }.onFailure { chips.say("No file picker opened on this phone.") } }, modifier = Modifier.padding(bottom = 4.dp)) {
                Icon(Icons.Outlined.AttachFile, "Attach a picture or file", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedTextField(
                value = draft, onValueChange = { draft = it; failed = false }, modifier = Modifier.weight(1f), maxLines = 5,
                shape = RoundedCornerShape(20.dp), placeholder = { Text(if (canReply) "Reply through $app" else "Write here, send in $app") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            val ready = draft.isNotBlank()
            val c = MaterialTheme.colorScheme
            // SEND LATER, in plain sight: the clock beside Send (ghosted until there is something to send).
            Box {
                IconButton(onClick = { sendMenu = true }, enabled = ready && about == null, modifier = Modifier.padding(bottom = 4.dp)) {
                    Icon(Icons.Outlined.Schedule, "Send later", tint = if (ready) c.onSurfaceVariant else c.onSurfaceVariant.copy(alpha = 0.38f))
                }
                DropdownMenu(expanded = sendMenu, onDismissRequest = { sendMenu = false }) {
                    Text("Send later", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                    for ((label, t) in laterMoments()) DropdownMenuItem({ EuLabel("$label · ${momentShort(context, t)}", style = MaterialTheme.typography.bodyLarge) }, { sendMenu = false; goAt(draft.trim(), t) })
                    DropdownMenuItem({ EuLabel("Pick a time…", style = MaterialTheme.typography.bodyLarge) }, { sendMenu = false; val text = draft.trim(); pickTime(context) { t -> goAt(text, t) } })
                    if (!canReply) Text(
                        "At its time it is brought back to you to send in $app: it cannot go by itself until this chat has a message to answer.",
                        Modifier.widthIn(max = 260.dp).padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    )
                }
            }
            Box(
                Modifier.padding(bottom = 4.dp).size(48.dp).clip(CircleShape)
                    .background(if (ready) c.primary.copy(alpha = 0.20f) else c.surfaceVariant)
                    .combinedClickable(
                        enabled = (ready || !canReply) && !going,
                        onClick = { if (canReply) sendBox() else handOver(draft.trim()) },
                        onLongClick = { if (ready && about == null) sendMenu = true },      // held: the same choice of when it goes
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (canReply) Icons.AutoMirrored.Outlined.Send else Icons.AutoMirrored.Outlined.OpenInNew, if (canReply) "Send" else "Send in $app",
                    tint = if (ready) c.primary else c.onSurfaceVariant,
                )
            }
        }
        if (canReply) Spacer(Modifier.height(8.dp)) else Text(
            "Opens $app on this chat with your words ready to send. Sending from here returns with the next message.",
            Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    shown?.let { f -> PictureView(f) { shown = null } }
    shownThere?.let { u -> PictureView(u) { shownThere = null } }
    if (laterOpen) LaterDialog(store, conv) { laterOpen = false }
    attaching?.let { files ->
        val target = Pictures.targetOf(context, conv)?.let { appLabel(context, it) }
        val what = if (files.size == 1) "“${files[0].name}”" else "${files.size} files"
        AlertDialog(
            onDismissRequest = { attaching = null },
            title = { Text(if (target != null) "Send $what in $target?" else "Can't send $what from here") },
            text = {
                Text(
                    if (target != null) "eumessages sends words only. This opens $target on this chat with $what attached" + (if (draft.isNotBlank()) " and your words" else "") + "; you press send there."
                    else "eumessages is this phone's SMS app and can't send pictures or files by text yet. Nothing was sent.",
                )
            },
            confirmButton = {
                if (target != null) TextButton({
                    val text = draft.trim()
                    if (Pictures.handOff(context, conv, files, text)) {
                        scope.launch(Dispatchers.IO) { Sending.handed(store, id, Pictures.handedLine(files, text)) }
                        draft = ""; attaching = null
                    } else { attaching = null; chips.say("$target didn't open, so nothing was sent. Your words are still here.") }
                }) { EuLabel("Open $target") } else TextButton({ attaching = null }) { EuLabel("OK") }
            },
            dismissButton = { if (target != null) TextButton({ attaching = null }) { EuLabel("Cancel") } },
        )
    }
}

/** What a conversation shows (newest first, as the list runs), whether older messages are left, and how many were asked for. */
private class ThreadPage(val lines: List<Line>, val more: Boolean, val asked: Int)
/** Messages a conversation reads at first (a few screens' worth), and how many more each time it is scrolled near their start. */
private const val THREAD_PAGE = 80
private const val THREAD_PAGE_MORE = 200

private fun threadPage(context: Context, page: Store.Page, group: Boolean, asked: Int, conv: Long = -1): ThreadPage {
    // A reaction line whose message is here is shown as a chip under that message, not as a bubble of its own (Store.page).
    val reactions = page.reactions
    val ms = page.msgs
    val lines = buildList {
        var day = -1L
        for ((i, m) in ms.withIndex()) {
            val d = dayOf(m.time)
            val newDay = d != day
            if (newDay) { add(Line.Day(dayLabel(context, m.time))); day = d }
            val prev = ms.getOrNull(i - 1)?.takeIf { !newDay }
            val next = ms.getOrNull(i + 1)?.takeIf { dayOf(it.time) == d }
            fun same(o: Msg?) = o != null && o.out == m.out && o.sender == m.sender && o.call == null && m.call == null
            add(Line.Bubble(m, showSender = group && !m.out && !same(prev), first = !same(prev), last = !same(next) || next!!.time - m.time > 5 * 60_000, reactions = reactions[m.id].orEmpty(), faceOf = if (group && !m.out) conv else -1))
        }
    }.asReversed()
    return ThreadPage(lines, page.more, asked)
}

@Composable
private fun BubbleRow(
    store: Store, l: Line.Bubble, picked: Boolean, pick: () -> Unit, doors: ReactDoors,
    /** The words being looked for in this conversation ("" = none), and whether this is the match being looked at. */
    find: String = "", found: Boolean = false,
    retry: () -> Unit = {}, putBack: () -> Unit = {}, remove: () -> Unit = {},
    /** A backup's picture opened full size from WhatsApp's folder. */
    showThere: (android.net.Uri) -> Unit = {},
    show: (File) -> Unit,
) {
    // IN A GROUP, WHO IS SPEAKING, BY FACE (GroupFaces): beside the first bubble of each run from one sender, as their
    // app showed them; their initial where no picture came. The rest of the run keeps the same gutter.
    if (l.faceOf < 0) { BubbleBody(store, l, picked, pick, doors, find, found, retry, putBack, remove, showThere, show); return }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = if (l.showSender) 20.dp else 0.dp).width(30.dp)) { if (l.showSender) SenderFace(store, l.faceOf, l.m.sender, 28) }
        Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f)) { BubbleBody(store, l, picked, pick, doors, find, found, retry, putBack, remove, showThere, show) }
    }
}

/** A group sender's face as kept from their app's notification (Store.senderFace), else their initial. */
@Composable
private fun SenderFace(store: Store, conv: Long, sender: String, sizeDp: Int) {
    val file = remember(conv, sender) { store.senderFace(conv, sender) }
    val stamp = file.lastModified()
    val key = "s:${file.name}:$stamp"
    val bmp by produceState(faces.get(key), key) { value = faces.get(key) ?: if (stamp > 0) withContext(Dispatchers.IO) { decode(file, 96)?.also { faces.put(key, it) } } else null }
    val face = bmp
    if (face != null) Image(face, sender, Modifier.size(sizeDp.dp).clip(CircleShape), contentScale = ContentScale.Crop)
    else Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text(sender.trim().take(1).uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BubbleBody(
    store: Store, l: Line.Bubble, picked: Boolean, pick: () -> Unit, doors: ReactDoors,
    find: String, found: Boolean, retry: () -> Unit, putBack: () -> Unit, remove: () -> Unit,
    showThere: (android.net.Uri) -> Unit, show: (File) -> Unit,
) {
    val m = l.m
    val c = MaterialTheme.colorScheme
    val look = LocalLook.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val plain = look.bubbles == 2
    // the family's corners: 12 dp for a card, 4 dp where two bubbles of one run meet ("squarer": 8 and 2)
    val big = if (look.bubbles == 1) 8.dp else 12.dp; val small = if (look.bubbles == 1) 2.dp else 4.dp
    // a run from one sender reads as one block: the corners between its bubbles are tight
    val shape = if (m.out) RoundedCornerShape(big, if (l.first) big else small, if (l.last) big else small, big)
    else RoundedCornerShape(if (l.first) big else small, big, big, if (l.last) big else small)
    // Surface steps, not fills: theirs one step up from the page, the person's own the same step with a breath of the accent.
    val fill = if (m.out) lerp(c.surfaceVariant, c.primary, 0.14f) else c.surfaceVariant
    var showWas by remember(m.id) { mutableStateOf(false) }
    // HOW IT WENT (Sending): a message that has not gone is not drawn as one that has — outlined, not filled
    val unsent = m.out && m.state != Sending.SENT
    val stateLine = if (m.out) Sending.line(m.state, doors.app) else null
    Column(Modifier.fillMaxWidth().padding(top = if (l.first) (if (look.compact) 4.dp else 6.dp) else 2.dp), horizontalAlignment = if (m.out) Alignment.End else Alignment.Start) {
        if (l.showSender) Text(m.sender, Modifier.padding(start = if (plain) 2.dp else 12.dp, bottom = 2.dp), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        Column(
            Modifier.widthIn(max = 320.dp).clip(shape)
                .then(if (plain) Modifier else if (unsent) Modifier.border(1.dp, if (m.state == Sending.FAILED) c.error else c.outline, shape) else Modifier.background(fill))
                // the match being looked at wears the accent's ring
                .then(if (found) Modifier.border(2.dp, c.primary, shape) else Modifier)
                .clickable(onClick = pick)
                .padding(horizontal = if (plain) 2.dp else 12.dp, vertical = if (look.compact) 4.dp else 7.dp),
        ) {
            val file = m.media?.let { File(store.mediaDir, it) }
            if (file != null) {
                val bmp by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { decode(file, 1024) } }
                bmp?.let {
                    Image(it, "Picture", Modifier.padding(bottom = 4.dp).widthIn(max = 296.dp).heightIn(max = 360.dp).clip(RoundedCornerShape(8.dp)).clickable { show(file) }, contentScale = ContentScale.Fit)
                }
            }
            // A WHATSAPP BACKUP'S FILE, shown where it lies (picture, video's poster frame, voice message): read when the
            // bubble is drawn, scaled for it; gone or out of reach, the line that names it stays (wabackup/WaInline)
            val there = com.eumeter.eumessages.wabackup.waInline(m.ref?.takeIf { file == null })
            if (there != null) {
                val chips = LocalChips.current
                com.eumeter.eumessages.wabackup.WaInlineMedia(m.ref!!, there, showThere) { chips.say(it) }
            }
            val words = if (there != null) com.eumeter.eumessages.wabackup.WaMedia.withoutFileLine(m.text) else m.text
            // all shown text is selectable; web addresses in it open. A message its sender deleted keeps its words, greyed.
            if ((file == null || m.text != "[picture]") && words.isNotBlank()) SelectionContainer {
                Text(linked(words, c.primary, find, c.primary.copy(alpha = 0.28f)), style = MaterialTheme.typography.bodyLarge, color = if (m.gone) c.onSurfaceVariant else c.onSurface)
            }
            if (showWas && m.was != null) SelectionContainer {
                Text("Before: " + m.was, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            // under EVERY message: when it came, and what became of it — small and muted
            Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (m.star) { Icon(Icons.Outlined.Bookmark, "Kept", Modifier.size(12.dp), tint = c.primary); Spacer(Modifier.width(4.dp)) }
                // what is KNOWN of it there: arrived, read (a linked Signal's receipts, WhatsApp's page's ticks); unknown says nothing
                // (WhatsApp's ticks carry no clock: WaPage.NO_CLOCK)
                val reached = if (!m.out || unsent || m.gone) null else if (m.seen > 0) "Read" + (if (picked && m.seen > WaPage.NO_CLOCK) com.eumeter.look.EuClock.phrase(" " + clock(context, m.seen)) else "") else if (m.got > 0) "Arrived" else null
                val marks = listOfNotNull(stateLine, reached, (if (m.out) "Taken back" else "Deleted by sender").takeIf { m.gone }, "Edited".takeIf { m.was != null }, clock(context, m.time).takeIf { !com.eumeter.look.EuClock.hidden })
                Text(
                    marks.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = if (m.out && m.state == Sending.FAILED) c.error else c.onSurfaceVariant.copy(alpha = 0.8f), maxLines = 1,
                    modifier = if (m.was != null) Modifier.clickable { showWas = !showWas } else Modifier,
                )
            }
        }
        if (l.reactions.isNotEmpty() || !m.wreact.isNullOrBlank()) ReactionChips(l.reactions, m.out, m.wreact)
        // NOT SENT: Retry in sight under the bubble, without a tap to find it. HANDED: eumessages can't see the
        // other app send it, so the line says only what it knows, and the words can be put back.
        if (m.out && m.state == Sending.FAILED) Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = retry) { EuLabel("Retry") }
            TextButton(onClick = putBack) { EuLabel("Put back in the box") }
            TextButton(onClick = remove) { EuLabel("Remove", color = c.error) }
        }
        if (m.out && m.state == Sending.HANDED && picked) Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { pick(); putBack() }) { EuLabel("Put back in the box") }
            TextButton(onClick = { pick(); remove() }) { EuLabel("Remove this line") }
        }
        // a tapped message offers what can be done with it — each with its word (they were four bare icons)
        if (picked) Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            val tint = c.onSurfaceVariant
            val linked = doors.linked?.takeIf { !m.gone && m.state == Sending.SENT }
            if (linked != null) {
                LinkedReact(linked, m, l.reactions, tint, pick)
                BubbleAct(Icons.AutoMirrored.Outlined.Reply, "Answer", tint) { pick(); linked.answer(m) }
                if (SignalLink.canReword(m)) BubbleAct(Icons.Outlined.Edit, "Edit", tint) { pick(); linked.edit(m) }
                if (SignalLink.canChange(m)) BubbleAct(Icons.AutoMirrored.Outlined.Undo, "Take back", tint) { pick(); linked.unsend(m) }
            } else if (doors.linked == null) ReactButton(doors, tint, pick)
            BubbleAct(if (m.star) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, if (m.star) "Unkeep" else "Keep", if (m.star) c.primary else tint) {
                pick(); scope.launch(Dispatchers.IO) { store.setStar(m.id, !m.star) }
            }
            val chips = LocalChips.current
            BubbleAct(Icons.Outlined.ContentCopy, "Copy", tint) {
                pick()
                val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                if (clip == null || runCatching { clip.setPrimaryClip(android.content.ClipData.newPlainText("message", m.text)) }.isFailure) chips.say("The phone didn't take the copy.")
            }
            BubbleAct(Icons.Outlined.Share, "Share", tint) {
                pick()
                runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.text), null)) }
                    .onFailure { chips.say("No app on this phone took the share.") }
            }
        }
    }
}

/** One thing to do with a tapped message: its icon AND its word (docs/FAMILY_UI.md §4: an icon alone only for the handful everyone knows). */
@Composable
private fun BubbleAct(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint); Spacer(Modifier.width(6.dp))
        EuLabel(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The chips under a message: each emoji once, with how many gave it; each person's latest reaction counts.
 * Tapped (or held): the lines as they arrived, word for word, selectable — what came is never hidden for good.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReactionChips(lines: List<Msg>, out: Boolean, page: String? = null) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val given = remember(lines) { lines.mapNotNull { Reactions.given(it.text, it.sender, it.out, it.time, it.id, it.react) } }
    // WHATSAPP'S PAGE, where it has shown this message, says what stands now (made in WhatsApp too); who gave them, where
    // the notifications' lines say. Else the lines alone.
    val fromPage = remember(page) { WaPage.chips(page) }
    val chips = remember(given, page) {
        if (page == null) Reactions.chips(given)
        else { val who = Reactions.chips(given).associate { it.emoji to it.who }; fromPage.map { (e, n) -> Reactions.Chip(e, who[e]?.takeIf { it.size == n } ?: List(n) { "" }) } }
    }
    var open by remember(lines.firstOrNull()?.id) { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 6.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        val chipMod = Modifier.clip(RoundedCornerShape(4.dp)).background(c.surfaceVariant).border(1.dp, c.outlineVariant, RoundedCornerShape(4.dp))
            .combinedClickable(onClick = { open = !open }, onLongClick = { open = !open }).padding(horizontal = 6.dp, vertical = 2.dp)
        if (chips.isEmpty()) Text("Reaction taken back", chipMod, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        for (ch in chips) Text(
            ch.emoji + if (ch.who.size > 1) " ${ch.who.size}" else "",
            chipMod.semantics { contentDescription = ch.emoji + (if (ch.who.all { it.isEmpty() }) " × ${ch.who.size}" else " from " + ch.who.filter { it.isNotEmpty() }.joinToString(", ")) },
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp), color = c.onSurface,
        )
    }
    if (open) Column(Modifier.widthIn(max = 320.dp).padding(horizontal = 8.dp, vertical = 2.dp), horizontalAlignment = if (out) Alignment.End else Alignment.Start) {
        if (page != null) SelectionContainer {
            Text(
                "On WhatsApp's page: " + (fromPage.joinToString("  ") { (e, n) -> if (n > 1) "$e $n" else e }.ifEmpty { "none" }),
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
            )
        }
        for (r in lines) SelectionContainer {
            Text(
                (if (r.out) "You" else r.sender) + ": " + r.text + com.eumeter.look.EuClock.phrase(" · " + clock(context, r.time)),
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
            )
        }
    }
}

/** "React" where Signal is linked: the usual ones, or any emoji typed; the person's own reaction, given again, is taken back. */
@Composable
private fun LinkedReact(doors: LinkedDoors, m: Msg, reactions: List<Msg>, tint: Color, pick: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    // the last line of the person's own says what stands now (a "Removed …" line = nothing)
    val mine = remember(reactions) { reactions.lastOrNull { it.out }?.let { Reactions.given(it.text, it.sender, true, it.time, it.id, it.react) }?.takeIf { !it.removed }?.emoji }
    fun give(e: String) { open = false; pick(); doors.react(m, e, e == mine) }
    Box {
        BubbleAct(Icons.Outlined.AddReaction, "React", tint) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                for (e in (listOf("👍", "❤️", "😂", "😮", "😢", "🙏") + listOfNotNull(mine)).distinct()) Box(
                    Modifier.size(40.dp).clip(CircleShape).background(if (e == mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.20f) else Color.Transparent)
                        .clickable { give(e) }.semantics { contentDescription = if (e == mine) "Take back $e" else "React with $e" },
                    contentAlignment = Alignment.Center,
                ) { Text(e, fontSize = 20.sp) }
            }
            OutlinedTextField(
                value = typed, onValueChange = { typed = it }, singleLine = true, shape = RoundedCornerShape(12.dp), placeholder = { Text("Another emoji") },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).width(220.dp),
                trailingIcon = { if (SignalWords.emoji(typed) != null) IconButton(onClick = { SignalWords.emoji(typed)?.let(::give) }) { Icon(Icons.Outlined.Check, "React with it") } },
            )
        }
    }
}

/** "React" on a tapped message: the app's own reaction buttons if its notification has any; else it says plainly that reacting isn't possible. */
@Composable
private fun ReactButton(doors: ReactDoors, tint: Color, pick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val note = MaterialTheme.typography.bodySmall
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Icons.Outlined.AddReaction, null, Modifier.size(18.dp), tint = tint); Spacer(Modifier.width(6.dp))
            EuLabel("React", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (doors.own.isNotEmpty()) {
                Text("${doors.app}'s own buttons", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                for (b in doors.own) DropdownMenuItem({ EuLabel(b, style = MaterialTheme.typography.bodyLarge) }, { open = false; pick(); doors.pressOwn(b) })
                Text(
                    "What these react to is ${doors.app}'s choice: usually the message its notification shows.",
                    Modifier.widthIn(max = 280.dp).padding(horizontal = 12.dp, vertical = 4.dp), style = note, color = c.onSurfaceVariant,
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
            Text(
                (if (doors.own.isEmpty()) "Reacting isn't possible here: ${doors.app}'s notification offers no reaction button, and Android gives eumessages only its reply box, which sends text. React in ${doors.app} itself.\n\n" else "") +
                    "Replying to this one message isn't possible either: a reply from eumessages goes to the conversation as a whole.",
                Modifier.widthIn(max = 280.dp).padding(horizontal = 12.dp, vertical = 6.dp), style = note, color = c.onSurfaceVariant,
            )
        }
    }
}

// ── settings ────────────────────────────────────────────────────────────────

@Composable
private fun SettingsScreen(store: Store, access: Boolean, askAccess: () -> Unit, openMirror: () -> Unit, at: Int = 0, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources = loaded(store, initial = emptyList()) { store.sources() }
    val readThere = loaded(store, initial = false) { store.markReadThere }
    val deliver = loaded(store, initial = false) { store.deliver }
    val takeOver = loaded(store, initial = false) { store.takeOver }
    val rounds = loaded(store, initial = "") { store.roundTimes }
    val showMessages = loaded(store, initial = true) { store.showMessages }
    val showEmails = loaded(store, initial = false) { store.showEmails }
    var seeing by remember { mutableStateOf(false) }
    var passedOver by remember { mutableStateOf<List<Skipped>?>(null) }
    var contactsOn by remember { mutableStateOf(Contacts.allowed(context)) }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsOn = it }
    val homeApp by produceState(false) { value = withContext(Dispatchers.IO) { Launcher.available(context) } }
    val chips = LocalChips.current
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) store.deliver = true
        // a refusal used to leave the switch off without a word
        else chips.say("Android didn't allow eumessages to notify, so the switch stays off. It can be allowed in the phone's Settings › Apps › eumessages.")
    }
    var askWipe by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var importing by remember { mutableStateOf(false) }
    var imported by remember { mutableStateOf<String?>(null) }
    val pickSignal = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true; imported = null
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { SignalExport.import(it, store, SIGNAL) } }.getOrNull()
            }
            importing = false
            imported = if (r == null || r.conversations == 0) "Nothing readable was found in that file."
            else "Brought in ${r.messages} new messages across ${r.conversations} conversations."
        }
    }
    // SETTINGS, ORGANISED (Jim, 2026-11-23: "great to be so extensive but overwhelming and hard to navigate"): the
    // family's settings pages (eu-look EuSettings). The first page is the groups below, each with its icon and one line
    // of what is inside, and a search over every setting; each group opens its own page. Every section and row is
    // the one that stood in the single long column before: none removed, none renamed.
    // (from the set-up card's "See how": Settings opens at Text messages or at Signal)
    val pages = rememberEuSettingsState(open = if (at > 0) "sources" else null, focus = when (at) { 1 -> "Text messages"; 2 -> "Signal"; 3 -> "WhatsApp's own page"; else -> null })
    BackHandler { if (!pages.back()) back() }
    val gap = @Composable { Spacer(Modifier.height(20.dp)) }
    val groups = listOf(
        EuSettingsGroup(
            "sources", "Where messages come from", "Notification access, text messages, Signal, and each app.", Icons.Outlined.MoveToInbox,
            listOf(
                EuSetting("Notification access", "allow system setting"), EuSetting("What eumessages can and cannot see", "read receipts reactions edits deleted pictures"),
                EuSetting("Notifications passed over", "skipped"), EuSetting("Text messages", "SMS app texts bring in"), EuSetting("Signal", "link linked device unlink"), EuSetting("WhatsApp's own page", "link whatsapp web whole chat reactions ticks unlink"),
                EuSetting("WhatsApp backup", "whatsapp backup key 64-digit end-to-end encrypted crypt15 history read"),
                EuSetting("Apps", "WhatsApp Telegram switch off an app's own notification setting"),
            ),
        ) {
            EuSettingAnchor("Notification access", "What eumessages can and cannot see", "Notifications passed over") {
                EuSection(
                    "Notification access",
                    if (access) "On. eumessages reads messages from notifications and replies through them. What it keeps stays on this phone."
                    else "Off. Nothing new arrives until it is allowed.",
                )
                TextButton(onClick = askAccess, contentPadding = PaddingValues(0.dp)) { EuLabel(if (access) "Open system setting" else "Allow notification access") }
                EuNavRow("What eumessages can and cannot see", { seeing = true }, about = "Read receipts, reactions, edits, deleted messages, pictures: what a notification carries and what it does not.")
                EuNavRow("Notifications passed over", { scope.launch { passedOver = withContext(Dispatchers.IO) { store.skipped() } } }, about = "Ones that looked like a message and were not taken as one, with how the app described them.")
            }
            gap()
            // WHERE MESSAGES COME FROM, together: notifications (above), then the SMS app and Signal, then each app
            EuSettingAnchor("Text messages") { SmsSettings(store) }
            EuSettingAnchor("Signal") { com.eumeter.eumessages.signal.SignalSettings(store) }
            EuSettingAnchor("WhatsApp's own page", "Link WhatsApp") { com.eumeter.eumessages.web.WaWebSettings(store) }
            // the person's own WhatsApp backup, read with their own key (MSG-3; opt-in)
            EuSettingAnchor("WhatsApp backup") { com.eumeter.eumessages.wabackup.WaBackupSettings(store) }
            if (sources.isNotEmpty()) EuSettingAnchor("Apps") {
                EuSection("Apps", "Switch one off and eumessages stops taking anything from it. What is already here stays.")
                Spacer(Modifier.height(6.dp))
                // message apps first, then mail apps (listed only while mail shows here by itself: a switch for one would do
                // nothing otherwise); within each, the most recently heard from first
                for (s in sources.filter { showEmails || it.kind != Rules.EMAILS }.sortedBy { it.kind }) androidx.compose.runtime.key(s.pkg) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(s.pkg, 30); Spacer(Modifier.width(12.dp))
                        Text(appLabel(context, s.pkg), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (deliver) IconButton(onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, s.pkg)) }
                                .onFailure { chips.say("${appLabel(context, s.pkg)}'s notification setting didn't open. It is in the phone's Settings › Apps.") }
                        }) { Icon(Icons.Outlined.Notifications, "${appLabel(context, s.pkg)}'s own notification setting", tint = muted) }
                        EuSwitch(checked = s.included, onCheckedChange = { on -> scope.launch(Dispatchers.IO) { store.setIncluded(s.pkg, on) } })
                    }
                }
            }
        },
        EuSettingsGroup(
            "notifications", "Notifications", "Who notifies you of a message, and when: at once or in rounds.", Icons.Outlined.Notifications,
            listOf(
                EuSetting("eumessages delivers the notifications", "notify sound"), EuSetting("Take the apps' own notifications down", "duplicate twice silent"),
                EuSetting("Rounds", "times of day held batch quiet three a day"),
            ),
        ) {
            EuSettingAnchor("eumessages delivers the notifications") {
                EuSwitchRow(
                    "eumessages delivers the notifications", deliver,
                    { on ->
                        if (!on) store.deliver = false
                        else if (Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(context)) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else store.deliver = true
                    },
                    about = "Each new message gets one notification from eumessages. A tap opens it here; its Reply goes out through the app the message came from.",
                )
            }
            EuSettingAnchor("Take the apps' own notifications down") {
                if (deliver) {
                    Spacer(Modifier.height(12.dp))
                    EuSwitchRow(
                        "Take the apps' own notifications down", takeOver, { store.takeOver = it },
                        about = "So a message ends up showing once, from eumessages. The app's own notification stands for a few seconds first, with its sound; the bell beside each app below opens its own setting, where it can be made silent.",
                    )
                }
            }
            gap()
            EuSettingAnchor("Rounds") { RoundsSettings(store, rounds, deliver) }
        },
        EuSettingsGroup(
            "reading", "Reading and sending", "Read marks in other apps, and the moment to take a message back.", Icons.AutoMirrored.Outlined.Send,
            listOf(EuSetting("When you read here, also mark read in other apps", "read receipts seen"), EuSetting("Sending", "take back undo delay seconds at once")),
        ) {
            EuSettingAnchor("When you read here, also mark read in other apps") {
                EuSwitchRow(
                    "When you read here, also mark read in other apps", readThere, { store.markReadThere = it },
                    about = "WhatsApp and the other apps whose messages come from notifications: their own “mark as read” is pressed, so the other side may see it read. Text messages (as the SMS app), a linked Signal and eumail are always told.",
                )
            }
            gap()
            EuSettingAnchor("Sending") { SendingSettings() }
        },
        EuSettingsGroup(
            "kinds", "Messages and mail", "What is kept and shown here: chats and texts, mail, eumail's inboxes.", Icons.Outlined.MailOutline,
            listOf(
                EuSetting("Messages", "chats texts recorded"), EuSetting(MailView.SETTINGS_TITLE, "email"), EuSetting(MailView.ALONE_TITLE, "email mail apps"),
                EuSetting(MailView.EUMAIL_TITLE, "email inboxes accounts"), EuSetting(MailView.HOW_TITLE, "one place two sides email tab"), EuSetting("Which inboxes", "eumail accounts folders"),
            ),
        ) {
            EuSettingAnchor("Messages") {
                EuSection("Messages", "One that is off is not recorded at all, and nothing is filled in when it is switched back on.")
                EuSwitchRow("Messages", showMessages, { store.showMessages = it }, about = "Chats and texts. Off: none are recorded; earlier ones are kept, hidden.")
            }
            gap()
            EuSettingAnchor(MailView.SETTINGS_TITLE, MailView.ALONE_TITLE, MailView.EUMAIL_TITLE, MailView.HOW_TITLE, "Which inboxes") { MailSettings(store) }
        },
        EuSettingsGroup(
            "appearance", "Appearance", "The shared inbox and its view; dark or light, text size, spacing, bubbles, background, motion.", Icons.Outlined.Palette,
            listOf(EuSetting("Appearance", "dark light theme text size roomy close bubbles squarer plain lines colour tones background picture wallpaper classic motion"), EuSetting("Home", "shared inbox view list grid by app each app as itself for itself strip manager together tap opens")),
        ) {
            EuSettingAnchor("Home") {
                // each app for itself is the home (the strip at the top); the shared inbox is one more place
                val l = LocalLook.current
                EuSwitchRow(Places.INBOX_SWITCH, l.inbox, { on -> Look.set(context) { it.copy(inbox = on) } }, about = Places.INBOX_ABOUT)
                if (l.inbox) {
                    EuViewRow(homeViews(), l.home, { v -> Look.set(context) { it.copy(home = v) } }, label = Places.VIEW_LABEL, about = Places.VIEW_ABOUT)
                    EuSwitchRow(Places.TAP_SWITCH, l.tapHere, { on -> Look.set(context) { it.copy(tapHere = on) } }, about = Places.TAP_ABOUT_PHONE)
                }
            }
            gap()
            EuSettingAnchor("Appearance") { AppearanceSettings() }
        },
        EuSettingsGroup(
            "people", "Computer and contacts", "The link with your computer, and finding people by name.", Icons.Outlined.Devices,
            listOf(EuSetting("Computer", "desktop link Bluetooth pair carry eusync sealed"), EuSetting("Contacts", "names people calls WhatsApp Signal")) +
                (if (homeApp) listOf(EuSetting("eumeter is the home app")) else emptyList()),
        ) {
            EuSettingAnchor("Computer") { ComputerSettings(store) }
            EuSettingAnchor("Contacts") {
                EuSection(
                    "Contacts",
                    if (contactsOn) "On. People can be found by name when starting a message, a person's chat or a voice or video call opens in WhatsApp or Signal from the conversation's menu, and the same person is linked across apps."
                    else "Off. With it, people can be found by name, calls and chats open in WhatsApp or Signal from a conversation's menu, and the same person is linked across apps.",
                )
                if (!contactsOn) TextButton(onClick = { askContacts.launch(android.Manifest.permission.READ_CONTACTS) }, contentPadding = PaddingValues(0.dp)) { EuLabel("Allow contacts") }
            }
            if (homeApp) EuSettingAnchor("eumeter is the home app") {
                Spacer(Modifier.height(16.dp))
                EuSection("eumeter is the home app", "So a conversation opens on its exact chat at any time, and New message lists each app's chats.")
            }
        },
        EuSettingsGroup(
            "data", "What is kept", "The mirror, bringing in earlier messages, deleting everything.", Icons.Outlined.Inventory2,
            listOf(
                EuSetting("Mirror", "counts when messages reach you"), EuSetting("Let eumeter record these", "share family"),
                EuSetting("Earlier messages", "import history export WhatsApp Signal main.jsonl"), EuSetting("Delete everything kept here", "wipe erase remove all"),
            ),
        ) {
            EuSettingAnchor("Mirror", "Let eumeter record these") {
                EuSection("Mirror", "When messages reach you, and through which apps: counted here, from what arrived here.")
                TextButton(onClick = openMirror, contentPadding = PaddingValues(0.dp)) { EuLabel("Open the mirror") }
                // the same rows to eumeter, the family's measure tracker — only when asked, and only what the mirror counts
                var sharing by remember { mutableStateOf(store.shareWithEumeter) }
                EuSwitchRow("Let eumeter record these", sharing, { store.shareWithEumeter = it; sharing = it },
                    about = "When messages arrived and through which app — never who sent them, never what they said. eumeter keeps them as its own data.")
            }
            gap()
            EuSettingAnchor("Earlier messages") {
                EuSection(
                    "Earlier messages",
                    "Each app can hand over its own history, and eumessages reads the file it writes.\n" +
                        "WhatsApp, one chat at a time: in the chat, ⋮ › More › Export chat, and share it to eumessages.\n" +
                        "Signal, one chat: export the chat and share its file here the same way. " +
                        "Signal, everything: Settings › Chats › Export chat history, then choose the main.jsonl file it wrote.",
                )
                FilledTonalButton(enabled = !importing, onClick = { pickSignal.launch(arrayOf("*/*")) }) {
                    EuLabel(if (importing) "Reading Signal's export…" else "Choose Signal's main.jsonl")
                }
                imported?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = muted) }
            }
            gap()
            EuSettingAnchor("Delete everything kept here") {
                TextButton(onClick = { askWipe = true }, contentPadding = PaddingValues(0.dp)) { EuDeleteIcon(null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); EuLabel("Delete everything kept here", color = MaterialTheme.colorScheme.error) }
            }
        },
    )
    EuSettingsPages(groups, pages, back, motion = LocalLook.current.motion)
    if (seeing) AlertDialog(
        onDismissRequest = { seeing = false },
        title = { Text("What eumessages can and cannot see") },
        text = { SelectionContainer { Text(CAN_AND_CANNOT, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = { TextButton({ seeing = false }) { EuLabel("Close") } },
    )
    passedOver?.let { list ->
        AlertDialog(
            onDismissRequest = { passedOver = null },
            title = { Text("Passed over") },
            text = {
                // newest first; field names and titles only, no message text — all of it can be selected and copied
                SelectionContainer {
                    Text(
                        if (list.isEmpty()) "Nothing yet. When an app eumessages listens to posts a notification that looks like a message and is not taken as one (a community's announcements, say), it is listed here with how the app described it."
                        else list.joinToString("\n\n") { k -> "${appLabel(context, k.pkg)} · ${DateFormat.format(com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), k.time)}\n${k.why}\n${k.what.trim()}" },
                        Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = { TextButton({ passedOver = null }) { EuLabel("Close") } },
        )
    }
    if (askWipe) AlertDialog(
        onDismissRequest = { askWipe = false },
        title = { Text("Delete everything?") },
        text = { Text("Removes every conversation and picture eumessages has kept. Nothing changes in the apps the messages came from.") },
        confirmButton = { TextButton({ askWipe = false; Kept.clear(); scope.launch(Dispatchers.IO) { store.deleteAll(); Kept.clear() } }) { EuLabel("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ askWipe = false }) { EuLabel("Cancel") } },
    )
}

/** Said once, plainly: everything eumessages knows is what an app put in a notification. */
private const val CAN_AND_CANNOT =
    "Everything here comes from the notifications other apps show, except what reaches eumessages itself: a Signal account linked to it, text messages while it is the phone's SMS app, mail read from eumail. It never opens other apps' own stores.\n\n" +
    "IT CAN SEE\n" +
    "· Each message an app shows in a notification: who, the words, when, in which chat or group.\n" +
    "· A picture, when the notification carries it. It is copied the moment it arrives; afterwards it cannot be fetched.\n" +
    "· That you answered or read somewhere else: the app takes its notification down, or lists your own message in it. The conversation is then marked read here.\n" +
    "· That a sender deleted or edited a message, while its notification is still up and the app changes it. What arrived is kept and marked “Deleted by sender”; an edited message keeps its earlier words (tap “Edited”).\n" +
    "· A reaction, in apps that notify of it: the app sends it as a line of text (“Reacted 👍 to …”); eumessages reads it and shows it as a chip under the message it is about. Tap the chip for the line as it came. Every reaction held is under Reactions on the home, also where the message it is about isn't held.\n" +
    "· What you send from the app itself or another device, when the app lists it in its notification: shown as yours. Everything of yours held here is under Sent on the home.\n" +
    "· Which community a group belongs to, when the notification says so: in the group's title (“Community: Group”) or in the line under it. The list then shows it under its community.\n\n" +
    "IT CANNOT SEE\n" +
    "· Whether others received or read what you sent. Ticks and read receipts are never in a notification.\n" +
    "· Reactions to other people's messages, or anything in a muted chat, a locked chat, or an app set to hide content.\n" +
    "· Messages from before access was allowed, and what you write inside the other app.\n" +
    "· The sound of a voice message, a video, a document: the notification only says there is one.\n" +
    "· Which of two things happened when a chat's only shown message vanishes with its notification: it was read elsewhere, or deleted. It is taken as read, and the message is kept.\n" +
    "· Which community a group belongs to, when the notification doesn't name it. ⋮ on the conversation files it by hand, and Details there shows what the notification said.\n\n" +
    "IT CANNOT DO\n" +
    "· React to a message, edit one, or unsend one, except in a one-to-one Signal conversation while Signal is linked (Settings › Signal), where all three work, and it shows when your message was read. A notification's reply door carries text only. Only an app that puts its own reaction button on its notification can be reacted through; otherwise React says it isn't possible. eumessages never sends an emoji in a reaction's place. Replying to one particular message (quoting it) isn't possible either: a reply goes to the conversation as a whole.\n" +
    "· Send the first message of a new chat by itself: it hands your words to the app. For WhatsApp, linking its own page (Settings › WhatsApp's own page) lifts this: any chat can be written to at any time, and the whole chat, with its reactions and ticks, can be seen and answered there.\n\n" +
    "With “Take the apps' own notifications down” on, the app's notification is gone after a few seconds, and with it the signs of read elsewhere, deleted and edited."

// ── small parts ─────────────────────────────────────────────────────────────

/** Faces decoded lately (conversation id and file stamp), and each app's icon: so a long list scrolls without decoding again. */
private val faces = object : android.util.LruCache<String, ImageBitmap>(12 shl 20) { override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 }
private val appIcons = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
private val NO_ICON = ImageBitmap(1, 1)

/** The conversation's face as its app showed it (else its initial), with the source app's icon at its corner. */
@Composable
internal fun Face(store: Store, c: Conv, sizeDp: Int, badge: Boolean) {
    val file = store.avatarFile(c.id)
    val stamp = file.lastModified()
    // kept once decoded: a row scrolled back into view shows its face at once instead of its initial first
    val faceKey = "${c.id}:$stamp"
    val bmp by produceState(faces.get(faceKey), c.id, stamp) {
        // a new picture (a new stamp) is decoded afresh; the one before stays on screen meanwhile
        value = faces.get(faceKey) ?: if (stamp > 0) withContext(Dispatchers.IO) { decode(file, 200)?.also { faces.put(faceKey, it) } } else null
    }
    Box(Modifier.size(sizeDp.dp)) {
        val face = bmp
        if (face != null) Image(face, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Text(c.title.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (badge) Box(Modifier.align(Alignment.BottomEnd).size((sizeDp * 0.42f).dp).clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(1.5.dp)) {
            AppIcon(c.pkg, 0, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun AppIcon(pkg: String, sizeDp: Int, modifier: Modifier = Modifier.size(sizeDp.dp)) {
    val context = LocalContext.current
    // texts eumessages carries itself belong to no installed app ("sms"): the text-message icon stands for them
    if (pkg == Sms.PKG) { Icon(Icons.Outlined.Sms, Sms.LABEL, modifier, tint = MaterialTheme.colorScheme.onSurfaceVariant); return }
    // one decode per app, not per row: every row entering a long list used to ask the package manager again
    val bmp = remember(pkg) { appIcons.getOrPut(pkg) { runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() ?: NO_ICON } }
        .takeIf { it !== NO_ICON }
    if (bmp != null) Image(bmp, null, modifier)
    else Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
}

/** Decodes a kept picture no larger than it will be shown. */
internal fun decode(file: File, maxSide: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

internal fun appLabel(context: Context, pkg: String): String = if (pkg == Sms.PKG) Sms.LABEL else appLabels[pkg] ?: runCatching {
    // asked of the package manager once per app, not at every drawing of every row and chip (it is a call into
    // the system, made on the main thread while the list scrolls); an app that is not installed is asked again
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().also { appLabels[pkg] = it }
}.getOrDefault(pkg)

private fun dayOf(t: Long): Long = Calendar.getInstance().run {
    timeInMillis = t; get(Calendar.YEAR) * 1000L + get(Calendar.DAY_OF_YEAR)
}

internal fun clock(context: Context, t: Long): String = DateFormat.getTimeFormat(context).format(Date(t))

private fun dayLabel(context: Context, t: Long): String = when {
    DateUtils.isToday(t) -> "Today"
    DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Yesterday"
    else -> com.eumeter.common.EuDate.date(t)
}

/** The inbox's short stamp: the clock today, the weekday this week, the date before that. */
internal fun shortWhen(context: Context, t: Long): String {
    val now = System.currentTimeMillis()
    if (!MailTime.plausible(t, now)) return ""   // no date, or one that cannot be: nothing is shown
    return when {
        // the clock hidden (EuClock): the day stands for today's time
        DateUtils.isToday(t) -> com.eumeter.look.EuClock.time(clock(context, t), "Today")
        now - t < 6 * DateUtils.DAY_IN_MILLIS -> DateFormat.format("EEE", t).toString()
        else -> DateFormat.format("MM/dd", t).toString()
    }
}

/**
 * Settings › Computer: the link with eumessages on the person's computer
 * (Link.kt). One switch; the computer is chosen from those the phone is
 * already paired with, and the permission is asked for only here.
 */
@Composable
private fun ComputerSettings(store: Store) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val v by store.version.collectAsState()
    val on = remember(v) { store.link }
    val peer = remember(v) { store.linkPeer }
    val state by Link.state.collectAsState()
    var allowed by remember { mutableStateOf(Link.allowed(context)) }
    val chips = LocalChips.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok
        if (ok) { store.link = true; Link.start(context) }
        // a refusal used to leave the switch off without a word
        else chips.say("Android didn't allow eumessages to use Bluetooth devices, so the link stays off. It can be allowed in the phone's Settings › Apps › eumessages.")
    }
    Text("Computer", style = MaterialTheme.typography.titleMedium)
    // eusync's Nearby, when it is on, carries the messages instead of this link (Link, riding): looked at again on opening
    LaunchedEffect(Unit) { Link.recheck() }
    if (remember(state) { Link.riding }) {
        SelectionContainer {
            Text("eusync's Nearby is on, so messages go to the computer through it (eusync › Settings › Nearby, Messages switched on at both ends). The switch below is for when eusync's Nearby is off.",
                Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        if (state.isNotBlank()) SelectionContainer { Text(state, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Link with eumessages on your computer, over Bluetooth. Messages show there, and what you write there is sent from this phone.",
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = muted,
        )
        Spacer(Modifier.width(12.dp))
        EuSwitch(checked = on, onCheckedChange = { want ->
            if (!want) { store.link = false; Link.stop() }
            else if (allowed) { store.link = true; Link.start(context) }
            else if (android.os.Build.VERSION.SDK_INT >= 31) ask.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
        })
    }
    if (on) {
        val computers = remember(v, allowed) { Link.paired(context) }
        if (computers.isEmpty()) Text("Pair this phone with the computer in the phone's Bluetooth settings first.", style = MaterialTheme.typography.bodySmall, color = muted)
        else Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((addr, name) in computers) Chip(name, null, addr == peer, small = true) {
                if (addr == peer) { store.linkPeer = ""; Link.stop() } else { store.linkPeerName = name; store.linkPeer = addr; Link.start(context) }
            }
        }
        if (state.isNotBlank() && peer.isNotBlank() && !Link.riding) SelectionContainer { Text(state, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
    }
    CarrySettings(store)
    Spacer(Modifier.height(20.dp))
}

/**
 * Settings › Computer › "Carry with eusync" (PhoneCarry; docs/EUSAFE_PROTECT.md P4): shown only once eusync on this
 * phone carries the family's folders (its "carrier" offer), never a switch that does nothing. Off until switched on.
 */
@Composable
private fun CarrySettings(store: Store) {
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val v by store.version.collectAsState()
    var carrier by remember { mutableStateOf(false) }
    var eusafe by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { carrier = PhoneCarry.carrierPresent(context); eusafe = PhoneCarry.eusafePresent(context) }
    }
    var on by remember { mutableStateOf(PhoneCarry.on(context)) }
    if (!carrier && !on) return
    val hasKey = remember(v, on) { PhoneCarry.hasKey(context) }
    val carried = remember(v, on) { PhoneCarry.carried(context) }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Carry with eusync", style = MaterialTheme.typography.bodyLarge)
            Text("Your chats and answer-later list, sealed on this phone, kept in a folder eusync carries to your computer, where eumessages shows and searches them.",
                style = MaterialTheme.typography.bodySmall, color = muted)
        }
        Spacer(Modifier.width(12.dp))
        EuSwitch(checked = on, onCheckedChange = { want -> PhoneCarry.setOn(context, want); on = want })
    }
    SelectionContainer {
        Text(
            when {
                !on -> "Sealed with a key eusafe gives eumessages: eusync and the place it carries to can't read them. Only between your own devices, never into a shared room."
                !eusafe -> "This needs eusafe on this phone: it gives eumessages the key the messages are sealed with. Nothing is carried until then."
                !hasKey -> "Waiting for eusafe: open eusafe and unlock it once on this phone. It then gives eumessages the key, and eusync never has it."
                carried == 0 -> "Sealing your messages for eusync."
                else -> "$carried messages sealed for eusync. New ones follow. On the computer: eumessages › Settings › Phone › Through eusync."
            },
            Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = muted,
        )
    }
    if (on && eusafe && !hasKey) {
        TextButton(onClick = { context.packageManager.getLaunchIntentForPackage(com.eumeter.common.EuApps.EUSAFE.androidPackage!!)?.let { runCatching { context.startActivity(it) } } }) {
            Text("Open eusafe")
        }
    }
}

/** The family link's kind for a conversation. */
const val LINK_THREAD = "thread"

/** A conversation as a family link: its app and that app's own key, which every device's store shares. */
fun threadLink(c: Conv) = com.eumeter.common.EuLink(
    com.eumeter.common.EuApps.EUMESSAGES.name, LINK_THREAD, c.pkg + "|" + c.key, label = c.title,
)
