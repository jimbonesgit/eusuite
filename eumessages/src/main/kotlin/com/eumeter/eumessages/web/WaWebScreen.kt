package com.eumeter.eumessages.web

import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.eumeter.eumessages.Conv
import com.eumeter.eumessages.InboxService
import com.eumeter.eumessages.LocalChips
import com.eumeter.eumessages.Store
import com.eumeter.eumessages.appLabel
import com.eumeter.eumessages.loaded
import com.eumeter.eumessages.Calls
import com.eumeter.look.EuConfirm
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuTopBar

/** Opens WhatsApp's page over everything: at a conversation (its id), or at its list (-1). */
val LocalWaPage = staticCompositionLocalOf<(Long) -> Unit> { {} }

/** WhatsApp's own web page, the whole screen of it ([WaWeb]). [conv]: the chat it opens at; null = its list. [bar] off: it stands under its host's own head (an app's place). */
@Composable
fun WaPage(conv: Conv?, bar: Boolean = true, back: () -> Unit) {
    val context = LocalContext.current
    val chips = LocalChips.current
    val state by WaWeb.state.collectAsState()
    val inChat by WaWeb.chat.collectAsState()
    // Back means what it means on a phone: from the chat to the list, from the list out. Opened at one chat, straight out.
    BackHandler { if (inChat && conv == null) WaWeb.back() else back() }
    // the chat is asked for once for this opening, not again on every turn of the phone
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked && conv != null) { asked = true; WaWeb.openChat(context, conv.title, conv.addr) { chips.say(it.replace(", so this wasn't sent", "")) } }
    }
    var answer by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        answer?.onReceiveValue(picked(r.data)); answer = null
    }
    DisposableEffect(Unit) {
        WaWeb.pickFiles = { params, callback ->
            answer?.onReceiveValue(null); answer = callback
            val ask = params.createIntent().putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == android.webkit.WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
            runCatching { pick.launch(ask) }.onFailure { callback.onReceiveValue(null); answer = null; chips.say("No file picker opened on this phone.") }
        }
        onDispose { answer?.onReceiveValue(null); WaWeb.hide() }
    }
    Column(Modifier.fillMaxSize()) {
        if (bar) EuTopBar(conv?.title ?: "WhatsApp", onBack = back) {
            IconButton(onClick = { WaWeb.again(context) }) { Icon(Icons.Outlined.Refresh, "Load the page again") }
        }
        if (state == WaWeb.State.OPENING) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        if (state == WaWeb.State.OUT) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { SelectionContainer { HowToLink() } }
        if (state == WaWeb.State.FAILED) Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectionContainer { Text(WaWeb.why, style = MaterialTheme.typography.bodyMedium) }
            FilledTonalButton(onClick = { WaWeb.again(context) }) { EuLabel("Try again") }
        } else AndroidView(
            // a holder of this screen's own; the page itself outlives it and is only lent
            factory = { FrameLayout(it) },
            update = { holder -> if (state != WaWeb.State.OFF || holder.childCount == 0) WaWeb.show(context)?.let { v -> if (v.parent !== holder) { holder.removeAllViews(); holder.addView(v, FrameLayout.LayoutParams(-1, -1)) } } },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

private fun picked(data: Intent?): Array<Uri>? {
    val many = data?.clipData?.let { c -> (0 until c.itemCount).mapNotNull { c.getItemAt(it).uri } }.orEmpty()
    return (many.ifEmpty { listOfNotNull(data?.data) }).takeIf { it.isNotEmpty() }?.toTypedArray()
}

@Composable
private fun HowToLink() = Text(
    "On this same phone: on the page below choose “Log in with phone number” and enter your number; it shows a code. Then in WhatsApp: Settings › Linked devices › Link a device › Link with phone number instead, and type the code. From another phone, scan the square code as for a computer.",
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** Settings › WhatsApp's own page: what it gives, link it, look at it, unlink it. */
@Composable
internal fun WaWebSettings(store: Store) {
    val context = LocalContext.current
    val open = LocalWaPage.current
    val linked = loaded(store, initial = WaWeb.linkedTo(context)) { WaWeb.linkedTo(context) }
    val here = remember { Calls.WHATSAPP.filter { context.packageManager.getLaunchIntentForPackage(it) != null } }
    var asking by rememberSaveable { mutableStateOf(false) }
    EuSection(
        "WhatsApp's own page",
        if (linked.isNotEmpty()) "Linked to ${appLabel(context, linked)}. A message you write in a chat with no notification to answer goes through WhatsApp's web page, and the whole chat can be seen here: ⋮ in a conversation › See the whole chat. " +
            "When you open a WhatsApp conversation here, the page is read for it: what you wrote in WhatsApp itself, pictures, reactions, and whether your messages arrived and were read. " +
            "A chat still unread in WhatsApp isn't opened on the page for this (that would show the other side it was read), unless “When you read here, also mark read in other apps” is on. Nothing read leaves this phone."
        else "Through notifications, a chat can only be answered after it has written to you. Link WhatsApp's own web page, as you would on a computer, and you can write in any chat at any time and see all of it here: pictures, reactions, ticks. Messages still arrive through notifications" + (if (InboxService.enabled(context)) "." else ", which eumessages isn't allowed to read yet."),
    )
    if (linked.isEmpty()) {
        // two WhatsApps on the phone are two accounts: which one is linked is the person's to say
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (pkg in here.ifEmpty { listOf("com.whatsapp") })
                FilledTonalButton(onClick = { WaWeb.startLink(context, pkg); open(-1) }) { EuLabel(if (here.size > 1) "Link ${appLabel(context, pkg)}" else "Link WhatsApp") }
        }
    } else Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TextButton(onClick = { open(-1) }, contentPadding = PaddingValues(0.dp)) { EuLabel("Open WhatsApp's page") }
        TextButton(onClick = { asking = true }, contentPadding = PaddingValues(0.dp)) { EuLabel("Unlink") }
    }
    if (asking) EuConfirm(
        title = "Unlink WhatsApp's page?",
        text = "eumessages forgets the link and everything the page kept on this phone. Your chats here stay. WhatsApp also lists it under Settings › Linked devices: log it out there too.",
        confirm = "Unlink", onConfirm = { asking = false; WaWeb.unlink(context) }, onDismiss = { asking = false },
    )
    Spacer(Modifier.height(20.dp))
}
