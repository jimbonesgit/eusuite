package com.eumeter.eusync

import android.accounts.Account
import com.eumeter.look.EuGearMenu
import com.eumeter.look.EuLabel
import com.eumeter.look.EuNavRow
import com.eumeter.look.EuSection
import com.eumeter.look.EuSwitchRow
import com.eumeter.look.EuTopBar
import com.eumeter.look.EuSetting
import com.eumeter.look.EuSettingAnchor
import com.eumeter.look.EuSettingsGroup
import com.eumeter.look.EuSettingsPages
import com.eumeter.look.EuSettingsState
import com.eumeter.look.rememberEuSettingsState
import com.eumeter.look.euBarBleed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import com.eumeter.eusync.core.ConflictSet
import com.eumeter.eusync.core.WriterNames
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

    // LOOKING, NOT DOING — see Looking. Up: eumeter's asks hold, timers
    // step aside. Down: whatever was holding goes ahead.
    override fun onStart() {
        super.onStart()
        Looking.shown = true
    }

    override fun onStop() {
        Looking.shown = false
        super.onStop()
    }

    /**
     * ONE BACK = ONE STEP (2026-11-18, the fix eufiles found first). Android
     * hands Back to the window as a key; Compose reads an unconsumed Back key
     * as "move focus out" (Key.Back -> FocusDirection.Exit), so while anything
     * on screen held keyboard focus (a text field after its keyboard closed, a
     * focusable list) the first Back only dropped that focus. Back goes
     * straight to the back handlers here. A showing soft keyboard still takes
     * Back first: the IME sees the key before the window does.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(com.eumeter.eusync.nearby.NearbyLink.EXTRA_OPEN_SCREEN, false)) com.eumeter.eusync.nearby.NearbyLink.screenOpen.value = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = EusyncStore.get(this)
        // Nearby (the link with the computer): a notification may have asked for its screen; opening eusync tries the link
        if (intent?.getBooleanExtra(com.eumeter.eusync.nearby.NearbyLink.EXTRA_OPEN_SCREEN, false) == true) com.eumeter.eusync.nearby.NearbyLink.screenOpen.value = true
        runCatching {
            if (com.eumeter.eusync.nearby.NearbyLink.home(this).on) {
                com.eumeter.eusync.nearby.NearbyService.start(this)
                com.eumeter.eusync.nearby.NearbyLink.poke(this, force = true)
            }
        }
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
        intent?.getStringExtra("eusync_share_room_name")?.let { store.pendingShareName = it }
        takeInviteLink(intent, store)
        EusyncWorker.schedule(this)
        // OPENING THE APP TRIGGERS NOTHING. It used to enqueue a full pass
        // ("opening is its own trigger"), and that one line is what made
        // eusync unusable to open: the walk was already queued before the
        // screen drew, so Quick sync — and Full check, and simply LOOKING
        // at the history — all queued behind a reconciliation nobody asked
        // for. Backing out and reopening enqueued another (KEEP only
        // dedupes against one still in flight), which is the "it started a
        // background check again the instant it finished" (Jim).
        //
        // Nothing is lost by not syncing here. The 15-minute quick pass
        // carries every real change on its own, the night-gated backstop
        // (WalkSchedule) reconciles, and the two buttons on this screen do
        // exactly what they say the moment they are pressed. Opening an app
        // to SEE something must never cost minutes of work the person did
        // not ask for.

        // THE ONE THING EUSYNC NEEDS A PERMISSION FOR: being able to say
        // "syncing has stopped and needs you". This app is supposed to be
        // invisible, which means the rare moment it CANNOT carry on alone is
        // the moment it must be able to reach the user — and without this
        // grant that message goes nowhere. Asked here, on an open app, once;
        // declining costs only the message, never the syncing.
        //
        // Before the revive bail-out below, so a fresh install that happens
        // to be opened by a revive still gets asked exactly once.
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                runCatching {
                    requestPermissions(
                        arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 4711,
                    )
                }
            }
        }

        // OPENED ONLY TO BE REVIVED. eumeter noticed the record had gone
        // days written-but-not-carried — the signature of a force-stop,
        // which blocks the broadcasts that would otherwise have healed
        // things — and launched this app, because launching is the only
        // thing that clears a stopped app's flag.
        //
        // The scheduling above has already done the entire job: the schedule
        // is re-asserted (the timers carry; nothing is queued by opening,
        // see above). Nobody asked to LOOK at
        // eusync, so it does not stay — it hands the screen straight back to
        // where the user actually was. finish() rather than a launch intent,
        // so eumeter is simply revealed underneath rather than restarted: no
        // flicker, no lost place, no second copy on the back stack.
        //
        // Bailing out before setContent means this path never draws a frame.
        if (intent?.getBooleanExtra("eusync_revive", false) == true) {
            finish()
            return
        }

        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            EusyncTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    // the family's own status bar while the clock is hidden (eu-look/android EuClockBar)
                    com.eumeter.look.EuClockBar(window) { EusyncApp(store) }
                }
            }
        }
    }
}

/** A tapped invite link (eumeter://join#CODE, or the join page's URL with
 *  the code in its fragment) → the join step, prefilled. The code can be
 *  in the fragment or a `code` query parameter; whatever is found goes
 *  through [InviteCodec.decode], which finds the token wherever it sits. */
internal fun takeInviteLink(intent: Intent?, store: EusyncStore) {
    val data = intent?.data ?: return
    if (intent.action != Intent.ACTION_VIEW) return
    val raw = data.fragment?.takeIf { it.isNotBlank() }
        ?: runCatching { data.getQueryParameter("code") }.getOrNull()
        ?: data.toString()
    val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    if (InviteCodec.decode(decoded) != null) store.pendingInviteCode = decoded
}

/** The exception chain, verbatim — diagnosis needs the real failure, not a
 *  paraphrase. */
internal fun errorChain(e: Throwable): String {
    val parts = mutableListOf<String>()
    var cur: Throwable? = e
    while (cur != null && parts.size < 4) {
        // A message WRITTEN FOR A PERSON needs no class in front of it.
        // "IllegalStateException: Sign in with Google first." reads as a
        // crash (a user reported exactly that); the sentence alone reads
        // as what it is. Anything else keeps its class — that is the
        // diagnosis a bug report needs.
        val human = cur is IllegalStateException ||
            cur is com.eumeter.eusync.core.SyncInterruptedException
        parts += if (human && !cur.message.isNullOrBlank()) cur.message!!
        else "${cur.javaClass.simpleName}: ${cur.message ?: "(no message)"}"
        cur = cur.cause?.takeIf { it !== cur }
    }
    return parts.joinToString(" \u2190 ")
}

/** A Drive join paused at the confirm step, holding everything needed to
 *  finish it the moment the user taps the room.
 *
 *  No token here: Play Services draws the picker and authorises in the same
 *  step, so the pick IS the grant and there is nothing to pre-fetch. */
internal data class PickerJoin(
    val payload: InviteCodec.Payload,
    val yourName: String,
)

internal fun sanitizeDirName(name: String): String = name
    .replace(Regex("[\\\\/:*?\"<>|]"), " ")
    .replace(Regex("\\s+"), " ").trim()
    .ifBlank { "room" }
    // (a name of dots alone is a place, not a name: an invite could carry one)
    .let { if (it.all { c -> c == '.' }) "room" else it }

