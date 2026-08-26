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
        val rooms = roomsDir()
        val dirName = sanitizeDirName(name)
        return rooms.findFile(dirName)?.takeIf { it.isDirectory }
            ?: rooms.createDirectory(dirName)
            ?: throw IllegalStateException("Cannot create mirror folder.")
    }

    /** Names of the rooms eumeter already has here — the host flow picks
     *  from these instead of asking users to type a matching name. */
    fun existingRoomNames(): List<String> = runCatching {
        roomsDir().listFiles().filter { it.isDirectory }.mapNotNull { it.name }.sorted()
    }.getOrDefault(emptyList())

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

    fun joinRoomNow(payload: InviteCodec.Payload) {
        runJob("Joining…", retry = { joinRoomNow(payload) }) {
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
                    )
                }
            }
            store.putRoom(room)
            val result = RoomSync(context, endpointFor(room), store).sync(room)
            store.putRoom(
                room.copy(lastSyncAt = System.currentTimeMillis(), lastSyncNote = result.note()),
            )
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
     *  the drive.file scope working as intended. Find ours or create it. */
    fun setupDriveRecord() {
        ensureSignedIn {
            runJob("Setting up your Drive folder…", retry = { setupDriveRecord() }) {
                if (rooms.any { it.kind == "main" }) return@runJob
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

    fun joinRoom(payload: InviteCodec.Payload) {
        // Everything needed is gathered on the spot: the one-time folder
        // grant, and Google only if the room actually lives on Drive.
        ensureFolder {
            if (payload.recipe != "webdav" && account == null) {
                ensureSignedIn { joinRoomNow(payload) }
            } else {
                joinRoomNow(payload)
            }
        }
    }

    // ── Screens ───────────────────────────────────────────────────────────

    val openRoom = rooms.firstOrNull { it.key == openRoomKey }
    if (openRoom != null) {
        BackHandler { openRoomKey = null }
        RoomScreen(
            room = openRoom,
            busy = busy ?: bgOp.takeIf { it.isNotBlank() }?.let { "background sync — $it" },
            error = error,
            onBack = { openRoomKey = null },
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
            onNeedSignIn = { then -> ensureSignedIn(then) },
            onNeedFolder = { then -> ensureFolder(then) },
            existingRooms = { existingRoomNames() },
            onSetupRecord = { startRecordSetup() },
            onOpenRoom = { openRoomKey = it },
            onJoin = { joinRoom(it) },
            onError = { error = it },
            onHostDrive = { folder ->
                store.putRoom(
                    EusyncStore.Room(
                        key = folder.id,
                        name = folder.name,
                        recipe = "gdrive",
                        endpoint = JSONObject().put("folderId", folder.id),
                        localDirUri = "",
                        hosting = true,
                        lastSyncNote = "shared in place — eumeter's backup keeps it fresh",
                    ),
                )
                refresh()
            },
            onSyncAll = { syncAll() },
            onChangeBaseFolder = { launchFolderPicker() },
            onConnCheck = { runConnCheck() },
            onSwitchAccount = { switchAccount() },
            onHostWebDav = { name, url, user, secret ->
                ensureFolder {
                runJob("Setting up ${name.ifBlank { "room" }}…") {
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
                    )
                    store.putRoom(room)
                }
                }
            },
            runJob = ::runJob,
            driveClient = { account?.let { DriveClient(context, it) } },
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
            onDismissRequest = { showRecordDest = false },
            title = { Text("Where does your record sync?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Already carrying on another device? Pick the same place " +
                            "(its eusync \u201CYour record\u201D card names it) and your " +
                            "record meets itself here. First device? Either works.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = {
                            showRecordDest = false
                            setupDriveRecord()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Google Drive") }
                    Hint(
                        "eusync keeps one \u201Ceumeter\u201D folder it creates itself — " +
                            "it can never see or touch anything else in your Drive.",
                    )
                    Button(
                        onClick = { showRecordDest = false; showRecordDav = true },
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
    onNeedSignIn: (then: () -> Unit) -> Unit,
    onNeedFolder: (then: () -> Unit) -> Unit,
    existingRooms: () -> List<String>,
    onSetupRecord: () -> Unit,
    onOpenRoom: (String) -> Unit,
    onJoin: (InviteCodec.Payload) -> Unit,
    onError: (String) -> Unit,
    onHostDrive: (DriveRest.RemoteFile) -> Unit,
    onHostWebDav: (name: String, url: String, user: String, secret: String) -> Unit,
    onSyncAll: () -> Unit,
    onChangeBaseFolder: () -> Unit,
    onSwitchAccount: () -> Unit,
    onConnCheck: () -> Unit,
    runJob: (String, () -> Unit, suspend () -> Unit) -> Unit,
    driveClient: () -> DriveClient?,
) {
    var showJoin by remember { mutableStateOf(false) }
    var showShareChooser by remember { mutableStateOf(false) }
    var showDriveBrowser by remember { mutableStateOf(false) }
    var showWebDavSetup by remember { mutableStateOf(false) }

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
        // ── Header ────────────────────────────────────────────────────────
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

        Text(
            "eusync does all of eumeter's carrying — backup, sync between your " +
                "devices, and shared rooms with other people. eumeter itself " +
                "never touches the internet; eusync is the only thing that does.",
            style = MaterialTheme.typography.bodySmall,
            color = EuColors.OnSurfaceMuted,
        )

        StatusLines(busy, error)

        if (accountName != null) Hint("Signed in: $accountName")

        // ── Your record ─────────────────────────────────────────────────
        val mainEntry = rooms.firstOrNull { it.kind == "main" }
        val roomEntries = rooms.filter { it.kind != "main" }
        Text("Your record", style = MaterialTheme.typography.titleMedium,
            color = EuColors.GoldBright)
        when {
            mainEntry != null -> Unit  // shown as a card below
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
            SectionCard(Modifier.clickable { onOpenRoom(room.key) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        room.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Chip(if (room.recipe == "webdav") "server" else "drive")
                }
                if (room.lastSyncNote.isNotBlank()) Hint(room.lastSyncNote)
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
                onClick = { showShareChooser = true },
                modifier = Modifier.weight(1f),
            ) { Text("Share a room") }
            Button(
                onClick = { showJoin = true },
                modifier = Modifier.weight(1f),
            ) { Text("Join a room") }
        }

        // ── Quiet maintenance (power users; invisible until needed) ───────
        run {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onChangeBaseFolder) {
                    Text("Change eumeter folder", style = MaterialTheme.typography.labelSmall,
                        color = EuColors.OnSurfaceMuted)
                }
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
            onDismiss = { showJoin = false },
            onJoin = { text ->
                showJoin = false
                val payload = InviteCodec.decode(text)
                if (payload == null) onError("That doesn't look like an invite.")
                else onJoin(payload)
            },
        )
    }
    if (showShareChooser) {
        AlertDialog(
            onDismissRequest = { showShareChooser = false },
            title = { Text("Where does the room live?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        showShareChooser = false
                        onNeedSignIn { showDriveBrowser = true }
                    }) { Text("On my Google Drive (share in place)") }
                    Hint(
                        "Your eumeter backup already writes the room's folder to Drive — " +
                            "eusync only manages who can reach it.",
                    )
                    TextButton(onClick = {
                        showShareChooser = false
                        onNeedFolder { showWebDavSetup = true }
                    }) { Text("On a server (WebDAV — no accounts for joiners)") }
                    Hint(
                        "For studies and self-hosters: joiners need nothing but the invite.",
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showShareChooser = false }) { Text("Cancel") }
            },
        )
    }
    if (showDriveBrowser) {
        DriveFolderBrowser(
            runJob = runJob,
            driveClient = driveClient,
            onDismiss = { showDriveBrowser = false },
            onSelect = { showDriveBrowser = false; onHostDrive(it) },
        )
    }
    if (showWebDavSetup) {
        WebDavSetupDialog(
            existingRooms = existingRooms(),
            onDismiss = { showWebDavSetup = false },
            onConfirm = { name, url, user, secret ->
                showWebDavSetup = false
                onHostWebDav(name, url, user, secret)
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
    onBack: () -> Unit,
    onSync: () -> Unit,
    onRemove: () -> Unit,
    onShowDoor: () -> Unit,
    onLeaveRoom: () -> Unit,
    onEditConnection: (name: String, url: String, user: String, secret: String) -> Unit,
    runJob: (String, () -> Unit, suspend () -> Unit) -> Unit,
    driveClient: () -> DriveClient?,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var confirmRemove by remember(room.key) { mutableStateOf(false) }
    var showInvite by remember(room.key) { mutableStateOf(false) }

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

        // ── Access (Drive hosting only — Drive holds the permissions) ─────
        if (room.hosting && room.recipe == "gdrive") {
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
                    Hint(
                        if (room.recipe == "gdrive") {
                            "The code only names the room — it opens nothing unless the " +
                                "invite window is open or the person was invited by email."
                        } else {
                            "This code CARRIES access to the room. Send it privately; " +
                                "rotate credentials on the server to revoke it."
                        },
                    )
                }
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
private fun JoinDialog(onDismiss: () -> Unit, onJoin: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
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
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Invite") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onJoin(text) }) { Text("Join") } },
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

/** Minimal Drive folder browser: root → navigate folders → select one. */
@Composable
private fun DriveFolderBrowser(
    runJob: (String, () -> Unit, suspend () -> Unit) -> Unit,
    driveClient: () -> DriveClient?,
    onDismiss: () -> Unit,
    onSelect: (DriveRest.RemoteFile) -> Unit,
) {
    var stack by remember { mutableStateOf(listOf("root" to "My Drive")) }
    var entries by remember { mutableStateOf<List<DriveRest.RemoteFile>?>(null) }

    LaunchedEffect(stack) {
        val client = driveClient() ?: return@LaunchedEffect
        val (id, _) = stack.last()
        entries = null
        runJob("Listing folders…", {}) {
            entries = client.listChildren(id).filter { it.isFolder }
                .sortedBy { it.name.lowercase() }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stack.last().second) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "Navigate to the room's folder (usually eumeter → rooms → the room) " +
                        "and tap Select here.",
                    style = MaterialTheme.typography.labelSmall,
                )
                if (stack.size > 1) {
                    TextButton(onClick = { stack = stack.dropLast(1) }) { Text("← Back") }
                }
                when (val list = entries) {
                    null -> CircularProgressIndicator(Modifier.size(20.dp))
                    else -> list.forEach { f ->
                        TextButton(onClick = { stack = stack + (f.id to f.name) }) {
                            Text(f.name)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val (id, name) = stack.last()
                    if (stack.size > 1) onSelect(DriveRest.RemoteFile(id, name, true, null))
                },
            ) { Text("Select this folder") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
