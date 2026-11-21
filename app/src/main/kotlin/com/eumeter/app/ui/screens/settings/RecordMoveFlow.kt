package com.eumeter.app.ui.screens.settings

import com.eumeter.look.EuLabel
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App-wide trigger for the guided record move. Set `request` from anywhere —
 * the home prompt, the Settings button, eusync's companion intent — and the
 * flow, mounted once at the app root, takes over IMMEDIATELY: the system
 * picker opens pre-aimed at Documents, an "eumeter" folder is created inside
 * whatever the user confirms (files are never dumped loose), everything is
 * copied, and eusync is handed the rest. The prompt button IS the action —
 * no detour through Settings (Jim: "go right to the action as far as you
 * can take it for the user").
 */
object MoveNudge {
    val request = mutableStateOf(false)
}

/** SAF pickers open AT Documents so the default answer is one tap of
 *  "Use this folder" — users should never have to invent a location. */
internal fun documentsInitialUri(): Uri? = runCatching {
    android.provider.DocumentsContract.buildDocumentUri(
        "com.android.externalstorage.documents", "primary:Documents",
    )
}.getOrNull()

@Composable
fun RecordMoveFlow(viewModel: SettingsViewModel = hiltViewModel()) {
    var active by MoveNudge.request
    if (!active) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storageFolderUri by viewModel.storageFolderUri.collectAsStateWithLifecycle()

    var migrating by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var rejectedCloudPick by remember { mutableStateOf(false) }
    // Handed to eusync afterwards so ITS setup is also zero-thought: where
    // the record now lives, and the cloud folder's name to auto-find in Drive.
    var landedUri by remember { mutableStateOf<String?>(null) }
    var oldName by remember { mutableStateOf<String?>(null) }
    var landedLabel by remember { mutableStateOf("") }

    val destPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { destUri: Uri? ->
        val srcStr = storageFolderUri
        if (destUri == null || srcStr == null) {
            active = false
            return@rememberLauncherForActivityResult
        }
        if (destUri.authority != "com.android.externalstorage.documents") {
            rejectedCloudPick = true
            return@rememberLauncherForActivityResult
        }
        context.contentResolver.takePersistableUriPermission(
            destUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        scope.launch {
            migrating = "Copying your record to this phone…"
            val landed = withContext(Dispatchers.IO) {
                runCatching {
                    val src = DocumentFile.fromTreeUri(context, Uri.parse(srcStr))!!
                    val destRoot = DocumentFile.fromTreeUri(context, destUri)!!
                    // The user just taps "Use this folder" on Documents — we
                    // make (or reuse) an "eumeter" folder inside it ourselves,
                    // so the record's files and subfolders stay neatly housed.
                    val target = if (destRoot.name.equals("eumeter", ignoreCase = true)) {
                        destRoot
                    } else {
                        destRoot.findFile("eumeter")?.takeIf { it.isDirectory }
                            ?: destRoot.createDirectory("eumeter")!!
                    }
                    copyRecordTree(context, src, target) { name -> migrating = "Copying… $name" }
                    val label = if (target === destRoot) {
                        target.name ?: "eumeter"
                    } else {
                        "${destRoot.name ?: "the folder you picked"} ▸ eumeter"
                    }
                    Triple(target.uri.toString(), src.name, label)
                }.getOrNull()
            }
            migrating = null
            if (landed != null) {
                viewModel.setStorageFolderUri(landed.first)
                landedUri = landed.first
                oldName = landed.second
                landedLabel = landed.third
                done = true
            } else {
                failed = true
            }
        }
    }

    // Launch the picker the moment the folder setting has actually loaded —
    // never before. (Checking it at screen-open time was the "button did
    // nothing" bug: DataStore hadn't emitted yet, so the launch was skipped.)
    var launched by remember { mutableStateOf(false) }
    LaunchedEffect(storageFolderUri) {
        if (launched) return@LaunchedEffect
        val uri = storageFolderUri ?: return@LaunchedEffect
        launched = true
        val cloud = runCatching {
            Uri.parse(uri).authority
        }.getOrNull() != "com.android.externalstorage.documents"
        if (cloud) destPicker.launch(documentsInitialUri())
        else active = false  // already local — nothing to move
    }

    migrating?.let { line ->
        AlertDialog(
            onDismissRequest = { /* not dismissable mid-copy */ },
            title = { Text("Moving your record") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.height(22.dp).width(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(line)
                }
            },
            confirmButton = {},
        )
    }

    if (rejectedCloudPick) {
        AlertDialog(
            onDismissRequest = { rejectedCloudPick = false; active = false },
            title = { Text("Pick a folder on this phone") },
            text = {
                Text(
                    "That folder lives in a cloud service — the move is about " +
                        "getting your record ONTO this phone. Documents works " +
                        "well: just tap “Use this folder” there.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    rejectedCloudPick = false
                    destPicker.launch(documentsInitialUri())
                }) { EuLabel("Pick again") }
            },
            dismissButton = {
                TextButton(onClick = {
                    rejectedCloudPick = false
                    active = false
                }) { EuLabel("Cancel") }
            },
        )
    }

    if (failed) {
        AlertDialog(
            onDismissRequest = { failed = false; active = false },
            title = { Text("Move didn't finish") },
            text = {
                Text(
                    "Something interrupted the copy — often a flaky connection " +
                        "to the cloud provider. Nothing was changed: your record " +
                        "still writes where it did. Re-running the move is safe; " +
                        "files already copied are kept, not duplicated.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    failed = false
                    destPicker.launch(documentsInitialUri())
                }) { EuLabel("Try again") }
            },
            dismissButton = {
                TextButton(onClick = { failed = false; active = false }) { EuLabel("Later") }
            },
        )
    }

    if (done) {
        val eusyncHere = remember {
            runCatching { context.packageManager.getPackageInfo("com.eumeter.eusync", 0) }.isSuccess
        }
        AlertDialog(
            onDismissRequest = { done = false; active = false },
            title = { Text("Your record lives on this phone now") },
            text = {
                Text(
                    if (eusyncHere) "Everything was copied into $landedLabel — files and " +
                        "subfolders all neatly inside it. Your old cloud folder " +
                        "was not touched; it stays as a safe snapshot. Last " +
                        "step: open eusync — it's prepared to confirm the new " +
                        "folder and set up the carrying (a folder eusync keeps " +
                        "in your Drive, or your own server)."
                    // Without eusync: no last step to point at (eusync is never
                    // pushed outside Settings' eusync area). Local is complete.
                    else "Everything was copied into $landedLabel — files and " +
                        "subfolders all neatly inside it. Your old cloud folder " +
                        "was not touched; it stays as a safe snapshot.",
                )
            },
            confirmButton = {
                if (!eusyncHere) TextButton(onClick = { done = false; active = false }) { EuLabel("Done") }
                else TextButton(onClick = {
                    done = false
                    active = false
                    context.packageManager
                        .getLaunchIntentForPackage("com.eumeter.eusync")
                        ?.putExtra("eusync_reconfirm_folder", true)
                        ?.putExtra("eusync_folder_hint", landedUri)
                        ?.putExtra("eusync_drive_name", oldName)
                        ?.let { context.startActivity(it) }
                }) { EuLabel("Open eusync") }
            },
            dismissButton = {
                if (eusyncHere) TextButton(onClick = { done = false; active = false }) { EuLabel("Later") }
            },
        )
    }
}