@Composable
private fun EusyncApp(store: EusyncStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var account by remember {
        mutableStateOf(GoogleSignIn.getLastSignedInAccount(context)?.account)
    }
    // RE-READ ON EVERY RETURN TO THE SCREEN. This used to be captured once,
    // at first composition, and updated only by our own sign-in button —
    // so an account that arrived any other way (Play Services finishing
    // after the screen drew, a sign-in in another activity, the phone
    // restoring its accounts) left the screen convinced nobody was signed
    // in, and "Sign in with Google first" kept appearing to a user who
    // had just done exactly that.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                account = GoogleSignIn.getLastSignedInAccount(context)?.account
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    /** The account as Play Services knows it RIGHT NOW — the remembered
     *  value first, and a fresh look when that is empty, so a check never
     *  refuses an account that is actually there. */
    fun currentAccount(): Account? = account
        ?: GoogleSignIn.getLastSignedInAccount(context)?.account?.also { account = it }
    var rooms by remember { mutableStateOf(store.rooms()) }
    var pausedState by remember { mutableStateOf(store.paused) }
    /** eumeter's "Share with eusync…" handed us a room name — see HomeScreen. */
    var sharePrefill by remember { mutableStateOf(store.pendingShareName) }
    /** A tapped invite link — the join step opens with it filled in. */
    var joinPrefill by remember { mutableStateOf(store.pendingInviteCode) }
    var baseFolder by remember { mutableStateOf(store.baseFolderUri) }
    var openRoomKey by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingAfterConsent by remember { mutableStateOf<(() -> Unit)?>(null) }
    /** A Drive join waiting on the one thing a link can't carry: the user
     *  confirming the folder in Google's chooser, which is what authorises
     *  this app for it. Null whenever no join is mid-flight. */
    var pickerFor by remember { mutableStateOf<PickerJoin?>(null) }
    /** A pick that left part of the room unseen: what is still needed. */
    var pickAgain by remember { mutableStateOf<Pair<PickerJoin, List<String>>?>(null) }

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
            val acct: Account = currentAccount()
                ?: throw IllegalStateException("Sign in with Google first.")
            FixedRooms.endpoint(
                store, room,
                DriveEndpoint(DriveClient(context, acct).rest, room.endpoint.optString("folderId")),
            )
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
            // The "sign in again" notification is answered: take it down,
            // instead of leaving it standing after the person did the thing.
            EusyncWorker.clearAttention(context)
            pendingAfterSignIn?.invoke()
            pendingAfterSignIn = null
        }.onFailure {
            val code = (it as? com.google.android.gms.common.api.ApiException)?.statusCode
            error = when (code) {
                // statusCode 10 is always a packaging fault, never the
                // user's — so give them the door that needs no Google
                // account first, and leave the developer detail after it.
                10 -> "Google sign-in isn't switched on in this build of " +
                    "eusync, so Drive can't be used here. You can still sync " +
                    "with your own server, which needs no account, or ask " +
                    "whoever gave you eusync for an updated build.\n\n" +
                    "(Developer: register this package + signing SHA-1 as an " +
                    "Android OAuth client: eusync/README.md.)"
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

    /** Make [uri] the base folder and heal everything that points at it —
     *  shared by the picker result and the silent grant restore below. */
    fun adoptBaseFolder(uri: Uri) {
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
            adoptBaseFolder(uri)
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
        if (currentAccount() != null) then()
        else {
            pendingAfterSignIn = then
            launchSignIn()
        }
    }

    fun roomsDir(): androidx.documentfile.provider.DocumentFile {
        val base = baseFolder ?: throw IllegalStateException("Confirm your eumeter folder first.")
        val baseDir = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, Uri.parse(base))
            ?: throw IllegalStateException("The eumeter folder is gone: re-confirm it.")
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

    /**
     * Where the room of an invite is kept (eusync-core RoomFolder): its own folder if it is here already, a new one, or
     * nowhere, and then the exception says why in words. With it the storage's own word on which room it is.
     */
    fun joinedDir(invited: String, key: String, endpoint: com.eumeter.eusync.core.Endpoint): Pair<androidx.documentfile.provider.DocumentFile, com.eumeter.eusync.core.RoomFolder.Id?> {
        val rule = com.eumeter.eusync.core.RoomFolder
        val storage = endpoint.list(endpoint.rootRef).firstOrNull { !it.isDir && it.name == rule.RECORD }?.let { rule.id(endpoint.download(it.ref)) }
        val top = roomsDir(); val shared = store.rooms().filter { it.kind != "main" && it.mirrored && it.key != key }.map { it.localDirUri }.toSet()
        val dirs = LinkedHashMap<String, androidx.documentfile.provider.DocumentFile>(); val here = ArrayList<com.eumeter.eusync.core.RoomFolder.Here>()
        fun holdsAFile(d: androidx.documentfile.provider.DocumentFile): Boolean = d.listFiles().any { !it.isDirectory || holdsAFile(it) }
        fun walk(dir: androidx.documentfile.provider.DocumentFile, at: String, depth: Int) {
            for (d in dir.listFiles()) {
                // (one whose name cannot be read is in the way of nothing we could name: better no join than a wrong one)
                val n = d.name ?: throw IllegalStateException("The rooms folder could not be read just now. Nothing was joined; try again.")
                if (!d.isDirectory) continue
                val path = if (at.isEmpty()) n else "$at/$n"; val kids = d.listFiles()
                val record = kids.firstOrNull { !it.isDirectory && it.name == rule.RECORD }?.let { f -> context.contentResolver.openInputStream(f.uri)?.use { it.readBytes() } }
                dirs[path] = d; here += com.eumeter.eusync.core.RoomFolder.Here(path, rule.id(record), empty = !holdsAFile(d), shared = d.uri.toString() in shared)
                kids.firstOrNull { it.isDirectory && it.name == "rooms" }?.takeIf { depth < 8 }?.let { walk(it, "$path/rooms", depth + 1) }
            }
        }
        walk(top, "", 1)
        return when (val p = rule.place(storage, invited, here)) {
            is com.eumeter.eusync.core.RoomFolder.Place.Use -> dirs.getValue(p.path)
            is com.eumeter.eusync.core.RoomFolder.Place.Make -> {
                val made = top.createDirectory(p.name) ?: throw IllegalStateException("Cannot create the room's folder. Nothing was joined.")
                // a storage that gave it another name knew one of this name that we did not see
                if (made.name != p.name) { runCatching { if (made.listFiles().isEmpty()) made.delete() }; throw IllegalStateException("The phone's storage already has something called “${p.name}” in the rooms folder. Nothing was joined.") }
                made
            }
        } to storage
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
    /** A hand-pressed Quick sync waiting behind the run in flight. */
    var quickQueued by remember { mutableStateOf(false) }
    /** Bumped whenever a sync run ends, so the conflict count refreshes. */
    var syncJustFinished by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        var wasRunning = false
        while (true) {
            val running = RoomSync.runningSince != 0L
            bgOp = when {
                running -> RoomSync.currentOp
                // A hand-asked sync is a WORKER now, and there is a gap
                // between "enqueued" and "started" — waiting on network, or
                // on the OS scheduling it. Saying so keeps the screen
                // honest during that gap; going blank would read as the tap
                // having done nothing.
                EusyncWorker.manualPending(context) ->
                    "waiting for a connection to carry your files"
                else -> ""
            }
            if (wasRunning && !running) {
                refresh()
                // A run that just ended may have written conflict copies.
                // Re-counting here is what makes the home banner tell the
                // truth without anyone going looking for it.
                syncJustFinished++
            }
            wasRunning = running
            // eumeter may hand a room over while this screen is already
            // open (its launch intent resumes us without onCreate).
            store.pendingShareName?.let { if (sharePrefill == null) sharePrefill = it }
            store.pendingInviteCode?.let { if (joinPrefill == null) joinPrefill = it }
            kotlinx.coroutines.delay(500)
        }
    }

    /**
     * Hands a hand-asked sync to the WORKER instead of running it here.
     *
     * This screen's coroutine scope dies with the screen, so the old
     * in-place run was cancelled mid-transfer by nothing more than the
     * phone going to sleep in a pocket — exactly when a long first carry
     * most needs to survive. The worker holds a wakelock and keeps going
     * through screen-off, the app being swiped away, even this process
     * being killed. Progress still shows: the watcher above reads
     * [RoomSync]'s live state, and the worker runs in this same process.
     *
     * The one thing a worker CANNOT do is bounce the user through Google's
     * consent screen — that needs an activity. So consent is settled here
     * first, while a UI still exists, and only then is the carry handed
     * over.
     */
    fun startSync(needsDrive: Boolean, retry: () -> Unit) {
        if (RoomSync.runningSince != 0L) return  // already visible via bgOp
        if (!needsDrive) {
            EusyncWorker.syncNow(context)
            return
        }
        // Drive: ask for a token now, purely so that any consent prompt
        // happens in front of the user. Cheap, and it settles the one thing
        // the background run has no way to ask for.
        runJob("Starting sync\u2026", retry = retry) {
            val acct = currentAccount() ?: throw IllegalStateException("Sign in with Google first.")
            DriveClient(context, acct).warmToken()
            EusyncWorker.syncNow(context)
        }
    }

    fun syncRoom(room: EusyncStore.Room) {
        startSync(needsDrive = room.recipe != "webdav", retry = { syncRoom(room) })
    }

    /**
     * ONE surface, by hand: the room's own buttons. Not all-or-nothing —
     * the other surfaces are left alone, and the worker takes this ahead
     * of anything queued. Consent is settled here first, as startSync
     * does, because a worker cannot show Google's screen.
     */
    fun syncOneRoom(room: EusyncStore.Room, thorough: Boolean, scope: String? = null) {
        val go = { EusyncWorker.syncRoomNow(context, room.key, thorough, scope = scope) }
        if (room.recipe == "webdav") { go(); return }
        runJob("Starting sync\u2026", retry = { syncOneRoom(room, thorough, scope) }) {
            val acct = currentAccount() ?: throw IllegalStateException("Sign in with Google first.")
            DriveClient(context, acct).warmToken()
            go()
        }
    }

    /**
     * ONE SHARED ROOM, NOW — whichever way it is shared. A room with its
     * own mirror runs on its own. A room shared IN PLACE lives as a folder
     * inside the record's Drive folder, so "sync this room" is the
     * record's mirror scoped to that folder (rooms/<path>) — the other
     * people in the room get it in seconds, and nothing else of the
     * record is touched by the press (Jim: even a room inside the
     * record folder wants its own button, to be sure it reached the
     * partners).
     */
    fun syncSharedRoom(room: EusyncStore.Room, thorough: Boolean) {
        if (room.kind == "main") { syncOneRoom(room, thorough); return }
        if (room.mirrored) { syncOneRoom(room, thorough); return }
        val main = rooms.firstOrNull { it.kind == "main" && it.mirrored } ?: run {
            error = "\u201C${room.name}\u201D is shared in place: it travels with your record, " +
                "which eusync is not carrying yet."
            return
        }
        syncOneRoom(main, thorough, scope = recordRoomScope(room.name))
    }

    /**
     * The cheap exchange, on demand. Same work the periodic one does, run
     * because the user asked — typically right after writing something they
     * want on another device now.
     */
    fun quickSync() {
        // QUEUED, NOT IGNORED. A press during a full check used to do
        // nothing at all — the person stared at the walk's spinner while
        // their note sat uncarried. The worker queues a hand-asked quick
        // run behind whatever is running (waitIfBusy), so the press
        // always lands; say so while it waits.
        //
        // SAID BESIDE THE LIVE LINE, NOT INSTEAD OF IT. This used to take
        // over the busy line, so from the press until the walk ended the
        // screen showed one frozen sentence and none of the progress the
        // run was actually making ("it just freezes with that info until
        // it's finished" — Jim). The run's own line stays; the queue
        // note sits under it, with the way to jump the queue.
        if (RoomSync.runningSince != 0L) {
            error = null
            quickQueued = true
            scope.launch {
                while (RoomSync.runningSince != 0L) kotlinx.coroutines.delay(500)
                quickQueued = false
            }
        }
        EusyncWorker.quickSyncNow(context)
    }

    fun syncAll() {
        val mirrored = rooms.filter { it.mirrored }
        if (mirrored.isEmpty()) return
        startSync(
            needsDrive = mirrored.any { it.recipe != "webdav" },
            retry = { syncAll() },
        )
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
    // The Drive sharing EXPERIMENT (ShareTest.kt) — four facts the
    // fixed-file room design rests on, tested with two phones.
    var shareTestOpen by remember { mutableStateOf(false) }
    var shareTestReport by remember { mutableStateOf<String?>(null) }
    val shareTest = remember { ShareTest(store) }
    fun shareTestJob(label: String, block: (DriveRest) -> String) {
        val acct = currentAccount() ?: run { shareTestReport = "Sign in with Google first."; return }
        runJob(label) { shareTestReport = block(DriveClient(context, acct).rest) }
    }
    val shareTestPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        val ids = DrivePicker.pickedIdsFrom(context, activityResult.data)
        if (ids.isEmpty()) { shareTestReport = "The chooser returned nothing (cancelled, or no pick)."; return@rememberLauncherForActivityResult }
        shareTestJob("Running the joiner side\u2026") { rest ->
            shareTest.runJoinerAfterPick(rest, ids) { busy = it }
        }
    }
    if (shareTestOpen) {
        ShareTestDialog(
            report = shareTestReport,
            busy = busy,
            onRunHost = { email ->
                val main = rooms.firstOrNull { it.kind == "main" && it.recipe == "gdrive" }
                if (main == null) shareTestReport = "The host side needs your record carried on Drive."
                else shareTestJob("Running the host side\u2026") { rest ->
                    shareTest.runHost(rest, main.endpoint.optString("folderId"), email) { busy = it }
                }
            },
            onRunJoiner = {
                ensureSignedIn {
                    DrivePicker.authorize(context, multiple = true)
                        .addOnSuccessListener { result ->
                            val intent = result.pendingIntent
                            if (result.hasResolution() && intent != null) {
                                shareTestPicker.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                            } else shareTestReport = "Google returned without showing the chooser."
                        }
                        .addOnFailureListener { e -> shareTestReport = "Couldn't open the chooser: ${e.message}" }
                }
            },
            onCleanup = { shareTestJob("Deleting the test folder\u2026") { shareTest.cleanup(it) } },
            onDismiss = { shareTestOpen = false },
        )
    }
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
                TextButton(onClick = { connReport = null }) { EuLabel("Close") }
            },
        )
    }


    // A lost store must not cost a picker round-trip for a permission the
    // user never lost: Android keeps persisted folder grants across
    // everything short of uninstall or Clear data, and only OUR OWN picker
    // ever created one. If the base folder is unset but a still-held grant
    // IS the record folder (it contains .eumeter-writer), adopt it silently
    // and carry on — asking the user to "confirm" it again reads as the app
    // having forgotten them (the Sept-5 torn-store incident did exactly
    // that).
    LaunchedEffect(Unit) {
        if (baseFolder == null) {
            val grant = withContext(Dispatchers.IO) {
                context.contentResolver.persistedUriPermissions
                    .filter { it.isReadPermission && it.isWritePermission }
                    .map { it.uri }
                    .firstOrNull { u ->
                        runCatching {
                            androidx.documentfile.provider.DocumentFile
                                .fromTreeUri(context, u)
                                // (under the name the phone's storage gave it, too: eu-common WriterMarker)
                                ?.listFiles()?.any { com.eumeter.common.WriterMarker.isMarker(it.name) } == true
                        }.getOrDefault(false)
                    }
            }
            if (grant != null) {
                adoptBaseFolder(grant)
                // The record was already set up — being back in business
                // includes carrying, not just remembering.
                syncAll()
            }
        }
        // Arriving from eumeter's move: skip straight to confirming the new
        // folder — the picker opens right on it.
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
        }.onFailure { error = "Couldn't reach eumeter. Is it installed?" }
    }

    /** Identity flows eusync → eumeter as a quiet broadcast (a name save
     *  must never yank eumeter into the foreground): eumeter stamps these
     *  names on its edits — the room-scoped ones per room. */
    fun sendIdentity(extras: Map<String, String>) {
        runCatching {
            val i = Intent("com.eumeter.app.action.EUSYNC_IDENTITY")
                .setPackage("com.eumeter.app")
                // eumeter is usually closed when a name is saved here, and a
                // broadcast to a stopped package is dropped unless the sender
                // opts in — the name would then never reach it.
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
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

    /**
     * A Drive join failure, said in words a user can act on.
     *
     * Drive answers "404 not found" for a folder this app hasn't been
     * authorised for — the same answer it gives for a folder that genuinely
     * doesn't exist, deliberately, so an app can't probe for files it has
     * no business knowing about. Surfacing that raw taught the user nothing
     * (and read as "the room is gone", which is far more alarming than the
     * truth): the room is there, this device just hasn't been let in yet.
     */
    fun driveJoinBlocked(e: Throwable): String {
        val raw = e.message.orEmpty()
        return if (raw.contains("404")) {
            "eusync couldn't open that room. On Google Drive, being given " +
                "access isn't enough on its own: you also have to point " +
                "eusync at the folder once, in Google's own chooser, and " +
                "that step is what lets it read the room. Try joining again; " +
                "when the chooser opens, look under “Shared with me” (not " +
                "your own Drive), tap the folder named after the room once, " +
                "then Select.\n\n" +
                "If you picked a folder already, check it was the room " +
                "itself (the host can tell you its name), and that the host " +
                "has actually shared it with this Google account."
        } else {
            raw.ifBlank { "Couldn't open that room on Drive." }
        }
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
                    val (dir, record) = joinedDir(name, url.trimEnd('/'), dav)
                    EusyncStore.Room(
                        key = url.trimEnd('/'),
                        // the room's own name, where its record says one: the invite's may be from before a rename
                        name = record?.names?.values?.singleOrNull()?.takeIf { it.isNotBlank() } ?: name,
                        recipe = "webdav",
                        endpoint = JSONObject().put("url", url)
                            .put("user", payload.user ?: "").put("secret", payload.secret ?: ""),
                        localDirUri = dir.uri.toString(),
                        hosting = false,
                        displayName = yourName,
                    )
                }
                else -> {
                    val folderId = payload.folderId
                        ?: throw IllegalStateException("Invite has no folder id.")
                    val acct = currentAccount() ?: throw IllegalStateException(
                        "This room lives on Google Drive: sign in first.",
                    )
                    val client = DriveClient(context, acct)
                    // The folder was created by the HOST's eusync, so under
                    // drive.file this call answers 404 until the user has
                    // picked the folder in Google's own chooser (see
                    // [DrivePicker]). joinRoom sends them there first, so
                    // reaching here with a 404 means the pick didn't take —
                    // and the raw HTTP code explains nothing to a user.
                    val meta = runCatching { client.getMeta(folderId) }.getOrElse { e ->
                        throw IllegalStateException(driveJoinBlocked(e), e)
                    }
                    val name = payload.name.ifBlank { meta.name }
                    // SILENT EMPTY IS THE WORSE FAILURE. files.list does not
                    // refuse an unauthorised folder — it returns nothing —
                    // so a room could "join" and then sync forever against
                    // what looks like an empty folder. A host's room always
                    // carries journal/ once it has synced even once; nothing
                    // at all here means the grant didn't really land.
                    // TRIED MORE THAN ONCE: the pick's grant can take a
                    // moment to reach the listing endpoint, and one empty
                    // answer a second after the chooser closed was being
                    // read as final.
                    var entries: List<DriveRest.RemoteFile> = emptyList()
                    for (attempt in 0 until 4) {
                        entries = runCatching { client.listChildren(folderId) }
                            .getOrElse { e -> throw IllegalStateException(driveJoinBlocked(e), e) }
                        if (entries.isNotEmpty()) break
                        busy = "Waiting for Google to let eusync see inside “$name”…"
                        Thread.sleep(2_500)
                    }
                    if (entries.isEmpty()) {
                        // SAY WHAT WAS SEEN, not a guess. The folder itself
                        // answered (name, id) — so the pick landed and the
                        // account is in — yet its listing came back empty
                        // four times. The permission eusync holds covers
                        // files it created or the user picked, and picking
                        // the folder does not necessarily cover files the
                        // HOST's device put inside it. That is a limit of
                        // the Drive permission model, not of the invite.
                        throw IllegalStateException(
                            "Google let eusync open “${meta.name}” (the pick worked, " +
                                "and this account is in) but shows nothing inside it, " +
                                "after four tries over ten seconds.\n\n" +
                                "If the host has never synced this room, that is why: " +
                                "ask them to press Quick sync in eusync, then join again.\n\n" +
                                "If they have, this is Google's permission model: eusync " +
                                "asks only for files you pick or it creates, and picking " +
                                "the folder may not cover files the host's device put in " +
                                "it. Tell whoever gave you eusync; the join is not " +
                                "something you can fix from here.",
                        )
                    }
                    val asked = EusyncStore.Room(
                        key = folderId,
                        name = name,
                        recipe = "gdrive",
                        endpoint = JSONObject().put("folderId", folderId),
                        localDirUri = "",
                        hosting = false,
                        displayName = yourName,
                    )
                    val (dir, record) = joinedDir(name, folderId, endpointFor(asked))
                    asked.copy(name = record?.names?.values?.singleOrNull()?.takeIf { it.isNotBlank() } ?: name, localDirUri = dir.uri.toString())
                }
            }
            store.putRoom(room)
            com.eumeter.eusync.core.SyncInterrupt.reset()
            val result = RoomSync(context, endpointFor(room), store).sync(room)
            store.putRoom(
                room.copy(lastSyncAt = System.currentTimeMillis(), lastSyncNote = result.note()),
            )
            // The first sync just wrote the mirror — its record now names the
            // room, so the name choice can reach eumeter by uid.
            sendRoomIdentity(room)
        }
    }

    /**
     * Finish a join once the user has picked the room.
     *
     * Picking the WRONG folder is the one mistake Drive cannot catch for
     * us — it would hand over a real folder that simply isn't the room, and
     * the join would "work".
     */
    /**
     * AFTER THE PICK: is everything the room needs now visible? A Drive room
     * is a fixed set of host-made files (FixedRoom.kt); the joiner has to
     * pick data.json, revoked.json, the journal folder AND every file in it.
     * Whatever is still unseen is named, and the chooser offered again —
     * picks accumulate, so a second round only needs what was missed.
     */
    fun verifyPicks(pending: PickerJoin, ids: List<String>) {
        val folderId = pending.payload.folderId
        runJob("Checking what the pick let eusync see…") {
            val acct = currentAccount() ?: throw IllegalStateException("Sign in with Google first.")
            val rest = DriveClient(context, acct).rest
            // Every pick must belong to the invited room (itself, or one
            // level down) — the one mistake Drive cannot catch for us.
            if (folderId != null) {
                for (id in ids) {
                    if (id == folderId) continue
                    val parents = runCatching { rest.parentsOf(id) }.getOrDefault(emptyList())
                    val ok = folderId in parents || parents.any { p ->
                        runCatching { rest.parentsOf(p) }.getOrDefault(emptyList()).contains(folderId)
                    }
                    if (!ok) throw IllegalStateException(
                        "One of the files you picked isn't in the room from the invite. Choose " +
                            "the folder the host shared (it is usually called " +
                            "\u201C${pending.payload.name.ifBlank { "the room's name" }}\u201D) and pick inside it.",
                    )
                }
            }
            val root = folderId ?: ids.first()
            val missing = com.eumeter.eusync.core.FixedRoom.missing(DriveEndpoint(rest, root), root)
            if (missing.isEmpty()) {
                joinRoomNow(pending.payload.copy(folderId = root), pending.yourName)
            } else {
                pickAgain = pending to missing
            }
        }
    }

    fun finishPickedJoin(pending: PickerJoin, picked: DrivePicker.Picked) {
        if (!DrivePicker.matches(pending.payload.folderId, picked.folderId)) {
            error = "That isn't the room in the invite. Choose the folder the " +
                "host shared with you: it is usually called " +
                "\u201C${pending.payload.name.ifBlank { "the room's name" }}\u201D."
            return
        }
        // The pick just authorised this app for the folder, so the ordinary
        // join can now see it.
        joinRoomNow(
            pending.payload.copy(
                folderId = picked.folderId,
                name = pending.payload.name.ifBlank { picked.name },
            ),
            pending.yourName,
        )
    }

    /**
     * THE PICKER COMES BACK HERE.
     *
     * Play Services draws the chooser in its own activity, so the result
     * arrives the way any activity result does. A cancel is silent — backing
     * out of a folder chooser is a decision, not an error worth a red box.
     */
    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        val pending = pickerFor
        pickerFor = null
        if (pending == null) return@rememberLauncherForActivityResult
        val ids = DrivePicker.pickedIdsFrom(context, activityResult.data)
        if (ids.isEmpty()) {
            // No ids came back: either the user chose nothing, or they were
            // sent to the account/consent step and never reached the picker.
            return@rememberLauncherForActivityResult
        }
        verifyPicks(pending, ids)
    }

    pickAgain?.let { (pending, missing) ->
        AlertDialog(
            onDismissRequest = { pickAgain = null },
            title = { Text("Nearly there") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "eusync can now see part of \u201C${pending.payload.name.ifBlank { "the room" }}\u201D. " +
                            "Still needed:",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    missing.forEach { Text("\u2022 $it", style = MaterialTheme.typography.bodySmall) }
                    Hint(
                        "In the chooser, open the room folder under \u201CShared with me\u201D. Select the " +
                            "\u201Cjournal\u201D folder itself (tap once, don't open it) together with " +
                            "data.json and revoked.json. Then open \u201Cjournal\u201D and select every file " +
                            "in it. What you picked before stays picked.",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pickAgain = null
                    pickerFor = pending
                    DrivePicker.authorize(context, multiple = true)
                        .addOnSuccessListener { result ->
                            val intent = result.pendingIntent
                            if (result.hasResolution() && intent != null) {
                                pickerLauncher.launch(IntentSenderRequest.Builder(intent.intentSender).build())
                            } else { pickerFor = null; error = "Google returned without showing the folder chooser." }
                        }
                        .addOnFailureListener { e -> pickerFor = null; error = "Couldn't open Google's folder chooser (${e.message})." }
                }) { EuLabel("Pick again") }
            },
            dismissButton = { TextButton(onClick = { pickAgain = null }) { Text("Cancel") } },
        )
    }

    /**
     * JOINING A DRIVE ROOM IS TWO GRANTS, not one.
     *
     * The host's invite grants access to the folder (a Drive ACL). It
     * cannot grant the OTHER thing eusync needs: this app being authorised
     * for a folder it didn't create. Only the user picking it in Google's
     * chooser does that — so the picker isn't an extra hoop bolted onto the
     * join, it IS the join, and the invite is a pointer to what to pick.
     *
     * A room on a server needs none of this: that invite really does carry
     * access, which is why the two recipes part company right here.
     */
    fun joinRoom(payload: InviteCodec.Payload, yourName: String) {
        // Everything needed is gathered on the spot: the one-time folder
        // grant, and Google only if the room actually lives on Drive.
        ensureFolder {
            if (payload.recipe == "webdav") {
                joinRoomNow(payload, yourName)
            } else {
                ensureSignedIn {
                    // ONE STEP, NOT TWO. Play Services authorises and shows
                    // the picker together, so there is no token to fetch
                    // first and no dialog of ours to keep out of its way.
                    pickerFor = PickerJoin(payload, yourName)
                    DrivePicker.authorize(context, multiple = true)
                        .addOnSuccessListener { result ->
                            val intent = result.pendingIntent
                            if (result.hasResolution() && intent != null) {
                                pickerLauncher.launch(
                                    IntentSenderRequest.Builder(intent.intentSender).build(),
                                )
                            } else {
                                // No screen to show means no pick happened —
                                // and without a pick this app still cannot
                                // see the room, so the join must not proceed.
                                val pending = pickerFor
                                pickerFor = null
                                val picked = pending?.let {
                                    DrivePicker.pickedFrom(result)
                                }
                                if (pending != null && picked != null) {
                                    finishPickedJoin(pending, picked)
                                } else {
                                    // Should not happen now the request asks
                                    // for consent every time (see DrivePicker):
                                    // a satisfied request used to return here
                                    // silently, with no picker and no pick.
                                    error = "Google returned without showing the " +
                                        "folder chooser, so eusync still can't read " +
                                        "the room. Try joining again. If it keeps " +
                                        "happening, a room on your own server needs " +
                                        "no Google step at all."
                                }
                            }
                        }
                        .addOnFailureListener { e ->
                            pickerFor = null
                            error = "Couldn't open Google's folder chooser " +
                                "(${e.message ?: "no reason given"}). A room on your " +
                                "own server needs no Google step at all."
                        }
                }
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
                val acct = currentAccount() ?: return@runJob
                val client = DriveClient(context, acct)
                val recordId = main.endpoint.optString("folderId")
                val segments = roomName.split('/').filter { it.isNotBlank() }
                // Rooms nest, so walk the PATH: "A/B" is rooms/A/rooms/B.
                // Sharing B grants only B's folder — the people in A already
                // reach it through A, and anyone invited here gets B alone.
                // Null = not on Drive yet; that is a WAIT, not an error.
                fun findOnDrive(): DriveRest.RemoteFile? {
                    var cursor = client.rest.listChildren(recordId)
                        .firstOrNull { it.isFolder && it.name == "rooms" } ?: return null
                    var target: DriveRest.RemoteFile? = null
                    segments.forEachIndexed { i, seg ->
                        if (i > 0) {
                            cursor = client.rest.listChildren(cursor.id)
                                .firstOrNull { it.isFolder && it.name == "rooms" } ?: return null
                        }
                        target = client.rest.listChildren(cursor.id)
                            .firstOrNull { it.isFolder && it.name == sanitizeDirName(seg) }
                            ?: return null
                        cursor = target!!
                    }
                    return target
                }
                var resolved = findOnDrive()
                // NOT THERE YET IS NOT A FAILURE. A room made a minute ago
                // reaches Drive on the next carry — and if a carry is in
                // flight right now it is probably creating this very
                // folder. Saying "can't, sync first" in red to someone who
                // can see the sync running was the wrong answer (Jim:
                // "just wait, it will go"). So: wait for a run in flight,
                // look again, and if the folder still isn't there, carry it
                // up ourselves and look once more. Only after all that is
                // anything reported, and then in plain words.
                if (resolved == null && RoomSync.runningSince != 0L) {
                    var waited = 0L
                    while (RoomSync.runningSince != 0L && waited < 5 * 60_000L) {
                        busy = "Waiting for the sync in progress to finish before sharing…"
                        Thread.sleep(2_000)
                        waited += 2_000
                    }
                    resolved = findOnDrive()
                }
                if (resolved == null) {
                    busy = "Putting “$roomName” on Drive first…"
                    val rel = "rooms/" + segments.joinToString("/rooms/") { sanitizeDirName(it) }
                    runCatching {
                        com.eumeter.eusync.core.SyncInterrupt.reset()
                        RoomSync(context, DriveEndpoint(client.rest, recordId), store)
                            .sync(main, changedPath = "$rel/data.json", waitIfBusy = true)
                    }
                    resolved = findOnDrive()
                }
                val onDrive = resolved ?: throw IllegalStateException(
                    "“$roomName” hasn't reached Drive yet. Run a Full check on your " +
                        "record, then share it again.",
                )
                // EVERY FILE A JOINER WILL EVER NEED, made now by the host
                // (FixedRoom.kt): revoked.json, the journal folder, and the
                // empty journal slots joiners write into.
                busy = "Preparing “$roomName” for joiners…"
                com.eumeter.eusync.core.FixedRoom.prepare(DriveEndpoint(client.rest, onDrive.id), onDrive.id)
                val room = EusyncStore.Room(
                    key = onDrive.id,
                    name = roomName,
                    recipe = "gdrive",
                    endpoint = JSONObject().put("folderId", onDrive.id),
                    localDirUri = "",
                    hosting = true,
                    lastSyncNote = "shared in place: eumeter's backup keeps it fresh",
                    displayName = yourName,
                )
                store.putRoom(room)
                sendRoomIdentity(room)
                pendingInviteKey = onDrive.id
                openRoomKey = onDrive.id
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

    // ── Conflicts ─────────────────────────────────────────────────────────
    // Scanning reads the FOLDERS, not the sync log: a conflict copy is a
    // file, and the file is the only record that cannot drift. That is what
    // lets this screen say "no conflicts" and mean it.
    var showConflicts by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    /** "What gets synced": the record, what apps add to it, what is carried for them. */
    var showWhatSynced by remember { mutableStateOf(false) }
    /** SETTINGS OUTLIVE A PAGE OPENED FROM THEM (2026-12-20): What gets synced, Nearby, Devices and Conflicts
     *  lie over home and come back to the settings page they were opened from, not to home. */
    var showSettings by remember { mutableStateOf(false) }
    val settingsPages = rememberEuSettingsState()
    /** Set when another screen asks for the names dialog — HomeScreen owns
     *  that dialog, so the request has to travel back with the navigation. */
    var openNamesOnHome by remember { mutableStateOf(false) }
    var roster by remember { mutableStateOf<com.eumeter.eusync.core.DeviceRoster.Roster?>(null) }
    var scanningDevices by remember { mutableStateOf(false) }
    var conflicts by remember { mutableStateOf<List<ConflictSet.Item>>(emptyList()) }
    var scanningConflicts by remember { mutableStateOf(false) }

    /** The mirror tree for a room, or null when it has no local mirror. */
    fun treeFor(room: EusyncStore.Room): com.eumeter.eusync.core.LocalTree? {
        if (!room.mirrored) return null
        val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(
            context, android.net.Uri.parse(room.localDirUri),
        ) ?: return null
        return SafTree(context, root)
    }

    /**
     * Who has written to the record. Read from the MAIN record's folder —
     * shared rooms hold other people's devices, which is a different
     * question from "what of mine is connected".
     */
    /**
     * Remove another device from the record.
     *
     * Writes it into the shared revocation list, which every eusync reads
     * before it syncs. Merged, never replaced: two devices revoking
     * different people at once must not clobber each other, and a dropped
     * revocation is a device that quietly keeps syncing.
     */
    fun revokeDevice(d: com.eumeter.eusync.core.DeviceRoster.Entry, wipeLocal: Boolean) {
        val main = rooms.firstOrNull { it.kind == "main" && it.mirrored } ?: run {
            error = "No record folder to write the change into."
            return
        }
        if (!com.eumeter.eusync.core.Revocations.canRevoke(store.writerId, d.writerId)) {
            error = "A device can't remove itself."
            return
        }
        runJob("Removing ${d.label}") {
            val tree = treeFor(main) ?: throw IllegalStateException("no local mirror")
            val existing = com.eumeter.eusync.core.Revocations.parse(
                runCatching {
                    tree.read(com.eumeter.eusync.core.Revocations.FILE_NAME)?.let { String(it) }
                }.getOrNull(),
            )
            val merged = com.eumeter.eusync.core.Revocations.merge(
                existing,
                listOf(
                    com.eumeter.eusync.core.Revocations.Entry(
                        writerId = d.writerId,
                        at = System.currentTimeMillis(),
                        byWriterId = store.writerId ?: "",
                        byName = store.deviceName ?: android.os.Build.MODEL ?: "",
                        wipeLocal = wipeLocal,
                    ),
                ),
            )
            tree.write(
                com.eumeter.eusync.core.Revocations.FILE_NAME,
                com.eumeter.eusync.core.Revocations.render(merged).toByteArray(),
            )
            // The folder changed, so the cheap check must not skip the push.
            store.setSyncSignature(main.key, null)
        }
        // Carry it up now — a revocation that sits locally has revoked
        // nobody.
        syncRoom(main)
    }

    fun rescanDevices() {
        scanningDevices = true
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                val main = store.rooms().firstOrNull { it.kind == "main" && it.mirrored }
                val tree = main?.let { treeFor(it) }
                // Sorted by whose: this person's own, the old ones apart,
                // each shared room's people under that room (2026-11-26:
                // room participants were listed as "your devices", and
                // journal segments as devices that never existed).
                if (tree == null) null
                else runCatching {
                    com.eumeter.eusync.core.DeviceRoster.of(tree, store.writerId)
                }.getOrNull()
            }
            roster = found
            scanningDevices = false
        }
    }

    fun rescanConflicts() {
        scanningConflicts = true
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                store.rooms().flatMap { room ->
                    val tree = treeFor(room) ?: return@flatMap emptyList()
                    runCatching {
                        ConflictSet.scan(tree, room.key, room.name)
                    }.getOrDefault(emptyList())
                }
            }
            conflicts = found
            scanningConflicts = false
        }
    }

    /**
     * Write the resolved text to the ORIGINAL path and delete the copy.
     *
     * Both halves matter. Writing without deleting leaves the conflict
     * copy to be rediscovered later as if nothing had been decided; the
     * whole point of this screen is that a resolved conflict is GONE.
     */
    fun resolveConflict(item: ConflictSet.Item, text: String) {
        val room = store.rooms().firstOrNull { it.key == item.roomKey } ?: return
        runJob("Saving ${item.originalPath.substringAfterLast('/')}") {
            val tree = treeFor(room) ?: throw IllegalStateException("room has no local mirror")
            tree.write(item.originalPath, text.toByteArray())
            tree.delete(item.conflictPath)
            // The file changed underneath the mirror, so its recorded
            // agreement is stale — the next run must look properly.
            store.setSyncSignature(room.key, null)
        }
        conflicts = conflicts.filterNot { it.conflictPath == item.conflictPath }
    }

    fun discardConflictCopy(item: ConflictSet.Item) {
        val room = store.rooms().firstOrNull { it.key == item.roomKey } ?: return
        val label = item.conflictPath.substringAfterLast('/')
        runJob(if (item.selfResolving) "Combining $label" else "Removing $label") {
            val tree = treeFor(room)
            // Self-resolving files are combined before the copy goes —
            // deleting one side of an append-only log would drop rows that
            // side alone had seen.
            item.resolvedText()?.let { merged ->
                tree?.write(item.originalPath, merged.toByteArray())
            }
            tree?.delete(item.conflictPath)
            store.setSyncSignature(room.key, null)
        }
        conflicts = conflicts.filterNot { it.conflictPath == item.conflictPath }
    }


    // Count conflicts on the way in, and again after any run ends. Cheap
    // (a folder walk, no network) and it is the difference between the
    // banner being informative and being decorative.
    LaunchedEffect(syncJustFinished) { rescanConflicts() }
    // The roster too: a sync may have brought a new device's first write.
    LaunchedEffect(syncJustFinished) { rescanDevices() }

    // ── Screens ───────────────────────────────────────────────────────────

    val openRoom = rooms.firstOrNull { it.key == openRoomKey }
    // Nearby (docs/DEVICE_LINK.md): reachable with no account at all, from welcome, settings or a notification
    val showNearby by com.eumeter.eusync.nearby.NearbyLink.screenOpen.collectAsState()
    val at = when { showNearby -> "nearby"; showDevices -> "devices"; showWhatSynced -> "what"; showConflicts -> "conflicts"; openRoom != null -> openRoom.key; else -> "" }
    com.eumeter.look.EuPageArrive(at, when (at) { "" -> 0; "conflicts" -> 2; else -> 1 }) { if (showNearby) {
        BackHandler { com.eumeter.eusync.nearby.NearbyLink.screenOpen.value = false }
        com.eumeter.eusync.nearby.NearbyScreen(onBack = { com.eumeter.eusync.nearby.NearbyLink.screenOpen.value = false })
    } else if (showDevices) {
        BackHandler { showDevices = false }
        DevicesScreen(
            roster = roster,
            scanning = scanningDevices,
            busy = busy,
            error = error,
            myDeviceName = store.deviceName ?: android.os.Build.MODEL ?: "",
            myModel = android.os.Build.MODEL?.let { model ->
                val maker = android.os.Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
                if (maker.isBlank() || model.startsWith(maker, ignoreCase = true)) model else "$maker $model"
            },
            onRescan = { rescanDevices() },
            onRename = { showDevices = false; openNamesOnHome = true },
            onRevoke = { d, wipe -> revokeDevice(d, wipe) },
            onPurge = { d ->
                // eumeter owns the data, so it does the removing. eusync's
                // job was the confirmation.
                sendToEumeter("eusync_purge_writer_id", d.writerId)
            },
            onBack = { showDevices = false },
        )
    } else if (showWhatSynced) {
        BackHandler { showWhatSynced = false }
        WhatSyncedScreen(
            carryingRecord = rooms.any { it.kind == "main" && it.mirrored },
            onSetUpRecord = { showWhatSynced = false; showSettings = false; startRecordSetup() },
            onBack = { showWhatSynced = false },
        )
    } else if (showConflicts) {
        BackHandler { showConflicts = false }
        ConflictsScreen(
            items = conflicts,
            scanning = scanningConflicts,
            busy = busy,
            error = error,
            onRescan = { rescanConflicts() },
            onResolve = { item, text -> resolveConflict(item, text) },
            onDiscardCopy = { discardConflictCopy(it) },
            onBack = { showConflicts = false },
        )
    } else if (openRoom != null) {
        BackHandler { openRoomKey = null; pendingInviteKey = null }
        RoomScreen(
            room = openRoom,
            busy = busy ?: bgOp.takeIf { it.isNotBlank() },
            error = error,
            initialShowInvite = pendingInviteKey == openRoom.key,
            conflictPaths = store.conflictPaths(openRoom.key),
            onOpenConflicts = { showConflicts = true },
            onClearConflicts = { store.clearConflictPaths(openRoom.key); refresh() },
            defaultYourName = store.defaultUserName ?: "",
            onSetYourName = { newName ->
                val updated = openRoom.copy(displayName = newName.trim())
                store.putRoom(updated)
                refresh()
                sendRoomIdentity(updated)
            },
            onBack = { openRoomKey = null; pendingInviteKey = null },
            // THIS ROOM ONLY, however it is shared — a room shared in place
            // goes through the record's mirror scoped to its folder.
            onQuickSync = { syncSharedRoom(openRoom, thorough = false) },
            onFullCheck = { syncSharedRoom(openRoom, thorough = true) },
            syncLog = { store.syncLog() },
            onRemove = { store.removeRoom(openRoom.key); openRoomKey = null; refresh() },
            onShowDoor = {
                roomUidOf(openRoom)?.let { uid ->
                    sendToEumeter("eusync_add_door_room_uid", uid)
                } ?: run { error = "Sync the room once first: its record names it." }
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
            busy = busy ?: bgOp.takeIf { it.isNotBlank() },
            queuedNote = when {
                quickQueued && RoomSync.runningSince != 0L ->
                    "Quick sync will run as soon as this finishes. Stop lets it through now."
                else -> null
            },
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
            // THE RECORD'S OWN BUTTONS RUN THE RECORD, not every surface —
            // each room has its own on its screen and in its row; "Sync all"
            // below is the everything button (Jim: separately).
            onSyncRecord = { rooms.firstOrNull { it.kind == "main" }?.let { syncOneRoom(it, thorough = true) } },
            onQuickSync = { rooms.firstOrNull { it.kind == "main" }?.let { syncOneRoom(it, thorough = false) } },
            onSyncRoom = { room, thorough -> syncSharedRoom(room, thorough) },
            onStopCarryRecord = {
                rooms.firstOrNull { it.kind == "main" }?.let {
                    store.removeRoom(it.key)
                    refresh()
                }
            },
            onChangeCarrier = { changingCarrier = true; showRecordDest = true },
            paused = pausedState,
            onSetPaused = { on -> store.paused = on; pausedState = on },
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
            conflictsWaiting = conflicts.count { it.needsChoice || it.soleSurvivor },
            onOpenConflicts = { showConflicts = true },
            deviceCount = roster?.mine?.size ?: 0,
            onOpenDevices = { showDevices = true; rescanDevices() },
            onOpenWhatSynced = { showWhatSynced = true },
            settingsOpen = showSettings,
            onSettingsOpen = { on -> if (on && !showSettings) while (settingsPages.back()) Unit; showSettings = on },
            settingsPages = settingsPages,
            revokedNotice = rooms.firstNotNullOfOrNull { r ->
                store.revoked(r.key)?.let { r.name to it }
            },
            onForgetRevokedRecord = {
                // Stop carrying it. The local files are eumeter's, not
                // eusync's, so this removes the CARRY — it never reaches in
                // and deletes someone's record behind their back.
                rooms.forEach { r -> if (store.revoked(r.key) != null) store.removeRoom(r.key) }
                refresh()
            },
            onDismissRevoked = {
                rooms.forEach { r -> store.revoked(r.key)?.let { _ -> store.clearRevoked(r.key) } }
                refresh()
            },
            openNames = openNamesOnHome,
            onOpenNamesHandled = { openNamesOnHome = false },
            sharePrefill = sharePrefill,
            onSharePrefillHandled = { sharePrefill = null; store.pendingShareName = null },
            joinPrefill = joinPrefill,
            onJoinPrefillHandled = { joinPrefill = null; store.pendingInviteCode = null },
            onSyncAll = { syncAll() },
            onChangeBaseFolder = { launchFolderPicker() },
            onConnCheck = { runConnCheck() },
            onShareTest = { shareTestOpen = true },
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
                            "Manage \u2192 Rooms \u2192 Share to a folder \u2192 pick the mirror",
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
    } }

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
                    "Your record still writes straight into your cloud folder, " +
                        "the old way. One guided minute moves it onto this phone; " +
                        "eusync then carries it (to a folder it keeps in your " +
                        "Drive, or your own server).\n\nYour old cloud folder is " +
                        "never touched: it stays as a safe snapshot. \u201CStart " +
                        "the move\u201D opens eumeter with everything prepared.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    movePromptGone = true
                    store.movePromptDismissed = true
                    sendToEumeter("eumeter_start_move", "1")
                }) { EuLabel("Start the move (recommended)") }
            },
            dismissButton = {
                TextButton(onClick = {
                    movePromptGone = true
                    store.movePromptDismissed = true
                }) { EuLabel("Later") }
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
                Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                    Text(
                        if (changingCarrier) {
                            "Pick the new place. Your record on this phone is never " +
                                "touched: the first sync fills the new carrier from it " +
                                "(differences heal as conflict copies, never by " +
                                "deletion). The old folder stays as a snapshot."
                        } else {
                            "Already carrying on another device? Pick the same place " +
                                "(its eusync \u201CYour record\u201D card names it) and your " +
                                "record meets itself here. First device? Either works."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FilledTonalButton(
                        onClick = {
                            showRecordDest = false
                            setupDriveRecord(replaceExisting = changingCarrier)
                            changingCarrier = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { EuLabel("Google Drive") }
                    Hint(
                        "Sign in and you're done: eusync finds the " +
                            "\u201Ceumeter\u201D folder your other device already made " +
                            "(or makes it) and starts carrying your record. It can " +
                            "never see or touch anything else in your Drive.",
                    )
                    FilledTonalButton(
                        onClick = {
                            showRecordDest = false
                            changingCarrier = false
                            showRecordDav = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { EuLabel("My own server (WebDAV)") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showRecordDest = false }) { EuLabel("Cancel") }
            },
        )
    }
    if (showRecordDav) {
        WebDavSetupDialog(
            title = "Where your record syncs",
            confirmLabel = "Start carrying",
            weighty = true,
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
            title = { Text("One-time step: your eumeter folder") },
            text = {
                Text(
                    if (store.pendingFolderHint != null) {
                        "Android asks you to confirm your eumeter folder, once, " +
                            "ever. The next screen opens right on the folder your " +
                            "record just moved to: simply tap " +
                            "\u201CUse this folder\u201D at the bottom."
                    } else {
                        "Android asks you to confirm your eumeter folder, once, ever. " +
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
                }) { EuLabel("Continue") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showFolderExplainer = false
                    pendingAfterFolder = null
                }) { EuLabel("Cancel") }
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
            color = EuColors.OnSurfaceWarm,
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
                    "handles all its backup and sync, to Drive or your own " +
                    "server, and can carry shared rooms too.",
            )
        }
        SectionCard(Modifier.clickable(onClick = onBringRecord)) {
            Text("My record is on another device or in the cloud",
                style = MaterialTheme.typography.bodyLarge)
            Hint(
                "Bring it here: install eumeter, confirm its folder, then point " +
                    "eusync at the Drive or server folder your record lives in: " +
                    "it flows down onto this phone and keeps flowing both ways.",
            )
        }
        SectionCard(Modifier.clickable(onClick = onOpenEumeter)) {
            Text("I'm brand new, eumeter isn't set up yet",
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
            "Joining a shared room? That comes right after: rooms live " +
                "inside your eumeter.",
            style = MaterialTheme.typography.labelSmall,
            color = EuColors.OnSurfaceMuted,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        // Nearby works on its own, with nothing above set up (docs/DEVICE_LINK.md: "nearby only")
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { com.eumeter.eusync.nearby.NearbyLink.screenOpen.value = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Nearby: link this phone with your computer over Bluetooth", style = MaterialTheme.typography.labelSmall, color = EuColors.OnSurfaceMuted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeScreen(
    rooms: List<EusyncStore.Room>,
    busy: String?,
    /** A hand-pressed Quick sync waiting behind the run in flight — shown
     *  UNDER the live line, never instead of it. */
    queuedNote: String? = null,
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
    /** Journals only — fast, and safe to press often. The record alone. */
    onQuickSync: () -> Unit,
    /** One room's quick exchange, from its row. */
    /** This room alone, at either speed — mirrored or shared in place. */
    onSyncRoom: (EusyncStore.Room, thorough: Boolean) -> Unit,
    /** A room folder INSIDE the record (path "A/B"): that folder alone, quick or full. */
    onStopCarryRecord: () -> Unit,
    onChangeCarrier: () -> Unit,
    /** Nothing runs on its own while paused; the buttons still work. */
    paused: Boolean,
    onSetPaused: (Boolean) -> Unit,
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
    /** The Drive sharing experiment — see ShareTest.kt. */
    onShareTest: () -> Unit = {},
    /** How many files are waiting on a decision, as of the last scan. A
     *  conflict nobody can see is a conflict nobody resolves. */
    conflictsWaiting: Int,
    onOpenConflicts: () -> Unit,
    deviceCount: Int,
    onOpenDevices: () -> Unit,
    /** "What gets synced": the record, what other apps add to it or have carried. */
    onOpenWhatSynced: () -> Unit,
    /** The settings page (the gear's "Open settings"), lying over home; kept by the caller, so a page opened from it comes back to it. */
    settingsOpen: Boolean,
    onSettingsOpen: (Boolean) -> Unit,
    settingsPages: EuSettingsState,
    /** Set when this device has been removed from a record it carries. */
    revokedNotice: Pair<String, EusyncStore.Revoked>?,
    onForgetRevokedRecord: () -> Unit,
    onDismissRevoked: () -> Unit,
    /** One-shot: open the names dialog on arrival (asked for elsewhere). */
    openNames: Boolean,
    onOpenNamesHandled: () -> Unit,
    /** One-shot: eumeter's "Share with eusync…" named a room — open the
     *  share step on it (or the room itself, if it is already shared). */
    sharePrefill: String? = null,
    onSharePrefillHandled: () -> Unit = {},
    /** One-shot: an invite arrived as a tapped link — open the join step on it. */
    joinPrefill: String? = null,
    onJoinPrefillHandled: () -> Unit = {},
) {
    var showJoin by remember { mutableStateOf(false) }
    var joinInitial by remember { mutableStateOf("") }
    LaunchedEffect(joinPrefill) {
        val code = joinPrefill ?: return@LaunchedEffect
        onJoinPrefillHandled()
        joinInitial = code
        showJoin = true
    }
    var showShare by remember { mutableStateOf(false) }
    var showWebDavSetup by remember { mutableStateOf(false) }
    var davPrefillName by remember { mutableStateOf("") }
    var davYourName by remember { mutableStateOf("") }
    var showIdentity by remember { mutableStateOf(false) }
    LaunchedEffect(openNames) {
        if (openNames) { showIdentity = true; onOpenNamesHandled() }
    }
    var showSyncLog by remember { mutableStateOf(false) }
    var confirmStopCarry by remember { mutableStateOf(false) }

    val mainEntry = rooms.firstOrNull { it.kind == "main" }
    val roomEntries = rooms.filter { it.kind != "main" }

    /** The room eumeter asked us to share, matched against the share
     *  step's candidates once that step opens. */
    var sharePick by remember { mutableStateOf<String?>(null) }
    fun sameRoom(a: String, b: String): Boolean =
        a.equals(b, ignoreCase = true) ||
            a.substringAfterLast('/').equals(b.substringAfterLast('/'), ignoreCase = true)
    LaunchedEffect(sharePrefill) {
        val name = sharePrefill ?: return@LaunchedEffect
        onSharePrefillHandled()
        val already = roomEntries.firstOrNull { sameRoom(it.name, name) }
        if (already != null) onOpenRoom(already.key)
        else { sharePick = name; showShare = true }
    }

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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ── Header: the family's bar (2026-12-20), as every app's home ──
        com.eumeter.look.EuTopBar("eusync", onBack = null, modifier = Modifier.euBarBleed(), divider = false, start = {
            Image(painterResource(R.drawable.ic_plane), contentDescription = null, modifier = Modifier.size(28.dp))
        }) {
            // THE GEAR (docs/FAMILY_UI.md §6), the last thing at the top
            // right: the few things worth reaching without scrolling — each
            // of them also on the settings page — and "Open settings".
            EuGearMenu(onOpenSettings = { onSettingsOpen(true) }, tint = EuColors.OnSurfaceMuted) {
                if (mainEntry != null) {
                    Switch("Runs on its own", !paused) { onSetPaused(!it) }
                    Action("Quick sync", onClick = onQuickSync)
                }
                Action("Sync history", onClick = { showSyncLog = true })
            }
        }
        // The build time is a developer's fact: it lives in Settings ›
        // Checks › Diagnostics, not under the name everyone sees.
        Text("all of eumeter's sync and backup", style = MaterialTheme.typography.bodySmall, color = EuColors.OnSurfaceMuted)

        StatusLines(busy, error, queuedNote)

        // ── Android is holding eusync back ───────────────────────────────
        //
        // The single biggest reason a correctly-configured install still
        // fails to carry anything on its own. eusync is meant to be an app
        // you set up once and forget, which means it lives permanently in
        // the background — exactly the profile Android's battery management treats
        // as a candidate for deferring into never. All the scheduling in the
        // world cannot outrun a restriction, and the restriction is
        // invisible unless someone goes looking for it.
        //
        // Shown only when it is ACTUALLY set, and it takes you straight to
        // the screen that fixes it rather than describing where to look.
        val restrictCtx = LocalContext.current
        var restricted by remember {
            mutableStateOf(Net.backgroundRestricted(restrictCtx))
        }
        if (restricted) {
            SectionCard {
                Text(
                    "Android is restricting eusync",
                    style = MaterialTheme.typography.titleMedium,
                    color = EuColors.WarmError,
                )
                Hint(
                    "Background syncing is being held back, so your record may " +
                        "sit unsent for days. Allow eusync to run in the " +
                        "background and it will carry on its own from then on.",
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        runCatching {
                            restrictCtx.startActivity(
                                android.content.Intent(
                                    android.provider.Settings
                                        .ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse(
                                        "package:" + restrictCtx.packageName,
                                    ),
                                ),
                            )
                        }
                    }) { EuLabel("Open settings") }
                    TextButton(onClick = {
                        restricted = Net.backgroundRestricted(restrictCtx)
                    }) { EuLabel("Re-check") }
                }
            }
        }

        // ── Removed from this record ─────────────────────────────────────
        // The loudest thing on the screen, because every sync from here on
        // will refuse and the user deserves to know why rather than
        // watching failures pile up.
        revokedNotice?.let { (roomName, r) ->
            SectionCard {
                Text(
                    "This device was removed",
                    style = MaterialTheme.typography.titleMedium,
                    color = EuColors.WarmError,
                )
                Hint(
                    buildString {
                        append("It no longer carries $roomName")
                        if (r.byName.isNotBlank()) append(", removed by ${r.byName}")
                        append(". Everything it wrote before is still in the record.")
                    },
                )
                Hint(
                    "The copy on this device is still here and still yours to read. " +
                        if (r.wipeLocal) {
                            "You were asked to delete it."
                        } else {
                            "Nothing has been deleted."
                        },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onForgetRevokedRecord) {
                        EuLabel("Remove it from this device", color = EuColors.WarmError)
                    }
                    TextButton(onClick = onDismissRevoked) { EuLabel("Keep it for now") }
                }
            }
        }

        // CONFLICTS ARE ALWAYS REACHABLE, and reachable WHERE THE DESKTOP
        // HAS THEM: a "Conflicts (n)" link in the footer row at the bottom,
        // beside Sync history. A standalone "Check" row up here was the
        // odd one out ("why the disparity between device versions" —
        // Jim). The card stays for the one case that must not be missed:
        // something is actually waiting on a decision.
        if (conflictsWaiting > 0) {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "$conflictsWaiting to sort out",
                            style = MaterialTheme.typography.titleMedium,
                            color = EuColors.OnSurfaceWarm,
                        )
                        Hint(
                            "Files that ended up with two versions, or that went " +
                                "missing and can be brought back. Nothing has been " +
                                "deleted: these are the ones only you can answer.",
                        )
                    }
                    TextButton(onClick = onOpenConflicts) { EuLabel("Sort out") }
                }
            }
        }

        if (accountName != null) Hint("Signed in: $accountName")

        // ── Your record: everything about it RIGHT HERE — no screen to
        // enter for one button, and NO sharing anywhere near it. The record
        // is the most personal thing in the system; only your own devices
        // ever see it.
        Text("Your record", style = MaterialTheme.typography.titleMedium,
            color = EuColors.OnSurfaceWarm)
        when {
            mainEntry != null -> Unit  // the card below carries everything
            !folderConnected -> {
                Hint(
                    "Confirm eumeter's storage folder first, then this section " +
                        "can tell you whether your record is already taken care of.",
                )
                TextButton(onClick = onConnectEumeter) { EuLabel("Confirm eumeter folder…") }
            }
            folderIsCloud -> {
                Hint(
                    "Your record still writes straight into your cloud folder, " +
                        "the old way. One guided minute moves it onto this phone; " +
                        "eusync then does the carrying. " +
                        "Nothing is deleted; other devices keep working.",
                )
                TextButton(onClick = onStartMove) { EuLabel("Start the move…") }
            }
            else -> {
                Hint(
                    "eumeter's folder is on this phone, local and private. Set " +
                        "up carrying to have eusync sync it to Drive or your own " +
                        "server in the background.",
                )
                TextButton(onClick = onSetupRecord) { EuLabel("Set up record sync…") }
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
                // TWO SPEEDS, because the two intentions are different.
                // "I just wrote a note, get it across" wants seconds and
                // touches one folder. "Is everything really in step?" wants
                // the thorough pass and takes as long as it takes.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = onQuickSync) { EuLabel("Quick sync") }
                    TextButton(onClick = onSyncRecord) { EuLabel("Full check") }
                }
                // THE STANDING OUTCOME LINE. A spinner that vanishes and a
                // note with no time on it left people unsure whether
                // anything had happened at all ("it finishes a second then
                // spins again, always saying the same" — Jim). Say WHEN
                // and WHAT, and keep saying it until the next run replaces
                // it.
                //
                // HOW LONG AGO, not a weekday: "Wed 14:22" could not tell this
                // week from last. And a failure is never shown beside the last
                // SUCCESS's time as if that were when it failed ("Last try ·
                // <the last good carry's time> · failed: …" — the time is only
                // ever updated by a carry). One wording, phone and desktop
                // (SyncNote.lastCarriedLine). Re-read each minute so "5 min
                // ago" does not freeze on an open screen.
                if (room.lastSyncAt > 0L || room.lastSyncNote.isNotBlank()) {
                    val nowTick by produceState(System.currentTimeMillis()) {
                        while (true) { kotlinx.coroutines.delay(30_000); value = System.currentTimeMillis() }
                    }
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Hint(
                            com.eumeter.eusync.core.SyncNote.lastCarriedLine(
                                room.lastSyncAt, room.lastSyncNote, nowTick,
                            ),
                        )
                    }
                    // LOOKED, TOOK, SENT: three times, said apart (Jim, 2026-12-21). "Last synced" could not
                    // say whether this phone had looked for what another device sent, or only sent its own.
                    val stampCtx = LocalContext.current
                    val stamps = remember(nowTick, room.lastSyncAt) {
                        EusyncStore.get(stampCtx).let { st ->
                            com.eumeter.eusync.core.SyncNote.stampsLine(st.lookedAt(room.key), st.tookAt(room.key), st.sentAt(room.key), nowTick)
                        }
                    }
                    if (stamps.isNotBlank()) {
                        androidx.compose.foundation.text.selection.SelectionContainer { Hint(stamps) }
                    }
                }
                // NOT UNRESTRICTED = ANDROID MAY HOLD THE TIMED PASSES BACK, and nothing in eusync runs to notice
                    // (Jim, 2026-12-21: say so and offer the page, as eumail does). Asking whether costs no
                    // permission; the button opens Android's own page for eusync, where Battery is. Shown only
                    // when it applies.
                val batteryCtx = LocalContext.current
                val heldBack by produceState(false) {
                    while (true) {
                        value = runCatching {
                            batteryCtx.getSystemService(android.os.PowerManager::class.java)
                                ?.isIgnoringBatteryOptimizations(batteryCtx.packageName) == false
                        }.getOrDefault(false)
                        kotlinx.coroutines.delay(5_000)
                    }
                }
                if (heldBack) {
                    Hint("Android may hold eusync back while the phone rests: its battery use is not set to Unrestricted, so the passes every 15 minutes can come late.")
                    TextButton(onClick = {
                        runCatching {
                            batteryCtx.startActivity(
                                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${batteryCtx.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }) { EuLabel("Open eusync's page in Android settings") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (paused) "Paused: nothing runs on its own" else "Runs on its own",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Hint(
                            if (paused) {
                                "The timers are off until you switch this back on. The " +
                                    "two buttons above still work."
                            } else "Every 15 minutes for recent changes; a proper check overnight.",
                        )
                    }
                    EuSwitch(checked = !paused, onCheckedChange = { onSetPaused(!it) })
                }
                Hint(
                    "Quick sync exchanges just what changed recently: a few " +
                        "seconds, and it runs on its own every so often too. " +
                        "A full check compares every file here and in the folder; use it " +
                        "when you want to be certain nothing is missing.",
                )
                Hint(
                    "Private: carried only between your own devices, never shared.",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onChangeCarrier) {
                        EuLabel("Change who carries it…",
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
                        EuLabel(
                            if (confirmStopCarry) "Tap again to stop" else "Stop carrying…",
                            style = MaterialTheme.typography.labelSmall,
                            color = EuColors.OnSurfaceMuted,
                        )
                    }
                }
                // What the second tap does, said under the button: a label
                // is one line (docs/FAMILY_UI.md), the explanation is text.
                if (confirmStopCarry) Hint("Stops syncing only; your record stays.")
            }
        }

        // ── Anything the record needs you to settle ─────────────────────
        // Part of the record, not a peer of it: a conflict is an OUTCOME of
        // backing up, so it belongs under the thing it happened to rather
        // than above it. Still unmissable when it matters, because it only
        // appears when something genuinely needs a person.

        // ── Shared rooms: ONE compact section, quiet until used — most
        // users arrive for their record; rooms are the later, social layer.
        Text("Shared rooms", style = MaterialTheme.typography.titleMedium,
            color = EuColors.OnSurfaceWarm)
        if (roomEntries.isEmpty()) {
            Hint(
                "Optional, whenever you want them: share one of your eumeter " +
                    "rooms with someone, or join theirs with an invite. Rooms " +
                    "always live inside eumeter: eusync just carries them.",
            )
        }
        if (roomEntries.any { it.mirrored }) {
            FilledTonalButton(onClick = onSyncAll, modifier = Modifier.fillMaxWidth()) {
                EuLabel("Sync all rooms")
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
                if (room.lastSyncNote.isNotBlank() || room.lastSyncAt > 0L) {
                    Hint(
                        com.eumeter.eusync.core.SyncNote.lastCarriedLine(
                            room.lastSyncAt, room.lastSyncNote, System.currentTimeMillis(),
                        ),
                    )
                }
                // THIS ROOM ALONE, both speeds — every shared room, however
                // it is shared. A room shared in place is carried through
                // the record's mirror, scoped to its own folder; it needs
                // the record carried here to have anywhere to go.
                if (room.mirrored || mainEntry?.mirrored == true) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { onSyncRoom(room, false) }) {
                            EuLabel("Quick sync", style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = { onSyncRoom(room, true) }) {
                            EuLabel("Full check", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(
                onClick = { showShare = true },
                modifier = Modifier.weight(1f),
            ) { EuLabel("Share a room") }
            FilledTonalButton(
                onClick = { showJoin = true },
                modifier = Modifier.weight(1f),
            ) { EuLabel("Join a room") }
        }

        // ── Quiet maintenance (power users; invisible until needed) ──
        // Devices lives down here with the other occasional things. It is a
        // reference — "what is connected" — not something demanding action,
        // so it does not belong at the top competing with the record.
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Devices", style = MaterialTheme.typography.titleMedium)
                    Hint(
                        if (deviceCount > 0) {
                            "$deviceCount of your devices " +
                                "${if (deviceCount == 1) "writes" else "write"} to your record."
                        } else {
                            "Everything that carries your record, by name."
                        },
                    )
                }
                TextButton(onClick = onOpenDevices) { EuLabel("See them") }
            }
        }

        // The question people bring to eusync: "can it sync more than my
        // record?" Answered on one page (WhatSyncedScreen), found here.
        SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("What gets synced", style = MaterialTheme.typography.titleMedium)
                    Hint("Your record, and what your other eu apps can add to it or have carried.")
                }
                TextButton(onClick = onOpenWhatSynced) { EuLabel("See") }
            }
        }


        run {
            Spacer(Modifier.height(6.dp))
            // ONE FLOWING ROW, not two fixed ones. Four text buttons never
            // fitted a phone's width: the Row squeezed each button, its
            // label wrapped inside the button and words broke in half
            // ("Change eumeter / folder", "Connec / tion"). A FlowRow moves
            // whole buttons onto the next line instead, and each label is
            // held to one unbroken line so a button is always readable.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FootLink("Sync history") { showSyncLog = true }
                // Same place, same words as the desktop window's bottom row.
                FootLink(
                    "Conflicts" + (if (conflictsWaiting > 0) " ($conflictsWaiting)" else ""),
                    color = if (conflictsWaiting > 0) EuColors.AmberGlow else EuColors.OnSurfaceMuted,
                    onClick = onOpenConflicts,
                )
                FootLink("Names & identity") { showIdentity = true }
                FootLink("Change eumeter folder", onClick = onChangeBaseFolder)
                FootLink("Switch Google account", onClick = onSwitchAccount)
                FootLink("Connection check", onClick = onConnCheck)
                // "Drive sharing test" is a developer's experiment: Settings ›
                // Checks › Diagnostics only.
            }
        }
    }

    if (showJoin) {
        JoinDialog(
            defaultYourName = defaultYourName,
            initialText = joinInitial,
            onDismiss = { showJoin = false; joinInitial = "" },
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
        // Handed a room by eumeter: land on its confirm step directly.
        var picked by remember {
            mutableStateOf(sharePick?.let { want -> candidates.firstOrNull { sameRoom(it, want) } })
        }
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
                                    "room in eumeter first: it appears here by itself.",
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
                            EuLabel("On a server instead (WebDAV)",
                                style = MaterialTheme.typography.labelSmall)
                        }
                        Hint("A server needs no accounts for joiners.")
                    } else {
                        // THE SERIOUS CHOICE, said plainly and up front.
                        if (leavesPersonal) {
                            Text(
                                "“${picked}” is currently kept in your personal record " +
                                    "as well. Sharing TAKES IT OUT of your personal " +
                                    "data: from then on this room's content lives only " +
                                    "in the room, visible to everyone you share it with. " +
                                    "Nothing already recorded is deleted, but it stops " +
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
                                    "“$parentPath” can reach it already: that is what " +
                                    "being inside means. This invite ADDS people who " +
                                    "get “$leaf” and nothing above it: not " +
                                    "“$parentPath”, not your record.",
                            )
                            if (!recordOnDrive) {
                                Hint(
                                    "On your own server there is no member list to " +
                                        "check later: whoever holds this invite is in. " +
                                        "On Google Drive you can see and remove members " +
                                        "per room.",
                                )
                            }
                        } else {
                            Hint(
                                "This room's folder becomes reachable by whoever you " +
                                    "give the invite to. Your record and your other " +
                                    "rooms stay private: they are never part of it.",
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
                            label = { EuLabel("Your name in this room") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Hint(
                            if (defaultYourName.isBlank()) {
                                "Pseudonym here, full name there: each room keeps " +
                                    "its own name for you."
                            } else {
                                "Filled in from your default name. Change it here to " +
                                    "go by something else in this room only."
                            },
                        )
                        // No default yet? Offer to make this one it, so every
                        // later room fills in by itself.
                        if (defaultYourName.isBlank() && yourName.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                EuSwitch(checked = saveAsDefault,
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
                                    "Tap-to-share needs your record carried on Drive, " +
                                        "or host the room on a server instead."
                                } else {
                                    "Your record lives on your own server, so a shared " +
                                        "room gets its OWN server folder and credentials. " +
                                        "The record's stay yours alone."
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
                        EuLabel(
                            if (leavesPersonal) "Share: take it out of personal"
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
                }) { EuLabel(if (picked != null) "Back" else "Cancel") }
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
    // ── Settings: full control ───────────────────────────────────────────
    // Everything here already existed on home (the switch in the record's
    // card, the links at the foot); this gathers it where the gear's "Open
    // settings" leads, in the family's settings rows. Home keeps its own.
    // SETTINGS, ORGANISED (FAM-6, 2026-11-23): the family's settings pages
    // (eu-look EuSettings): a few groups with an icon and one line of what is
    // inside, a search over every setting, a page per group. Every row is the
    // one that stood in the single column before: none removed, none renamed.
    // Appearance (one row) shares a page with the checks.
    if (settingsOpen) {
        val pages = settingsPages
        BackHandler { if (!pages.back()) onSettingsOpen(false) }
        val gap = @Composable { Spacer(Modifier.height(20.dp)) }
        val trackedCtx = LocalContext.current
        val eumeterHere = com.eumeter.seam.EuSeam.installed(trackedCtx, com.eumeter.common.EuApps.EUMETER)
        val groups: List<EuSettingsGroup> = listOfNotNull(
            if (mainEntry == null) null else EuSettingsGroup(
                "record", "Your record", "Runs on its own, Wi-Fi only, Quick sync, Full check.", Icons.Outlined.Refresh,
                listOf(
                    EuSetting("Runs on its own", "pause paused automatic every 15 minutes overnight"),
                    EuSetting("Full check on Wi-Fi only", "mobile data overnight"),
                    EuSetting("Quick sync", "sync now recent changes"), EuSetting("Full check", "compare every file"),
                    EuSetting("What gets synced", "other apps weather places backups carry eusuite what is synced"),
                ),
            ) {
                EuSection("Your record")
                EuSettingAnchor("Runs on its own") {
                    EuSwitchRow(
                        "Runs on its own", !paused, { onSetPaused(!it) },
                        about = if (paused) "Paused: nothing runs on its own until this is back on. Quick sync and Full check still work."
                        else "Every 15 minutes for recent changes; a proper check overnight.",
                    )
                }
                EuSettingAnchor("Full check on Wi-Fi only") {
                    val wifiCtx = LocalContext.current
                    var wifiOnly by remember { mutableStateOf(EusyncStore.get(wifiCtx).wifiOnlyFullCheck) }
                    EuSwitchRow(
                        "Full check on Wi-Fi only", wifiOnly,
                        { wifiOnly = it; EusyncStore.get(wifiCtx).wifiOnlyFullCheck = it },
                        about = if (wifiOnly) "The overnight check waits for Wi-Fi. Quick syncs still use mobile data; a Full check pressed here always runs."
                        else "The overnight check may use mobile data.",
                    )
                }
                EuSettingAnchor("Quick sync") { EuNavRow("Quick sync", onClick = { onSettingsOpen(false); onQuickSync() }, about = "Exchanges what changed recently: a few seconds.") }
                EuSettingAnchor("Full check") { EuNavRow("Full check", onClick = { onSettingsOpen(false); onSyncRecord() }, about = "Compares every file here and in the folder.") }
                EuSettingAnchor("What gets synced") { EuNavRow("What gets synced", onClick = onOpenWhatSynced, about = "Your record, and what other eu apps add to it or have carried.") }
            },
            EuSettingsGroup(
                "happened", "What has happened", "Sync history, conflicts, devices" + (if (eumeterHere) ", what is recorded." else "."), Icons.AutoMirrored.Outlined.List,
                listOf(
                    EuSetting("Sync history", "log runs carried"), EuSetting("Conflicts", "two versions"), EuSetting("Devices", "phones computers revoke"),
                ) + (if (eumeterHere) listOf(EuSetting("What is recorded", "tracked data kinds switches eumeter")) else emptyList()),
            ) {
                EuSection("What has happened")
                EuSettingAnchor("Sync history") { EuNavRow("Sync history", onClick = { showSyncLog = true }) }
                EuSettingAnchor("Conflicts") {
                    EuNavRow(
                        "Conflicts" + (if (conflictsWaiting > 0) " ($conflictsWaiting)" else ""), onClick = onOpenConflicts,
                        about = "Files that ended up with two versions; nothing is deleted.",
                    )
                }
                EuSettingAnchor("Devices") { EuNavRow("Devices" + (if (deviceCount > 0) " ($deviceCount)" else ""), onClick = onOpenDevices) }
                // eumeter's "What is recorded" (docs/TRACKED.md): every kind of data the eu apps keep or send, with its switch
                if (eumeterHere) EuSettingAnchor("What is recorded") {
                    EuNavRow(
                        "What is recorded",
                        onClick = { com.eumeter.seam.EuSeam.open(trackedCtx, com.eumeter.common.EuLink(com.eumeter.common.EuApps.EUMETER.name, "page", "tracked")) },
                        about = "In eumeter: every kind of data the eu apps keep or send, each with its switch.",
                    )
                }
            },
            EuSettingsGroup(
                "nearby", "Nearby", "This phone and your computer, over Bluetooth: links, clipboard, files.", Icons.Outlined.Share,
                // found by what is on the page, never by the page's own name again
                listOf(EuSetting("Link with your computer", "bluetooth pair code")) +
                    com.eumeter.common.LinkFrames.CHANNELS.map { EuSetting(com.eumeter.common.LinkFrames.label(it), "nearby bluetooth computer") },
                // the page itself, said once: no heading "Nearby" and no row "Nearby" under the bar's "Nearby"
            ) { com.eumeter.eusync.nearby.NearbyBody() },
            EuSettingsGroup(
                "names", "Names and places", "Your name and this device's, the eumeter folder, the Google account.", Icons.Outlined.Person,
                listOf(
                    EuSetting("Names & identity", "your name rooms device name"), EuSetting("Change eumeter folder", "base folder location"),
                    EuSetting("Switch Google account", "Drive sign in signed"),
                ),
            ) {
                EuSection("Names and places")
                EuSettingAnchor("Names & identity") { EuNavRow("Names & identity", onClick = { showIdentity = true }, about = "Your name in rooms, and this device's name.") }
                EuSettingAnchor("Change eumeter folder") { EuNavRow("Change eumeter folder", onClick = { onSettingsOpen(false); onChangeBaseFolder() }) }
                EuSettingAnchor("Switch Google account") { EuNavRow("Switch Google account", onClick = { onSettingsOpen(false); onSwitchAccount() }, about = accountName?.let { "Signed in: $it" }) }
            },
            EuSettingsGroup(
                "more", "Appearance and checks", "Colour tones, the connection check, diagnostics.", Icons.Outlined.Build,
                listOf(
                    EuSetting("Appearance", "colour tones theme"), EuSetting("Connection check", "network internet reach Drive"),
                    EuSetting("Diagnostics", "Drive sharing test build time developer"),
                ),
            ) {
                EuSettingAnchor("Appearance") {
                    EuSection("Appearance")
                    com.eumeter.look.EuTonesRow()
                }
                gap()
                EuSection("Checks")
                // What these find is said on home (its status lines), so they go back there.
                EuSettingAnchor("Connection check") { EuNavRow("Connection check", onClick = { onSettingsOpen(false); onConnCheck() }) }
                // DEVELOPER LEFTOVERS, FOLDED: the Drive sharing experiment
                // and the build time are for someone diagnosing eusync,
                // never in front of everyone (walkthrough 2026-11-21).
                EuSettingAnchor("Diagnostics") {
                    var diagnosticsOpen by remember { mutableStateOf(false) }
                    Spacer(Modifier.height(12.dp))
                    com.eumeter.look.EuFoldHeader("Diagnostics", count = 2, isOpen = diagnosticsOpen) {
                        diagnosticsOpen = !diagnosticsOpen
                    }
                    if (diagnosticsOpen) {
                        EuNavRow("Drive sharing test", onClick = { onSettingsOpen(false); onShareTest() })
                        Text(
                            "build ${com.eumeter.eusync.BuildConfig.BUILD_TIME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = EuColors.OnSurfaceMuted,
                        )
                    }
                }
            },
        )
        Surface(Modifier.fillMaxSize(), color = EuColors.BackgroundDeep) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                EuSettingsPages(groups, pages, onBack = { onSettingsOpen(false) })
            }
        }
    }

    if (showSyncLog) SyncHistoryDialogs(events = syncLog(), onDismiss = { showSyncLog = false })

    if (showIdentity) {
        var userDraft by remember { mutableStateOf(defaultYourName) }
        var deviceDraft by remember { mutableStateOf(deviceNameValue) }
        AlertDialog(
            onDismissRequest = { showIdentity = false },
            title = { Text("Names & identity") },
            text = {
                Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                    Hint(
                        "Names live here in eusync: eumeter itself stays " +
                            "nameless. The default name is what rooms suggest; " +
                            "every room can override it with its own.",
                    )
                    OutlinedTextField(
                        value = userDraft,
                        onValueChange = { userDraft = it },
                        label = { EuLabel("Your name (default for rooms)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = deviceDraft,
                        onValueChange = { deviceDraft = it },
                        label = { EuLabel("Device name (shown on your other devices)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveIdentity(userDraft, deviceDraft)
                    showIdentity = false
                }) { EuLabel("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showIdentity = false }) { EuLabel("Cancel") }
            },
        )
    }
}


/**
 * EVERY run, not just the last: a success must never erase the failure
 * before it, and the user has to be able to catch up on what happened.
 * One composable for the home screen (every surface) and a room's own
 * screen (that room only) — the same history, the same words.
 */
@Composable
internal fun SyncHistoryDialogs(
    events: List<EusyncStore.SyncEvent>,
    onDismiss: () -> Unit,
    title: String = "Sync history",
) {
    var openEvent by remember { mutableStateOf<EusyncStore.SyncEvent?>(null) }
    var showRunLog by remember { mutableStateOf(false) }
    run {
        AlertDialog(
            onDismissRequest = { onDismiss() },
            title = { Text(title) },
            text = {
                if (events.isEmpty()) {
                    Hint("Nothing carried yet.")
                } else {
                    // COPYABLE, all of it — headings, timestamps, summaries.
                    // Text that cannot be selected cannot be searched or
                    // pasted back to anyone (Jim: everything copyable).
                    // Taps still open a row; a long press selects.
                    androidx.compose.foundation.text.selection.SelectionContainer {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // The eumeter record and shared rooms are both
                        // carried and both logged. Group by surface so the
                        // record's own history is findable instead of
                        // interleaved with every room's timer ticks.
                        val bySurface = events.groupBy { it.room }
                        val order = bySurface.keys.sortedBy { name ->
                            // The record first — it is the thing most
                            // people opened this screen to check.
                            if (name.contains("record", ignoreCase = true)) "" else name.lowercase()
                        }
                        order.forEach { surface ->
                            val rows = bySurface[surface].orEmpty()
                            Text(
                                surface,
                                style = MaterialTheme.typography.labelMedium,
                                color = EuColors.OnSurfaceMuted,
                            )
                            Hint(
                                rows.firstOrNull()?.let { newest ->
                                    "last checked " + java.text.SimpleDateFormat(
                                        com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), java.util.Locale.getDefault(),
                                    ).format(
                                        java.util.Date(
                                            if (newest.lastAt > 0) newest.lastAt else newest.at,
                                        ),
                                    )
                                } ?: "",
                            )
                        rows.forEach { e ->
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
                                    // The surface is the group heading, so
                                    // the row says WHEN, HOW LONG, and — the
                                    // moment there is more than one device —
                                    // WHICH ONE did it.
                                    java.text.SimpleDateFormat(com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), java.util.Locale.getDefault())
                                        .format(java.util.Date(e.at)) +
                                        // A ROW THAT STANDS FOR SEVERAL QUIET RUNS SAYS FROM WHEN TO WHEN. It showed
                                        // the first run's time alone, so an afternoon of passes that found nothing
                                        // read as one pass and then silence (Jim, 2026-12-21).
                                        (if (e.repeats > 1 && e.lastAt > e.at) " to " + java.text.SimpleDateFormat(
                                            com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), java.util.Locale.getDefault(),
                                        ).format(java.util.Date(e.lastAt)) else "") +
                                        (if (e.device.isNotBlank()) " · ${e.device}" else "") +
                                        (if (e.tookMs > 0) " · ${"%.1f".format(e.tookMs / 1000.0)}s" else ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EuColors.OnSurfaceMuted,
                                )
                                Text(
                                    // Rendered from the run's counts, not a
                                    // stored sentence — so this line and the
                                    // detail view can never disagree.
                                    e.displayNote(),
                                    style = MaterialTheme.typography.bodySmall,
                                    // The note already says "failed:" — the
                                    // colour need not shout it too.
                                    color = if (e.ok) EuColors.OnSurfaceWarm
                                    else EuColors.OnSurfaceMuted,
                                    maxLines = 2,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                )
                            }
                        }
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onDismiss() }) { EuLabel("Close") }
            },
            // EVERY RUN, ONE PLAIN LINE EACH (RunLog): also the runs that stepped aside or were held back, which
            // the history above cannot show.
            dismissButton = {
                TextButton(onClick = { showRunLog = true }) { EuLabel("Every run") }
            },
        )
    }

    if (showRunLog) {
        val logCtx = LocalContext.current
        val text = remember { RunLog.text(logCtx).ifBlank { "No run has been logged yet. Every run from now on is written here." } }
        AlertDialog(
            onDismissRequest = { showRunLog = false },
            title = { Text("Every run") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Hint("One line per run and per ask that did not become a run: its kind, whether it looked in the folder, what it took and sent, and why it stepped aside. File names and counts only. Newest last.")
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState(Int.MAX_VALUE))) {
                            Text(text, style = MaterialTheme.typography.labelSmall, color = EuColors.OnSurfaceMuted)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRunLog = false }) { EuLabel("Close") } },
            dismissButton = {
                TextButton(onClick = {
                    runCatching {
                        logCtx.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_SUBJECT, "eusync: every run")
                                    .putExtra(Intent.EXTRA_TEXT, RunLog.text(logCtx, lines = 1500)),
                                "Send the list of runs",
                            ),
                        )
                    }
                }) { EuLabel("Send") }
            },
        )
    }

    openEvent?.let { e ->
        AlertDialog(
            onDismissRequest = { openEvent = null },
            title = { Text(if (e.ok) "What this carry did" else "Didn't carry") },
            text = {
                // Every line here is copyable — paths, digest, timings.
                androidx.compose.foundation.text.selection.SelectionContainer {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Hint(
                        java.text.SimpleDateFormat(
                            com.eumeter.look.EuClock.pattern("EEEE yyyy/MM/dd HH:mm:ss", "EEEE yyyy/MM/dd"), java.util.Locale.getDefault(),
                        ).format(java.util.Date(e.at)) + " · " + e.room +
                            (if (e.device.isNotBlank()) " · on ${e.device}" else "") +
                            (if (e.tookMs > 0) " · took ${"%.1f".format(e.tookMs / 1000.0)}s" else ""),
                    )
                    // A folded row stands for several runs — say how many
                    // and over what span, or the single timestamp above
                    // would misrepresent it.
                    if (e.repeats > 1) {
                        Hint(
                            "${e.repeats} consecutive runs with the same result, " +
                                "most recently " +
                                java.text.SimpleDateFormat(
                                    com.eumeter.look.EuClock.pattern("EEEE yyyy/MM/dd HH:mm:ss", "EEEE yyyy/MM/dd"), java.util.Locale.getDefault(),
                                ).format(java.util.Date(if (e.lastAt > 0) e.lastAt else e.at)) +
                                ". Runs that carried something are never folded together.",
                        )
                    }
                    if (!e.ok) {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(
                                e.note,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Hint(
                            "eusync keeps trying on its own schedule: nothing " +
                                "recorded is lost while a carry is owed.",
                        )
                    }
                    // THE POINT OF OPENING AN ENTRY: which files, not the
                    // same count again.
                    //
                    // Each section takes its HEADLINE COUNT from the run's
                    // own counter and its list from the stored paths. Those
                    // two can legitimately differ — the paths are capped per
                    // run, and old entries have none — so the section says
                    // so out loud instead of letting an empty list read as
                    // "nothing happened". That mismatch is exactly what made
                    // an entry claim "pushed 2" and "nothing needed moving"
                    // at the same time.
                    @Composable
                    fun files(
                        label: String,
                        paths: List<String>,
                        count: Int,
                        tint: androidx.compose.ui.graphics.Color,
                    ) {
                        val shown = if (count >= 0) count else paths.size
                        if (shown == 0 && paths.isEmpty()) return
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "$label ($shown)",
                                style = MaterialTheme.typography.labelMedium,
                                color = tint,
                            )
                            paths.take(60).forEach { p ->
                                // WHAT it was, then the path underneath. A
                                // journal file is named after an install id,
                                // so the path alone is the least useful true
                                // thing this could show.
                                Text(
                                    com.eumeter.eusync.core.ChangeSummary.describePath(p),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EuColors.OnSurfaceWarm,
                                )
                                Text(
                                    p,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EuColors.OnSurfaceMuted,
                                )
                            }
                            when {
                                paths.size > 60 -> Hint("+ ${paths.size - 60} more not listed")
                                // Counted more than we kept names for.
                                shown > paths.size && paths.isNotEmpty() ->
                                    Hint("+ ${shown - paths.size} more: the list is capped at 200 per run")
                                shown > 0 && paths.isEmpty() ->
                                    Hint("File names weren't kept for this run")
                            }
                        }
                    }
                    if (e.ok) {
                        // WHAT IT WAS, before which files it was in. The file
                        // list describes the transport; this describes the
                        // day. Same shared reader as the desktop, so both
                        // devices word a sync identically.
                        e.digest?.let { d ->
                            Text(
                                "Changes",
                                style = MaterialTheme.typography.labelSmall,
                                color = EuColors.OnSurfaceMuted,
                            )
                            Text(
                                d,
                                style = MaterialTheme.typography.bodySmall,
                                color = EuColors.OnSurfaceWarm,
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        files("Brought down to this device", e.pulled, e.pulledCount, EuColors.AmberGlow)
                        files("Sent up from this device", e.pushed, e.pushedCount, EuColors.AmberGlow)
                        files(
                            "Removed (already gone elsewhere)",
                            e.deleted, e.deletedCount, EuColors.OnSurfaceMuted,
                        )
                        files("Both versions kept", e.conflicts, e.conflictCount, EuColors.AmberGlow)

                        // One honest sentence when there are no files to
                        // list — and it distinguishes the three reasons.
                        val storedPaths = e.pulled.size + e.pushed.size +
                            e.deleted.size + e.conflicts.size
                        if (e.hasCounts) {
                            com.eumeter.eusync.core.SyncNote.missingPathsReason(
                                e.pulledCount, e.pushedCount, e.conflictCount,
                                e.deletedCount, storedPaths, e.skipped,
                            )?.let { Hint(it) }
                        } else if (storedPaths == 0) {
                            Hint(
                                "This entry was recorded before eusync kept " +
                                    "file-level detail. The summary above is what " +
                                    "it stored: \u201C${e.note}\u201D",
                            )
                        }

                        // What the run cost, for the technically curious —
                        // this screen is several taps deep on purpose.
                        if (e.hasCounts) {
                            Hint(
                                if (e.skipped) {
                                    "Nothing to do: the folder's fingerprint and the " +
                                        "server's listing both matched the last run, so " +
                                        "no listing was needed at all."
                                } else {
                                    // Not "every file was compared" any more: files
                                    // whose size and time still match the last
                                    // agreement are recognised from the listing and
                                    // never opened, so a run costs what CHANGED.
                                    "Checked this device and the folder. Only files that had changed " +
                                        "were opened" +
                                        (
                                            if (e.movedCount > 0) {
                                                ": ${e.movedCount} needed carrying."
                                            } else {
                                                "; none had."
                                            }
                                            )
                                },
                            )
                        }
                    }
                }
                }
            },
            confirmButton = {
                TextButton(onClick = { openEvent = null }) { EuLabel("Close") }
            },
        )
    }

}

