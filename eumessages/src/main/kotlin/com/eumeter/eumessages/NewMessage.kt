package com.eumeter.eumessages

import com.eumeter.look.EuTopBar
import com.eumeter.look.EuLabel
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** One way a first message can leave: an app (or the phone's text-message app) and the link that opens its chat with a number. */
private class Route(val label: String, val pkg: String?, val needsCountryCode: Boolean, val carriesText: Boolean, val intent: (number: String, digits: String, text: String) -> Intent)

// Every link here is the app's own published one: WhatsApp's click-to-chat, Signal's signal.me link, the system's smsto:.
private val routes = listOf(
    Route("WhatsApp", "com.whatsapp", true, true) { _, d, t -> Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$d" + if (t.isBlank()) "" else "?text=" + Uri.encode(t))).setPackage("com.whatsapp") },
    Route("WhatsApp Business", "com.whatsapp.w4b", true, true) { _, d, t -> Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$d" + if (t.isBlank()) "" else "?text=" + Uri.encode(t))).setPackage("com.whatsapp.w4b") },
    Route("Signal", "org.thoughtcrime.securesms", true, false) { _, d, _ -> Intent(Intent.ACTION_VIEW, Uri.parse("sgnl://signal.me/#p/+$d")).setPackage("org.thoughtcrime.securesms") },
    Route("Text message", null, false, true) { n, _, t -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(n))).putExtra("sms_body", t) },
)

/** The phone's text-message app, if it names one. */
private fun smsApp(context: Context): String? = runCatching { android.provider.Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()

private fun routeFor(context: Context, pkg: String): Route? = routes.firstOrNull { it.pkg == pkg } ?: routes.last().takeIf { pkg == Sms.PKG || pkg == smsApp(context) }

/**
 * The text-message choice under New: while eumessages is the phone's SMS app
 * the texts are its own ([Sms.PKG], sent from here); otherwise the SMS app's
 * package, whose chat the words are handed to. (Before 2026-11-21 the SMS
 * role made New offer "eumessages" itself, whose chats could not send and
 * left a stray empty conversation behind.)
 */
private fun textApp(context: Context): String? = if (Sms.isDefault(context)) Sms.PKG else smsApp(context)

private fun digitsOf(number: String): String = number.trim().let { t -> t.filter { it.isDigit() }.let { if (t.startsWith("00")) it.drop(2) else it } }
private fun international(number: String) = number.trim().let { it.startsWith("+") || it.startsWith("00") }

/**
 * Opens [pkg]'s own chat with the number [addr], with [text] ready where the
 * app's link carries text. False when the app has no such link, the number
 * lacks the country code the link needs, or the link would drop the words
 * (the caller then shares them to the app instead, so nothing typed is lost).
 */
internal fun startChat(context: Context, pkg: String, addr: String, text: String): Boolean {
    val r = routeFor(context, pkg) ?: return false
    if ('@' in addr || digitsOf(addr).length < 5) return false
    if (r.needsCountryCode && !international(addr)) return false
    if (!r.carriesText && text.isNotBlank()) return false
    return runCatching { context.startActivity(r.intent(addr.trim(), digitsOf(addr), text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}

/** Messaging apps asked about even before a first message from them has been seen. */
private val knownApps = listOf("com.whatsapp", "com.whatsapp.w4b", SIGNAL, "org.telegram.messenger", "com.google.android.apps.messaging")
private val faces = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()

@Composable
private fun ShortcutFace(s: Shortcut) {
    val context = LocalContext.current
    val k = s.pkg + "\u0000" + s.id
    val bmp by produceState(faces[k], k) { if (value == null) value = withContext(Dispatchers.IO) { Launcher.icon(context, s.pkg, s.id)?.asImageBitmap()?.also { faces[k] = it } } }
    Box(Modifier.size(40.dp)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop) }
            ?: Box(Modifier.fillMaxSize().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant))
    }
}

/** A person to pick: a name with what is known under it, and a face. */
@Composable
private fun PersonRow(name: String, under: String, onClick: () -> Unit, face: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        face(); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (under.isNotBlank()) Text(under, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Initial(name: String) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What New is set to: an app (by package), or mail. */
private const val MAIL = "mail:"

/**
 * NEW: pick the app, pick the person, and land in that person's CHAT — the
 * conversation already held with them if there is one, else a new, empty
 * one — and write there (Jim, 2026-11-17: "it's nicer to create a chat
 * than a message"). Sending now, in a few seconds, or at a chosen time is
 * the chat's own send control. Mail is not a chat: choosing Email gives a
 * mail's own window (to, subject, body).
 *
 * eumessages cannot send a FIRST message itself (there is no notification
 * to answer yet): from a new chat the words are handed to the app's own
 * chat with that person, ready to send there. Once they answer, replies go
 * straight from here.
 */
@Composable
fun NewMessage(store: Store, openThread: (Long) -> Unit, startWithMail: Boolean = false, back: () -> Unit) {
    BackHandler(onBack = back)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var contactsOn by remember { mutableStateOf(Contacts.allowed(context)) }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsOn = it }
    // The apps to choose from: those heard from, the most recent first (never A–Z), then the known ones that are installed.
    val apps by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            val own = Sms.isDefault(context)
            (store.sources().filter { it.kind == Rules.MESSAGES }.map { it.pkg } + knownApps + listOfNotNull(textApp(context))).distinct()
                // eumessages itself is never one of the apps to write in; its own texts are Sms.PKG (only while it is the SMS app)
                .filter { if (it == Sms.PKG) own else it != context.packageName && context.packageManager.getLaunchIntentForPackage(it) != null }
        }
    }
    var chosen by rememberSaveable { mutableStateOf<String?>(if (startWithMail) MAIL else null) }
    val app = chosen ?: apps.firstOrNull()
    val mail = app == MAIL
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val route = remember(app) { if (app == null || mail) null else routeFor(context, app) }

    // the people of the chosen app: conversations already here, then the chats the app itself lists, then the address book
    val convs = loaded(store, app, query, initial = emptyList()) { if (app == null || mail) emptyList() else store.convsOf(app, query) }
    val chats by produceState(emptyList<Shortcut>(), app) {
        value = if (app == null || mail) emptyList() else withContext(Dispatchers.IO) { if (Launcher.available(context)) Launcher.shortcuts(context, app).sortedByDescending { it.changed } else emptyList() }
    }
    val shownChats = chats.filter { s -> convs.none { it.key == s.id } && (query.isBlank() || s.label.contains(query.trim(), ignoreCase = true)) }.take(if (query.isBlank()) 8 else 30)
    val people by produceState(emptyList<Contact>(), query, contactsOn, route) { value = if (route == null) emptyList() else withContext(Dispatchers.IO) { Contacts.search(context, query) } }
    val typedNumber = query.trim().takeIf { q -> route != null && q.count { it.isDigit() } >= 5 && q.all { it.isDigit() || it in "+ ()-." } }

    fun go(pkg: String, name: String, number: String) {
        scope.launch {
            openThread(withContext(Dispatchers.IO) {
                // a text as the SMS app: the conversation a text from that number lands in (keyed by its last digits), so it sends from here
                if (pkg == Sms.PKG) Sms.convFor(context, store, number, name) else store.convForPerson(pkg, name, number)
            })
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        val pkg = app ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) go(pkg, c.getString(1).orEmpty(), c.getString(0).orEmpty())
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        EuTopBar("New", back)
        // 1 · the app
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            for (a in apps) Chip(appLabel(context, a), a, app == a) { chosen = a; query = "" }
            Chip("Email", null, mail) { chosen = MAIL; query = "" }
        }
        // 2 · the person (or, for mail, the mail's own window)
        if (mail) EmailCompose(store, back)
        else if (app == null) Quiet("No messaging app found on this phone.", waiting = false)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            item {
                OutlinedTextField(
                    query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50),
                    placeholder = { Text(if (route != null) "A name or a number" else "A name") },
                )
                Spacer(Modifier.height(6.dp))
            }
            if (typedNumber != null) item("typed") {
                val needs = route?.needsCountryCode == true && !international(typedNumber)
                PersonRow(typedNumber, if (needs) "Needs the country code, as in +44…" else "A new chat with this number", { if (!needs) go(app, "", typedNumber) }) { Initial("#") }
            }
            items(convs, key = { "v" + it.id }) { c ->
                PersonRow(c.title, if (c.lastTime > 0) shortWhen(context, c.lastTime) + "  " + c.lastText.replace('\n', ' ') else c.addr, { openThread(c.id) }) { Face(store, c, 40, badge = false) }
            }
            items(shownChats, key = { "c" + it.pkg + it.id }) { s ->
                PersonRow(s.label, "", {
                    scope.launch {
                        val id = withContext(Dispatchers.IO) {
                            store.convForShortcut(s.pkg, s.id, s.label).also { id ->
                                val f = store.avatarFile(id)
                                if (!f.exists()) Launcher.icon(context, s.pkg, s.id)?.let { b -> runCatching { f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } } }
                                store.bump()
                            }
                        }
                        openThread(id)
                    }
                }) { ShortcutFace(s) }
            }
            items(people.filter { p -> convs.none { it.title == p.name } }, key = { "p" + it.name + it.number }) { p ->
                PersonRow(p.name, p.number, { go(app, p.name, p.number) }) { Initial(p.name) }
            }
            if (route != null) item("book") {
                Spacer(Modifier.height(6.dp))
                TextButton(contentPadding = PaddingValues(0.dp), onClick = {
                    runCatching { pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) }
                }) { EuLabel("Choose from contacts") }
                if (!contactsOn) TextButton(contentPadding = PaddingValues(0.dp), onClick = { askContacts.launch(android.Manifest.permission.READ_CONTACTS) }) { EuLabel("Search your contacts here too") }
            }
            item("about") {
                Spacer(Modifier.height(10.dp))
                Text(
                    if (app == Sms.PKG) "Texts go from here: eumessages is this phone's SMS app. To send later, write it in the chat and use the clock beside Send."
                    else if (route != null) "A chat that is new opens here, and its first message is handed to ${appLabel(context, app)} to send. To send later, write it in the chat and use the clock beside Send."
                    else "${appLabel(context, app)} gives no way to start a chat with someone new from outside it: the people here are the ones it has already shown. To send later, write in the chat and use the clock beside Send.",
                    style = MaterialTheme.typography.bodySmall, color = muted,
                )
            }
        }
    }
}

