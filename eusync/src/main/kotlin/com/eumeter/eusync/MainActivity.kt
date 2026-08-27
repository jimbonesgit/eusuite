package com.eumeter.eusync

import android.accounts.Account
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.eumeter.eusync.core.DriveEndpoint
import com.eumeter.eusync.core.DriveRest
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.InviteCodec
import com.eumeter.eusync.core.WebDavClient
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * eusync — deliberately small. It does ALL of eumeter's carrying (record
 * backup/sync + shared rooms); eumeter itself has no network permission,
 * ever, and this app never sees anything but the folders it is shown.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = EusyncStore(this)
        if (intent?.getBooleanExtra("eusync_reconfirm_folder", false) == true) {
            // eumeter just moved the record onto the phone — the old folder
            // grant points into the cloud. Re-ask for the new local folder,
            // and remember the hints that make the rest zero-thought: the
            // picker opens ON the new folder, and the old cloud folder's
            // name gets auto-found in Drive.
            store.baseFolderUri = null
            intent.getStringExtra("eusync_folder_hint")?.let { store.pendingFolderHint = it }
            intent.getStringExtra("eusync_drive_name")?.let { store.pendingDriveName = it }
        }
        EusyncWorker.schedule(this)
        setContent {
            EusyncTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    EusyncApp(store)
                }
            }
        }
    }
}

/** The exception chain, verbatim — diagnosis needs the real failure, not a
 *  paraphrase. */
internal fun errorChain(e: Throwable): String {
    val parts = mutableListOf<String>()
    var cur: Throwable? = e
    while (cur != null && parts.size < 4) {
        parts += "${cur.javaClass.simpleName}: ${cur.message ?: "(no message)"}"
        cur = cur.cause?.takeIf { it !== cur }
    }
    return parts.joinToString(" \u2190 ")
}

private fun sanitizeDirName(name: String): String = name
    .replace(Regex("[\\\\/:*?\"<>|]"), " ")
    .replace(Regex("\\s+"), " ").trim()
    .ifBlank { "room" }