/**
 * ONE ROOM'S HISTORY: its own runs, plus every run of another surface that
 * touched THIS room's folder, narrowed to that folder.
 *
 * A room shared IN PLACE has no mirror of its own — it lives at
 * `rooms/<name>/` inside the eumeter record (nested: `rooms/A/rooms/B/`),
 * and the RECORD's run is what carries it. Filtering by surface name alone
 * (`it.room == room.name`) therefore showed such a room an empty history
 * while its files moved every day under the record's entries (2026-09-21).
 * For a borrowed run, only the paths under the room's folder are kept, the
 * counts follow the kept paths, and the digest is cut down to the room's
 * own part (JournalDigest.forRoom) — a room's screen must say what happened
 * in that room, not in the whole record.
 */
internal fun roomHistory(
    events: List<EusyncStore.SyncEvent>,
    room: EusyncStore.Room,
): List<EusyncStore.SyncEvent> {
    val prefix = "rooms/" + room.name.split('/').joinToString("/rooms/") + "/"
    fun inRoom(p: String) = p.startsWith(prefix, ignoreCase = true)
    return events.mapNotNull { e ->
        when {
            e.room == room.name -> e
            e.room.isNotBlank() && (e.pulled + e.pushed + e.deleted + e.conflicts).any(::inRoom) -> {
                val pulled = e.pulled.filter(::inRoom)
                val pushed = e.pushed.filter(::inRoom)
                val deleted = e.deleted.filter(::inRoom)
                val conflicts = e.conflicts.filter(::inRoom)
                e.copy(
                    pulled = pulled, pushed = pushed, deleted = deleted, conflicts = conflicts,
                    pulledCount = pulled.size, pushedCount = pushed.size,
                    deletedCount = deleted.size, conflictCount = conflicts.size,
                    digest = e.digest?.let { com.eumeter.eusync.core.JournalDigest.forRoom(it, room.name) },
                )
            }
            else -> null
        }
    }
}

