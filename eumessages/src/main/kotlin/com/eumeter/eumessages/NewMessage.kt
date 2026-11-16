package com.eumeter.eumessages

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.alpha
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

/**
 * STARTING A CONVERSATION. eumessages cannot send a first message itself
 * (there is no notification to answer yet), so it opens the chosen app's
 * chat with that number, with the words ready where the app's link carries
 * them. The contact comes from the phone's own contact chooser, which hands
 * over the one number picked — eumessages holds no contacts permission.
 */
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
        Box(Modifier.align(Alignment.BottomEnd).size(17.dp).clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(1.5.dp)) { AppIcon(s.pkg, 0, Modifier.fillMaxSize()) }
    }
}

@Composable
fun NewMessage(store: Store, openThread: (Long) -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var contactsOn by remember { mutableStateOf(Contacts.allowed(context)) }
    val askContacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contactsOn = it }
    // With eumeter as the home app: every chat each messaging app has published, most recently active first.
    val chats by produceState(emptyList<Shortcut>()) {
        value = withContext(Dispatchers.IO) {
            if (!Launcher.available(context)) emptyList()
            else (store.sources().map { it.pkg } + knownApps).distinct()
                .filter { context.packageManager.getLaunchIntentForPackage(it) != null }
                .flatMap { Launcher.shortcuts(context, it) }.sortedByDescending { it.changed }
        }
    }
    val people by produceState(emptyList<Contact>(), query, contactsOn) { value = withContext(Dispatchers.IO) { Contacts.search(context, query) } }
    val shownChats = if (query.isBlank()) chats.take(8) else chats.filter { it.label.contains(query.trim(), ignoreCase = true) }.take(30)
    var number by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri = r.data?.data ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) { number = c.getString(0).orEmpty(); name = c.getString(1).orEmpty() }
            }
        }
    }
    val trimmed = number.trim()
    val international = trimmed.startsWith("+") || trimmed.startsWith("00")
    val digits = trimmed.filter { it.isDigit() }.let { if (trimmed.startsWith("00")) it.drop(2) else it }
    // the apps heard from most recently come first (never A–Z)
    val heard = remember { store.sources().map { it.pkg } }
    val here = remember {
        routes.filter { it.pkg == null || context.packageManager.getLaunchIntentForPackage(it.pkg) != null }
            .sortedBy { r -> heard.indexOf(r.pkg).let { if (it < 0) Int.MAX_VALUE else it } }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text("New message", style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            item {
                OutlinedTextField(
                    query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp),
                    placeholder = { Text(if (chats.isNotEmpty() || contactsOn) "Search chats and people" else "Search") },
                )
                if (!contactsOn) TextButton(contentPadding = PaddingValues(0.dp), onClick = { askContacts.launch(android.Manifest.permission.READ_CONTACTS) }) { Text("Search your contacts here too") }
                Spacer(Modifier.height(6.dp))
            }
            items(shownChats, key = { "c" + it.pkg + it.id }) { s ->
                Row(
                    Modifier.fillMaxWidth().clickable {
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
                    }.padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShortcutFace(s); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(appLabel(context, s.pkg), style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
            items(people, key = { "p" + it.name + it.number }) { p ->
                Row(Modifier.fillMaxWidth().clickable { number = p.number; name = p.name; query = "" }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        Text(p.name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.number, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
            item {
                if (shownChats.isNotEmpty() || people.isNotEmpty()) Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    number, { number = it; name = "" }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
                    label = { Text(name.ifBlank { "Number" }) }, placeholder = { Text("+44 7700 900123") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                TextButton(contentPadding = PaddingValues(0.dp), onClick = {
                    runCatching { pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) }
                }) { Text("Choose from contacts") }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    text, { text = it }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), minLines = 2, maxLines = 6,
                    label = { Text("Message") }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                Spacer(Modifier.height(18.dp))
                Text("Send with", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
            }
            items(here) { r ->
                val usable = digits.length >= 5 && (international || !r.needsCountryCode)
                Row(
                    Modifier.fillMaxWidth().alpha(if (usable) 1f else 0.45f).clickable(enabled = usable) {
                        runCatching { context.startActivity(r.intent(trimmed, digits, text.trim())) }
                    }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (r.pkg != null) AppIcon(r.pkg, 32) else Icon(Icons.Outlined.Sms, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.label, style = MaterialTheme.typography.bodyLarge)
                        val hint = when {
                            digits.length >= 5 && r.needsCountryCode && !international -> "Needs the country code, as in +44…"
                            !r.carriesText && text.isNotBlank() -> "Opens the chat; the message is not carried over."
                            else -> null
                        }
                        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
        }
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