/** Recursive SAF copy for the one-tap migration: cloud folder → phone folder.
 *  Never overwrites (idempotent — safe to re-run after an interruption) and
 *  never deletes from the source; MIME chosen from the real extension so
 *  providers don't append their own. */
internal fun copyRecordTree(
    context: android.content.Context,
    from: DocumentFile,
    to: DocumentFile,
    onFile: (String) -> Unit,
) {
    from.listFiles().forEach { child ->
        val name = child.name ?: return@forEach
        if (child.isDirectory) {
            val sub = to.findFile(name)?.takeIf { it.isDirectory }
                ?: to.createDirectory(name) ?: return@forEach
            copyRecordTree(context, child, sub, onFile)
        } else if (child.isFile) {
            if (to.findFile(name) != null) return@forEach
            val mime = when (name.substringAfterLast('.', "").lowercase()) {
                "md"   -> "text/markdown"
                "json" -> "application/json"
                "txt"  -> "text/plain"
                "m4a"  -> "audio/mp4"
                "mp3"  -> "audio/mpeg"
                "ogg"  -> "audio/ogg"
                "wav"  -> "audio/x-wav"
                "csv"  -> "text/csv"
                else   -> "application/octet-stream"
            }
            val dest = to.createFile(mime, name) ?: return@forEach
            context.contentResolver.openInputStream(child.uri)?.use { input ->
                context.contentResolver.openOutputStream(dest.uri)?.use { out ->
                    input.copyTo(out)
                }
            }
            onFile(name)
        }
    }
}