@Composable
private fun EusyncApp(store: EusyncStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var account by remember {
        mutableStateOf(GoogleSignIn.getLastSignedInAccount(context)?.account)
    }
    var rooms by remember { mutableStateOf(store.rooms()) }
    var baseFolder by remember { mutableStateOf(store.baseFolderUri) }
    var openRoomKey by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingAfterConsent by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun refresh() {
        rooms = store.rooms()
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        pendingAfterConsent?.invoke()
        pendingAfterConsent = null
    }

    /** Builds the data plane for a room from its recipe config. */
    fun endpointFor(room: EusyncStore.Room): Endpoint = when (room.recipe) {
        "webdav" -> WebDavClient(
            baseUrl = room.endpoint.optString("url"),
            user = room.endpoint.optString("user").takeIf { it.isNotBlank() },
            secret = room.endpoint.optString("secret").takeIf { it.isNotBlank() },
        )
        else -> {
            val acct: Account = account ?: throw IllegalStateException("Sign in with Google first.")
            DriveEndpoint(DriveClient(context, acct).rest, room.endpoint.optString("folderId"))
        }
    }

    /** One background-job pattern for everything: busy line, error line,
     *  Google-consent bounce with retry. */
    fun runJob(label: String, retry: () -> Unit = {}, block: suspend () -> Unit) {
        busy = label
        error = null
        scope.launch {
            // Watchdog, not a kill switch: blocking IO can't be cancelled
            // honestly, so after 10 minutes of one job the live thread
            // stacks go to the log and the UI says so — the progress line
            // above tells whether it's a slow transfer or a true stall.
            val watchdog = scope.launch {
                kotlinx.coroutines.delay(10 * 60_000L)
                Thread.getAllStackTraces().forEach { (t, stack) ->
                    if (t.name.contains("Default") || t.name.contains("IO") ||
                        t.name.contains("Worker")
                    ) {
                        android.util.Log.e(
                            "eusync",
                            "still running after 10min, thread ${t.name}:\n" +
                                stack.joinToString("\n") { "  at $it" },
                        )
                    }
                }
                error = "still running after 10 minutes: $label " +
                    "(last step: ${RoomSync.currentOp.ifBlank { "unknown" }}; " +
                    "thread stacks in log)"
            }
            try {
                withContext(Dispatchers.IO) { block() }
                watchdog.cancel()
            } catch (e: DriveClient.NeedsConsent) {
                watchdog.cancel()
                pendingAfterConsent = retry
                consentLauncher.launch(e.intent)
            } catch (e: Exception) {
                watchdog.cancel()
                android.util.Log.e("eusync", "job failed: $label", e)
                error = Net.describeFailure(context, e, background = false)
            } finally {
                busy = null
                refresh()
            }
        }
    }

    // Nothing to "set up": eusync asks for what it needs at the moment it
    // needs it — one folder grant (Android's rule, suggested default), and
    // Google sign-in only when a Drive room is actually touched.
    var pendingAfterFolder by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingAutoFind by remember { mutableStateOf(false) }
    var pendingAfterSignIn by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showFolderExplainer by remember { mutableStateOf(false) }

    val signInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        runCatching {
            GoogleSignIn.getSignedInAccountFromIntent(result.data).getResult(
                com.google.android.gms.common.api.ApiException::class.java,
            )
        }.onSuccess { signed ->
            account = signed.account
            store.accountName = signed.email
            pendingAfterSignIn?.invoke()
            pendingAfterSignIn = null
        }.onFailure {
            val code = (it as? com.google.android.gms.common.api.ApiException)?.statusCode
            error = when (code) {
                10 -> "Google doesn't recognise this build yet — a one-time " +
                    "developer step is missing: register the app's package + " +
                    "signing SHA-1 as an Android OAuth client " +
                    "(eusync/README.md \u2192 One-time Google Cloud setup)."
                12501 -> null  // user backed out — not an error
                else -> "Sign-in failed: ${it.message}"
            }
            pendingAfterSignIn = null
        }
    }

    fun launchSignIn() {
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DriveClient.DRIVE_SCOPE))
            .build()
        signInLauncher.launch(GoogleSignIn.getClient(context, options).signInIntent)
    }

    val baseFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            store.baseFolderUri = uri.toString()
            baseFolder = uri.toString()
            // Re-point carried entries at the new base (heals the
            // move-record migration, whose old URIs point into the cloud).
            runCatching {
                val baseDir = androidx.documentfile.provider.DocumentFile
                    .fromTreeUri(context, uri)
                val roomsSub = baseDir?.findFile("rooms")?.takeIf { it.isDirectory }
                store.rooms().forEach { r ->
                    if (r.kind == "main" && r.localDirUri != uri.toString()) {
                        store.putRoom(r.copy(localDirUri = uri.toString()))
                    } else if (r.kind != "main" && r.mirrored) {
                        roomsSub?.findFile(sanitizeDirName(r.name))
                            ?.takeIf { it.isDirectory }
                            ?.let { moved ->
                                if (moved.uri.toString() != r.localDirUri) {
                                    store.putRoom(r.copy(localDirUri = moved.uri.toString()))
                                }
                            }
                    }
                }
            }
            refresh()
            store.pendingFolderHint = null
            if (store.pendingDriveName != null &&
                uri.authority == "com.android.externalstorage.documents"
            ) {
                pendingAutoFind = true
            }
            pendingAfterFolder?.invoke()
        }
        pendingAfterFolder = null
    }

    /** Suggests Documents as the picker's starting point — the user makes an
     *  "eusync" folder there (or anywhere) once, and never thinks about it
     *  again. All rooms live inside it; each stays its own isolated folder. */
    fun launchFolderPicker() {
        val initial = store.pendingFolderHint?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: runCatching {
                android.provider.DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents", "primary:Documents",
                )
            }.getOrNull()
        baseFolderPicker.launch(initial)
    }

    fun ensureFolder(then: () -> Unit) {
        if (baseFolder != null) then()
        else {
            pendingAfterFolder = then
            showFolderExplainer = true
        }
    }

    fun ensureSignedIn(then: () -> Unit) {
        if (account != null) then()
        else {
            pendingAfterSignIn = then
            launchSignIn()
        }
    }

    fun roomsDir(): androidx.documentfile.provider.DocumentFile {
        val base = baseFolder ?: throw IllegalStateException("Confirm your eumeter folder first.")
        val baseDir = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, Uri.parse(base))
            ?: throw IllegalStateException("The eumeter folder is gone — re-confirm it.")
        return baseDir.findFile("rooms")?.takeIf { it.isDirectory }
            ?: baseDir.createDirectory("rooms")
            ?: throw IllegalStateException("Cannot create rooms folder.")
    }

    /** Rooms are a product of where eumeter lives: mirrors go INSIDE the
     *  eumeter folder (rooms/<name>) — eumeter's own sync sees them there
     *  and the room appears in the app by itself. */
    fun makeMirrorDir(name: String): androidx.documentfile.provider.DocumentFile {
        // A path ("A/B") mirrors the nesting: rooms/A/rooms/B. A plain name
        // is a top-level room, exactly as before.
        var dir = roomsDir()
        name.split('/').filter { it.isNotBlank() }.forEachIndexed { i, seg ->
            if (i > 0) {
                dir = dir.findFile("rooms")?.takeIf { it.isDirectory }
                    ?: dir.createDirectory("rooms")
                    ?: throw IllegalStateException("Cannot create mirror folder.")
            }
            val dirName = sanitizeDirName(seg)
            dir = dir.findFile(dirName)?.takeIf { it.isDirectory }
                ?: dir.createDirectory(dirName)
                ?: throw IllegalStateException("Cannot create mirror folder.")
        }
        return dir
    }

    /** Names of the rooms eumeter already has here — the host flow picks
     *  from these instead of asking users to type a matching name. Rooms
     *  NEST (`rooms/A/rooms/B`), so a nested room is listed by its PATH
     *  ("A/B"): the path is what identifies it, and it reads as containment
     *  in the picker. */
    fun existingRoomNames(): List<String> = runCatching {
        val out = mutableListOf<String>()
        fun walk(dir: androidx.documentfile.provider.DocumentFile, prefix: String, depth: Int) {
            if (depth > 8) return
            dir.listFiles().filter { it.isDirectory }.sortedBy { it.name ?: "" }.forEach { d ->
                val name = d.name ?: return@forEach
                val path = if (prefix.isEmpty()) name else "$prefix/$name"
                out += path
                d.findFile("rooms")?.takeIf { it.isDirectory }?.let { walk(it, path, depth + 1) }
            }
        }
        walk(roomsDir(), "", 1)
        out
    }.getOrDefault(emptyList())

    /** Resolves a room by PATH ("A/B") inside the local rooms folder. */
    fun roomDirByPath(path: String): androidx.documentfile.provider.DocumentFile? =
        runCatching {
            var dir: androidx.documentfile.provider.DocumentFile? = roomsDir()
            path.split('/').forEachIndexed { i, seg ->
                if (i > 0) dir = dir?.findFile("rooms")?.takeIf { it.isDirectory }
                dir = dir?.findFile(sanitizeDirName(seg))?.takeIf { it.isDirectory }
            }
            dir
        }.getOrNull()

    // Any sync in this process — a background worker run included — must be
    // VISIBLE: an idle-looking screen refusing a tap reads as broken.
    var bgOp by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        var wasRunning = false
        while (true) {
            val running = RoomSync.runningSince != 0L
            bgOp = if (running) RoomSync.currentOp else ""
            if (wasRunning && !running) refresh()
            wasRunning = running
            kotlinx.coroutines.delay(500)
        }
    }

    fun syncRoom(room: EusyncStore.Room) {
        if (RoomSync.runningSince != 0L) return  // already visible via bgOp
        runJob("Syncing ${room.name}…", retry = { syncRoom(room) }) {
            val result = RoomSync(context, endpointFor(room), store).sync(room) { op ->
                busy = "${room.name}: $op"
            }
            store.putRoom(
                room.copy(lastSyncAt = System.currentTimeMillis(), lastSyncNote = result.note()),
            )
        }
    }

    fun syncAll() {
        if (RoomSync.runningSince != 0L) return  // already visible via bgOp
        val mirrored = rooms.filter { it.mirrored }
        if (mirrored.isEmpty()) return
        runJob("Syncing ${mirrored.size} room(s)\u2026", retry = { syncAll() }) {
            for (room in mirrored) {
                val result = RoomSync(context, endpointFor(room), store).sync(room) { op ->
                    busy = "${room.name}: $op"
                }
                store.putRoom(
                    room.copy(lastSyncAt = System.currentTimeMillis(), lastSyncNote = result.note()),
                )
            }
        }
    }

    fun switchAccount() {
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DriveClient.DRIVE_SCOPE))
            .build()
        GoogleSignIn.getClient(context, options).signOut().addOnCompleteListener {
            account = null
            store.accountName = null
            launchSignIn()
        }
    }

    /** Where does eumeter's folder actually live? The URI says. Anything
     *  that isn't this phone's storage = the legacy direct-to-cloud setup. */
    fun folderIsCloud(): Boolean = baseFolder != null && baseFolder?.let {
        runCatching { Uri.parse(it).authority }.getOrNull()
    } != "com.android.externalstorage.documents"

    var showRecordDest by remember { mutableStateOf(false) }
    var showRecordDav by remember { mutableStateOf(false) }

    fun finishRecordSetup(recipe: String, endpoint: JSONObject) {
        val base = baseFolder ?: return
        val prev = rooms.firstOrNull { it.kind == "main" }
        // Changing who carries the record keeps the same room key — but the
        // per-file sync state is an agreement with the OLD endpoint. Reused
        // against a new one, every local file reads as "remotely healed
        // away" and the mirror would DELETE the local record. Clean slate:
        // the first sync with the new carrier pushes everything (or heals
        // real differences as conflict copies, never by deletion).
        if (prev != null && prev.endpoint.toString() != endpoint.toString()) {
            store.saveSyncState(prev.key, mutableMapOf())
        }
        val room = EusyncStore.Room(
            key = "eumeter-record",
            name = "your eumeter record",
            recipe = recipe,
            endpoint = endpoint,
            localDirUri = base,
            hosting = true,
            kind = "main",
        )
        store.putRoom(room)
        refresh()
        syncRoom(room)
    }

    /** RECORD SYNC (the fully-local-eumeter direction): eusync mirrors the
     *  whole eumeter folder to one place. Users whose eumeter already writes
     *  a Drive folder directly don't need this — the app detects that from
     *  the folder's authority and says so, instead of hedging. */
    fun startRecordSetup() {
        ensureFolder { showRecordDest = true }
    }

    /** Zero-thought Drive setup: eusync keeps ONE folder it made itself
     *  ("eumeter", at the Drive root) and never sees anything else — that's
     *  the drive.file scope working as intended. Find ours or create it.
     *  [replaceExisting] is the "change who carries it" path — the same
     *  setup, allowed to swap the endpoint under the existing record. */
    fun setupDriveRecord(replaceExisting: Boolean = false) {
        ensureSignedIn {
            runJob("Setting up your Drive folder…", retry = { setupDriveRecord(replaceExisting) }) {
                if (!replaceExisting && rooms.any { it.kind == "main" }) return@runJob
                val acct = account ?: return@runJob
                val client = DriveClient(context, acct)
                val folderId = client.rest.findFoldersByName("eumeter").firstOrNull()?.id
                    ?: client.rest.createFolder("root", "eumeter")
                store.pendingDriveName = null
                finishRecordSetup("gdrive", JSONObject().put("folderId", folderId))
            }
        }
    }
    LaunchedEffect(pendingAutoFind) {
        if (pendingAutoFind) {
            pendingAutoFind = false
            if (rooms.none { it.kind == "main" }) showRecordDest = true
        }
    }
    var connReport by remember { mutableStateOf<String?>(null) }
    fun runConnCheck() {
        runJob("checking connection…") {
            val sb = StringBuilder()
            listOf(
                "www.googleapis.com",
                "app.koofr.net",
                "example.com",
            ).forEach { host ->
                val t0 = System.currentTimeMillis()
                val line = runCatching {
                    val all = java.net.InetAddress.getAllByName(host)
                    all.take(2).joinToString(", ") { it.hostAddress ?: "?" } +
                        (if (all.size > 2) " +${all.size - 2} more" else "")
                }.fold(
                    onSuccess = { "$host\n  $it (${System.currentTimeMillis() - t0}ms)" },
                    onFailure = { "$host\n  FAILED: ${it.javaClass.simpleName}: ${it.message}" },
                )
                sb.appendLine(line)
            }
            runCatching {
                val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
                val net = cm.activeNetwork
                val caps = cm.getNetworkCapabilities(net)
                val link = cm.getLinkProperties(net)
                sb.appendLine()
                sb.appendLine(
                    "transport: " + when {
                        caps == null -> "none"
                        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
                        else -> "other"
                    },
                )
                if (caps != null) {
                    sb.appendLine(
                        "validated: " + caps.hasCapability(
                            android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED,
                        ) + " \u00b7 vpn-layer: " + !caps.hasCapability(
                            android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN,
                        ),
                    )
                }
                if (link != null) {
                    sb.appendLine("dns servers: " + link.dnsServers.joinToString { it.hostAddress ?: "?" })
                    if (android.os.Build.VERSION.SDK_INT >= 28) {
                        sb.appendLine(
                            "private dns: " + link.isPrivateDnsActive +
                                (link.privateDnsServerName?.let { " ($it)" } ?: ""),
                        )
                    }
                }
            }
            connReport = sb.toString()
        }
    }

    connReport?.let { report ->
        AlertDialog(
            onDismissRequest = { connReport = null },
            title = { Text("Connection check") },
            text = {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(
                        report,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        ),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { connReport = null }) { Text("Close") }
            },
        )
    }


    // Arriving from eumeter's move: skip straight to confirming the new
    // folder — the picker opens right on it.
    LaunchedEffect(Unit) {
        if (baseFolder == null && store.pendingFolderHint != null) {
            ensureFolder { }
        }
    }

    /** The room's identity, read from its mirror's record. */
    fun roomUidOf(room: EusyncStore.Room): String? = runCatching {
        val dir = androidx.documentfile.provider.DocumentFile.fromTreeUri(
            context, Uri.parse(room.localDirUri),
        ) ?: return null
        dir.findFile("data.json")?.let { f ->
            context.contentResolver.openInputStream(f.uri)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
        }?.let { org.json.JSONObject(it) }
            ?.optJSONArray("rooms")?.optJSONObject(0)
            ?.optString("uid")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** Companion tap into eumeter — explicit intent, no network anywhere. */
    fun sendToEumeter(extraKey: String, roomUid: String) {
        runCatching {
            context.startActivity(
                Intent("com.eumeter.app.action.EUSYNC")
                    .setPackage("com.eumeter.app")
                    .putExtra(extraKey, roomUid)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { error = "Couldn't reach eumeter — is it installed?" }
    }

    /** Identity flows eusync → eumeter as a quiet broadcast (a name save
     *  must never yank eumeter into the foreground): eumeter stamps these
     *  names on its edits — the room-scoped ones per room. */
    fun sendIdentity(extras: Map<String, String>) {
        runCatching {
            val i = Intent("com.eumeter.app.action.EUSYNC_IDENTITY")
                .setPackage("com.eumeter.app")
                .putExtra("at", System.currentTimeMillis())
            extras.forEach { (k, v) -> i.putExtra(k, v) }
            context.sendBroadcast(i)
        }
    }

    /** This room's name choice, delivered by room uid when the mirror knows
     *  it, by room NAME otherwise (in-place rooms have no mirror) — eumeter
     *  resolves names to its own room at export time. */
    fun sendRoomIdentity(room: EusyncStore.Room) {
        if (room.kind == "main") return
        val name = room.displayName
        val uid = if (room.mirrored) roomUidOf(room) else null
        sendIdentity(
            if (uid != null) mapOf("room_uid" to uid, "room_display_name" to name)
            else mapOf("room_name" to room.name, "room_display_name" to name),
        )
    }

    fun joinRoomNow(payload: InviteCodec.Payload, yourName: String) {
        runJob("Joining…", retry = { joinRoomNow(payload, yourName) }) {
            val room: EusyncStore.Room = when (payload.recipe) {
                "webdav" -> {
                    val url = payload.url ?: throw IllegalStateException("Invite has no server URL.")
                    val dav = WebDavClient(url, payload.user, payload.secret)
                    val name = payload.name.ifBlank {
                        Uri.decode(url.trimEnd('/').substringAfterLast('/'))
                    }
                    dav.stat(url) ?: throw IllegalStateException("Room not reachable at $url")
                    EusyncStore.Room(
                        key = url.trimEnd('/'),
                        name = name,
                        recipe = "webdav",
                        endpoint = JSONObject().put("url", url)
                            .put("user", payload.user ?: "").put("secret", payload.secret ?: ""),
                        localDirUri = makeMirrorDir(name).uri.toString(),
                        hosting = false,
                        displayName = yourName,
                    )
                }
                else -> {
                    val folderId = payload.folderId
                        ?: throw IllegalStateException("Invite has no folder id.")
                    val acct = account ?: throw IllegalStateException(
                        "This room lives on Google Drive — sign in first.",
                    )
                    val meta = DriveClient(context, acct).getMeta(folderId)
                    val name = payload.name.ifBlank { meta.name }
                    EusyncStore.Room(
                        key = folderId,
                        name = name,
                        recipe = "gdrive",
                        endpoint = JSONObject().put("folderId", folderId),
                        localDirUri = makeMirrorDir(name).uri.toString(),
                        hosting = false,
                        displayName = yourName,
                    )
                }
            }
            store.putRoom(room)
            val result = RoomSync(context, endpointFor(room), store).sync(room)
            store.putRoom(
                room.copy(lastSyncAt = System.currentTimeMillis(), lastSyncNote = result.note()),
            )
            // The first sync just wrote the mirror — its record now names the
            // room, so the name choice can reach eumeter by uid.
            sendRoomIdentity(room)
        }
    }

    fun joinRoom(payload: InviteCodec.Payload, yourName: String) {
        // Everything needed is gathered on the spot: the one-time folder
        // grant, and Google only if the room actually lives on Drive.
        ensureFolder {
            if (payload.recipe != "webdav" && account == null) {
                ensureSignedIn { joinRoomNow(payload, yourName) }
            } else {
                joinRoomNow(payload, yourName)
            }
        }
    }

    // Share-flow state: after sharing, land INSIDE the room with the invite
    // already showing — the point of sharing is handing someone the invite.
    var pendingInviteKey by remember { mutableStateOf<String?>(null) }
    var changingCarrier by remember { mutableStateOf(false) }

    /**
     * Is this room ALSO kept in the personal record? eumeter lets an unshared
     * room opt into the personal record ("personalRecord" in the room's
     * config); sharing REVOKES that — the room's content leaves personal data
     * and lives only in the room folder from then on. That is a one-way,
     * consequential change, so the share flow must know before it asks.
     * Read from the room folder's own record, inside eumeter's folder.
     */
    fun roomIsInPersonalRecord(roomName: String): Boolean = runCatching {
        val dir = roomsDir().findFile(sanitizeDirName(roomName))
            ?.takeIf { it.isDirectory } ?: return false
        val text = dir.findFile("data.json")?.let { f ->
            context.contentResolver.openInputStream(f.uri)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
        } ?: return false
        val roomRow = JSONObject(text).optJSONArray("rooms")?.optJSONObject(0) ?: return false
        val cfg = JSONObject(roomRow.optString("config").ifBlank { "{}" })
        cfg.optBoolean("personalRecord") && !cfg.optBoolean("sharedLive")
    }.getOrDefault(false)

    /** The redesigned share flow: your rooms are ALREADY THERE — tap one,
     *  get the invite. When eusync carries the record on Drive, the room's
     *  folder sits under <record>/rooms/<name>; resolve it, share in place,
     *  done. No browsing, no URLs. */
    fun shareRoomInPlace(roomName: String, yourName: String) {
        val main = rooms.firstOrNull { it.kind == "main" && it.recipe == "gdrive" } ?: return
        ensureSignedIn {
            runJob("Sharing $roomName…", retry = { shareRoomInPlace(roomName, yourName) }) {
                val acct = account ?: return@runJob
                val client = DriveClient(context, acct)
                val recordId = main.endpoint.optString("folderId")
                // Rooms nest, so walk the PATH: "A/B" is rooms/A/rooms/B.
                // Sharing B grants only B's folder — the people in A already
                // reach it through A, and anyone invited here gets B alone.
                var cursor = client.rest.listChildren(recordId)
                    .firstOrNull { it.isFolder && it.name == "rooms" }
                    ?: throw IllegalStateException(
                        "No rooms folder on Drive yet — run one record sync first.",
                    )
                val segments = roomName.split('/').filter { it.isNotBlank() }
                var target: DriveRest.RemoteFile? = null
                segments.forEachIndexed { i, seg ->
                    if (i > 0) {
                        cursor = client.rest.listChildren(cursor.id)
                            .firstOrNull { it.isFolder && it.name == "rooms" }
                            ?: throw IllegalStateException(
                                "“$roomName” isn't on Drive yet — sync your record once, then share.",
                            )
                    }
                    target = client.rest.listChildren(cursor.id)
                        .firstOrNull { it.isFolder && it.name == sanitizeDirName(seg) }
                        ?: throw IllegalStateException(
                            "“$roomName” isn't on Drive yet — sync your record once, then share.",
                        )
                    cursor = target!!
                }
                val resolved = target ?: throw IllegalStateException(
                    "“$roomName” isn't on Drive yet — sync your record once, then share.",
                )
                val room = EusyncStore.Room(
                    key = resolved.id,
                    name = roomName,
                    recipe = "gdrive",
                    endpoint = JSONObject().put("folderId", resolved.id),
                    localDirUri = "",
                    hosting = true,
                    lastSyncNote = "shared in place — eumeter's backup keeps it fresh",
                    displayName = yourName,
                )
                store.putRoom(room)
                sendRoomIdentity(room)
                pendingInviteKey = resolved.id
                openRoomKey = resolved.id
            }
        }
    }

    /** STOP SHARING — the counterpart to sharing, and the way back from an
     *  accidental tap. eusync forgets the room (it stops being carried as a
     *  shared surface) and tells eumeter to drop the shared mark, so the
     *  room becomes a private room of yours again. Leaving the room is a
     *  different, heavier act — this keeps everything you recorded. */
    fun stopSharingRoom(room: EusyncStore.Room) {
        roomUidOf(room)?.let { uid -> sendToEumeter("eusync_unshare_room_uid", uid) }
            ?: run {
                // In-place rooms have no mirror to read a uid from; eumeter
                // resolves by name instead.
                runCatching {
                    context.startActivity(
                        Intent("com.eumeter.app.action.EUSYNC")
                            .setPackage("com.eumeter.app")
                            .putExtra("eusync_unshare_room_name", room.name)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        store.removeRoom(room.key)
        openRoomKey = null
        pendingInviteKey = null
        refresh()
    }

    // ── Screens ───────────────────────────────────────────────────────────

    val openRoom = rooms.firstOrNull { it.key == openRoomKey }
    if (openRoom != null) {
        BackHandler { openRoomKey = null; pendingInviteKey = null }
        RoomScreen(
            room = openRoom,
            busy = busy ?: bgOp.takeIf { it.isNotBlank() }?.let { "background sync — $it" },
            error = error,
            initialShowInvite = pendingInviteKey == openRoom.key,
            conflictPaths = store.conflictPaths(openRoom.key),
            onClearConflicts = { store.clearConflictPaths(openRoom.key); refresh() },
            defaultYourName = store.defaultUserName ?: "",
            onSetYourName = { newName ->
                val updated = openRoom.copy(displayName = newName.trim())
                store.putRoom(updated)
                refresh()
                sendRoomIdentity(updated)
            },
            onBack = { openRoomKey = null; pendingInviteKey = null },
            onSync = { syncRoom(openRoom) },
            onRemove = { store.removeRoom(openRoom.key); openRoomKey = null; refresh() },
            onShowDoor = {
                roomUidOf(openRoom)?.let { uid ->
                    sendToEumeter("eusync_add_door_room_uid", uid)
                } ?: run { error = "Sync the room once first — its record names it." }
            },
            onLeaveRoom = {
                roomUidOf(openRoom)?.let { uid ->
                    sendToEumeter("eusync_leave_room_uid", uid)
                }
                store.removeRoom(openRoom.key)
                openRoomKey = null
                refresh()
            },
            onStopSharing = { stopSharingRoom(openRoom) },
            onEditConnection = { newName, url, user, secret ->
                store.putRoom(
                    openRoom.copy(
                        name = newName.ifBlank { openRoom.name },
                        endpoint = JSONObject().put("url", url)
                            .put("user", user).put("secret", secret),
                    ),
                )
                refresh()
            },
            runJob = ::runJob,
            driveClient = { account?.let { DriveClient(context, it) } },
        )
    } else {
        HomeScreen(
            rooms = rooms,
            busy = busy ?: bgOp.takeIf { it.isNotBlank() }?.let { "background sync — $it" },
            error = error,
            accountName = if (account != null) store.accountName else null,
            folderConnected = baseFolder != null,
            folderIsCloud = folderIsCloud(),
            showWelcome = baseFolder == null && rooms.isEmpty() &&
                store.pendingFolderHint == null,
            onConnectEumeter = {
                ensureFolder {
                    // Folder confirmed. On this phone → straight into setting
                    // up the carrying. Still in the cloud → the legacy setup;
                    // the record section explains the move.
                    if (!folderIsCloud()) showRecordDest = true
                }
            },
            onOpenEumeter = {
                context.packageManager.getLaunchIntentForPackage("com.eumeter.app")
                    ?.let { context.startActivity(it) }
            },
            onStartMove = { sendToEumeter("eumeter_start_move", "1") },
            existingRooms = { existingRoomNames() },
            isRoomPersonal = { roomIsInPersonalRecord(it) },
            syncLog = { store.syncLog() },
            onSetupRecord = { startRecordSetup() },
            onSyncRecord = { rooms.firstOrNull { it.kind == "main" }?.let { syncRoom(it) } },
            onStopCarryRecord = {
                rooms.firstOrNull { it.kind == "main" }?.let {
                    store.removeRoom(it.key)
                    refresh()
                }
            },
            onChangeCarrier = { changingCarrier = true; showRecordDest = true },
            onShareExisting = { name, yourName -> shareRoomInPlace(name, yourName) },
            defaultYourName = store.defaultUserName ?: "",
            deviceNameValue = store.deviceName ?: android.os.Build.MODEL ?: "Phone",
            onSaveDefaultName = { name ->
                store.defaultUserName = name.trim()
                sendIdentity(mapOf("user_name" to name.trim()))
            },
            onSaveIdentity = { userName, deviceName ->
                store.defaultUserName = userName.trim()
                store.deviceName = deviceName.trim()
                sendIdentity(
                    mapOf(
                        "user_name" to userName.trim(),
                        "device_name" to deviceName.trim(),
                    ),
                )
            },
            onOpenRoom = { openRoomKey = it },
            onJoin = { payload, yourName -> joinRoom(payload, yourName) },
            onError = { error = it },
            onSyncAll = { syncAll() },
            onChangeBaseFolder = { launchFolderPicker() },
            onConnCheck = { runConnCheck() },
            onSwitchAccount = { switchAccount() },
            onHostWebDav = { name, url, user, secret, yourName ->
                ensureFolder {
                runJob("Setting up ${name.ifBlank { "room" }}\u2026") {
                    val dav = WebDavClient(url.substringBeforeLast('/'), user, secret)
                    val roomUrl = url.trimEnd('/')
                    val lastSeg = java.net.URLDecoder.decode(
                        roomUrl.substringAfterLast('/'), "UTF-8",
                    )
                    // Create the room's folder if it isn't there yet (405 = exists).
                    runCatching { dav.createDir(roomUrl.substringBeforeLast('/'), lastSeg) }
                    val room = EusyncStore.Room(
                        key = roomUrl,
                        name = name.ifBlank { lastSeg },
                        recipe = "webdav",
                        endpoint = JSONObject().put("url", roomUrl)
                            .put("user", user).put("secret", secret),
                        localDirUri = makeMirrorDir(
                            name.ifBlank { lastSeg },
                        ).uri.toString(),
                        hosting = true,
                        lastSyncNote = "now share this room INTO the mirror: eumeter \u2192 " +
                            "Manage \u2192 Rooms \u2192 Share via folder \u2192 pick the mirror",
                        displayName = yourName,
                    )
                    store.putRoom(room)
                    sendRoomIdentity(room)
                    pendingInviteKey = room.key
                    openRoomKey = room.key
                }
                }
            },
        )
    }

    var movePromptGone by remember { mutableStateOf(store.movePromptDismissed) }
    if (!movePromptGone && baseFolder != null && folderIsCloud() &&
        rooms.none { it.kind == "main" }
    ) {
        AlertDialog(
            onDismissRequest = {
                movePromptGone = true
                store.movePromptDismissed = true
            },
            title = { Text("eumeter records. eusync carries.") },
            text = {
                Text(
                    "Your record still writes straight into your cloud folder — " +
                        "the old way. One guided minute moves it onto this phone; " +
                        "eusync then carries it (to a folder it keeps in your " +
                        "Drive, or your own server).\n\nYour old cloud folder is " +
                        "never touched — it stays as a safe snapshot. \u201CStart " +
                        "the move\u201D opens eumeter with everything prepared.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    movePromptGone = true
                    store.movePromptDismissed = true
                    sendToEumeter("eumeter_start_move", "1")
                }) { Text("Start the move (recommended)") }
            },
            dismissButton = {
                TextButton(onClick = {
                    movePromptGone = true
                    store.movePromptDismissed = true
                }) { Text("Later") }
            },
        )
    }

    if (showRecordDest) {
        AlertDialog(
            onDismissRequest = { showRecordDest = false; changingCarrier = false },
            title = {
                Text(
                    if (changingCarrier) "Change who carries your record"
                    else "Where does your record sync?",
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (changingCarrier) {
                            "Pick the new place. Your record on this phone is never " +
                                "touched \u2014 the first sync fills the new carrier from it " +
                                "(differences heal as conflict copies, never by " +
                                "deletion). The old folder stays as a snapshot."
                        } else {
                            "Already carrying on another device? Pick the same place " +
                                "(its eusync \u201CYour record\u201D card names it) and your " +
                                "record meets itself here. First device? Either works."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = {
                            showRecordDest = false
                            setupDriveRecord(replaceExisting = changingCarrier)
                            changingCarrier = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Google Drive") }
                    Hint(
                        "eusync keeps one \u201Ceumeter\u201D folder it creates itself — " +
                            "it can never see or touch anything else in your Drive.",
                    )
                    Button(
                        onClick = {
                            showRecordDest = false
                            changingCarrier = false
                            showRecordDav = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("My own server (WebDAV)") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showRecordDest = false }) { Text("Cancel") }
            },
        )
    }
    if (showRecordDav) {
        WebDavSetupDialog(
            title = "Where your record syncs",
            confirmLabel = "Start carrying",
            initialName = "record",
            askName = false,
            onDismiss = { showRecordDav = false },
            onConfirm = { _, url, user, secret ->
                showRecordDav = false
                val clean = url.trimEnd('/')
                runJob("Preparing the folder on your server…") {
                    // Pointing at a folder that doesn't exist yet just works:
                    // create it (MKCOL tolerates "already exists", so roots
                    // like Koofr's /dav/Koofr pass straight through).
                    runCatching {
                        if (clean.substringAfter("://").contains('/')) {
                            val parent = clean.substringBeforeLast('/')
                            val name = java.net.URLDecoder.decode(
                                clean.substringAfterLast('/'), "UTF-8",
                            )
                            WebDavClient(
                                parent,
                                user.takeIf { it.isNotBlank() },
                                secret.takeIf { it.isNotBlank() },
                            ).createDir(parent, name)
                        }
                    }
                    finishRecordSetup(
                        "webdav",
                        JSONObject().put("url", clean)
                            .put("user", user).put("secret", secret),
                    )
                }
            },
        )
    }
    if (showFolderExplainer) {
        AlertDialog(
            onDismissRequest = { showFolderExplainer = false; pendingAfterFolder = null },
            title = { Text("One-time step — your eumeter folder") },
            text = {
                Text(
                    if (store.pendingFolderHint != null) {
                        "Android asks you to confirm your eumeter folder — once, " +
                            "ever. The next screen opens right on the folder your " +
                            "record just moved to: simply tap " +
                            "\u201CUse this folder\u201D at the bottom."
                    } else {
                        "Android asks you to confirm your eumeter folder — once, ever. " +
                            "On the next screen, pick the SAME folder eumeter uses " +
                            "(eumeter \u2192 Settings shows it; usually called " +
                            "\u201Ceumeter\u201D). Shared rooms live inside it, each in its " +
                            "own folder, and appear in eumeter by themselves."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showFolderExplainer = false
                    launchFolderPicker()
                }) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showFolderExplainer = false
                    pendingAfterFolder = null
                }) { Text("Cancel") }
            },
        )
    }
}

// ── Home ─────────────────────────────────────────────────────────────────

@Composable
private fun WelcomeScreen(
    onConnectEumeter: () -> Unit,
    onBringRecord: () -> Unit,
    onOpenEumeter: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(28.dp))
        Image(
            painterResource(R.drawable.ic_plane),
            contentDescription = null,
            modifier = Modifier.size(56.dp).align(Alignment.CenterHorizontally),
        )
        Text(
            "welcome to eusync",
            style = MaterialTheme.typography.titleLarge,
            color = EuColors.GoldBright,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            "eusync is eumeter's carrier: it syncs your record and your shared " +
                "rooms so eumeter itself never has to touch the internet.",
            style = MaterialTheme.typography.bodySmall,
            color = EuColors.OnSurfaceMuted,
        )
        Spacer(Modifier.height(6.dp))

        SectionCard(Modifier.clickable(onClick = onConnectEumeter)) {
            Text("I already use eumeter on this phone",
                style = MaterialTheme.typography.bodyLarge)
            Hint(
                "One-time step: confirm eumeter's storage folder. eusync then " +
                    "handles all its backup and sync — to Drive or your own " +
                    "server — and can carry shared rooms too.",
            )
        }
        SectionCard(Modifier.clickable(onClick = onBringRecord)) {
            Text("My record is on another device or in the cloud",
                style = MaterialTheme.typography.bodyLarge)
            Hint(
                "Bring it here: install eumeter, confirm its folder, then point " +
                    "eusync at the Drive or server folder your record lives in — " +
                    "it flows down onto this phone and keeps flowing both ways.",
            )
        }
        SectionCard(Modifier.clickable(onClick = onOpenEumeter)) {
            Text("I'm brand new — eumeter isn't set up yet",
                style = MaterialTheme.typography.bodyLarge)
            Hint(
                "Start in eumeter: open it, pick its storage folder, record " +
                    "something. Then come back here and eusync takes it from there.",
            )
        }

        Spacer(Modifier.height(4.dp))
        // No join-only side door (Jim): rooms are always in a house, and
        // the house is eumeter — shared rooms arrive once it's connected.
        Text(
            "Joining a shared room? That comes right after — rooms live " +
                "inside your eumeter.",
            style = MaterialTheme.typography.labelSmall,
            color = EuColors.OnSurfaceMuted,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

@Composable
private fun HomeScreen(
    rooms: List<EusyncStore.Room>,
    busy: String?,
    error: String?,
    accountName: String?,
    folderConnected: Boolean,
    folderIsCloud: Boolean,
    showWelcome: Boolean,
    onConnectEumeter: () -> Unit,
    onOpenEumeter: () -> Unit,
    onStartMove: () -> Unit,
    existingRooms: () -> List<String>,
    /** Is this room ALSO kept in the personal record? Sharing revokes that,
     *  so the confirm step must say so. */
    isRoomPersonal: (String) -> Boolean,
    /** Every run this device has made, newest first — a success must never
     *  erase the failure before it. */
    syncLog: () -> List<EusyncStore.SyncEvent>,
    onSetupRecord: () -> Unit,
    onSyncRecord: () -> Unit,
    onStopCarryRecord: () -> Unit,
    onChangeCarrier: () -> Unit,
    onShareExisting: (name: String, yourName: String) -> Unit,
    defaultYourName: String,
    deviceNameValue: String,
    onSaveIdentity: (userName: String, deviceName: String) -> Unit,
    /** Remembers a name typed in a room flow as THE default, so every later
     *  room autofills it (Jim: set the general name once, it fills in). */
    onSaveDefaultName: (String) -> Unit,
    onOpenRoom: (String) -> Unit,
    onJoin: (InviteCodec.Payload, yourName: String) -> Unit,
    onError: (String) -> Unit,
    onHostWebDav: (name: String, url: String, user: String, secret: String, yourName: String) -> Unit,
    onSyncAll: () -> Unit,
    onChangeBaseFolder: () -> Unit,
    onSwitchAccount: () -> Unit,
    onConnCheck: () -> Unit,
) {
    var showJoin by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var showWebDavSetup by remember { mutableStateOf(false) }
    var davPrefillName by remember { mutableStateOf("") }
    var davYourName by remember { mutableStateOf("") }
    var showIdentity by remember { mutableStateOf(false) }
    var showSyncLog by remember { mutableStateOf(false) }
    var openEvent by remember { mutableStateOf<EusyncStore.SyncEvent?>(null) }
    var confirmStopCarry by remember { mutableStateOf(false) }

    val mainEntry = rooms.firstOrNull { it.kind == "main" }
    val roomEntries = rooms.filter { it.kind != "main" }

    if (showWelcome) {
        WelcomeScreen(
            onConnectEumeter = onConnectEumeter,
            onBringRecord = onSetupRecord,
            onOpenEumeter = onOpenEumeter,
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            // targetSdk 35 = enforced edge-to-edge: without the insets the
            // content sits UNDER the status bar (Jim: "very very tight at
            // the top"). Safe-drawing padding + a generous top margin.
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        // ── Header ──
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.ic_plane),
                contentDescription = null,
                modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text("eusync", style = MaterialTheme.typography.titleLarge,
                    color = EuColors.GoldBright)
                Text(
                    "all of eumeter's sync and backup",
                    style = MaterialTheme.typography.labelSmall,
                    color = EuColors.OnSurfaceMuted,
                )
            }
        }

        StatusLines(busy, error)

        if (accountName != null) Hint("Signed in: $accountName")

        // ── Your record: everything about it RIGHT HERE — no screen to
        // enter for one button, and NO sharing anywhere near it. The record
        // is the most personal thing in the system; only your own devices
        // ever see it.
        Text("Your record", style = MaterialTheme.typography.titleMedium,
            color = EuColors.GoldBright)
        when {
            mainEntry != null -> Unit  // the card below carries everything
            !folderConnected -> {
                Hint(
                    "Confirm eumeter's storage folder first — then this section " +
                        "can tell you whether your record is already taken care of.",
                )
                TextButton(onClick = onConnectEumeter) { Text("Confirm eumeter folder…") }
            }
            folderIsCloud -> {
                Hint(
                    "Your record still writes straight into your cloud folder — " +
                        "the old way. One guided minute moves it onto this phone; " +
                        "eusync then does the carrying. " +
                        "Nothing is deleted; other devices keep working.",
                )
                TextButton(onClick = onStartMove) { Text("Start the move…") }
            }
            else -> {
                Hint(
                    "eumeter's folder is on this phone — local and private. Set " +
                        "up carrying to have eusync sync it to Drive or your own " +
                        "server in the background.",
                )
                TextButton(onClick = onSetupRecord) { Text("Set up record sync…") }
            }
        }

        mainEntry?.let { room ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        room.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Chip(if (room.recipe == "webdav") "server" else "drive")
                }
                Button(onClick = onSyncRecord) { Text("Sync now") }
                if (room.lastSyncNote.isNotBlank()) Hint("Last sync: " + room.lastSyncNote)
                Hint(
                    "Private — carried only between your own devices, never " +
                        "shared. Every sync carries your latest saves up and " +
                        "other devices' changes back.",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onChangeCarrier) {
                        Text("Change who carries it…",
                            style = MaterialTheme.typography.labelSmall,
                            color = EuColors.OnSurfaceMuted)
                    }
                    TextButton(onClick = {
                        if (confirmStopCarry) {
                            confirmStopCarry = false
                            onStopCarryRecord()
                        } else {
                            confirmStopCarry = true
                        }
                    }) {
                        Text(
                            if (confirmStopCarry) {
                                "Tap again — stops syncing only; your record stays"
                            } else "Stop carrying…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        // ── Shared rooms: ONE compact section, quiet until used — most
        // users arrive for their record; rooms are the later, social layer.
        Text("Shared rooms", style = MaterialTheme.typography.titleMedium,
            color = EuColors.GoldBright)
        if (roomEntries.isEmpty()) {
            Hint(
                "Optional, whenever you want them: share one of your eumeter " +
                    "rooms with someone, or join theirs with an invite. Rooms " +
                    "always live inside eumeter — eusync just carries them.",
            )
        }
        if (roomEntries.any { it.mirrored }) {
            Button(onClick = onSyncAll, modifier = Modifier.fillMaxWidth()) {
                Text("Sync all rooms")
            }
        }
        roomEntries.forEach { room ->
            SectionCard(Modifier.clickable { onOpenRoom(room.key) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        room.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Chip(if (room.recipe == "webdav") "server" else "drive")
                    Spacer(Modifier.width(6.dp))
                    Chip(if (room.hosting) "hosting" else "joined", emphasized = true)
                }
                if (room.lastSyncNote.isNotBlank()) Hint(room.lastSyncNote)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { showShare = true },
                modifier = Modifier.weight(1f),
            ) { Text("Share a room") }
            Button(
                onClick = { showJoin = true },
                modifier = Modifier.weight(1f),
            ) { Text("Join a room") }
        }

        // ── Quiet maintenance (power users; invisible until needed) ──
        run {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { showSyncLog = true }) {
                    Text("Sync history", style = MaterialTheme.typography.labelSmall,
                        color = EuColors.OnSurfaceMuted)
                }
                TextButton(onClick = { showIdentity = true }) {
                    Text("Names & identity", style = MaterialTheme.typography.labelSmall,
                        color = EuColors.OnSurfaceMuted)
                }
                TextButton(onClick = onChangeBaseFolder) {
                    Text("Change eumeter folder", style = MaterialTheme.typography.labelSmall,
                        color = EuColors.OnSurfaceMuted)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onSwitchAccount) {
                    Text("Switch Google account", style = MaterialTheme.typography.labelSmall,
                        color = EuColors.OnSurfaceMuted)
                }
                TextButton(onClick = onConnCheck) {
                    Text("Connection check", style = MaterialTheme.typography.labelSmall,
                        color = EuColors.OnSurfaceMuted)
                }
            }
        }
    }

    if (showJoin) {
        JoinDialog(
            defaultYourName = defaultYourName,
            onDismiss = { showJoin = false },
            onJoin = { text, yourName, makeDefault ->
                showJoin = false
                if (defaultYourName.isBlank() && makeDefault && yourName.isNotBlank()) {
                    onSaveDefaultName(yourName)
                }
                val payload = InviteCodec.decode(text)
                if (payload == null) onError("That doesn't look like an invite.")
                else onJoin(payload, yourName)
            },
        )
    }

    // ── Share a room: the rooms are ALREADY THERE (Jim) — pick one, then
    // CONFIRM. Sharing is consequential (and irreversible for a room that
    // was in the personal record), so picking only selects; a second,
    // explicit step commits.
    if (showShare) {
        val candidates = remember {
            val shared = roomEntries.map { it.name.lowercase() }.toSet()
            existingRooms().filter { it.lowercase() !in shared }
        }
        var yourName by remember { mutableStateOf(defaultYourName) }
        var picked by remember { mutableStateOf<String?>(null) }
        var saveAsDefault by remember { mutableStateOf(true) }
        val recordOnDrive = mainEntry?.recipe == "gdrive"
        // Only read the room's record once a room is actually picked.
        val leavesPersonal = remember(picked) {
            picked?.let { isRoomPersonal(it) } ?: false
        }
        AlertDialog(
            onDismissRequest = { showShare = false },
            title = { Text(if (picked == null) "Share a room" else "Share “${picked}”?") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (picked == null) {
                        if (candidates.isEmpty()) {
                            Hint(
                                "No unshared rooms in your eumeter folder yet. Make the " +
                                    "room in eumeter first — it appears here by itself.",
                            )
                        } else {
                            Text("Which room?",
                                style = MaterialTheme.typography.labelSmall)
                            candidates.forEach { name ->
                                SectionCard(Modifier.clickable { picked = name }) {
                                    Text(name, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            Hint("Nothing is shared until you confirm on the next step.")
                        }
                        TextButton(onClick = {
                            showShare = false
                            davPrefillName = ""
                            davYourName = yourName.trim()
                            showWebDavSetup = true
                        }) {
                            Text("On a server instead (WebDAV — no accounts for joiners)",
                                style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        // THE SERIOUS CHOICE, said plainly and up front.
                        if (leavesPersonal) {
                            Text(
                                "“${picked}” is currently kept in your personal record " +
                                    "as well. Sharing TAKES IT OUT of your personal " +
                                    "data: from then on this room's content lives only " +
                                    "in the room, visible to everyone you share it with. " +
                                    "Nothing already recorded is deleted — but it stops " +
                                    "being part of your private record, and undoing it " +
                                    "later does not put it back automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        } else if (picked!!.contains('/')) {
                            // NESTED: containment is the model — the parent's
                            // members already reach this room through it, and
                            // this invite ADDS people who get only this room.
                            val parentPath = picked!!.substringBeforeLast('/')
                            val leaf = picked!!.substringAfterLast('/')
                            Hint(
                                "“$leaf” is inside “$parentPath”. Anyone already in " +
                                    "“$parentPath” can reach it already — that is what " +
                                    "being inside means. This invite ADDS people who " +
                                    "get “$leaf” and nothing above it: not " +
                                    "“$parentPath”, not your record.",
                            )
                            if (!recordOnDrive) {
                                Hint(
                                    "On your own server there is no member list to " +
                                        "check later — whoever holds this invite is in. " +
                                        "On Google Drive you can see and remove members " +
                                        "per room.",
                                )
                            }
                        } else {
                            Hint(
                                "This room's folder becomes reachable by whoever you " +
                                    "give the invite to. Your record and your other " +
                                    "rooms stay private — they are never part of it.",
                            )
                            Hint(
                                "Rooms inside this one come with it: anyone you invite " +
                                    "here reaches everything nested inside, the way a " +
                                    "shared folder works.",
                            )
                        }
                        OutlinedTextField(
                            value = yourName,
                            onValueChange = { yourName = it },
                            label = { Text("Your name in this room") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Hint(
                            if (defaultYourName.isBlank()) {
                                "Pseudonym here, full name there — each room keeps " +
                                    "its own name for you."
                            } else {
                                "Filled in from your default name — change it here to " +
                                    "go by something else in this room only."
                            },
                        )
                        // No default yet? Offer to make this one it, so every
                        // later room fills in by itself.
                        if (defaultYourName.isBlank() && yourName.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(checked = saveAsDefault,
                                    onCheckedChange = { saveAsDefault = it })
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Use “${yourName.trim()}” as my default name",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                        if (!recordOnDrive) {
                            Hint(
                                if (mainEntry == null) {
                                    "Tap-to-share needs your record carried on Drive — " +
                                        "or host the room on a server instead."
                                } else {
                                    "Your record lives on your own server, so a shared " +
                                        "room gets its OWN server folder and credentials — " +
                                        "the record's stay yours alone."
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                picked?.let { name ->
                    TextButton(onClick = {
                        showShare = false
                        if (defaultYourName.isBlank() && saveAsDefault &&
                            yourName.isNotBlank()
                        ) {
                            onSaveDefaultName(yourName)
                        }
                        if (recordOnDrive) {
                            onShareExisting(name, yourName.trim())
                        } else {
                            davPrefillName = name
                            davYourName = yourName.trim()
                            showWebDavSetup = true
                        }
                    }) {
                        Text(
                            if (leavesPersonal) "Share — take it out of personal"
                            else "Share this room",
                            color = if (leavesPersonal) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (picked != null) picked = null else showShare = false
                }) { Text(if (picked != null) "Back" else "Cancel") }
            },
        )
    }
    if (showWebDavSetup) {
        WebDavSetupDialog(
            existingRooms = existingRooms(),
            initialName = davPrefillName,
            onDismiss = { showWebDavSetup = false },
            onConfirm = { name, url, user, secret ->
                showWebDavSetup = false
                onHostWebDav(name, url, user, secret, davYourName)
            },
        )
    }
    // EVERY run, not just the last: a success must never erase the failure
    // before it, and the user has to be able to catch up on what happened.
    if (showSyncLog) {
        AlertDialog(
            onDismissRequest = { showSyncLog = false },
            title = { Text("Sync history") },
            text = {
                val events = syncLog()
                if (events.isEmpty()) {
                    Hint("Nothing carried yet.")
                } else {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        events.forEach { e ->
                            // Tap for the whole story: the summary line is
                            // truncated by design, and a failure's real
                            // message is exactly what a user needs to read.
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { openEvent = e }
                                    .padding(vertical = 2.dp),
                            ) {
                                Text(
                                    java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
                                        .format(java.util.Date(e.at)) + " · " + e.room,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EuColors.OnSurfaceMuted,
                                )
                                Text(
                                    e.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (e.ok) EuColors.OnSurfaceWarm
                                    else MaterialTheme.colorScheme.error,
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSyncLog = false }) { Text("Close") }
            },
        )
    }

    openEvent?.let { e ->
        AlertDialog(
            onDismissRequest = { openEvent = null },
            title = { Text(if (e.ok) "What this carry did" else "Didn't carry") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Hint(
                        java.text.SimpleDateFormat(
                            "EEEE d MMMM, HH:mm:ss", java.util.Locale.getDefault(),
                        ).format(java.util.Date(e.at)) + " · " + e.room +
                            (if (e.tookMs > 0) " · took ${"%.1f".format(e.tookMs / 1000.0)}s" else ""),
                    )
                    if (!e.ok) {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(
                                e.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Hint(
                            "eusync keeps trying on its own schedule — nothing " +
                                "recorded is lost while a carry is owed.",
                        )
                    }
                    // THE POINT OF OPENING AN ENTRY: which files, not the
                    // same count again. Sections appear only when they have
                    // something in them.
                    @Composable
                    fun files(label: String, paths: List<String>, tint: androidx.compose.ui.graphics.Color) {
                        if (paths.isEmpty()) return
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "$label (${paths.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = tint,
                            )
                            paths.take(60).forEach { p ->
                                Text(
                                    p,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EuColors.OnSurfaceWarm,
                                )
                            }
                            if (paths.size > 60) {
                                Hint("+ ${paths.size - 60} more")
                            }
                        }
                    }
                    files("Brought down to this device", e.pulled, EuColors.GoldBright)
                    files("Sent up from this device", e.pushed, EuColors.GoldBright)
                    files("Removed (already gone on the other side)", e.deleted, EuColors.OnSurfaceMuted)
                    files("Both versions kept", e.conflicts, EuColors.AmberGlow)
                    if (e.ok && e.pulled.isEmpty() && e.pushed.isEmpty() &&
                        e.deleted.isEmpty() && e.conflicts.isEmpty()
                    ) {
                        Hint("Nothing needed moving — both sides already matched.")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { openEvent = null }) { Text("Close") }
            },
        )
    }

    if (showIdentity) {
        var userDraft by remember { mutableStateOf(defaultYourName) }
        var deviceDraft by remember { mutableStateOf(deviceNameValue) }
        AlertDialog(
            onDismissRequest = { showIdentity = false },
            title = { Text("Names & identity") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Hint(
                        "Names live here in eusync — eumeter itself stays " +
                            "nameless. The default name is what rooms suggest; " +
                            "every room can override it with its own.",
                    )
                    OutlinedTextField(
                        value = userDraft,
                        onValueChange = { userDraft = it },
                        label = { Text("Your name (default for rooms)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = deviceDraft,
                        onValueChange = { deviceDraft = it },
                        label = { Text("Device name (shown on your other devices)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveIdentity(userDraft, deviceDraft)
                    showIdentity = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showIdentity = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun StatusLines(busy: String?, error: String?) {
    busy?.let {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
    }
    error?.let {
        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}


// ── Room screen ──────────────────────────────────────────────────────────

@Composable
private fun RoomScreen(
    room: EusyncStore.Room,
    busy: String?,
    error: String?,
    initialShowInvite: Boolean,
    /** Files kept in BOTH versions because two devices changed them at
     *  once. Shown by name — a count alone hides what happened. */
    conflictPaths: List<String>,
    onClearConflicts: () -> Unit,
    defaultYourName: String,
    onSetYourName: (String) -> Unit,
    onBack: () -> Unit,
    onSync: () -> Unit,
    onRemove: () -> Unit,
    onShowDoor: () -> Unit,
    onLeaveRoom: () -> Unit,
    onStopSharing: () -> Unit,
    onEditConnection: (name: String, url: String, user: String, secret: String) -> Unit,
    runJob: (String, () -> Unit, suspend () -> Unit) -> Unit,
    driveClient: () -> DriveClient?,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var confirmRemove by remember(room.key) { mutableStateOf(false) }
    var showInvite by remember(room.key) { mutableStateOf(initialShowInvite) }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("← Back") }
            Spacer(Modifier.weight(1f))
            Chip(if (room.recipe == "webdav") "server" else "drive")
            Spacer(Modifier.width(6.dp))
            Chip(
                when {
                    room.kind == "main" -> "your record"
                    room.hosting -> "hosting"
                    else -> "joined"
                },
                emphasized = true,
            )
        }
        Text(room.name, style = MaterialTheme.typography.headlineSmall,
            color = EuColors.GoldBright)
        if (room.kind != "main") {
            // Who holds the data — no digging required.
            Hint(
                when {
                    room.recipe == "gdrive" && room.hosting ->
                        "Lives in YOUR Google Drive — you own the data; members " +
                            "reach only this room's folder, nothing else."
                    room.recipe == "gdrive" ->
                        "Lives in the host's Google Drive — they hold the room's " +
                            "files; your own copy stays inside your eumeter."
                    room.hosting ->
                        "Lives on the server you set up — whoever runs that server " +
                            "holds the room's files."
                    else ->
                        "Lives on the host's server — whoever runs it holds the " +
                            "room's files; your own copy stays inside your eumeter."
                },
            )
        }
        StatusLines(busy, error)

        // ── Carrying ──────────────────────────────────────────────────────
        SectionCard {
            if (room.mirrored) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onSync) { Text("Sync now") }
                    TextButton(onClick = {
                        context.packageManager
                            .getLaunchIntentForPackage("com.eumeter.app")
                            ?.let { context.startActivity(it) }
                    }) { Text("Open eumeter") }
                }
                if (room.lastSyncNote.isNotBlank()) Hint("Last sync: ${room.lastSyncNote}")
                Hint(
                    if (room.kind == "main") {
                        "This is your whole eumeter record: every sync carries " +
                            "your latest saves up and other devices' changes back."
                    } else {
                        "The room lives inside your eumeter folder \u2014 it shows up in " +
                            "eumeter by itself after its next sync."
                    },
                )
                if (room.kind != "main") {
                    TextButton(onClick = onShowDoor) { Text("Show door on home") }
                    Hint("Removed the door by accident? That button brings it back.")
                }
            } else {
                Text("Shared in place", style = MaterialTheme.typography.bodyMedium)
                Hint(
                    "This is the same Drive folder your eumeter backup already writes — " +
                        "nothing is copied and nothing else syncs; eusync only " +
                        "manages who can reach it.",
                )
            }
        }

        // ── Both versions kept ────────────────────────────────────────────
        // Two devices changed the same file, so the mirror kept both rather
        // than picking one. Nothing is wrong — but the user has to be able
        // to SEE which files, or "2 conflict copies kept" is just a number
        // that quietly changed their folder.
        if (conflictPaths.isNotEmpty()) {
            SectionCard {
                Text("Both versions kept", style = MaterialTheme.typography.titleMedium)
                Hint(
                    "These files changed on two devices at once, so the other " +
                        "device's version was saved alongside yours. Open them in " +
                        "eumeter (or any file browser) and keep what you want.",
                )
                conflictPaths.forEach { p ->
                    Text(
                        p,
                        style = MaterialTheme.typography.bodySmall,
                        color = EuColors.OnSurfaceWarm,
                    )
                }
                TextButton(onClick = onClearConflicts) {
                    Text(
                        "Done with these",
                        style = MaterialTheme.typography.labelSmall,
                        color = EuColors.OnSurfaceMuted,
                    )
                }
            }
        }

        // ── You in this room: pseudonym here, full name there ─────────────
        if (room.kind != "main") {
            SectionCard {
                Text("You in this room", style = MaterialTheme.typography.titleMedium)
                var nameDraft by remember(room.key) {
                    mutableStateOf(room.displayName.ifBlank { defaultYourName })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = nameDraft,
                        onValueChange = { nameDraft = it },
                        label = { Text("Your name here") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onSetYourName(nameDraft) }) { Text("Save") }
                }
                Hint(
                    "Stamped on what you record in THIS room only — every room " +
                        "keeps its own name for you.",
                )
            }
        }

        // ── Access (Drive hosting only — Drive holds the permissions).
        // NEVER for the record: it has no members, no invites, no access
        // story at all — it is the most personal thing in the system.
        if (room.kind != "main" && room.hosting && room.recipe == "gdrive") {
            DriveAccessCard(room, runJob, driveClient)
        }
        if (room.recipe == "webdav") {
            var showEdit by remember(room.key) { mutableStateOf(false) }
            SectionCard {
                Text(if (room.kind == "main") "Connection" else "Access",
                    style = MaterialTheme.typography.titleMedium)
                if (room.kind != "main") Hint(
                    "Who can reach this room is decided at the server (share expiry, " +
                        "tokens, passwords) — the invite below carries the room's " +
                        "credentials, so share it like a key, not like a link.",
                )
                Hint("Server: " + room.endpoint.optString("url"))
                TextButton(onClick = { showEdit = true }) { Text("Edit connection\u2026") }
            }
            if (showEdit) {
                WebDavSetupDialog(
                    title = "Edit connection",
                    confirmLabel = "Save",
                    initialName = room.name,
                    askName = room.kind != "main",
                    initialUrl = room.endpoint.optString("url"),
                    initialUser = room.endpoint.optString("user"),
                    initialSecret = room.endpoint.optString("secret"),
                    onDismiss = { showEdit = false },
                    onConfirm = { n, u, us, sec ->
                        showEdit = false
                        onEditConnection(n, u, us, sec)
                    },
                )
            }
        }

        // ── Invite ────────────────────────────────────────────────────────
        if (room.kind != "main" && (room.hosting || room.recipe == "webdav")) {
            SectionCard {
                TextButton(onClick = { showInvite = !showInvite }) {
                    Text(if (showInvite) "Hide invite" else "Show invite (code + QR)")
                }
                if (showInvite) {
                    val code = when (room.recipe) {
                        "webdav" -> InviteCodec.encodeWebDav(
                            room.name, room.endpoint.optString("url"),
                            room.endpoint.optString("user"), room.endpoint.optString("secret"),
                        )
                        else -> InviteCodec.encodeDrive(room.name, room.endpoint.optString("folderId"))
                    }
                    val qr = remember(code) { Invite.qrBitmap(code, 640) }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Image(qr.asImageBitmap(), contentDescription = "Invite QR",
                            modifier = Modifier.size(220.dp))
                    }
                    TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }) {
                        Text("Copy invite code")
                    }
                    // The code does NOT expire on its own — saying so
                    // plainly beats implying a rotation that doesn't exist.
                    // What actually gates a Drive room is the invite window
                    // above; for WebDAV it's the server's credentials.
                    Hint(
                        if (room.recipe == "gdrive") {
                            "This code doesn't expire, but it opens nothing by itself: " +
                                "it only names the room. People get in while the " +
                                "invite window (in Access, above) is OPEN, or if you " +
                                "invited them by email. Close the window once everyone " +
                                "is in — members already in keep their access."
                        } else {
                            "This code doesn't expire and it CARRIES access to the " +
                                "room — treat it like a key, not a link. Send it " +
                                "privately, and change the password/token on your " +
                                "server to revoke every code you've handed out."
                        },
                    )
                }
            }
        }

        // STOP SHARING — the way back from an accidental share (and the
        // answer to "I can only leave the room"). Yours to un-share only if
        // you host it; joining someone else's room is left, not un-shared.
        var confirmStopShare by remember(room.key) { mutableStateOf(false) }
        if (room.kind != "main" && room.hosting) {
            TextButton(onClick = {
                if (confirmStopShare) onStopSharing() else confirmStopShare = true
            }) {
                Text(
                    if (confirmStopShare) {
                        "Tap again — stops sharing. The room becomes private to you " +
                            "again and everything you recorded stays. People already " +
                            "given the invite keep whatever copy they synced, so " +
                            "close the invite window above too if it's open."
                    } else "Stop sharing this room…",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        var confirmLeave by remember(room.key) { mutableStateOf(false) }
        if (room.kind != "main") {
        TextButton(onClick = { if (confirmLeave) onLeaveRoom() else confirmLeave = true }) {
            Text(
                if (confirmLeave) {
                    "Tap again — leaves the room in eumeter too. What you recorded " +
                        "stays yours; the room lives on for the others."
                } else "Leave room…",
                color = MaterialTheme.colorScheme.error,
            )
        }
        }
        TextButton(onClick = { if (confirmRemove) onRemove() else confirmRemove = true }) {
            Text(
                when {
                    confirmRemove && room.kind == "main" ->
                        "Tap again — stops the syncing only. Your record stays " +
                            "on this phone untouched; set carrying up again anytime."
                    confirmRemove ->
                        "Tap again — stops carrying only; the room stays in eumeter" +
                            if (room.mirrored) " (its folder stays too)" else ""
                    room.kind == "main" -> "Stop carrying my record"
                    else -> "Stop carrying (keep room)"
                },
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun DriveAccessCard(
    room: EusyncStore.Room,
    runJob: (String, () -> Unit, suspend () -> Unit) -> Unit,
    driveClient: () -> DriveClient?,
) {
    var grants by remember(room.key) { mutableStateOf<List<DriveRest.Grant>?>(null) }
    var inviteEmail by remember(room.key) { mutableStateOf("") }
    val folderId = room.endpoint.optString("folderId")

    fun withDrive(label: String, block: suspend (DriveClient) -> Unit) {
        val client = driveClient() ?: return
        runJob(label, {}) { block(client) }
    }

    SectionCard {
        Text("Access", style = MaterialTheme.typography.titleMedium)
        if (grants == null) {
            TextButton(onClick = {
                withDrive("Reading access…") { grants = it.listGrants(folderId) }
            }) { Text("Show members & invite window") }
        } else {
            val linkOn = grants!!.any { it.type == "anyone" }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Invite window", style = MaterialTheme.typography.bodyMedium)
                    Hint(
                        if (linkOn) "OPEN — anyone with the invite can join. Close it once " +
                            "everyone is in; members keep access."
                        else "Closed — only listed members can reach the room.",
                    )
                }
                Switch(
                    checked = linkOn,
                    onCheckedChange = { on ->
                        withDrive(if (on) "Opening invite window…" else "Closing invite window…") {
                            it.setLinkAccess(folderId, on)
                            grants = it.listGrants(folderId)
                        }
                    },
                )
            }
            grants!!.filter { it.type == "user" }.forEach { g ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${g.email ?: g.id} · ${g.role}",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (g.role != "owner") {
                        TextButton(onClick = {
                            withDrive("Revoking…") {
                                it.revoke(folderId, g.id)
                                grants = it.listGrants(folderId)
                            }
                        }) { Text("Evict", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = inviteEmail,
                    onValueChange = { inviteEmail = it },
                    label = { Text("Invite by email") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    val email = inviteEmail.trim()
                    if (email.isNotEmpty()) {
                        withDrive("Inviting $email…") {
                            it.grantWriter(folderId, email)
                            grants = it.listGrants(folderId)
                        }
                        inviteEmail = ""
                    }
                }) { Text("Invite") }
            }
        }
    }
}

// ── Dialogs ──────────────────────────────────────────────────────────────

@Composable
private fun JoinDialog(
    defaultYourName: String,
    onDismiss: () -> Unit,
    onJoin: (invite: String, yourName: String, makeDefault: Boolean) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var yourName by remember { mutableStateOf(defaultYourName) }
    var saveAsDefault by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join a shared room") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Paste the invite the host sent you — a eusync code, a Drive " +
                        "folder link, or a server URL all work.",
                    style = MaterialTheme.typography.bodySmall,
                )
                // SCAN — the other half of the QR the host is showing.
                // Google's scanner activity does the camera work, so eusync
                // itself never asks for the camera permission.
                val ctx = LocalContext.current
                var scanError by remember { mutableStateOf<String?>(null) }
                Button(
                    onClick = {
                        scanError = null
                        runCatching {
                            com.google.mlkit.vision.codescanner.GmsBarcodeScanning
                                .getClient(
                                    ctx,
                                    com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
                                        .Builder()
                                        .setBarcodeFormats(
                                            com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE,
                                        )
                                        .enableAutoZoom()
                                        .build(),
                                )
                                .startScan()
                                .addOnSuccessListener { code ->
                                    code.rawValue?.takeIf { it.isNotBlank() }?.let { text = it }
                                }
                                .addOnFailureListener {
                                    scanError = "Couldn't open the scanner — " +
                                        "paste the invite code instead."
                                }
                        }.onFailure {
                            scanError = "Couldn't open the scanner — " +
                                "paste the invite code instead."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Scan the host's QR") }
                scanError?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text("or paste it:", style = MaterialTheme.typography.labelSmall,
                    color = EuColors.OnSurfaceMuted)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Invite") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = yourName,
                    onValueChange = { yourName = it },
                    label = { Text("Your name in this room") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Hint(
                    if (defaultYourName.isBlank()) {
                        "Pseudonym here, full name there — this room keeps its own " +
                            "name for you. Change it any time inside the room."
                    } else {
                        "Filled in from your default name — change it here to go by " +
                            "something else in this room only."
                    },
                )
                if (defaultYourName.isBlank() && yourName.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = saveAsDefault,
                            onCheckedChange = { saveAsDefault = it })
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Use “${yourName.trim()}” as my default name",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onJoin(text, yourName.trim(), saveAsDefault)
            }) { Text("Join") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun WebDavSetupDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String, user: String, secret: String) -> Unit,
    title: String = "Room on a server",
    confirmLabel: String = "Set up",
    initialName: String = "",
    initialUrl: String = "",
    initialUser: String = "",
    initialSecret: String = "",
    existingRooms: List<String> = emptyList(),
    askName: Boolean = true,
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    var user by remember { mutableStateOf(initialUser) }
    var secret by remember { mutableStateOf(initialSecret) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Any WebDAV folder works (Nextcloud, most storage providers). " +
                        "The folder is created if it doesn't exist.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (!askName) {
                    // Record setup: three fields only — server, user, password.
                } else if (existingRooms.isNotEmpty()) {
                    Text("Which of your rooms?",
                        style = MaterialTheme.typography.labelSmall)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(
                            androidx.compose.foundation.rememberScrollState(),
                        ),
                    ) {
                        existingRooms.forEach { rn ->
                            androidx.compose.material3.FilterChip(
                                selected = name == rn,
                                onClick = { name = rn },
                                label = { Text(rn) },
                            )
                        }
                    }
                } else {
                    OutlinedTextField(value = name, onValueChange = { name = it },
                        label = { Text("Room name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(value = url, onValueChange = { url = it },
                    label = { Text("Folder URL (https://…/rooms/my-room)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = user, onValueChange = { user = it },
                    label = { Text("Username (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = secret, onValueChange = { secret = it },
                    label = { Text("Password / token (optional)") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (url.isNotBlank()) onConfirm(name.trim(), url.trim(), user.trim(), secret.trim()) },
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
