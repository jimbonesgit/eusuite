package com.eumeter.eumessages.signal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.InboxService
import com.eumeter.eumessages.LocalChips
import com.eumeter.eumessages.Notifier
import com.eumeter.eumessages.Store
import com.eumeter.eumessages.loaded
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings › Signal: link eumessages as one of the person's Signal devices
 * (a code scanned with Signal), see how the link stands, unlink. Offered,
 * never pressed.
 *
 * BEFORE the link is made the page says, plainly, what it carries and what
 * it does not (U22: "linking Signal makes Signal worse" was the link taking
 * over silently and carrying less). That list is [SignalCarries]; it is
 * written from what SignalLink really does, and changes when that does.
 * The link under way (code, state, failure) lives in SignalLink, so
 * rotating or leaving this page loses nothing.
 */
@Composable
fun SignalSettings(store: Store) {
    val context = LocalContext.current
    val chips = LocalChips.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val linked = loaded(store, initial = false) { SignalLink.linked(context) }
    val unopened = loaded(store, initial = 0) { SignalLink.unopened(context) }
    val state by SignalLink.state.collectAsState()
    val detail by SignalLink.detail.collectAsState()
    val url by SignalLink.linkUrl.collectAsState()
    val busy by SignalLink.busy.collectAsState()
    var askUnlink by remember { mutableStateOf(false) }
    var showCarries by rememberSaveable { mutableStateOf(false) }
    var showDetail by rememberSaveable { mutableStateOf(false) }
    // a link begun and cut short by eumessages closing: said once, instead of a blank start
    var interrupted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (withContext(Dispatchers.IO) { SignalLink.interrupted(context) }) interrupted = true }

    // May eumessages show notifications at all? Linking turns its notifying for Signal on (no second switch), so
    // when Android's own permission is missing the page says so and offers the ask. Read again on coming back:
    // the answer may have been given in Android's settings.
    var mayNotify by remember { mutableStateOf(Notifier.allowed(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) mayNotify = Notifier.allowed(context) }
        lifecycle.addObserver(watch)
        onDispose { lifecycle.removeObserver(watch) }
    }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> mayNotify = Notifier.allowed(context); refused = !ok }
    fun allowNotifying() {
        // Android asks only so often; after a "no" the way is its settings page for eumessages
        if (Build.VERSION.SDK_INT >= 33 && !refused) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        else runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            .onFailure { chips.say("Android's notification settings didn't open. They are under Settings › Apps › eumessages.") }
    }

    EuSection("Signal", null)
    SelectionContainer {
        Text(
            if (linked) "Linked: eumessages is one of your Signal devices. Messages arrive here and go from here directly, in your groups too."
            else "Signal's messages reach eumessages through its notifications. Linked as one of your Signal devices (as Signal Desktop is), messages arrive and go from here directly, at any time, in your groups too. Not everything comes through the link:",
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
    }
    // the list is in view before linking (it is what the person is agreeing to); once linked it is one tap away
    if (linked) TextButton(onClick = { showCarries = !showCarries }, contentPadding = PaddingValues(0.dp)) { EuLabel(if (showCarries) "Hide what the link carries" else "What the link carries") }
    if (!linked || showCarries) SignalCarries(notificationAccess = InboxService.enabled(context))

    if ((linked || busy || url != null) && !mayNotify) {
        SelectionContainer {
            Text(
                "eumessages isn't allowed to show notifications on this phone. Until it is, a message the link brings makes no sound and shows nowhere but in the inbox.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        FilledTonalButton(onClick = { allowNotifying() }, modifier = Modifier.padding(top = 4.dp)) { EuLabel(if (Build.VERSION.SDK_INT >= 33 && !refused) "Allow notifications" else "Open notification settings") }
    }

    if (!linked && url == null && !busy) {
        if (interrupted) SelectionContainer { Text("Linking was cut short: eumessages was closed before Signal scanned the code. Nothing was kept. Ask for a new code.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
        FilledTonalButton(
            onClick = {
                interrupted = false; showDetail = false
                SignalLink.startLink(context)
                // the link notifies (above): Android's question comes with the press that turns it on
                if (Build.VERSION.SDK_INT >= 33 && !mayNotify && !refused) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            },
            modifier = Modifier.padding(top = 8.dp),
        ) { EuLabel("Link with Signal") }
    }
    // THE CODE ON ANOTHER SCREEN (CodePage): Signal's scanner is a camera, and a camera can't see its own screen.
    val linking = url != null || (busy && !linked)
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var here by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(linking, linked) {
        if (linking && !linked) page = withContext(Dispatchers.IO) { CodePage.start({ CodePage.Standing(SignalLink.linkUrl.value, SignalLink.linked(context)) }) }
        else if (page != null) { kotlinx.coroutines.delay(6_000); CodePage.stop(); page = null }        // long enough for that screen to say Linked
    }
    if (linking) {
        val ink = MaterialTheme.colorScheme.onSurface
        @Composable fun step(n: Int, t: String) = Row(Modifier.padding(top = 10.dp)) {
            Text("$n", Modifier.size(24.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(t, style = MaterialTheme.typography.bodyMedium, color = ink)
        }
        SelectionContainer {
            Column(Modifier.padding(top = 8.dp)) {
                Text("You need a second screen: Signal links by looking at a code, and this phone can't look at itself.", style = MaterialTheme.typography.bodyMedium, color = ink)
                val at = page
                if (at != null) {
                    step(1, "On your computer (or a tablet, on the same Wi-Fi as this phone): open any browser, type this address at the top, and press Enter.")
                    Text("http://$at", Modifier.padding(start = 24.dp, top = 6.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                    step(2, "On the computer: the code appears.")
                    step(3, "On this phone: open Signal, touch your picture at the top, then Linked devices, then Link a new device. Point the phone at the computer's screen.")
                    step(4, "On this phone: come back to eumessages. It says Linked.")
                } else Text("Join your Wi-Fi with this phone, the one your computer uses, and come back here: eumessages then shows an address to type on the computer.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = ink)
            }
        }
        Row {
            TextButton(onClick = { here = !here }, contentPadding = PaddingValues(0.dp)) { EuLabel(if (here) "Hide the code" else "Signal is on another phone: show the code here") }
            Spacer(Modifier.size(24.dp))
            TextButton(onClick = { SignalLink.cancelLink(context); CodePage.stop(); page = null }, contentPadding = PaddingValues(0.dp)) { EuLabel("Cancel") }
        }
        url?.takeIf { here }?.let { u ->
            val qr = remember(u) { qr(u, 640) }
            Image(qr, "Code to scan with Signal", Modifier.padding(vertical = 8.dp).size(240.dp).background(Color.White).padding(8.dp))
            TextButton(
                onClick = {
                    val ok = runCatching { context.getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(ClipData.newPlainText("Signal link", u)) }.isSuccess
                    chips.say(if (ok) "Link copied." else "The link couldn't be copied.")
                },
                contentPadding = PaddingValues(0.dp),
            ) { EuLabel("Copy the code's link") }
        }
    }
    if (linked && unopened > 0) SelectionContainer {
        Text(
            (if (unopened == 1) "1 message that came through the link couldn't be opened here." else "$unopened messages that came through the link couldn't be opened here.") + " Look in Signal: it has them.",
            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = muted,
        )
    }
    if (state.isNotBlank()) SelectionContainer { Text(state, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
    // the raw failure, for a report: out of sight until asked for, never in the sentence above
    if (state.isNotBlank() && detail.isNotBlank()) {
        TextButton(onClick = { showDetail = !showDetail }, contentPadding = PaddingValues(0.dp)) { EuLabel(if (showDetail) "Hide details" else "Details") }
        if (showDetail) SelectionContainer { Text(detail, style = MaterialTheme.typography.bodySmall, color = muted) }
    }
    if (linked) TextButton(onClick = { askUnlink = true }, contentPadding = PaddingValues(0.dp)) { EuLabel("Unlink", color = MaterialTheme.colorScheme.error) }
    Spacer(Modifier.height(20.dp))
    if (askUnlink) EuConfirm(
        title = "Unlink Signal?",
        text = "eumessages stops being one of your Signal devices here. What it already kept stays. Signal's messages come from its notifications again. Remove “eumessages” in Signal as well: Settings › Linked devices.",
        confirm = "Unlink", destructive = true,
        onConfirm = { askUnlink = false; SignalLink.unlink(context); store.bump() },
        onDismiss = { askUnlink = false },
    )
}

/**
 * WHAT THE LINK CARRIES AND WHAT IT DOES NOT — the truth of SignalLink.land /
 * send / markRead / schedule and of SignalRule, in the person's words. Every
 * line here is a claim about that code: change one with the other.
 */
@Composable
private fun SignalCarries(notificationAccess: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable fun head(t: String) = Text(t, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    @Composable fun line(t: String) = Text("·  $t", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = muted)
    SelectionContainer {
        Column {
            head("Through the link")
            line("Messages in words, both ways, with one person and in groups. They arrive here and you can answer here at any time, not only while a notification is up.")
            line("What you write in Signal on your other devices shows here too.")
            line("Read: reading a conversation here marks it read on your other Signal devices and, if your Signal sends read receipts, tells the sender. Reading there marks it read here.")
            line("Reactions, quoted answers, edits and messages taken back, both ways: tap a message for React, Answer, Edit and Take back (your own, for a day after sending, as in Signal). What someone edits or takes back stays readable here and is marked.")
            line("Pictures you are sent, and those you send from Signal itself.")
            line("Whether your message to one person arrived and was read, when their Signal tells. In a group nothing is said of it.")
            line("People's Signal profile names.")
            line("Groups, under their own names and pictures, with their members (in the conversation's menu). A group shows here from its first message after the link. What you write goes to each member by itself, so in a large group it takes a moment.")
            head("Not through the link")
            line("Making a group, or changing its name, picture or members: that is done in Signal.")
            line("A sticker shows as “[sticker]”. Polls, contacts and other things only Signal shows: the conversation says “${SignalRule.UNSHOWN}”. So it does for a message that couldn't be opened here, and its sender's Signal is asked to send that one again.")
            if (notificationAccess) line("While the link can't get through, new messages come from Signal's notifications, in a conversation of their own. It goes when the link has brought them. What you wrote there stays.")
            line("While Signal can't be asked about a group, it can't be answered from here, and may stand as “${SignalLink.GROUP_UNNAMED}”.")
            line("Voice messages, videos and files: the conversation says that one arrived, and its name. None can be sent from here, nor can a picture.")
            line("Disappearing messages do not disappear here. eumessages keeps them.")
            line("Calls, stories, and everything from before the link. A conversation you already have here from notifications stays as it is, beside the linked one.")
            line("A warning when someone's safety number changes. Signal shows it; eumessages doesn't.")
            head("When messages arrive")
            line("While eumessages is open: at once.")
            line(
                (if (notificationAccess) "While it is closed: when Signal shows a notification, eumessages fetches then; otherwise about every 15 minutes."
                else "While it is closed: about every 15 minutes. (With notification access, also as soon as Signal shows a notification.)") +
                    " Android may stretch that to save battery, and it needs a network.",
            )
            line("eumessages goes online for this, and for nothing else.")
            head("Notifications")
            line("Linking turns them on: eumessages notifies you of each message the link brings, with no other switch. Signal on this phone keeps showing its own notification for the same message. If you don't want both, silence one in its notification settings.")
        }
    }
}

/** A linked group's members (T27), by their Signal names; the names still missing are asked for while it is open. */
@Composable
internal fun SignalMembers(c: com.eumeter.eumessages.Conv, close: () -> Unit) {
    val context = LocalContext.current
    var round by remember { mutableStateOf(0) }
    val names by produceState<List<String>?>(null, round) { value = withContext(Dispatchers.IO) { SignalLink.members(context, c.key) } }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { SignalLink.askNames(context, c.key) { round++ } } }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(c.title) },
        text = {
            SelectionContainer {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val n = names.orEmpty()
                    if (names != null) Text(if (n.isEmpty()) "Its members aren't known here yet." else if (n.size == 1) "1 member" else "${n.size} members", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (name in n) Text(name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(close) { EuLabel("Close") } },
    )
}

private fun qr(text: String, size: Int): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}