/** One footer link — a single unbroken line, so a button is always readable. */
@Composable
private fun FootLink(label: String, color: Color = EuColors.OnSurfaceMuted, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        EuLabel(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
internal fun StatusLines(busy: String?, error: String?, queuedNote: String? = null) {
    val stopCtx = androidx.compose.ui.platform.LocalContext.current
    busy?.let {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            // STOP, not "stop carrying": a run in flight can be asked to
            // stop at its next safe point (between files), losing nothing
            // — the next run carries on from where this one left off.
            if (RoomSync.runningSince != 0L) {
                TextButton(onClick = { EusyncWorker.stopAll(stopCtx) }) {
                    EuLabel(
                        if (com.eumeter.eusync.core.SyncInterrupt.isRequested) "Stopping…" else "Stop",
                        style = MaterialTheme.typography.labelSmall,
                        color = EuColors.OnSurfaceMuted,
                    )
                }
            }
        }
    }
    queuedNote?.let { Hint(it) }
    error?.let {
        // NEUTRAL, AND COPYABLE. Red on near-black read as an alarm for
        // what is usually "no network right now" (Jim: "looks terribly
        // alarming, should be neutral stuff"); and a message that cannot
        // be selected cannot be searched, reported, or pasted back to
        // anyone — the desktop has had that rule from the start.
        androidx.compose.foundation.text.selection.SelectionContainer {
            Text(it, color = EuColors.OnSurfaceWarm, style = MaterialTheme.typography.bodySmall)
        }
    }
}


// ── Room screen ──────────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomScreen(
    room: EusyncStore.Room,
    busy: String?,
    error: String?,
    initialShowInvite: Boolean,
    /** Files kept in BOTH versions because two devices changed them at
     *  once. Shown by name — a count alone hides what happened. */
    conflictPaths: List<String>,
    onOpenConflicts: () -> Unit,
    onClearConflicts: () -> Unit,
    defaultYourName: String,
    onSetYourName: (String) -> Unit,
    onBack: () -> Unit,
    /** THIS ROOM ONLY, both speeds — never the whole record. */
    onQuickSync: () -> Unit,
    onFullCheck: () -> Unit,
    /** Every run this device has made; the screen shows this room's. */
    syncLog: () -> List<EusyncStore.SyncEvent>,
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

    // THE FAMILY'S PAGE (docs/FAMILY_UI.md): the bar (back arrow, the
    // room's name) stays put; the content scrolls under it in the 16 dp
    // gutter. (The body below keeps its old indent on purpose.)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
    EuTopBar(room.name, onBack = onBack)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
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
        if (room.kind != "main") {
            // Who holds the data — no digging required.
            Hint(
                when {
                    room.recipe == "gdrive" && room.hosting ->
                        "Lives in YOUR Google Drive: you own the data; members " +
                            "reach only this room's folder, nothing else."
                    room.recipe == "gdrive" ->
                        "Lives in the host's Google Drive: they hold the room's " +
                            "files; your own copy stays inside your eumeter."
                    room.hosting ->
                        "Lives on the server you set up: whoever runs that server " +
                            "holds the room's files."
                    else ->
                        "Lives on the host's server: whoever runs it holds the " +
                            "room's files; your own copy stays inside your eumeter."
                },
            )
        }
        StatusLines(busy, error)

        // ── Carrying ──────────────────────────────────────────────────────
        SectionCard {
            // TWO SPEEDS, FOR THIS SURFACE ONLY — on EVERY room's screen,
            // shared in place included (Jim: everything about the room
            // belongs right here, not only on the home list). "Sync now"
            // used to run the whole record, every room included, so
            // pressing it on a room someone was waiting on queued that
            // room behind the personal record's walk. Both buttons carry
            // this room and nothing else, ahead of anything else eusync
            // has queued — the same pair the desktop window offers per
            // room. A room shared in place is carried through the record's
            // mirror scoped to its own folder.
            if (!room.mirrored) Text("Shared in place", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onQuickSync) { EuLabel("Quick sync") }
                TextButton(onClick = onFullCheck) { EuLabel("Full check") }
            }
            if (room.lastSyncNote.isNotBlank() || room.lastSyncAt > 0L) {
                Hint(
                    com.eumeter.eusync.core.SyncNote.lastCarriedLine(
                        room.lastSyncAt, room.lastSyncNote, System.currentTimeMillis(),
                    ),
                )
            }
            Hint(
                when {
                    room.kind == "main" ->
                        "Quick sync carries your recent changes both ways in " +
                            "seconds. A full check compares every file in the record."
                    !room.mirrored ->
                        "This room lives in the same Drive folder your record is " +
                            "carried to; nothing is copied. Quick sync carries this " +
                            "room's folder both ways in seconds (only this room, " +
                            "whatever else is queued) so the people in it get " +
                            "your changes now. A full check compares every file in " +
                            "the room."
                    else ->
                        "Quick sync carries this room's recent changes both ways " +
                            "in seconds: only this room, whatever else is queued. " +
                            "A full check compares every file in the room."
                },
            )
            if (room.kind != "main") {
                TextButton(onClick = onShowDoor) { EuLabel("Show door on home") }
                Hint("Removed the door by accident? That button brings it back.")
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
                    "These files changed on two devices at once, so both versions " +
                        "were saved. The Conflicts area shows what each version " +
                        "says and lets you pick what the file should keep.",
                )
                conflictPaths.forEach { p ->
                    Text(
                        p,
                        style = MaterialTheme.typography.bodySmall,
                        color = EuColors.OnSurfaceWarm,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onOpenConflicts) {
                        EuLabel("Resolve them", color = EuColors.AmberGlow)
                    }
                    // Clears only this room's NOTICE. The files themselves
                    // are untouched — the Conflicts area still finds them,
                    // because it reads the folder rather than this list.
                    TextButton(onClick = onClearConflicts) {
                        EuLabel(
                            "Hide this notice",
                            style = MaterialTheme.typography.labelSmall,
                            color = EuColors.OnSurfaceMuted,
                        )
                    }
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
                        label = { EuLabel("Your name here") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onSetYourName(nameDraft) }) { EuLabel("Save") }
                }
                Hint(
                    "Stamped on what you record in THIS room only: every room " +
                        "keeps its own name for you.",
                )
            }
        }

        // ── Access (Drive hosting only — Drive holds the permissions).
        // NEVER for the record: it has no members, no invites, no access
        // story at all — it is the most personal thing in the system.
        if (room.kind != "main" && room.hosting && room.recipe == "gdrive") {
            DriveAccessCard(room, runJob, driveClient)
            // THE FIXED FILE SET (FixedRoom.kt): every file a joiner will
            // ever need, made by the host. Sharing makes them; this makes
            // them for a room shared before slots existed, and adds more
            // when a room fills up — joiners then pick the new ones.
            var slotsSaid by remember(room.key) { mutableStateOf<String?>(null) }
            SectionCard {
                Text("Joiners' files", style = MaterialTheme.typography.titleMedium)
                Hint(
                    "On Drive, a joiner can only read files you made. Each device that " +
                        "joins writes into one of the journal slots this room carries " +
                        "(six to begin with). If a room fills up, add more: anyone " +
                        "already in picks the new files once in Google's chooser.",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        runJob("Preparing the room's files…", {}) {
                            val client = driveClient() ?: throw IllegalStateException("Sign in with Google first.")
                            val made = com.eumeter.eusync.core.FixedRoom.prepare(
                                DriveEndpoint(client.rest, room.key), room.key,
                            )
                            slotsSaid = if (made.isEmpty()) "Everything a joiner needs is already there."
                            else "Made: " + made.joinToString()
                        }
                    }) { EuLabel("Check / prepare", style = MaterialTheme.typography.labelSmall) }
                    TextButton(onClick = {
                        runJob("Adding journal slots…", {}) {
                            val client = driveClient() ?: throw IllegalStateException("Sign in with Google first.")
                            val made = com.eumeter.eusync.core.FixedRoom.addSlots(
                                DriveEndpoint(client.rest, room.key), room.key, 3,
                            )
                            slotsSaid = "Added " + made.joinToString() + ". Joiners pick them once to use them."
                        }
                    }) { EuLabel("Add 3 slots", style = MaterialTheme.typography.labelSmall) }
                }
                slotsSaid?.let { Hint(it) }
            }
        }
        if (room.recipe == "webdav") {
            var showEdit by remember(room.key) { mutableStateOf(false) }
            SectionCard {
                Text(if (room.kind == "main") "Connection" else "Access",
                    style = MaterialTheme.typography.titleMedium)
                if (room.kind != "main") Hint(
                    "Who can reach this room is decided at the server (share expiry, " +
                        "tokens, passwords). The invite below carries the room's " +
                        "credentials, so share it like a key, not like a link.",
                )
                Hint("Server: " + room.endpoint.optString("url"))
                TextButton(onClick = { showEdit = true }) { EuLabel("Edit connection\u2026") }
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
                    EuLabel(if (showInvite) "Hide invite" else "Show invite (code + QR)")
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
                    // SENDING IT IS THE POINT. Copy-a-code asks the host to
                    // find a messenger themselves and paste something that
                    // looks like gibberish; the share sheet is the way a
                    // non-technical person actually passes anything on, and
                    // the message that travels with it explains itself at
                    // the other end.
                    val ctx = LocalContext.current
                    val joinPage = remember {
                        runCatching { ctx.getString(R.string.eusync_join_page) }.getOrDefault("")
                    }
                    val message = remember(code, room.name, room.recipe, joinPage) {
                        InviteCodec.shareMessage(room.name, code, room.recipe, joinPage)
                    }
                    FilledTonalButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND)
                                            .setType("text/plain")
                                            .putExtra(
                                                Intent.EXTRA_SUBJECT,
                                                "Join \u201C${room.name}\u201D on eumeter",
                                            )
                                            .putExtra(Intent.EXTRA_TEXT, message),
                                        "Send the invite",
                                    ),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { EuLabel("Send the invite") }
                    TextButton(onClick = { clipboard.setText(AnnotatedString(message)) }) {
                        EuLabel("Copy invite")
                    }
                    // The code does NOT expire on its own — saying so
                    // plainly beats implying a rotation that doesn't exist.
                    // What actually gates a Drive room is the invite window
                    // above; for WebDAV it's the server's credentials.
                    Hint(
                        if (room.recipe == "gdrive") {
                            "This invite doesn't expire, but it opens nothing by " +
                                "itself: it only names the room. People get in while " +
                                "the invite window (in Access, above) is OPEN, or if " +
                                "you invited them by email. Close the window once " +
                                "everyone is in: members already in keep their " +
                                "access.\n\nOn Drive, whoever you send this to picks " +
                                "the room's files once in Google's own chooser to finish " +
                                "joining, under “Shared with me”, since it lives in " +
                                "your Drive, not theirs. Google requires that, and it " +
                                "is the only step an invite can't do for them."
                        } else {
                            "This code doesn't expire and it CARRIES access to the " +
                                "room: treat it like a key, not a link. Send it " +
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
                EuLabel(
                    if (confirmStopShare) "Tap again to stop sharing" else "Stop sharing this room…",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            // The second tap's consequences, under the button rather than
            // inside it: a label is one line (docs/FAMILY_UI.md).
            if (confirmStopShare) Hint(
                "Stops sharing. The room becomes private to you " +
                    "again and everything you recorded stays. People already " +
                    "given the invite keep whatever copy they synced, so " +
                    "close the invite window above too if it's open.",
            )
        }

        var confirmLeave by remember(room.key) { mutableStateOf(false) }
        if (room.kind != "main") {
        TextButton(onClick = { if (confirmLeave) onLeaveRoom() else confirmLeave = true }) {
            EuLabel(
                if (confirmLeave) "Tap again to leave" else "Leave room…",
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (confirmLeave) Hint(
            "Leaves the room in eumeter too. What you recorded " +
                "stays yours; the room lives on for the others.",
        )
        }
        TextButton(onClick = { if (confirmRemove) onRemove() else confirmRemove = true }) {
            EuLabel(
                when {
                    confirmRemove -> "Tap again to stop carrying"
                    room.kind == "main" -> "Stop carrying my record"
                    else -> "Stop carrying (keep room)"
                },
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (confirmRemove) Hint(
            if (room.kind == "main") {
                "Stops the syncing only. Your record stays " +
                    "on this phone untouched; set carrying up again anytime."
            } else {
                "Stops carrying only; the room stays in eumeter" +
                    if (room.mirrored) " (its folder stays too)." else "."
            },
        )

        // THIS ROOM'S OWN FOOTER — its history and its conflicts, where the
        // home screen keeps the record's. A room's screen used to send you
        // back to the home screen's all-surfaces history to find out what
        // the room did; now the room stands on its own.
        var showSyncLog by remember(room.key) { mutableStateOf(false) }
        Spacer(Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            FootLink("Sync history") { showSyncLog = true }
            FootLink(
                "Conflicts" + (if (conflictPaths.isNotEmpty()) " (${conflictPaths.size})" else ""),
                color = if (conflictPaths.isNotEmpty()) EuColors.AmberGlow else EuColors.OnSurfaceMuted,
                onClick = onOpenConflicts,
            )
            FootLink("Open eumeter") {
                context.packageManager
                    .getLaunchIntentForPackage("com.eumeter.app")
                    ?.let { context.startActivity(it) }
            }
        }
        if (showSyncLog) {
            SyncHistoryDialogs(
                events = roomHistory(syncLog(), room),
                title = "Sync history: ${room.name}",
                onDismiss = { showSyncLog = false },
            )
        }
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
    val inviteCtx = LocalContext.current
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
            }) { EuLabel("Show members & invite window") }
        } else {
            val linkOn = grants!!.any { it.type == "anyone" }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Invite window", style = MaterialTheme.typography.bodyMedium)
                    Hint(
                        if (linkOn) "OPEN: anyone with the invite can join. Close it once " +
                            "everyone is in; members keep access."
                        else "Closed: only listed members can reach the room.",
                    )
                }
                EuSwitch(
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
                        }) { EuLabel("Evict", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            // THE ADDRESS IS A GOOGLE ACCOUNT, so the field knows it is
            // typing one: an email keyboard, and a bare name completes to
            // @gmail.com — the account most people sharing through Drive
            // have. The completed address is shown before anything is
            // sent, so a work or school account is one edit away.
            val pickContact = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult(),
            ) { result ->
                val uri = result.data?.data ?: return@rememberLauncherForActivityResult
                // The picker grants read access to the one row picked, so
                // this needs no contacts permission of its own.
                runCatching {
                    inviteCtx.contentResolver.query(
                        uri,
                        arrayOf(android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS),
                        null, null, null,
                    )?.use { c -> if (c.moveToFirst()) inviteEmail = c.getString(0).orEmpty() }
                }
            }
            val completed = InviteCodec.completeEmail(inviteEmail)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = inviteEmail,
                    onValueChange = { inviteEmail = it },
                    label = { EuLabel("Invite by email") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Email,
                    ),
                    supportingText = if (completed != null && completed != inviteEmail.trim()) {
                        { Text("Will invite $completed") }
                    } else null,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    val email = completed ?: return@TextButton
                    withDrive("Inviting $email…") {
                        it.grantWriter(folderId, email)
                        grants = it.listGrants(folderId)
                    }
                    inviteEmail = ""
                }) { EuLabel("Invite") }
            }
            TextButton(onClick = {
                runCatching {
                    pickContact.launch(
                        Intent(
                            Intent.ACTION_PICK,
                            android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                        ),
                    )
                }
            }) {
                EuLabel("From contacts", style = MaterialTheme.typography.labelSmall,
                    color = EuColors.OnSurfaceMuted)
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
    /** From a tapped link: the invite already in the box. */
    initialText: String = "",
) {
    var text by remember { mutableStateOf(initialText) }
    var yourName by remember { mutableStateOf(defaultYourName) }
    var saveAsDefault by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join a shared room") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Paste the invite the host sent you: a eusync code, a Drive " +
                        "folder link, or a server URL all work.",
                    style = MaterialTheme.typography.bodySmall,
                )
                // Said BEFORE it happens, not discovered as a failure. A
                // Drive join ends with Google asking the user to tap the
                // room; unannounced, that read as the invite not working.
                Hint(
                    "If the room is on Google Drive, the last step is Google's own " +
                        "file chooser. It opens on YOUR Drive, and the room isn't " +
                        "there: open “Shared with me”, then the room's folder. Select " +
                        "data.json, revoked.json and the “journal” folder (tap once, " +
                        "don't open it), then open “journal” and select every file in " +
                        "it. Those picks are what let eusync read the room; an invite " +
                        "can't do it for you, and eusync tells you if anything is missed.",
                )
                // SCAN — the other half of the QR the host is showing.
                // Google's scanner activity does the camera work, so eusync
                // itself never asks for the camera permission.
                val ctx = LocalContext.current
                var scanError by remember { mutableStateOf<String?>(null) }
                FilledTonalButton(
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
                                    scanError = "Couldn't open the scanner. " +
                                        "Paste the invite code instead."
                                }
                        }.onFailure {
                            scanError = "Couldn't open the scanner. " +
                                "Paste the invite code instead."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { EuLabel("Scan the host's QR") }
                scanError?.let {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelSmall,
                            color = EuColors.OnSurfaceWarm,
                        )
                    }
                }
                Text("or paste it:", style = MaterialTheme.typography.labelSmall,
                    color = EuColors.OnSurfaceMuted)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { EuLabel("Invite") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = yourName,
                    onValueChange = { yourName = it },
                    label = { EuLabel("Your name in this room") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Hint(
                    if (defaultYourName.isBlank()) {
                        "Pseudonym here, full name there: this room keeps its own " +
                            "name for you. Change it any time inside the room."
                    } else {
                        "Filled in from your default name. Change it here to go by " +
                            "something else in this room only."
                    },
                )
                if (defaultYourName.isBlank() && yourName.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EuSwitch(checked = saveAsDefault,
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
            Button(onClick = {   // filled: "Join" (FAMILY_UI §10)
                onJoin(text, yourName.trim(), saveAsDefault)
            }) { EuLabel("Join") }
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
    /** A weighty commit (docs/FAMILY_UI.md §10): the confirm is filled. */
    weighty: Boolean = false,
) {
    var name by remember { mutableStateOf(initialName) }
    var url by remember { mutableStateOf(initialUrl) }
    var user by remember { mutableStateOf(initialUser) }
    var secret by remember { mutableStateOf(initialSecret) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                                label = { EuLabel(rn) },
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
            val commit = { if (url.isNotBlank()) onConfirm(name.trim(), url.trim(), user.trim(), secret.trim()) }
            if (weighty) Button(onClick = commit) { EuLabel(confirmLabel) }
            else TextButton(onClick = commit) { EuLabel(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}
