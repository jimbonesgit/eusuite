package com.eumeter.eumessages.wabackup

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import com.eumeter.eumessages.Store
import com.eumeter.eumessages.loaded
import com.eumeter.look.EuClock
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "From your WhatsApp backup of 2026/11/22": said in Settings and in a WhatsApp conversation. */
fun backupLine(lastBackup: Long): String = "From your WhatsApp backup of ${EuClock.fullDate(lastBackup)}"

/**
 * Settings › Where messages come from › WhatsApp backup (MSG-3). Off until switched on; the switch is the whole
 * consent. Then the two things it needs, each once: the folder (Android's own picker) and the key (typed or pasted;
 * kept sealed; "Forget key"). What the last read did is said under them, with Read now.
 */
@Composable
internal fun WaBackupSettings(store: Store) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val on = loaded(store, initial = false) { WaBackup.on(context) }
    val folder = loaded(store, initial = null as Uri?) { WaBackup.folder(context) }
    val hasKey = loaded(store, initial = false) { WaBackup.hasKey(context) }
    val last = loaded(store, initial = 0L) { WaBackup.lastBackup(context) }
    val result = loaded(store, initial = "") { WaBackup.lastResult(context) }
    var typed by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    fun readNow(force: Boolean) {
        reading = true
        scope.launch { withContext(Dispatchers.IO) { WaBackup.read(context, force) }; reading = false }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) { WaBackup.setFolder(context, tree); if (WaBackup.hasKey(context)) readNow(false) }
    }
    EuSection(
        "WhatsApp backup",
        "Your own nightly WhatsApp backup, opened with your 64-digit key: every chat, what you sent, reactions, replies and groups, " +
            "including what never showed as a notification. Read on this phone only; nothing is sent anywhere and WhatsApp is not contacted.",
    )
    EuSwitchRow(
        "Read my WhatsApp backup", on, { WaBackup.setOn(context, it); if (it && WaBackup.folder(context) != null && WaBackup.hasKey(context)) readNow(false) },
        about = "Needs WhatsApp's end-to-end encrypted backup turned on with a 64-digit key (not a password): WhatsApp › Settings › Chats › Chat backup.",
    )
    if (on) Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // 1. the folder
        Text("Backup folder", style = MaterialTheme.typography.bodyMedium)
        Text(
            (folder?.let { WaBackup.folderName(it) + ". " } ?: "Not chosen. ") +
                "In the picker: Android › media › com.whatsapp › WhatsApp. That folder holds the backups (Databases) and the pictures, videos and voice messages (Media), which then show in the conversations, read from there; Databases alone works too, and they show by name.",
            style = MaterialTheme.typography.bodySmall, color = muted,
        )
        TextButton(onClick = {
            // the picker opens where WhatsApp keeps its backups, where the phone allows saying so
            val hint = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Android/media/com.whatsapp/WhatsApp")
            runCatching { pick.launch(hint) }
        }, contentPadding = PaddingValues(0.dp)) { EuLabel(if (folder == null) "Choose folder" else "Choose another folder") }
        Spacer(Modifier.height(4.dp))
        // 2. the key
        Text("Key", style = MaterialTheme.typography.bodyMedium)
        if (hasKey) {
            Text("Kept on this phone, sealed by Android's keystore. It is never shown again.", style = MaterialTheme.typography.bodySmall, color = muted)
            TextButton(onClick = { WaBackup.forgetKey(context) }, contentPadding = PaddingValues(0.dp)) { EuLabel("Forget key") }
        } else {
            Text("The 64 digits and letters WhatsApp showed when you chose a key. Typed or pasted once.", style = MaterialTheme.typography.bodySmall, color = muted)
            OutlinedTextField(
                value = typed, onValueChange = { typed = it; wrong = false }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("64-digit key") }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                isError = wrong, supportingText = if (wrong) { { Text("That isn't 64 digits and letters (0–9, a–f).") } } else null,
            )
            FilledTonalButton(enabled = typed.isNotBlank(), onClick = {
                if (WaBackup.keepKey(context, typed)) { typed = ""; if (WaBackup.folder(context) != null) readNow(false) } else wrong = true
            }) { EuLabel("Keep key") }
        }
        Spacer(Modifier.height(4.dp))
        // 3. what the last read did
        if (last > 0) Text(backupLine(last), style = MaterialTheme.typography.bodyMedium)
        if (result.isNotBlank()) SelectionContainer { Text(result, style = MaterialTheme.typography.bodySmall, color = muted) }
        Text("A new backup is looked for every few hours and read once.", style = MaterialTheme.typography.bodySmall, color = muted)
        Row {
            TextButton(enabled = !reading && folder != null && hasKey, onClick = { readNow(true) }, contentPadding = PaddingValues(0.dp)) {
                EuLabel(if (reading) "Reading the backup…" else "Read now")
            }
        }
    }
    Spacer(Modifier.height(20.dp))
}
