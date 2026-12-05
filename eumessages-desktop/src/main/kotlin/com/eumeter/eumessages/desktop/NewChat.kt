package com.eumeter.eumessages.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.EuLabel

/**
 * STARTING A CONVERSATION FROM THE COMPUTER (docs/USABILITY_2026-11-21.md
 * U27: the header had no "New"). The person picks the app and says who —
 * a name as that app shows it, a number with its country code, or both —
 * and the conversation opens here, empty, with the box to write in. Sending
 * is then the thread's own: by eumessages' unseen messenger where one is
 * linked, otherwise handed to the app ([Hand]) — and the form says which
 * BEFORE anything is written ("This opens in WhatsApp to send.").
 *
 * The phone's link cannot start a conversation (it answers through a
 * notification's reply, which a new conversation has none of), so it is not
 * offered here as a way.
 *
 * What is typed is kept at every key ([Store.setPrefQuiet]): leaving the
 * form, closing the window or a restart brings it back as it was. "Discard"
 * is the only thing that empties it without starting.
 */
internal object NewChat {
    const val APP = "ui.new.app"; const val NAME = "ui.new.name"; const val NUMBER = "ui.new.number"

    /**
     * The apps offered, in order: those messages have come from, most recently heard first (never A–Z), then
     * Signal and WhatsApp when not among them. Mail is eumail's own (its "Write mail" is beside New).
     */
    fun apps(sources: List<Source>): List<String> =
        (sources.filter { it.included }.map { it.pkg }.filterNot { DeskEumail.isMailSource(it) } + listOf(Sources.SIGNAL, Sources.WHATSAPP)).distinct()

    /** Enough to start: a name, or a number long enough to be one. */
    fun ready(pkg: String, name: String, number: String): Boolean = pkg.isNotBlank() && (name.isNotBlank() || number.count { it.isDigit() } >= 7)

    /** The conversations this app already has that fit what is typed (a click opens that one instead of making a second). */
    fun fits(convs: List<Conv>, name: String, number: String): List<Conv> {
        val n = name.trim(); val digits = number.filter { it.isDigit() }
        if (n.length < 2 && digits.length < 4) return emptyList()
        return convs.filter { c ->
            (n.length >= 2 && c.title.contains(n, ignoreCase = true)) || (digits.length >= 4 && c.addr.filter { it.isDigit() }.contains(digits))
        }.take(6)
    }

    fun clear(store: Store) { store.setPrefQuiet(NAME, ""); store.setPrefQuiet(NUMBER, "") }
}

@Composable
internal fun NewPane(store: Store, link: Link?, open: (Long) -> Unit, close: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val v by store.version.collectAsState()
    val apps = loaded(store, initial = emptyList()) { NewChat.apps(store.sources()) }
    var pkg by remember { mutableStateOf(store.pref(NewChat.APP)) }
    var name by remember { mutableStateOf(store.pref(NewChat.NAME)) }
    var number by remember { mutableStateOf(store.pref(NewChat.NUMBER)) }
    // nothing chosen yet: the app most recently heard from
    LaunchedEffect(apps) { if (pkg.isBlank() || (apps.isNotEmpty() && pkg !in apps)) pkg = apps.firstOrNull().orEmpty() }
    val label = Sources.label(pkg)
    val known = loaded(store, pkg, initial = emptyList()) { if (pkg.isBlank()) emptyList() else store.conversations(pkg, "", archived = false, unreadOnly = false).map { it.conv } }
    val fits = remember(known, name, number) { NewChat.fits(known, name, number) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun start() {
        if (!NewChat.ready(pkg, name, number)) return
        val id = store.startConv(pkg, name, number)
        name = ""; number = ""; NewChat.clear(store)
        open(id)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp).widthIn(max = 620.dp)) {
        Text("New conversation", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))
        Text("In", style = MaterialTheme.typography.titleSmall, color = c.primary)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (p in apps) Chip(Sources.label(p), p == pkg) { pkg = p; store.setPrefQuiet(NewChat.APP, p) }
        }
        Spacer(Modifier.height(16.dp))
        Text("To", style = MaterialTheme.typography.titleSmall, color = c.primary)
        Spacer(Modifier.height(8.dp))
        com.eumeter.look.EuOutlinedTextField(name, { name = it; store.setPrefQuiet(NewChat.NAME, it) }, singleLine = true, label = { Text(if (label.isBlank()) "Name" else "Name, as $label shows it") },
            modifier = Modifier.fillMaxWidth().focusRequester(focus))
        Spacer(Modifier.height(8.dp))
        com.eumeter.look.EuOutlinedTextField(number, { number = it; store.setPrefQuiet(NewChat.NUMBER, it) }, singleLine = true, label = { Text("Number, with country code — as in +44 7700 900123") },
            supportingText = { Text("With a number, $label can be opened at this person's chat. Without one, you find them there.") },
            modifier = Modifier.fillMaxWidth())
        if (fits.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Already in $label", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            for (k in fits) Row(Modifier.fillMaxWidth().clickable { name = ""; number = ""; NewChat.clear(store); open(k.id) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(store, k, 30)
                Spacer(Modifier.width(10.dp))
                Text(k.title + if (k.addr.isNotBlank()) "  ·  ${k.addr}" else "", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text("Open", style = MaterialTheme.typography.labelLarge, color = c.primary)
            }
        }
        Spacer(Modifier.height(14.dp))
        // WHICH WAY IT WILL GO, said before anything is written: by itself where a messenger of eumessages' own is
        // linked and ready; otherwise the app is opened and the person sends there
        if (pkg.isNotBlank()) SelectionContainer {
            val itself = remember(v, pkg) { link?.web?.canSendTo(pkg) == true }
            val probe = Conv(-1, pkg, "", name.trim(), false, 0, "", "", false, 0, false, false, "", number.trim(), "", "", "", 0, 0, "")
            Text(
                if (itself) "eumessages sends this itself, through its own $label. You write the message next; nothing is sent before that."
                else Hand.says(store, probe) + " You write the message next; nothing is sent before that.",
                style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(::start, enabled = NewChat.ready(pkg, name, number)) { EuLabel("Start") }
            TextButton({ name = ""; number = ""; NewChat.clear(store); close() }) { EuLabel("Discard") }
        }
        if (!NewChat.ready(pkg, name, number)) {
            Spacer(Modifier.height(6.dp))
            Text("Give a name or a number to start.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}
