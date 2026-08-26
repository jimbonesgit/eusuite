package com.eumeter.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(store: DesktopStore, onRelink: () -> Unit) {
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.VerticalScrollbar(
            androidx.compose.foundation.rememberScrollbarAdapter(scroll),
            Modifier.align(androidx.compose.ui.Alignment.CenterEnd),
        )
    Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(scroll)) {
        Text("Folder", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        Text(store.folder.absolutePath, style = MaterialTheme.typography.bodyMedium)
        // Say what IS true: only claim eusync is carrying the record when its
        // registry actually has a record entry — never imply setup that hasn't
        // happened (the two apps' stories must agree).
        val eusyncCarrying = remember {
            runCatching {
                val f = java.io.File(
                    System.getenv("XDG_CONFIG_HOME")
                        ?: (System.getProperty("user.home") + "/.config"),
                    "eusync/rooms.json",
                )
                f.isFile && org.json.JSONArray(f.readText()).let { arr ->
                    (0 until arr.length()).any {
                        arr.getJSONObject(it).optString("kind") == "main"
                    }
                }
            }.getOrDefault(false)
        }
        val eusyncInstalled = remember { java.io.File("/opt/eusync/bin/eusync").exists() }
        Text(
            when {
                eusyncCarrying ->
                    "eumeter writes your record here and never touches the " +
                        "network — the eusync companion (in your tray) carries it " +
                        "onward, picking up changes moments after you save."
                eusyncInstalled ->
                    "eumeter writes your record here and never touches the " +
                        "network. Right now it stays on this computer only — open " +
                        "eusync (the paper-plane tray app) to set up where it's " +
                        "carried. Any other channel (Syncthing, rclone) works on " +
                        "this folder too."
                else ->
                    "eumeter writes your record here and never touches the " +
                        "network. It stays on this computer only — install the " +
                        "eusync companion to carry it to Drive or your server, or " +
                        "point any other channel (Syncthing, rclone) at this folder."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row {
            OutlinedButton(onClick = onRelink) { Text("Change folder") }
            Spacer(Modifier.width(12.dp))
            Button(onClick = {
                scope.launch { withContext(Dispatchers.IO) { store.load() } }
            }) { Text("Refresh now") }
        }

        Spacer(Modifier.height(24.dp))
        Text("This device", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        if (com.eumeter.desktop.store.EusyncIdentity.exists()) {
            Text(
                "Names are managed in eusync (Settings → Names & identity) — " +
                    "along with a separate name for each shared room. Edits " +
                    "here still work; the newer save wins.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
        }
        var nameDraft by remember { mutableStateOf(store.deviceName) }
        OutlinedTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it },
            label = { Text("Device name (shown on other devices)") },
            singleLine = true,
            trailingIcon = {
                if (nameDraft.trim() != store.deviceName && nameDraft.isNotBlank()) {
                    TextButton(onClick = {
                        val name = nameDraft.trim()
                        val stamp = SyncStamp.now()
                        Prefs.setDeviceName(name, stamp)
                        store.deviceName = name
                        store.deviceNameStamp = stamp
                        store.save()
                    }) { Text("Save") }
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        // The PERSON, distinct from the device — shown as the recorder of
        // edits in shared rooms ("Jim · desktop").
        var userNameDraft by remember { mutableStateOf(store.userName) }
        OutlinedTextField(
            value = userNameDraft,
            onValueChange = { userNameDraft = it },
            label = { Text("Your name (shown in shared rooms)") },
            singleLine = true,
            trailingIcon = {
                if (userNameDraft.trim() != store.userName) {
                    TextButton(onClick = {
                        val name = userNameDraft.trim()
                        val stamp = SyncStamp.now()
                        Prefs.setUserName(name, stamp)
                        store.userName = name
                        store.userNameStamp = stamp
                        store.save()
                    }) { Text("Save") }
                }
            },
        )
        Spacer(Modifier.height(16.dp))
        Text("Startup", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        var openAtLogin by remember { mutableStateOf(com.eumeter.desktop.EumeterAutostart.isEnabled()) }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Open eumeter at login", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (com.eumeter.desktop.EumeterAutostart.installed())
                        "Opens this app when you log in."
                    else "Takes effect once eumeter is installed (the deb).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.material3.Switch(
                checked = openAtLogin,
                onCheckedChange = { on ->
                    com.eumeter.desktop.EumeterAutostart.set(on)
                    openAtLogin = com.eumeter.desktop.EumeterAutostart.isEnabled()
                },
            )
        }
        var launchEusync by remember { mutableStateOf(Prefs.launchEusync()) }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Start eusync alongside eumeter", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Brings the eusync tray up (hidden) whenever eumeter starts — " +
                        "shared rooms stay carried without thinking about it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            androidx.compose.material3.Switch(
                checked = launchEusync,
                onCheckedChange = { on -> Prefs.setLaunchEusync(on); launchEusync = on },
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("writer id: ${store.writerId}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "Edits made here are stamped with this id, appended to this device's " +
                "own journal in journal/, and merged into data.json — the phone " +
                "pulls them in on its next backup run, and its changes arrive here " +
                "the same way. Nothing is ever deleted from the folder by this app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(24.dp))
        Text("Record", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        store.counts().filterValues { it > 0 }.forEach { (table, n) ->
            Text("$table: $n", style = MaterialTheme.typography.bodySmall)
        }
        if (store.uidlessRows > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "${store.uidlessRows} rows in the folder predate the sync upgrade and are " +
                    "hidden here. Run one backup on the phone with the current app — " +
                    "they gain identities and appear.",
                style = MaterialTheme.typography.bodySmall,
                color = WarmError,
            )
        }

        Spacer(Modifier.height(24.dp))
        Text("Keyboard shortcuts", style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary)
        listOf(
            "Ctrl+1…8" to "switch section",
            "Ctrl+PageUp / PageDown" to "previous / next section",
            "Ctrl+R  ·  F5" to "refresh from the folder",
            "Ctrl+Enter" to "capture (quick note, pulse)",
            "Ctrl+S" to "save a standing-note version",
        ).forEach { (keys, what) ->
            Row(Modifier.padding(vertical = 2.dp)) {
                Text(keys, style = MaterialTheme.typography.bodySmall,
                    color = GoldBright, modifier = Modifier.width(190.dp))
                Text(what, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    }
}