/**
 * A MAIL'S OWN WINDOW: to, subject, body. eumessages sends no mail itself
 * (mail is eumail's, docs/EUMAIL.md); Send hands the finished mail to the
 * mail app the person picks here (eumail among them when it is installed),
 * which opens with everything filled in for the person to send.
 */
@Composable
private fun EmailCompose(store: Store, done: () -> Unit) {
    val context = LocalContext.current
    var to by rememberSaveable { mutableStateOf("") }
    var subject by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    // the mail apps heard from (most recent first), then known ones that are installed
    val mailApps by produceState(emptyList<String>()) {
        value = withContext(Dispatchers.IO) {
            (store.sources().filter { it.kind == Rules.EMAILS }.map { it.pkg } + MailView.EUMAIL_PACKAGE + Rules.mailApps).distinct().filter { context.packageManager.getLaunchIntentForPackage(it) != null }
        }
    }
    var mailApp by rememberSaveable { mutableStateOf<String?>(null) }
    val with = mailApp ?: mailApps.firstOrNull()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS), null, null, null)?.use { c ->
                if (c.moveToFirst()) to = listOf(to.trim().trimEnd(','), c.getString(0).orEmpty()).filter { it.isNotBlank() }.joinToString(", ")
            }
        }
    }
    val field = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        if (mailApps.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (a in mailApps) Chip(appLabel(context, a), a, with == a, small = true) { mailApp = a }
        }
        OutlinedTextField(
            to, { to = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = field, label = { Text("To") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        TextButton(contentPadding = PaddingValues(0.dp), onClick = {
            runCatching { pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Email.CONTENT_URI)) }
        }) { EuLabel("Choose from contacts") }
        OutlinedTextField(
            subject, { subject = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = field, label = { Text("Subject") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            body, { body = it }, modifier = Modifier.fillMaxWidth(), shape = field, minLines = 8, label = { Text("Message") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(
            enabled = to.isNotBlank() || body.isNotBlank() || subject.isNotBlank(),
            onClick = {
                val addresses = to.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
                fun mail(pkg: String?) = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + addresses.joinToString(",") { Uri.encode(it, "@") }))
                    .putExtra(Intent.EXTRA_EMAIL, addresses.toTypedArray()).putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, body).setPackage(pkg)
                // the chosen mail app; failing it, whichever app the phone opens mail with
                val went = (with != null && runCatching { context.startActivity(mail(with)) }.isSuccess) || runCatching { context.startActivity(mail(null)) }.isSuccess
                if (went) done()
            },
        ) {
            Icon(Icons.AutoMirrored.Outlined.Send, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
            EuLabel(if (with != null) "Send in ${appLabel(context, with)}" else "Send in your mail app")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "eumessages sends no mail itself: this opens the mail app you picked with the mail filled in, and it goes from there. A mail cannot be set to go later from here.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The phone's own "new contact / add to a contact" screen, filled in. No contacts permission is involved. */
fun addToContacts(context: Context, name: String, addr: String) {
    val i = Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
        .putExtra(ContactsContract.Intents.Insert.NAME, name)
        .putExtra(if ('@' in addr) ContactsContract.Intents.Insert.EMAIL else ContactsContract.Intents.Insert.PHONE, addr)
    runCatching { context.startActivity(i) }
}

/** The dialler with the number in it; the person presses call. */
fun dial(context: Context, number: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))) }
}
