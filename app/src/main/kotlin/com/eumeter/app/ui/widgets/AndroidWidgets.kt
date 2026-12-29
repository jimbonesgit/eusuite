package com.eumeter.app.ui.widgets

import androidx.compose.ui.graphics.toArgb
import androidx.compose.material.icons.outlined.Category
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.BrightnessHigh
import androidx.compose.material.icons.outlined.BrightnessLow
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.eumeter.ui.panel.LocalImageDecoder
import com.eumeter.ui.panel.widgetKindIcon
import com.eumeter.ui.widget.LocalWidgetHost
import com.eumeter.ui.widget.WidgetDisplay
import com.eumeter.ui.widget.WidgetHost
import com.eumeter.ui.widget.WidgetIconMode
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import com.eumeter.ui.widget.normalisedUrl
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One launchable app on this phone. */
data class LaunchableApp(val packageName: String, val label: String)

/** Every app with a launcher entry, by name. Needs the LAUNCHER <queries> in the manifest. */
fun launchableApps(context: Context): List<LaunchableApp> = runCatching {
    val pm = context.packageManager
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { LaunchableApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        // eumeter stays in its own drawer, launcher or not (Jim, 2026-10-30:
        // "still want it to appear on app drawer … just for visuals").
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}.getOrDefault(emptyList())

/**
 * IS [pkg] LAUNCHABLE HERE: it is in the list of apps, or the phone itself says so ([ask], asked once and kept in
 * [asked]). The list alone is not enough: it is last time's until it is read again, so an app put on since then
 * stood as a dead tile whose press said "Choose an app" until the list caught up (Jim, 2026-12-28).
 */
internal fun launchableHere(pkg: String, listed: Set<String>?, asked: MutableMap<String, Boolean>, ask: (String) -> Boolean): Boolean =
    listed?.contains(pkg) == true || asked.getOrPut(pkg) { ask(pkg) }

/** The packages that came or went between two lists of apps; none when there was no list before. */
internal fun appsChanged(before: Set<String>?, now: Set<String>): Set<String> =
    if (before == null) emptySet() else (before - now) + (now - before)

/**
 * The phone's widget actions. Torch state is snapshot state, kept true to
 * the hardware by the camera service's own torch callback — so another
 * app (or the quick settings tile) turning the torch off shows here too.
 *
 * THE BASICS open the phone's default app for their kind (the gallery, the
 * dialler, the browser…) — or a chosen app, when one was picked in the
 * widget's settings. A basic that nothing on this phone answers says so
 * and opens its settings, so one can be chosen.
 */
class AndroidWidgetHost(private val context: Context) : WidgetHost {
    private val cameras = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val torchCamera: String? = runCatching {
        cameras?.cameraIdList?.firstOrNull { id ->
            cameras.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()
    private var torch by mutableStateOf(false)
    /** The app drawer open, with the drawer widget's spec (how it shows). */
    var drawer by mutableStateOf<WidgetSpec?>(null)
    /** Bumped when eumeter is opened from inside eumeter: the "you're here" moment plays. */
    var hereEgg by mutableStateOf(0)
    /** The widget whose settings are open: (metric id, name, spec). */
    var settings by mutableStateOf<Triple<Long, String, WidgetSpec>?>(null)
    /** The brightness slider is up (a tap on the Brightness tile). */
    var brightness by mutableStateOf(false)
    /** A press on a tile whose family app is not on this phone, where euinstaller has it: which one (FamilyAbsentDialog). */
    var absent by mutableStateOf<com.eumeter.common.EuApps.App?>(null)
    /** Set by the home screen while it shows: the drawer's "Put on home" —
     *  one app or several picked at once, each with the name its panel shows. */
    var putOnHome by mutableStateOf<((List<Pair<String, WidgetSpec>>) -> Unit)?>(null)
    /** Set by the home screen: the drawer's "Organise…" — the layer seen whole. */
    var organise by mutableStateOf<(() -> Unit)?>(null)
    private val icons = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
    /** Panel-sized icons (a one-cell tile is all logo), kept apart from the
     *  drawer's small ones so a hundred apps don't cost a hundred big bitmaps. */
    private val panelIcons = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
    private val missingIcons = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** The launchable apps: from the disk cache at once, the live query
     *  soon after, refreshed on each drawer open (Jim, 2026-10-27: "app
     *  drawer takes ages to open on launch"). */
    var apps by mutableStateOf<List<LaunchableApp>?>(null)
    private val appsFile get() = java.io.File(context.cacheDir, "apps.json")
    private val preload = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchCamera) torch = enabled
        }
    }

    /** NOTIFICATION PRESENCE from euhome (Jim, 2026-10-29): the packages
     *  with a notification right now. Re-read whenever euhome says the set
     *  changed; empty when euhome is absent or its access is off. */
    private var notifPackages by mutableStateOf<Set<String>>(emptySet())
    private val notifObserver = object : android.database.ContentObserver(Handler(Looper.getMainLooper())) {
        // euhome announced a change: just READ. Asking it to refresh from
        // here made it announce again — a loop that flickered the dots.
        override fun onChange(selfChange: Boolean) { refreshNotifs(ask = false) }
    }
    private val notifLock = kotlinx.coroutines.sync.Mutex()
    /** Re-reads the set; [ask] first has euhome look again (on resume, start).
     *  One read at a time, so an older answer never lands after a newer one. */
    fun refreshNotifs(ask: Boolean = true) {
        preload.launch {
            notifLock.withLock {
                val now = com.eumeter.app.data.launcher.Euhome.notifPackages(context, ask)
                if (now != notifPackages) notifPackages = now
                refreshOwnNotifs()
            }
        }
    }
    /** Every icon here comes through the launcher's adaptive mask. */
    override val iconsMasked: Boolean get() = true

    /** Other apps' live widgets, hosted by euhome (Android 11+). */
    override val hostsWidgets: Boolean
        get() = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R && euhomeHere
    private val euhomeHere: Boolean by lazy { com.eumeter.app.data.launcher.Euhome.installed(context) }

    @Composable
    override fun HostedWidget(spec: WidgetSpec, modifier: Modifier) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return
        var problem by remember(spec.hostedId) { mutableStateOf<String?>(null) }
        val ctx = androidx.compose.ui.platform.LocalContext.current
        // What shows where the widget is clear: the panel's own colour.
        val ground = com.eumeter.ui.widget.LocalHostedGround.current
            .let { if (it == androidx.compose.ui.graphics.Color.Unspecified) 0 else it.toArgb() }
        Box(modifier) {
            key(spec.hostedId, ground) {
                // The view, for a touch that finds its surface dead (below).
                val shownView = remember { arrayOfNulls<HostedWidgetView>(1) }
                androidx.compose.ui.viewinterop.AndroidView(
                    factory  = { c -> HostedWidgetView(c, spec.hostedId, ground) { problem = it }.also { shownView[0] = it } },
                    modifier = Modifier.fillMaxSize()
                        // TOUCHES REACH THE WIDGET (2026-10-31: "taps don't
                        // seem to access them"): watched after everyone else
                        // has had them, never consumed, handed to euhome. A
                        // press the page or a pager takes (a scroll) or that
                        // becomes a hold (edit mode) is cancelled for the
                        // widget instead.
                        .pointerInput(spec.hostedId) {
                            val holdMs = com.eumeter.ui.gesture.GestureSpec.HOLD_EDIT_MS
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                                val downTime = android.os.SystemClock.uptimeMillis()
                                fun send(action: Int, p: androidx.compose.ui.geometry.Offset) =
                                    com.eumeter.app.data.launcher.Euhome.touchWidget(
                                        ctx, spec.hostedId, action, p.x, p.y, downTime, android.os.SystemClock.uptimeMillis(),
                                        // A press on a widget euhome no longer holds: its surface is
                                        // dead — ask for a new one at once, not on the next return.
                                        onDead = if (action == android.view.MotionEvent.ACTION_DOWN) ({ shownView[0]?.let { v -> v.post { v.recheck() } } }) else null,
                                    )
                                send(android.view.MotionEvent.ACTION_DOWN, down.position)
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Final)
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    val held = android.os.SystemClock.uptimeMillis() - downTime >= holdMs
                                    if (!ch.pressed) {
                                        send(if (held) android.view.MotionEvent.ACTION_CANCEL else android.view.MotionEvent.ACTION_UP, ch.position)
                                        break
                                    }
                                    if (ch.isConsumed || held || ev.changes.count { it.pressed } > 1) {
                                        send(android.view.MotionEvent.ACTION_CANCEL, ch.position)
                                        // Sit out the rest of this press.
                                        while (awaitPointerEvent(PointerEventPass.Final).changes.any { it.pressed }) Unit
                                        break
                                    }
                                    send(android.view.MotionEvent.ACTION_MOVE, ch.position)
                                }
                            }
                        },
                )
            }
            problem?.let {
                Text(
                    it, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                )
            }
        }
    }
    override val notificationDots: Boolean get() = true
    /** The app a widget opens: its chosen package, else the app a BASIC
     *  resolves to right now (Email → whatever handles mail), so a basic
     *  wears its app's dot too (Jim, 2026-10-29: "even once my email is
     *  set up to be gmail, no notif on that"). */
    override fun hasNotification(spec: WidgetSpec): Boolean {
        val pkg = packageOf(spec) ?: return false
        // eumeter's own notifications belong on the panels they are about
        // (metricHasNotification), never on the eumeter app's icon.
        if (pkg == context.packageName) return false
        return pkg in notifPackages
    }

    /** THE SHADE'S SWITCHES (Jim, 2026-11-03), lit when on. The ones a
     *  phone shows anyone (airplane, location, do not disturb, battery
     *  saver, sound) are read here; the ones that take a permission to read
     *  (Wi-Fi, Bluetooth, NFC, mobile data) come from euhome, which holds
     *  it. Absent = can't tell; the panel is a plain shortcut then. */
    private var switches by mutableStateOf<Map<WidgetKind, Boolean>>(emptyMap())
    /** WHAT A TAP SAID IT WOULD BE, shown at once (Jim, 2026-11-09: the
     *  phone's face "does change eventually but slow" — Bluetooth takes a
     *  second or more to come up, and euhome's answer is a process away).
     *  The face wears this until the real read agrees, the flip fails, or
     *  [SETTLE_MS] pass — then the truth shows, whatever it is. */
    private var expected by mutableStateOf<Map<WidgetKind, Boolean>>(emptyMap())
    override fun switchOn(kind: WidgetKind): Boolean? = expected[kind] ?: switches[kind]
    private val switchLock = kotlinx.coroutines.sync.Mutex()
    private val expectedLock = Any()
    private fun expect(kind: WidgetKind, on: Boolean?) = synchronized(expectedLock) {
        expected = if (on == null) expected - kind else expected + (kind to on)
    }
    /** Re-reads every switch: on start, back in front, the shade closing
     *  (the window regains focus), and the system's own change broadcasts
     *  where it sends them to an app without permissions. */
    fun refreshSwitches() {
        preload.launch { readSwitchesLocked() }
    }
    /** The read itself; a truth that matches what a tap promised retires the promise. */
    private suspend fun readSwitchesLocked() = switchLock.withLock {
        val now = readSwitches()
        if (now != switches) switches = now
        synchronized(expectedLock) {
            val settled = expected.filter { (k, v) -> now[k] == v }.keys
            if (settled.isNotEmpty()) expected = expected - settled
        }
    }
    /** After a flip: re-read until the truth catches up, then let it rule. */
    private fun settleSwitch(kind: WidgetKind) {
        preload.launch {
            val until = System.currentTimeMillis() + SETTLE_MS
            while (System.currentTimeMillis() < until) {
                readSwitchesLocked()
                if (expected[kind] == null) return@launch
                kotlinx.coroutines.delay(400)
            }
            expect(kind, null)
            readSwitchesLocked()
        }
    }
    private companion object {
        /** How long a tap's promised state may stand before the real reading takes over. */
        const val SETTLE_MS = 8_000L
    }
    private fun readSwitches(): Map<WidgetKind, Boolean> {
        val out = HashMap<WidgetKind, Boolean>()
        fun put(kind: WidgetKind, read: () -> Boolean) { runCatching(read).onSuccess { out[kind] = it } }
        val cr = context.contentResolver
        put(WidgetKind.AIRPLANE) { android.provider.Settings.Global.getInt(cr, android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) == 1 }
        put(WidgetKind.LOCATION) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P)
                (context.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager).isLocationEnabled
            else @Suppress("DEPRECATION") android.provider.Settings.Secure.getInt(cr, android.provider.Settings.Secure.LOCATION_MODE, 0) != 0
        }
        put(WidgetKind.DND) {
            val f = (context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).currentInterruptionFilter
            f != android.app.NotificationManager.INTERRUPTION_FILTER_ALL && f != android.app.NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        }
        put(WidgetKind.BATTERY) { (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode }
        put(WidgetKind.SOUND) {
            (context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL
        }
        val euhome = com.eumeter.app.data.launcher.Euhome.quickState(context)
        euhome["wifi"]?.let { out[WidgetKind.WIFI] = it }
        euhome["bluetooth"]?.let { out[WidgetKind.BLUETOOTH] = it }
        euhome["nfc"]?.let { out[WidgetKind.NFC] = it }
        euhome["data"]?.let { out[WidgetKind.MOBILE_DATA] = it }
        return out
    }
    private val switchReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { refreshSwitches() }
    }

    /** The reminder metrics with a notification of eumeter's own showing —
     *  read from the app's own active notifications (no access needed). */
    private var ownNotifMetrics by mutableStateOf<Set<Long>>(emptySet())
    override fun metricHasNotification(metricId: Long): Boolean = metricId in ownNotifMetrics
    private fun refreshOwnNotifs() {
        val now = runCatching {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager)
                .activeNotifications
                .mapNotNull { sbn -> sbn.notification.extras.getLong(com.eumeter.app.data.time.OwnNotifications.EXTRA_METRIC, -1L).takeIf { it > 0 } }
                .toSet()
        }.getOrDefault(emptySet())
        if (now != ownNotifMetrics) ownNotifMetrics = now
    }
    private val basicPackages = java.util.concurrent.ConcurrentHashMap<WidgetKind, Pair<Long, String>>()
    /** Bumped when a basic's package lands, so the tiles that asked re-read. */
    private var basicPackagesRev by mutableStateOf(0)
    private val basicRefreshing = java.util.concurrent.ConcurrentHashMap.newKeySet<WidgetKind>()
    /** NEVER A BINDER CALL IN COMPOSITION. This is read while a tile draws
     *  (its notification dot asks which app it stands for). Until 2026-11-06
     *  a 60 s cache meant every basic tile resolved its intent on the main
     *  thread in the first frame back from another app — one PackageManager
     *  round trip each, right when the screen is trying to come back
     *  (Jim: "going home from gmaps everything froze, glitchy for a few
     *  seconds"). Now the answer is whatever is cached — stale for a while
     *  is fine, the default app for a kind seldom changes — and a refresh
     *  runs off the main thread, nudging the tiles when it lands. */
    private fun packageOf(spec: WidgetSpec): String? {
        // a family app a computer chose counts as its phone copy (WidgetSpec.phonePackage)
        if (spec.packageName.isNotBlank()) return spec.packageName
        spec.phonePackage.takeIf { it.isNotBlank() && installed(it) }?.let { return it }
        if (!spec.kind.basic) return null
        basicPackagesRev // subscribe: a refresh landing re-reads this
        val now = System.currentTimeMillis()
        val cached = basicPackages[spec.kind]
        if (cached == null || now - cached.first >= 10 * 60_000L) refreshBasicPackage(spec.kind)
        return cached?.second?.ifBlank { null }
    }
    private fun refreshBasicPackage(kind: WidgetKind) {
        if (!basicRefreshing.add(kind)) return
        preload.launch {
            try {
                val pkg = runCatching {
                    val pm = context.packageManager
                    basicIntents(kind).firstNotNullOfOrNull { intent ->
                        pm.resolveActivity(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
                            ?.activityInfo?.packageName
                            // Not the platform, and not Play services (the Scan QR
                            // basic resolves there): neither is an app whose face
                            // the tile should wear — the themed glyph stays.
                            ?.takeIf { it != "android" && it != "com.google.android.gms" }
                    }
                }.getOrNull() ?: ""
                val before = basicPackages[kind]?.second
                basicPackages[kind] = System.currentTimeMillis() to pkg
                if (before != pkg) basicPackagesRev++
            } finally { basicRefreshing.remove(kind) }
        }
    }

    fun start() {
        runCatching { cameras?.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper())) }
        runCatching {
            context.contentResolver.registerContentObserver(com.eumeter.app.data.launcher.Euhome.NOTIFS_URI, true, notifObserver)
        }
        refreshNotifs()
        runCatching {
            val filter = android.content.IntentFilter().apply {
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
                addAction(android.location.LocationManager.MODE_CHANGED_ACTION)
                addAction(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
                addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                addAction(android.media.AudioManager.RINGER_MODE_CHANGED_ACTION)
                addAction(android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction("android.nfc.action.ADAPTER_STATE_CHANGED")
            }
            androidx.core.content.ContextCompat.registerReceiver(
                context, switchReceiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        // An app put on, brought up to date or taken off while eumeter is open: its icon is read again (packages).
        runCatching {
            val f = android.content.IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED); addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
            androidx.core.content.ContextCompat.registerReceiver(context, packages, f, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        refreshSwitches()
        // A reminder posted or answered in this process: its panels' dots follow.
        ownNotifsJob?.cancel()
        ownNotifsJob = preload.launch {
            com.eumeter.app.data.time.OwnNotifications.changed.collect { kotlinx.coroutines.delay(150); refreshOwnNotifs() }
        }
        // THE DRAWER IS READY BEFORE IT IS ASKED FOR: last time's list from
        // disk in a few ms, then the real query behind it, then the first
        // screenful of icons warmed.
        preload.launch {
            if (apps == null) readCachedApps()?.let { if (apps == null) apps = it }
            val live = loadApps()
            live.take(40).forEach { iconOf(it.packageName) }
        }
    }
    private var ownNotifsJob: kotlinx.coroutines.Job? = null
    fun stop() {
        ownNotifsJob?.cancel()
        runCatching { cameras?.unregisterTorchCallback(torchCallback) }
        runCatching { context.contentResolver.unregisterContentObserver(notifObserver) }
        runCatching { context.unregisterReceiver(switchReceiver) }
        runCatching { context.unregisterReceiver(packages) }
    }

    private fun readCachedApps(): List<LaunchableApp>? = runCatching {
        val arr = org.json.JSONArray(appsFile.readText())
        (0 until arr.length()).map { i -> val o = arr.getJSONObject(i); LaunchableApp(o.getString("p"), o.getString("l")) }
            .takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun writeCachedApps(list: List<LaunchableApp>) = runCatching {
        val arr = org.json.JSONArray()
        list.forEach { arr.put(org.json.JSONObject().put("p", it.packageName).put("l", it.label)) }
        com.eumeter.common.SafeFile.writeText(appsFile, arr.toString())
    }

    /** What this phone does with [kind] by itself, without a link. */
    private fun native(kind: WidgetKind): Boolean = when {
        kind.basic -> true
        kind == WidgetKind.FLASHLIGHT -> torchCamera != null
        kind == WidgetKind.APPS -> true
        kind == WidgetKind.INFO -> true
        // The shade's switches open Android's own panels — every phone has them.
        kind in WidgetKind.quickSettings -> true
        // Power kinds act through euhome when it is there (Euhome.kt);
        // a restart or shutdown is not a thing a phone app can do at all.
        kind == WidgetKind.SCREEN_OFF || kind == WidgetKind.SLEEP || kind == WidgetKind.POWER ||
            kind == WidgetKind.NOTIFICATIONS -> euhomePresent()
        else -> false
    }

    /** Launchable here? Answered from the app list, and for an app the list
     *  does not have, asked once per package and remembered ([launchableHere]):
     *  this runs for every app panel in composition, ON MAIN, and a
     *  package-manager call per panel per frame was 1.3 s of the home's load
     *  after unlock (freeze.log, 2026-10-30). The list refreshes on each
     *  start and drawer open, and what was remembered is asked again then. */
    fun installed(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (pkg == context.packageName) return true   // the list leaves eumeter out
        return launchableHere(pkg, launchableSet(), installedAsked) { context.packageManager.getLaunchIntentForPackage(it) != null }
    }
    private val installedAsked = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    /** [apps] as a set, rebuilt only when the list itself is replaced. */
    @Volatile private var launchable: Pair<List<LaunchableApp>, Set<String>>? = null
    private fun launchableSet(): Set<String>? {
        val list = apps ?: return null
        launchable?.let { (l, set) -> if (l === list) return set }
        return list.mapTo(HashSet()) { it.packageName }.also { launchable = list to it }
    }

    /** euhome installed — asked of the package manager at most every half minute. */
    private var euhomeAt = 0L
    private var euhomeThere = false
    private fun euhomePresent(): Boolean {
        val now = System.currentTimeMillis()
        if (now - euhomeAt > 30_000L) { euhomeThere = com.eumeter.app.data.launcher.Euhome.installed(context); euhomeAt = now }
        return euhomeThere
    }

    override val onPhone: Boolean get() = true
    override var appsRev by mutableStateOf(0)
        private set

    /**
     * WHAT WAS KNOWN OF [pkg] IS FORGOTTEN: its icons, that it had none, that it was not here. A missing icon used to be
     * remembered until eumeter was started again, so an app installed later kept no icon (2026-12-25).
     */
    private fun forget(pkg: String) {
        icons.remove(pkg); panelIcons.remove(pkg); missingIcons.remove(pkg); installedAsked.remove(pkg)
    }
    private val packages = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            forget(i?.data?.schemeSpecificPart ?: return)
            preload.launch { loadApps(); appsRev++ }
        }
    }

    /** [spec]'s package on this phone: its own choice, else the family app it is ([familyApp]). */
    private fun packageHere(spec: WidgetSpec): String = spec.phonePackage.ifBlank { familyApp(spec)?.androidPackage.orEmpty() }

    override fun available(spec: WidgetSpec): Boolean = when (spec.kind) {
        // A family link works where its app is; elsewhere it wears that app's mark, faded.
        WidgetKind.LINK -> familyApp(spec)?.androidPackage?.let { installed(it) } == true
        // A pinned shortcut belongs to the phone that took it.
        WidgetKind.SHORTCUT -> spec.shortcutId.isNotBlank() && installed(spec.packageName)
        // A routine's tile works while its routine is here (record data: every device has it).
        WidgetKind.ROUTINE -> com.eumeter.ui.routine.RoutineTiles.runs(spec.routineUid)
        // A FAMILY APP'S TILE made on a computer opens this phone's copy (WidgetSpec.phonePackage).
        else -> native(spec.kind) || installed(packageHere(spec)) || spec.url.isNotBlank()
    }

    override fun torchOn(): Boolean = torch

    /** An app's icon, from the cache; loads it (on the calling thread) the first time. */
    fun iconOf(pkg: String, px: Int = 96): ImageBitmap? {
        if (pkg.isBlank() || pkg in missingIcons) return null
        val cache = if (px > 96) panelIcons else icons
        cache[pkg]?.let { return it }
        val family = com.eumeter.common.EuApps.byPackage(pkg)
        val bmp = runCatching {
            val d = context.packageManager.getApplicationIcon(pkg)
            // THE EU FAMILY INSIDE EUMETER wears no ground (Jim, 2026-10-29:
            // "the black background version still holds with other launchers
            // and the app store"; here it is just worse): its adaptive icon's
            // FOREGROUND layer alone, drawn at the launcher's scale (the mask
            // shows the middle 72 of the layer's 108), so the logo sits as
            // large as it does everywhere else — on nothing.
            val fg = if (com.eumeter.ui.widget.isEuFamily(pkg) && android.os.Build.VERSION.SDK_INT >= 26 && d is android.graphics.drawable.AdaptiveIconDrawable) d.foreground else null
            if (fg != null) {
                val out = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(out)
                val over = px / 4
                fg.setBounds(-over, -over, px + over, px + over)
                fg.draw(canvas)
                out.asImageBitmap()
            } else family?.let { mark(it, px) } ?: d.toBitmap(px, px).asImageBitmap()
        }.getOrNull() ?: family?.let { mark(it, px) }   // not on this phone: the same drawing, from the marks every eumeter carries
        if (bmp == null) missingIcons.add(pkg) else cache[pkg] = bmp
        return bmp
    }
    /** A family app's mark as its tile wears it, from eumeter's own files (assets family-marks/, scripts/family_icons.py tiles). */
    private fun mark(app: com.eumeter.common.EuApps.App, px: Int): ImageBitmap? = runCatching {
        val b = context.assets.open("family-marks/${app.name}.png").use { android.graphics.BitmapFactory.decodeStream(it) } ?: return null
        (if (b.width == px) b else android.graphics.Bitmap.createScaledBitmap(b, px, px, true)).asImageBitmap()
    }.getOrNull()
    fun cachedIcon(pkg: String): ImageBitmap? = icons[pkg]
    suspend fun loadIcon(pkg: String): ImageBitmap? = icons[pkg] ?: withContext(Dispatchers.IO) { iconOf(pkg) }
    /** The apps on this phone, read now. An app that came or went since the last reading is looked at afresh by its tiles. */
    suspend fun loadApps(): List<LaunchableApp> = withContext(Dispatchers.IO) { launchableApps(context) }
        .also { live ->
            if (live.isEmpty()) return@also
            val changed = appsChanged(launchableSet(), live.mapTo(HashSet()) { it.packageName })
            installedAsked.clear(); apps = live; writeCachedApps(live)
            if (changed.isNotEmpty()) { changed.forEach(::forget); appsRev++ }
        }

    override fun iconFor(spec: WidgetSpec): ImageBitmap? {
        val pkg = packageHere(spec)
        // (a family app's mark is known whether the app is here or not)
        if (!installed(pkg) && familyApp(spec) == null) return null
        return iconOf(pkg, px = 216)
    }

    override fun cachedIconFor(spec: WidgetSpec): ImageBitmap? =
        packageHere(spec).let { pkg -> if (installed(pkg) || familyApp(spec) != null) panelIcons[pkg] else null }

    override fun configure(metricId: Long, name: String, spec: WidgetSpec) {
        val family = familyApp(spec)
        // A routine tile whose routine is gone has nothing to link: say so; its gear removes it.
        if (spec.kind == WidgetKind.ROUTINE) Toast.makeText(context, "This routine no longer exists. Hold the tile to remove it.", Toast.LENGTH_SHORT).show()
        // A family app's tile (made here or on a computer) whose app isn't on this phone: said plainly, as a family link says it.
        // Where euinstaller is installed, the same words with its page of the app one press further; otherwise words that go by themselves.
        else if (family != null && !installed(family.androidPackage.orEmpty())) {
            val pkg = family.androidPackage
            if (pkg != null && context.packageManager.getLaunchIntentForPackage(pkg) != null) {
                // it came since the list was read
                forget(pkg); preload.launch { loadApps(); appsRev++ }
                if (spec.kind == WidgetKind.SHORTCUT) settings = Triple(metricId, name, spec)
                else if (!start(context.packageManager.getLaunchIntentForPackage(pkg))) Toast.makeText(context, "Couldn't open $name", Toast.LENGTH_SHORT).show()
            } else if (com.eumeter.ui.widget.FamilyTiles.offered(family, phone = true, euinstallerHere = installed(com.eumeter.common.EuApps.EUINSTALLER.androidPackage!!))) absent = family
            else Toast.makeText(context, com.eumeter.ui.widget.FamilyTiles.absent(family, phone = true), Toast.LENGTH_SHORT).show()
        }
        else settings = Triple(metricId, name, spec)
    }

    /** euinstaller at [app]'s page; an euinstaller from before it knew the link opens at its front. */
    fun openInEuinstaller(app: com.eumeter.common.EuApps.App) {
        val pkg = com.eumeter.common.EuApps.EUINSTALLER.androidPackage!!
        val page = Intent(Intent.ACTION_VIEW, Uri.parse(com.eumeter.ui.widget.FamilyTiles.page(app).format())).setPackage(pkg)
        if (!startPlain(page) && !startPlain(context.packageManager.getLaunchIntentForPackage(pkg)))
            Toast.makeText(context, "euinstaller could not be opened", Toast.LENGTH_SHORT).show()
    }

    /** The intents a basic tries, in order, on a phone without a chosen app. */
    private fun basicIntents(kind: WidgetKind): List<Intent> {
        fun main(category: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)
        fun view(uri: String) = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        return when (kind) {
            WidgetKind.CAMERA -> listOf(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            WidgetKind.GALLERY -> listOf(
                main(Intent.CATEGORY_APP_GALLERY),
                Intent(Intent.ACTION_VIEW).setType("image/*"),
            )
            WidgetKind.PHONE -> listOf(Intent(Intent.ACTION_DIAL))
            WidgetKind.MESSAGES -> listOf(main(Intent.CATEGORY_APP_MESSAGING), view("sms:"))
            WidgetKind.BROWSER -> listOf(main(Intent.CATEGORY_APP_BROWSER), view("https://duckduckgo.com"))
            WidgetKind.CALENDAR -> listOf(main(Intent.CATEGORY_APP_CALENDAR), view("content://com.android.calendar/time"))
            WidgetKind.CONTACTS -> listOf(
                main(Intent.CATEGORY_APP_CONTACTS),
                Intent(Intent.ACTION_VIEW, android.provider.ContactsContract.Contacts.CONTENT_URI),
            )
            WidgetKind.EMAIL -> listOf(main(Intent.CATEGORY_APP_EMAIL), Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")))
            WidgetKind.MAPS -> listOf(main(Intent.CATEGORY_APP_MAPS), view("geo:0,0"))
            WidgetKind.MUSIC -> listOf(main(Intent.CATEGORY_APP_MUSIC))
            WidgetKind.CALCULATOR -> listOf(main(Intent.CATEGORY_APP_CALCULATOR))
            WidgetKind.FILES -> listOf(
                main("android.intent.category.APP_FILES"),
                Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS),
            )
            WidgetKind.SETTINGS -> listOf(Intent(android.provider.Settings.ACTION_SETTINGS))
            // THE PHONE'S OWN SCANNER FIRST: Android 13+ records the activity
            // its quick-settings tile and lock-screen shortcut open (the
            // show_qr_code_scanner_setting string, a component name). Then
            // any scanner app that answers the ZXing action, then the camera
            // — every recent one reads a code in its viewfinder.
            WidgetKind.QR_SCANNER -> listOfNotNull(
                runCatching {
                    android.provider.Settings.Secure.getString(context.contentResolver, "show_qr_code_scanner_setting")
                }.getOrNull()?.let { android.content.ComponentName.unflattenFromString(it) }
                    ?.let { Intent().setComponent(it) },
                Intent("com.google.zxing.client.android.SCAN"),
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            )
            // WEATHER: euweather where it is installed (Jim, 2026-11-24: the
            // tile "doesn't recognize euweather as a weather app"); then the
            // makers' own apps and the common ones; then whatever else calls
            // itself a weather app (Android 13's category: one opens, several
            // and Android asks). None → "choose an app", like any basic.
            WidgetKind.WEATHER -> listOfNotNull(
                com.eumeter.common.EuApps.EUWEATHER.androidPackage,
                "com.google.android.apps.weather", "com.sec.android.daemonapp", "com.miui.weather2",
                "com.huawei.android.totemweather", "com.oneplus.weather", "com.motorola.weather",
                "com.accuweather.android", "com.weather.Weather", "com.yahoo.mobile.client.android.weather",
            ).mapNotNull { context.packageManager.getLaunchIntentForPackage(it) } + main("android.intent.category.APP_WEATHER")
            else -> emptyList()
        }
    }

    /** Settings › Motion: expressive (apps zoom out of their panel) or classic. */
    var expressive = true
    /** An app on its way: the panel it zooms out of, its colour, what it starts. */
    var zoom by mutableStateOf<Triple<androidx.compose.ui.geometry.Rect, androidx.compose.ui.graphics.Color, Intent>?>(null)
    /** The panel an app zoomed out of, while that app is on top: coming
     *  back shrinks into it. With when home went away (a stale one is dropped). */
    var zoomedAway: Triple<androidx.compose.ui.geometry.Rect, androidx.compose.ui.graphics.Color, Long>? = null
    var zoomBack by mutableStateOf<Pair<androidx.compose.ui.geometry.Rect, androidx.compose.ui.graphics.Color>?>(null)

    /** The zoom has filled the screen: the app now, fading in over it. */
    /** The activity eumeter is showing in: a launch's own transition holds
     *  only when started from it — from the app context Android ignored it
     *  and added its default slide after the zoom (2026-10-30). */
    var activity: java.lang.ref.WeakReference<android.app.Activity>? = null

    fun launchZoomed(intent: Intent) {
        val act = activity?.get()
        val from: Context = act ?: context
        // A SCALE-UP FROM THE WHOLE SCREEN, not a custom animation: Android
        // ignores custom animations on a launch into ANOTHER app's task and
        // played its own slide after the zoom (Jim, 2026-10-31, again).
        // Scale-up is the launcher transition it does honour there; from the
        // full screen to the full screen it is no movement at all — the app
        // simply stands up over the colour the zoom already filled.
        val opts = act?.window?.decorView?.let { v ->
            android.app.ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height).toBundle()
        } ?: android.app.ActivityOptions.makeCustomAnimation(from, android.R.anim.fade_in, 0).toBundle()
        // THE WAY BACK cannot be ours: leaving another app is a task
        // transition Android plays itself, and only a launcher built into the
        // system (remote animations, a privileged permission) may replace it.
        // overrideActivityTransition was tried (2026-10-31) — ignored across
        // tasks. The shrink back into the panel follows Android's slide.
        try { from.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), opts) }
        catch (_: Exception) { Toast.makeText(context, "Couldn't open that", Toast.LENGTH_SHORT).show() }
    }

    /** True when the intent started something. */
    private fun start(intent: Intent?): Boolean {
        if (intent == null) return false
        // EXPRESSIVE: the app zooms out of the panel just pressed — only for
        // an intent that surely resolves, so a basic's fallbacks still run.
        if (expressive && runCatching { intent.resolveActivity(context.packageManager) != null }.getOrDefault(false)) {
            com.eumeter.app.ui.motion.MotionAnchor.take()?.let { (r, c) -> zoom = Triple(r, c, intent); return true }
        }
        return startPlain(intent)
    }

    /** Start without the zoom: a switch's sheet or page is not an app opening. */
    private fun startPlain(intent: Intent?): Boolean {
        if (intent == null) return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false } catch (_: Exception) { false }
    }

    /**
     * Where each of the shade's tiles goes: Android's one-tap panel where
     * there is one (Wi-Fi, internet, NFC, volume — Android 10+), else the
     * settings page; the first that opens wins. No permission is needed for
     * any of them, and eumeter never switches a radio itself.
     */
    private fun quickSettingsIntents(kind: WidgetKind): List<Intent> {
        val panel = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q
        fun a(action: String) = Intent(action)
        return when (kind) {
            WidgetKind.WIFI -> listOfNotNull(if (panel) a(android.provider.Settings.Panel.ACTION_WIFI) else null, a(android.provider.Settings.ACTION_WIFI_SETTINGS))
            WidgetKind.BLUETOOTH -> listOf(a(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
            WidgetKind.MOBILE_DATA -> listOfNotNull(
                if (panel) a(android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else null,
                a(android.provider.Settings.ACTION_DATA_ROAMING_SETTINGS), a(android.provider.Settings.ACTION_WIRELESS_SETTINGS),
            )
            WidgetKind.AIRPLANE -> listOf(a(android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS), a(android.provider.Settings.ACTION_WIRELESS_SETTINGS))
            WidgetKind.LOCATION -> listOf(a(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            WidgetKind.HOTSPOT -> listOf(
                Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
                Intent().setClassName("com.android.settings", "com.android.settings.Settings\$TetherSettingsActivity"),
                a(android.provider.Settings.ACTION_WIRELESS_SETTINGS),
            )
            WidgetKind.DND -> listOf(a("android.settings.ZEN_MODE_SETTINGS"), a(android.provider.Settings.ACTION_SOUND_SETTINGS))
            WidgetKind.SOUND -> listOfNotNull(if (panel) a(android.provider.Settings.Panel.ACTION_VOLUME) else null, a(android.provider.Settings.ACTION_SOUND_SETTINGS))
            WidgetKind.DISPLAY -> listOf(a(android.provider.Settings.ACTION_DISPLAY_SETTINGS))
            WidgetKind.BATTERY -> listOf(a(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS), a(Intent.ACTION_POWER_USAGE_SUMMARY))
            WidgetKind.NFC -> listOfNotNull(if (panel) a(android.provider.Settings.Panel.ACTION_NFC) else null, a(android.provider.Settings.ACTION_NFC_SETTINGS))
            else -> emptyList()
        }
    }

    /**
     * ONE TAP IS THE SWITCH, TWO TAPS THE PAGE BEHIND IT, NEVER THE ZOOM
     * (Jim, 2026-11-07: "should be like tap to turn on off … double tap to
     * access the settings (but no need for full animation when a small panel
     * is all that's needed) … brightness … could just bring up a slider").
     * Android lets an app flip only Bluetooth (outright — euhome targets 12L
     * so Android 13+'s per-tap "allow?" dialog never comes; see its
     * build.gradle.kts) and Do not disturb, and set the brightness — all
     * through euhome, which
     * holds the grants; a missing grant sends the person to euhome's switch
     * for it, once. Every other tile opens the phone's SMALL sheet where it
     * has one (Wi-Fi, internet, volume, NFC), else its page, plainly.
     */
    private fun quickTap(kind: WidgetKind, name: String) {
        val euhome = com.eumeter.app.data.launcher.Euhome
        when (kind) {
            WidgetKind.BLUETOOTH, WidgetKind.DND -> {
                // THE FACE FLIPS NOW, off the state it shows; euhome's
                // answer and the radio itself catch up behind it, and a
                // refusal puts the face straight back.
                val shown = switchOn(kind)
                if (shown != null) expect(kind, !shown)
                // The call is a process away (a cold euhome takes most of a
                // second): never on the main thread, where it held the face
                // still for exactly that long.
                preload.launch {
                    val r = euhome.quickSwitch(context, if (kind == WidgetKind.BLUETOOTH) "bluetooth" else "dnd")
                    if (r?.done == true) { settleSwitch(kind); return@launch }
                    expect(kind, null)
                    Handler(Looper.getMainLooper()).post {
                        when {
                            r == null -> quickSheet(kind, name)   // no euhome, or an old one: the phone's own page
                            r.need != null -> {
                                Toast.makeText(context, grantText(r.need), Toast.LENGTH_LONG).show()
                                euhome.askQuickGrant(context, r.need)
                            }
                            else -> quickSheet(kind, name)
                        }
                    }
                }
            }
            WidgetKind.DISPLAY -> brightness = true
            else -> quickSheet(kind, name)
        }
    }

    private fun grantText(need: String): String = when (need) {
        "bluetooth" -> "Allow euhome “Nearby devices”, and Bluetooth switches from here"
        "dnd" -> "Allow euhome “Do not disturb access”, and it switches from here"
        "settings" -> "Allow euhome to modify system settings, and the slider works from here"
        "service" -> "This phone wants Android's own Bluetooth dialog; switch euhome on under Accessibility so it may appear"
        else -> "euhome needs a grant for this"
    }

    /** The phone's own sheet (or page) for [kind], plainly. */
    private fun quickSheet(kind: WidgetKind, name: String) {
        if (!quickSettingsIntents(kind).any { startPlain(it) })
            Toast.makeText(context, "This phone has no $name page to open", Toast.LENGTH_SHORT).show()
    }

    /** The settings PAGE behind a tile — the intents minus the one-tap sheets. */
    private fun quickSettingsPage(kind: WidgetKind): List<Intent> =
        quickSettingsIntents(kind).filter { it.action?.startsWith("android.settings.panel.") != true }

    override fun open(metricId: Long, name: String, spec: WidgetSpec) {
        if (spec.kind in WidgetKind.quickSettings) {
            if (!quickSettingsPage(spec.kind).any { startPlain(it) })
                Toast.makeText(context, "This phone has no $name page to open", Toast.LENGTH_SHORT).show()
        } else run(metricId, name, spec)
    }

    override fun run(metricId: Long, name: String, spec: WidgetSpec) {
        when {
            // A ROUTINE'S TILE: runs it now — the engine's own "Run now" path (Jim, 2026-11-21).
            spec.kind == WidgetKind.ROUTINE ->
                if (com.eumeter.ui.routine.RoutineTiles.run?.invoke(spec.routineUid) == true)
                    Toast.makeText(context, "$name: running", Toast.LENGTH_SHORT).show()
                else Toast.makeText(context, "This routine no longer exists", Toast.LENGTH_SHORT).show()
            // A FILE PANEL: the file goes to eufiles (here, the backup copy, or "it's on <device>").
            spec.kind == WidgetKind.FILE -> com.eumeter.ui.filesmanager.EFileKey.parse(spec.url)?.let { (dev, uid, path) ->
                val i = Intent("com.eumeter.eufiles.action.OPEN_PLACE").setPackage("com.eumeter.eufiles")
                    .putExtra("deviceId", dev).putExtra("folderUid", uid).putExtra("path", path)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (!start(i)) Toast.makeText(context, "Install eufiles to open files", Toast.LENGTH_SHORT).show()
            }
            // an app tile that holds a family app's link in place of an app
            spec.kind != WidgetKind.LINK && spec.linkOn(phone = true) != null ->
                run(metricId, name, spec.copy(kind = WidgetKind.LINK, url = spec.linkOn(phone = true)!!.format()))
            // A FAMILY LINK: an ordinary VIEW of its eu:// link, to the app it names
            // (eumeter's own links come back to MainActivity). Absent app: say so, quietly.
            spec.kind == WidgetKind.LINK -> {
                val link = spec.link
                val pkg = link?.target?.androidPackage
                val i = if (link != null && pkg != null && installed(pkg))
                    Intent(Intent.ACTION_VIEW, Uri.parse(link.format())).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                else null
                if (!start(i)) Toast.makeText(context,
                    if (link == null) "This link can't be read" else "${link.title()} is in ${link.app}, which isn't on this phone",
                    Toast.LENGTH_SHORT).show()
            }
            // AN APP'S PINNED SHORTCUT, started the way a launcher does (eumeter is the home app).
            spec.kind == WidgetKind.SHORTCUT -> {
                val ok = runCatching {
                    val apps = context.getSystemService(android.content.pm.LauncherApps::class.java)
                    apps.startShortcut(spec.packageName, spec.shortcutId, null, null, android.os.Process.myUserHandle())
                    true
                }.getOrDefault(false)
                if (!ok) Toast.makeText(context, "$name isn't available on this phone", Toast.LENGTH_SHORT).show()
            }
            spec.kind == WidgetKind.FLASHLIGHT && torchCamera != null ->
                runCatching { cameras?.setTorchMode(torchCamera!!, !torch) }
                    .onFailure { Toast.makeText(context, "The camera is busy", Toast.LENGTH_SHORT).show() }
            spec.kind == WidgetKind.APPS -> drawer = spec
            // A clock is its own face; a tap does nothing — eumeter is the
            // alarm app (Jim, 2026-10-26: "don't take to another one").
            spec.kind == WidgetKind.CLOCK -> Unit
            // POWER through euhome, the separate app that holds that access (Euhome.kt).
            spec.kind == WidgetKind.SCREEN_OFF || spec.kind == WidgetKind.SLEEP ->
                com.eumeter.app.data.launcher.Euhome.lock(context)
            spec.kind == WidgetKind.POWER -> com.eumeter.app.data.launcher.Euhome.power(context)
            spec.kind == WidgetKind.NOTIFICATIONS -> com.eumeter.app.data.launcher.Euhome.notifications(context)
            // THE SHADE'S TILES: one tap is the switch.
            spec.kind in WidgetKind.quickSettings -> quickTap(spec.kind, name)
            // EUMETER, FROM INSIDE EUMETER: nothing to open — you're here
            // (Jim, 2026-10-30: "a little eumeter style and theme Easter egg").
            packageHere(spec) == context.packageName -> hereEgg++
            // A chosen app wins for every kind — a basic pointed at an app included,
            // and a family app a computer chose (its phone copy, WidgetSpec.phonePackage).
            installed(packageHere(spec)) -> {
                if (!start(context.packageManager.getLaunchIntentForPackage(packageHere(spec))))
                    Toast.makeText(context, "Couldn't open $name", Toast.LENGTH_SHORT).show()
            }
            spec.kind.basic -> {
                if (!basicIntents(spec.kind).any { start(it) }) {
                    Toast.makeText(context, "Nothing on this phone opens as $name. Choose an app for it", Toast.LENGTH_LONG).show()
                    configure(metricId, name, spec)
                }
            }
            spec.url.isNotBlank() -> {
                if (!start(Intent(Intent.ACTION_VIEW, Uri.parse(normalisedUrl(spec.url)))))
                    Toast.makeText(context, "Couldn't open $name", Toast.LENGTH_SHORT).show()
            }
            else -> configure(metricId, name, spec)
        }
    }
}

@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface WidgetsEntryPoint {
    fun metricRepository(): com.eumeter.app.domain.repository.MetricRepository
    fun settings(): com.eumeter.app.data.local.SettingsDataStore
}

/** Puts the phone's widget host under [content], with the app drawer and a widget's settings over it when asked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvideAndroidWidgets(content: @Composable () -> Unit) {
    val activityContext = LocalContext.current
    val context = activityContext.applicationContext
    val host = remember { AndroidWidgetHost(context) }
    host.activity = remember(activityContext) {
        generateSequence(activityContext) { (it as? android.content.ContextWrapper)?.baseContext }
            .firstNotNullOfOrNull { it as? android.app.Activity }?.let { java.lang.ref.WeakReference(it) }
    }
    val repo = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(context, WidgetsEntryPoint::class.java).metricRepository()
    }
    val scope = rememberCoroutineScope()
    DisposableEffect(host) { host.start(); onDispose { host.stop() } }
    // The shade closing gives the window its focus back: a switch flipped
    // there shows at once (most of those flips send no broadcast we hear).
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) { if (windowFocused) host.refreshSwitches() }
    // Back in the foreground: the presence set may have moved while we were
    // away (the observer only delivers to a live process).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                host.refreshNotifs()
                host.refreshSwitches()
                // Back from the app that zoomed out of a panel: back into it.
                host.zoomedAway?.let { (r, c, at) ->
                    if (host.expressive && System.currentTimeMillis() - at < 30 * 60_000L) host.zoomBack = r to c
                }
                host.zoomedAway = null
            }
            // The zoomed-to app is on top: the colour behind it goes, kept in
            // mind for the way back.
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                host.zoom?.let { (r, c, _) -> host.zoomedAway = Triple(r, c, System.currentTimeMillis()) }
                host.zoom = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    val settingsStore = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(context, WidgetsEntryPoint::class.java).settings()
    }
    val defaultsFlow = remember {
        kotlinx.coroutines.flow.combine(settingsStore.widgetDisplay, settingsStore.widgetLook) { d, t ->
            com.eumeter.ui.widget.WidgetDefaults(
                com.eumeter.ui.widget.WidgetDefaults.displayOf(d), com.eumeter.ui.widget.WidgetDefaults.lookOf(t),
            )
        }
    }
    val defaults by defaultsFlow.collectAsState(initial = com.eumeter.ui.widget.WidgetDefaults())
    // Panel icons that are pictures (PanelIcon.image) decode here — the shared
    // panels never touch BitmapFactory.
    val decoder = remember<(ByteArray) -> ImageBitmap?> {
        { bytes -> runCatching { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull() }
    }
    val argbImage = remember<(IntArray, Int, Int) -> ImageBitmap?> {
        { px, w, h -> runCatching { android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap() }.getOrNull() }
    }
    val showUnlinked by settingsStore.showUnlinkedApps.collectAsState(initial = true)
    val motion by settingsStore.motion.collectAsState(initial = "expressive")
    val expressive = motion != "classic"
    host.expressive = expressive
    CompositionLocalProvider(
        LocalWidgetHost provides host,
        com.eumeter.ui.widget.LocalWidgetDefaults provides defaults,
        com.eumeter.ui.widget.LocalHideUnlinked provides !showUnlinked,
        LocalImageDecoder provides decoder,
        com.eumeter.ui.panel.LocalArgbImage provides argbImage,
        com.eumeter.app.ui.motion.LocalExpressiveMotion provides expressive,
        // Classic motion = the drawer's plain slide, no folder stack.
        com.eumeter.ui.panel.LocalDrawerFolderSlide provides expressive,
    ) {
        Box(Modifier.fillMaxSize()) {
            content()
            host.zoomBack?.let { back ->
                key(back) {
                    com.eumeter.app.ui.motion.AppZoomOverlay(
                        from = back.first, color = back.second, reverse = true,
                        onFilled = {}, onDone = { if (host.zoomBack === back) host.zoomBack = null },
                    )
                }
            }
            host.zoom?.let { (r, c, intent) ->
                key(intent) {
                    com.eumeter.app.ui.motion.AppZoomOverlay(
                        from = r, color = c,
                        onFilled = { host.launchZoomed(intent) },
                        onDone = { if (host.zoom?.third === intent) host.zoom = null },
                    )
                }
            }
        }
    }
    if (host.hereEgg > 0) key(host.hereEgg) { YoureHere() }
    host.absent?.let { app ->
        com.eumeter.ui.widget.FamilyAbsentDialog(app, phone = true, onPage = { host.openInEuinstaller(app) }, onDismiss = { host.absent = null })
    }
    if (host.brightness) BrightnessSheet(onDismiss = { host.brightness = false })
    host.drawer?.let { drawerSpec ->
        AppDrawerSheet(
            host = host,
            // Apps in the drawer always carry their names (Jim, 2026-10-30:
            // "want names in app drawer") — an icon-only look for panels on
            // home is not a reason to strip them here. A names-only list stays.
            display = if ((drawerSpec.display ?: defaults.display) == WidgetDisplay.NAME) WidgetDisplay.NAME else WidgetDisplay.BOTH,
            iconMode = drawerSpec.iconMode ?: defaults.look.iconMode,
            onDismiss = { host.drawer = null },
            onOpen = { app ->
                host.drawer = null
                host.run(0L, app.label, WidgetSpec(WidgetKind.APP, packageName = app.packageName))
            },
        )
    }
    host.settings?.let { (metricId, name, spec) ->
        com.eumeter.ui.widget.WidgetSettingsDialog(
            name = name, spec = spec, linkedHere = host.available(spec),
            onSave = { next ->
                host.settings = null
                scope.launch {
                    val m = repo.getMetricById(metricId) ?: return@launch
                    repo.updateMetric(m.copy(config = next.toConfig(m.config)))
                }
            },
            onDismiss = { host.settings = null },
            linkSection = { draft, onChange -> PhoneLinkSection(host, draft, onChange) },
        )
    }
}

/**
 * THE WIDGET'S PART OF ITS PANEL SETTINGS (long-press → settings, like
 * every panel): what it opens on this phone and how it shows. Every change
 * is saved at once, as the rest of the sheet is.
 */
@Composable
fun PhoneWidgetSettings(metricId: Long, config: String?) {
    val host = LocalWidgetHost.current as? AndroidWidgetHost ?: return
    val context = LocalContext.current.applicationContext
    val repo = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(context, WidgetsEntryPoint::class.java).metricRepository()
    }
    val scope = rememberCoroutineScope()
    var spec by remember(config) { mutableStateOf(WidgetSpec.parse(config)) }
    val current = spec ?: return
    if (current.kind == WidgetKind.INFO) {
        com.eumeter.ui.panel.InfoTileSettings(config, metricId) { next ->
            scope.launch {
                val m = repo.getMetricById(metricId) ?: return@launch
                repo.updateMetric(m.copy(config = next))
            }
        }
        return
    }
    com.eumeter.ui.widget.WidgetSettingsSection(
        spec = current,
        linkedHere = host.available(current),
        onChange = { next ->
            spec = next
            scope.launch {
                val m = repo.getMetricById(metricId) ?: return@launch
                repo.updateMetric(m.copy(config = next.toConfig(m.config)))
            }
        },
        linkSection = { draft, onChange -> PhoneLinkSection(host, draft, onChange) },
    )
}

/** "On this phone": what the widget opens here — an app, or a web address. */
@Composable
private fun PhoneLinkSection(host: AndroidWidgetHost, spec: WidgetSpec, onChange: (WidgetSpec) -> Unit) {
    Text("On this phone", style = MaterialTheme.typography.labelMedium)
    val context = LocalContext.current
    when {
        spec.kind == WidgetKind.FLASHLIGHT || spec.kind == WidgetKind.APPS -> Text(
            "Works here by itself.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        spec.kind == WidgetKind.CLOCK -> Text(
            "The time, live. A tap does nothing: eumeter's own alarms and timers are here.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        spec.kind in WidgetKind.quickSettings -> {
            // Lit while on, where it can be read — the permission-held reads
            // need euhome, and that is said only where it is the missing piece.
            val viaEuhome = spec.kind == WidgetKind.WIFI || spec.kind == WidgetKind.BLUETOOTH ||
                spec.kind == WidgetKind.NFC || spec.kind == WidgetKind.MOBILE_DATA
            val lit = when {
                host.switchOn(spec.kind) != null -> " Lights up while it's on."
                viaEuhome && !com.eumeter.app.data.launcher.Euhome.installed(context) ->
                    " With euhome installed, it lights up while it's on."
                else -> ""
            }
            val installed = com.eumeter.app.data.launcher.Euhome.installed(context)
            val how = when (spec.kind) {
                WidgetKind.BLUETOOTH ->
                    if (installed) "A tap switches Bluetooth, through euhome. Two taps open the Bluetooth page."
                    else "A tap opens the Bluetooth page. With euhome installed, a tap switches it and two taps open the page."
                WidgetKind.DND ->
                    if (installed) "A tap switches Do not disturb (through euhome). Two taps open its settings."
                    else "A tap opens the Do not disturb settings. With euhome installed, a tap switches it and two taps open them."
                WidgetKind.DISPLAY ->
                    "A tap brings up a brightness slider" + (if (installed) " (set through euhome)" else " (moving it needs euhome)") + ". Two taps open the display settings."
                WidgetKind.WIFI, WidgetKind.MOBILE_DATA, WidgetKind.SOUND, WidgetKind.NFC ->
                    "A tap opens the phone's small ${spec.kind.title} sheet: Android lets no app switch this itself. Two taps open its settings page."
                else -> "A tap opens the phone's ${spec.kind.title} settings: Android lets no app switch this itself."
            }
            Text(how + lit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        spec.kind in WidgetKind.power || spec.kind == WidgetKind.NOTIFICATIONS -> {
            val euhome = com.eumeter.app.data.launcher.Euhome
            val installed = euhome.installed(context)
            val on = installed && euhome.serviceOn(context)
            Text(
                when (spec.kind) {
                    WidgetKind.RESTART, WidgetKind.SHUTDOWN ->
                        "Not possible on a phone: the power menu is (“Power menu”). Works on a computer."
                    else -> (when (spec.kind) {
                        WidgetKind.POWER -> "Opens the phone's power menu"
                        WidgetKind.NOTIFICATIONS -> "Pulls down the notification shade"
                        else -> "Locks the screen, like the power button"
                    }) +
                        when {
                            on -> "."
                            installed -> ", once euhome is switched on."
                            else -> ", through euhome, a small separate app, which isn't installed."
                        }
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (installed && !on && spec.kind !in setOf(WidgetKind.RESTART, WidgetKind.SHUTDOWN)) {
                androidx.compose.material3.TextButton(onClick = { euhome.open(context) }) { Text("Open euhome\u2026", maxLines = 1, softWrap = false) }
            }
        }
        // ANOTHER APP'S LIVE WIDGET: what it shows is its own business — its
        // own set-up screen (the family's: colours, with eumeter's favourites)
        // opens through euhome, its host.
        spec.kind == WidgetKind.HOSTED -> {
            Text(
                "Another app's own widget, live, hosted by euhome.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (spec.hostedId != 0 && com.eumeter.app.data.launcher.Euhome.installed(context)) {
                androidx.compose.material3.TextButton(onClick = {
                    runCatching { context.startActivity(com.eumeter.app.data.launcher.Euhome.widgetConfigureIntent(spec.hostedId)) }
                        .onFailure { Toast.makeText(context, "euhome needs updating for widgets", Toast.LENGTH_SHORT).show() }
                }) { Text("The widget's own settings\u2026", maxLines = 1, softWrap = false) }
            }
        }
        // A BASIC: the phone's default app for its kind, or one chosen here
        // (Jim, 2026-10-26: "let users choose gallery app").
        spec.kind.basic -> {
            var picking by remember { mutableStateOf(false) }
            val chosen = remember(spec.packageName) {
                spec.packageName.takeIf { host.installed(it) }?.let { pkg ->
                    runCatching {
                        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
                    }.getOrNull() ?: pkg
                }
            }
            Text(
                if (chosen != null) "Opens $chosen."
                else if (spec.kind == WidgetKind.WEATHER && host.installed(com.eumeter.common.EuApps.EUWEATHER.androidPackage.orEmpty())) "Opens euweather."
                else "Opens the phone's own ${spec.kind.title.lowercase()} app.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                androidx.compose.material3.TextButton(onClick = { picking = !picking }) {
                    Text(if (picking) "Hide apps" else if (chosen != null) "Change app" else "Choose an app", maxLines = 1, softWrap = false)
                }
                if (chosen != null) androidx.compose.material3.TextButton(onClick = { onChange(spec.copy(packageName = "")) }) {
                    Text("Use the phone's default", maxLines = 1, softWrap = false)
                }
            }
            if (picking) AppGrid(host = host, compact = true, onPick = { app -> onChange(spec.copy(packageName = app.packageName)); picking = false })
        }
        else -> {
            var picking by remember { mutableStateOf(false) }
            // (a family app is named whether it is here or not, and whichever device made the tile)
            val appName = if (spec.packageName.isBlank() || !host.installed(spec.packageName)) host.familyApp(spec)?.name else remember(spec.packageName, host.apps) {
                host.apps?.firstOrNull { it.packageName == spec.packageName }?.label
                    ?: spec.packageName.takeIf { host.installed(it) }?.let { pkg ->
                        runCatching {
                            context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
                        }.getOrNull()
                    }
            }
            if (spec.kind != WidgetKind.WEB) {
                androidx.compose.material3.TextButton(onClick = { picking = !picking }) {
                    Text(if (appName != null) "Opens $appName · change" else "Pick an app", maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                if (picking) AppGrid(host = host, compact = true, onPick = { app -> onChange(spec.copy(packageName = app.packageName)); picking = false })
            }
            OutlinedTextField(
                value = spec.url, onValueChange = { onChange(spec.copy(url = it)) }, singleLine = true,
                label = { Text(if (spec.kind == WidgetKind.WEB) "Web address" else "or a web address") },
                placeholder = { Text("web.whatsapp.com") },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** The themed search pill the drawer and the pickers share. */
@Composable
private fun SearchPill(query: String, onChange: (String) -> Unit, focus: FocusRequester?, placeholder: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(46.dp).clip(CircleShape)
            .background(cs.surfaceVariant.copy(alpha = 0.7f)).padding(horizontal = 14.dp),
    ) {
        Icon(Icons.Outlined.Search, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
            BasicTextField(
                value = query, onValueChange = onChange, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                modifier = Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
            )
        }
        if (query.isNotEmpty()) Icon(
            Icons.Outlined.Close, contentDescription = "Clear", tint = cs.onSurfaceVariant,
            modifier = Modifier.size(20.dp).clickable { onChange("") },
        )
    }
}

/** One app's tile: its icon in a soft well, its name beneath. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(
    host: AndroidWidgetHost,
    app: LaunchableApp,
    display: WidgetDisplay,
    iconMode: WidgetIconMode,
    compact: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    // Keyed to the app — produceState would keep a recycled row's old icon.
    val iconState = remember(app.packageName) { mutableStateOf(host.cachedIcon(app.packageName)) }
    androidx.compose.runtime.LaunchedEffect(app.packageName) {
        if (iconState.value == null) iconState.value = host.loadIcon(app.packageName)
    }
    val icon = iconState.value
    val well = if (compact) 44.dp else 56.dp
    val glyph = if (compact) 28.dp else 36.dp
    if (display == WidgetDisplay.NAME) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        ) {
            Text(
                app.label, style = MaterialTheme.typography.bodyLarge,
                color = if (selected) cs.primary else cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) Icon(Icons.Outlined.Check, contentDescription = "Picked", tint = cs.primary, modifier = Modifier.size(18.dp))
        }
        return
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clip(MaterialTheme.shapes.medium)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = if (compact) 4.dp else 8.dp, horizontal = 2.dp),
    ) {
        Box(
            Modifier.size(well).clip(CircleShape)
                .background(if (selected) cs.primary.copy(alpha = 0.28f) else cs.surfaceVariant.copy(alpha = 0.55f))
                .then(if (selected) Modifier.border(2.dp, cs.primary, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = icon
            if (bmp != null) {
                val styled = com.eumeter.ui.panel.rememberStyledIcon(bmp, iconMode, cs.surfaceVariant, cs.onSurface, euFamily = com.eumeter.ui.widget.isEuFamily(app.packageName))
                Image(styled, contentDescription = app.label, modifier = Modifier.size(glyph))
            }
            if (selected) Box(
                Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape).background(cs.primary),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Check, contentDescription = "Picked", tint = cs.onPrimary, modifier = Modifier.size(13.dp)) }
        }
        if (display != WidgetDisplay.ICON) {
            Spacer(Modifier.height(if (compact) 3.dp else 6.dp))
            Text(
                app.label, style = MaterialTheme.typography.labelSmall, color = cs.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
    }
}

private fun letterOf(app: LaunchableApp): Char {
    val c = app.label.trim().firstOrNull()?.uppercaseChar() ?: '#'
    return if (c.isLetter()) c else '#'
}

/**
 * THE APP DRAWER (Jim, 2026-10-26: "this is how users might be able to
 * make eumeter their launcher"): a tall sheet in eumeter's own clothes — a
 * search pill, the apps in soft round wells under letter headings, an A–Z
 * rail to jump by, and a long-press that puts an app on the home grid as
 * a panel or opens its info. Searching flattens the list to the matches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppDrawerSheet(
    host: AndroidWidgetHost,
    display: WidgetDisplay,
    iconMode: WidgetIconMode,
    onDismiss: () -> Unit,
    onOpen: (LaunchableApp) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = cs.surface,
        contentColor = cs.onSurface,
        shape = MaterialTheme.shapes.extraLarge,
        dragHandle = {
            Box(
                Modifier.padding(top = 12.dp, bottom = 4.dp).width(36.dp).height(4.dp)
                    .clip(CircleShape).background(cs.onSurfaceVariant.copy(alpha = 0.5f)),
            )
        },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f)) {
            host.organise?.let { org ->
                androidx.compose.material3.IconButton(
                    onClick = { host.drawer = null; org() },
                    modifier = Modifier.align(Alignment.End).padding(end = 8.dp),
                ) { Icon(androidx.compose.material.icons.Icons.Outlined.Category, contentDescription = "Organise") }
            }
            Box(Modifier.weight(1f)) {
                AppGrid(host = host, display = display, iconMode = iconMode, onPick = onOpen, drawer = true)
            }
        }
    }
}

/**
 * A searchable grid of this phone's apps — the drawer's body, and (compact)
 * the app chooser inside a widget's settings. The drawer gets letter
 * headings, the A–Z rail and the long-press that starts PICKING (Jim,
 * 2026-10-28: "long press … should start selecting many, should be able
 * to add multiple apps to home at once") — taps then add or drop more,
 * and a bar beneath puts them all on home, or shows one app's info. A
 * chooser just picks.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppGrid(
    host: AndroidWidgetHost? = LocalWidgetHost.current as? AndroidWidgetHost,
    display: WidgetDisplay = WidgetDisplay.BOTH,
    iconMode: WidgetIconMode = WidgetIconMode.OWN,
    compact: Boolean = false,
    drawer: Boolean = false,
    /** A chooser that can pick several: the picked packages, and the long-press that toggles one. */
    selected: Set<String> = emptySet(),
    onLongPick: ((LaunchableApp) -> Unit)? = null,
    onPick: (LaunchableApp) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val h = host ?: return
    // What the host already has shows at once; the live query refreshes behind it.
    val apps by produceState(initialValue = h.apps ?: emptyList(), h) { value = h.loadApps().ifEmpty { value } }
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    // No keyboard on open (Jim, 2026-10-26): the drawer is for looking and
    // tapping first; the search pill takes the focus when touched.
    // The drawer's own picking (the chooser's comes in through [selected]).
    var picked by remember { mutableStateOf<Map<String, LaunchableApp>>(emptyMap()) }
    fun togglePicked(app: LaunchableApp) {
        picked = if (app.packageName in picked) picked - app.packageName else picked + (app.packageName to app)
    }
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    // THE DRAWER DOES NOT FALL AT A TOUCH (Jim, 2026-10-26: "swipes down
    // too easily"). With the grid at its top, a downward drag used to go
    // straight to the sheet, and a flick dismissed it. This sits between the
    // grid and the sheet: the first stretch of a pull is swallowed, and a
    // fling that never got past it too — only a deliberate pull closes it.
    // The handle still works as a handle.
    val pullGatePx = with(LocalDensity.current) { 120.dp.toPx() }
    val pullGate = remember(pullGatePx) {
        object : NestedScrollConnection {
            var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                if (pulled >= pullGatePx) return Offset.Zero
                pulled += available.y
                return Offset(0f, available.y)
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val eaten = if (pulled < pullGatePx && available.y > 0f) available else Velocity.Zero
                pulled = 0f
                return eaten
            }
        }
    }

    val shown = remember(apps, query) {
        val q = query.trim()
        if (q.isBlank()) apps else apps.filter { it.label.contains(q, ignoreCase = true) }
    }
    val grouped = query.isBlank() && drawer && display != WidgetDisplay.NAME
    // Letter → index of its heading in the grid, for the rail.
    val headingIndex = remember(shown, grouped) {
        if (!grouped) emptyMap() else buildMap {
            var i = 0
            var last: Char? = null
            shown.forEach { app ->
                val l = letterOf(app)
                if (l != last) { put(l, i); i++; last = l }
                i++
            }
        }
    }

    // The drawer fills its sheet; a chooser inside a scrolling dialog or
    // sheet takes only the height it needs (a lazy grid must never meet
    // infinite height, so the chooser's is capped).
    Column((if (drawer) Modifier.fillMaxSize() else Modifier.fillMaxWidth()).padding(horizontal = if (drawer) 16.dp else 0.dp)) {
        SearchPill(query, { query = it }, null, if (drawer) "Search apps" else "Find an app")
        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
        if (apps.isEmpty() && h.apps == null) Text(
            "Looking…", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(8.dp),
        )
        Box(if (drawer) Modifier.weight(1f) else Modifier.heightIn(max = if (compact) 300.dp else 440.dp)) {
            val tile = if (compact) 64.dp else 80.dp
            LazyVerticalGrid(
                state = gridState,
                columns = if (display == WidgetDisplay.NAME) GridCells.Fixed(1) else GridCells.Adaptive(tile),
                modifier = Modifier.fillMaxSize().padding(end = if (grouped) 18.dp else 0.dp)
                    .then(if (drawer) Modifier.nestedScroll(pullGate) else Modifier),
                verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 4.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
            ) {
                var last: Char? = null
                shown.forEach { app ->
                    val l = letterOf(app)
                    if (grouped && l != last) {
                        last = l
                        item(key = "h$l", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                l.toString(), style = MaterialTheme.typography.labelLarge, color = cs.primary,
                                modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 2.dp),
                            )
                        }
                    }
                    item(key = app.packageName) {
                        AppTile(
                            host = h, app = app, display = display, iconMode = iconMode, compact = compact,
                            selected = app.packageName in selected || app.packageName in picked,
                            onClick = { if (drawer && picked.isNotEmpty()) togglePicked(app) else onPick(app) },
                            onLongClick = if (drawer) ({ togglePicked(app) }) else onLongPick?.let { f -> { f(app) } },
                        )
                    }
                }
            }
            if (grouped && headingIndex.size > 4) {
                val letters = headingIndex.keys.toList()
                Column(
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(18.dp)
                        .pointerInput(letters) {
                            fun pick(y: Float) {
                                val step = size.height / letters.size.toFloat()
                                val i = (y / step).toInt().coerceIn(0, letters.lastIndex)
                                val target = headingIndex[letters[i]] ?: return
                                scope.launch { gridState.scrollToItem(target) }
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                pick(down.position.y)
                                drag(down.id) { change -> pick(change.position.y); change.consume() }
                            }
                        },
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    letters.forEach { l ->
                        Text(l.toString(), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
        // THE PICKING BAR: what the picked apps can do, as long as any are picked.
        // Two lines, never one squeezed row (Jim, 2026-10-31: the "put on
        // home" button "gets distorted from line breaks"): the small actions
        // above, the main one full width below, every label one line.
        if (drawer && picked.isNotEmpty()) Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            androidx.compose.material3.TextButton(onClick = { picked = emptyMap() }) { Text("Cancel", maxLines = 1) }
            Text(
                "${picked.size} picked", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            if (picked.size == 1) androidx.compose.material3.TextButton(onClick = {
                val app = picked.values.first()
                picked = emptyMap()
                runCatching {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }) { Text("App info", maxLines = 1) }
            // UNINSTALL (Jim, 2026-10-29): the system's own confirmation
            // does the asking; eumeter only points at the package.
            if (picked.size == 1) androidx.compose.material3.TextButton(onClick = {
                val app = picked.values.first()
                picked = emptyMap()
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }) { Text("Uninstall", maxLines = 1) }
        }
            if (h.putOnHome != null) androidx.compose.material3.FilledTonalButton(modifier = Modifier.fillMaxWidth(), onClick = {
                val items = picked.values.map { it.label to WidgetSpec(WidgetKind.APP, packageName = it.packageName) }
                picked = emptyMap()
                h.putOnHome?.invoke(items)
                h.drawer = null
                Toast.makeText(
                    context,
                    if (items.size == 1) "${items.first().first} is on your home" else "${items.size} apps are on your home",
                    Toast.LENGTH_SHORT,
                ).show()
            }) { Text(if (picked.size == 1) "Put on home" else "Put ${picked.size} on home", maxLines = 1, softWrap = false) }
        }
    }
}

/**
 * NEW WIDGET: the basics as a row of themed tiles, then the rest; for an
 * app or a website the one thing it needs. [onCreate] gets the name the
 * panel shows and the spec.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewWidgetDialog(
    onCreate: (name: String, spec: WidgetSpec) -> Unit,
    onDismiss: () -> Unit,
    /** Several at once — the app picker's batch (long-press, then tap more). */
    onCreateMany: (List<Pair<String, WidgetSpec>>) -> Unit = { items -> items.forEach { onCreate(it.first, it.second) } },
) {
    var kind by remember { mutableStateOf<WidgetKind?>(null) }
    var url by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var worldClock by remember { mutableStateOf(false) }
    // THE APP PICKER'S BATCH (Jim, 2026-10-26): a long-press starts picking,
    // taps add or drop more, "Add N" makes them all; a plain tap with nothing
    // picked still adds that one app at once.
    val picked = remember { mutableStateOf<Map<String, LaunchableApp>>(emptyMap()) }
    fun togglePick(app: LaunchableApp) {
        picked.value = if (app.packageName in picked.value) picked.value - app.packageName
                       else picked.value + (app.packageName to app)
    }
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (worldClock) "World clock" else kind?.title ?: "New widget") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                when {
                    worldClock -> com.eumeter.ui.widget.WorldClockPicker(onPick = { z -> onCreate(z.city, WidgetSpec(WidgetKind.CLOCK, zone = z.id)) })
                    kind == null -> {
                        // GROUPED BY WHAT THEY ARE FOR, NOT WHEN THEY WERE ADDED
                        // (Jim, 2026-11-07: "order of options in new widget is
                        // wack, order of being added instead of sensible").
                        // APPS first — the basics as tiles (people, everyday,
                        // time, tools), then any app, the drawer, a web address,
                        // another app's live widget. Then THIS DEVICE — its
                        // switches, the torch, the shade, power.
                        Text("Apps", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
                        ) {
                            WidgetKind.basics.forEach { k ->
                                NewWidgetTile(widgetKindIcon(k), k.title) { onCreate(k.title, WidgetSpec(k)) }
                                // A WORLD CLOCK is a clock with a place (Jim, 2026-10-27) — beside the clock.
                                if (k == WidgetKind.CLOCK) {
                                    NewWidgetTile(Icons.Outlined.Public, "World clock") { worldClock = true }
                                    // "–:–" until a tap shows the time (Jim, 2026-12-20)
                                    NewWidgetTile(Icons.Outlined.VisibilityOff, "Hidden clock") { onCreate("Hidden clock", WidgetSpec(k, peek = true)) }
                                }
                            }
                        }
                        WidgetKind.appWays.forEach { k ->
                            NewWidgetRow(widgetKindIcon(k), k.title, k.blurb) {
                                when (k) {
                                    WidgetKind.APP, WidgetKind.WEB -> kind = k
                                    else -> onCreate(k.title, WidgetSpec(k))
                                }
                            }
                        }
                        // ANOTHER APP'S LIVE WIDGET (Jim, 2026-10-30), chosen in euhome,
                        // which holds the hosting and Android's one-time consent for it.
                        val ctx = androidx.compose.ui.platform.LocalContext.current
                        val pickWidget = androidx.activity.compose.rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
                        ) { r ->
                            val data = r.data
                            val id = data?.getIntExtra(com.eumeter.app.data.launcher.Euhome.EXTRA_WIDGET_ID, 0) ?: 0
                            if (r.resultCode == android.app.Activity.RESULT_OK && id != 0) {
                                val name = data!!.getStringExtra(com.eumeter.app.data.launcher.Euhome.EXTRA_WIDGET_LABEL) ?: "Widget"
                                val hosted = WidgetSpec(
                                    WidgetKind.HOSTED,
                                    packageName = data.getStringExtra(com.eumeter.app.data.launcher.Euhome.EXTRA_WIDGET_PACKAGE) ?: "",
                                    hostedId = id,
                                    hostedProvider = data.getStringExtra(com.eumeter.app.data.launcher.Euhome.EXTRA_WIDGET_PROVIDER) ?: "",
                                )
                                // A widget that states its size lands at that size (the home
                                // places what waits in PinInbox); otherwise the old full-width default.
                                val span = com.eumeter.app.widget.hostedSpan(
                                    data.getIntExtra(com.eumeter.app.data.launcher.Euhome.EXTRA_WIDGET_CELLS_W, 0),
                                    data.getIntExtra(com.eumeter.app.data.launcher.Euhome.EXTRA_WIDGET_CELLS_H, 0),
                                )
                                if (span == null) onCreate(name, hosted)
                                else { com.eumeter.app.widget.PinInbox.offer(com.eumeter.app.widget.PinInbox.Pending(name, hosted, span)); onDismiss() }
                            }
                        }
                        NewWidgetRow(widgetKindIcon(WidgetKind.HOSTED), WidgetKind.HOSTED.title, WidgetKind.HOSTED.blurb) {
                            when {
                                android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R ->
                                    Toast.makeText(ctx, "App widgets need Android 11 or newer", Toast.LENGTH_SHORT).show()
                                !com.eumeter.app.data.launcher.Euhome.installed(ctx) ->
                                    Toast.makeText(ctx, "This needs euhome, the small separate app that holds the home-screen accesses", Toast.LENGTH_LONG).show()
                                else -> runCatching { pickWidget.launch(com.eumeter.app.data.launcher.Euhome.widgetPickIntent()) }
                                    .onFailure { Toast.makeText(ctx, "euhome needs updating for widgets", Toast.LENGTH_SHORT).show() }
                            }
                        }
                        androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        Text("This device", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        // THE SHADE'S TILES, behind one row (sleek until asked).
                        var quickOpen by remember { mutableStateOf(false) }
                        NewWidgetRow(widgetKindIcon(WidgetKind.WIFI), "Quick settings", "Wi-Fi, Bluetooth, volume, brightness…", fold = quickOpen) { quickOpen = !quickOpen }
                        if (quickOpen) WidgetKind.quickSettings.forEach { k ->
                            NewWidgetRow(widgetKindIcon(k), k.title, k.blurb, sub = true) { onCreate(k.title, WidgetSpec(k)) }
                        }
                        WidgetKind.device.forEach { k ->
                            NewWidgetRow(widgetKindIcon(k), k.title, k.blurb) { onCreate(k.title, WidgetSpec(k)) }
                        }
                        // POWER, behind one row (Jim: more power options; sleek until asked).
                        var powerOpen by remember { mutableStateOf(false) }
                        NewWidgetRow(widgetKindIcon(WidgetKind.POWER), "Power", "Screen off, sleep, the power menu…", fold = powerOpen) { powerOpen = !powerOpen }
                        if (powerOpen) WidgetKind.power.forEach { k ->
                            NewWidgetRow(widgetKindIcon(k), k.title, k.blurb, sub = true) { onCreate(k.title, WidgetSpec(k)) }
                        }
                    }
                    kind == WidgetKind.APP -> Column {
                        Text(
                            if (picked.value.isEmpty()) "Tap an app to add it. Long-press to pick several."
                            else "${picked.value.size} picked. Tap to add or drop more.",
                            style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                        AppGrid(
                            selected = picked.value.keys,
                            onLongPick = { app -> togglePick(app) },
                            onPick = { app ->
                                if (picked.value.isEmpty()) onCreate(app.label, WidgetSpec(WidgetKind.APP, packageName = app.packageName))
                                else togglePick(app)
                            },
                        )
                    }
                    kind == WidgetKind.WEB -> Column {
                        OutlinedTextField(
                            value = url, onValueChange = { url = it }, singleLine = true,
                            label = { Text("Address") }, placeholder = { Text("web.whatsapp.com") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = label, onValueChange = { label = it }, singleLine = true,
                            label = { Text("Name") },
                            placeholder = { Text(url.trim().removePrefix("https://").removePrefix("http://").substringBefore('/').ifBlank { "Website" }) },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                    }
                    else -> Unit
                }
            }
        },
        confirmButton = {
            if (kind == WidgetKind.APP && picked.value.isNotEmpty()) androidx.compose.material3.TextButton(
                onClick = {
                    onCreateMany(picked.value.values.map { it.label to WidgetSpec(WidgetKind.APP, packageName = it.packageName) })
                },
            ) { Text("Add ${picked.value.size}", maxLines = 1, softWrap = false) }
            if (kind == WidgetKind.WEB) androidx.compose.material3.TextButton(
                enabled = url.isNotBlank(),
                onClick = {
                    val name = label.trim().ifBlank {
                        url.trim().removePrefix("https://").removePrefix("http://").substringBefore('/')
                    }
                    onCreate(name, WidgetSpec(WidgetKind.WEB, url = normalisedUrl(url)))
                },
            ) { Text("Add", maxLines = 1, softWrap = false) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = { if (worldClock) worldClock = false else if (kind != null) kind = null else onDismiss() }) {
                Text(if (kind != null || worldClock) "Back" else "Cancel", maxLines = 1, softWrap = false)
            }
        },
    )
}


/** A basic's tile in the New widget chooser: a themed glyph in a disc, its name under. */
@Composable
private fun NewWidgetTile(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(66.dp).clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 6.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(cs.surfaceVariant.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = title, tint = cs.primary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.labelSmall, letterSpacing = androidx.compose.ui.unit.TextUnit(0f, androidx.compose.ui.unit.TextUnitType.Sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row in the New widget chooser; [sub] = one of a fold's children, indented; [fold] = a fold's own row, with its state glyph. */
@Composable
private fun NewWidgetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, blurb: String,
    sub: Boolean = false, fold: Boolean? = null, onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(start = if (sub) 34.dp else 0.dp, top = if (sub) 8.dp else 10.dp, bottom = if (sub) 8.dp else 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = cs.primary, modifier = Modifier.size(if (sub) 20.dp else 22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = if (sub) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, color = cs.primary)
            Text(blurb, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
        // a fold: Down while closed, Up while open (docs/FAMILY_UI.md §4) — an icon, not a text glyph
        if (fold != null) Icon(
            if (fold) com.eumeter.look.EuIcons.Previous else com.eumeter.look.EuIcons.Next,
            contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp),
        )
    }
}


/**
 * BRIGHTNESS, A SLIDER AND NOTHING ELSE (Jim, 2026-11-07: "could just
 * bring up a slider no?"): the screen's level, read here (no permission)
 * and set through euhome, which holds Modify system settings. Two taps on
 * the panel open the display page instead.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun BrightnessSheet(onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val euhome = com.eumeter.app.data.launcher.Euhome
    var level by remember {
        mutableStateOf(
            runCatching { android.provider.Settings.System.getInt(ctx.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) }
                .getOrDefault(128).coerceIn(0, 255) / 255f,
        )
    }
    // Null = fine; "euhome" = not installed; else the grant euhome still needs.
    var need by remember { mutableStateOf<String?>(if (euhome.installed(ctx)) null else "euhome") }
    var lastSent by remember { mutableStateOf(0L) }
    fun send(v: Float, force: Boolean) {
        val now = android.os.SystemClock.uptimeMillis()
        if (!force && now - lastSent < 50) return
        lastSent = now
        val r = euhome.setBrightness(ctx, (v * 255).toInt().coerceIn(0, 255))
        need = when { r == null -> "euhome"; r.need != null -> r.need; else -> null }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(androidx.compose.material.icons.Icons.Outlined.BrightnessLow, contentDescription = null, tint = muted)
                androidx.compose.material3.Slider(
                    value = level,
                    onValueChange = { level = it; send(it, force = false) },
                    onValueChangeFinished = { send(level, force = true) },
                    enabled = need == null || need == "settings",
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                )
                Icon(androidx.compose.material.icons.Icons.Outlined.BrightnessHigh, contentDescription = null, tint = muted)
            }
            when (val n = need) {
                null -> Unit
                "euhome" -> Text(
                    "Moving this needs euhome, the small separate app that holds the home-screen accesses.",
                    style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(top = 4.dp),
                )
                else -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Text(
                        "Allow euhome to modify system settings, and the slider works.",
                        style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.weight(1f),
                    )
                    androidx.compose.material3.TextButton(onClick = { euhome.askQuickGrant(ctx, n); onDismiss() }) { Text("Allow…", maxLines = 1, softWrap = false) }
                }
            }
        }
    }
}

/**
 * "BE HERE NOW": eumeter opened from inside eumeter (Jim, 2026-10-30). Its
 * orb swells in the middle of the screen with the words under it; the orb
 * can be dragged anywhere, and a tap on it sends out a glow. A tap anywhere
 * else (or back) and it fades, and the home is as it was. Hidden fun —
 * three animated floats and a position, nothing heavier.
 */
@Composable
private fun YoureHere() {
    val grow = remember { androidx.compose.animation.core.Animatable(0f) }
    val fade = remember { androidx.compose.animation.core.Animatable(1f) }
    // Each tap's glow is its own wave — a second tap adds one, never cuts the first.
    val waves = remember { androidx.compose.runtime.mutableStateListOf<androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>>() }
    var gone by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var pos by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { grow.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 220f)) }
    fun close() {
        if (closing) return
        closing = true
        scope.launch { fade.animateTo(0f, androidx.compose.animation.core.tween(300)); gone = true }
    }
    if (gone) return
    val density = LocalDensity.current
    val orbPx = with(density) { 160.dp.toPx() }
    androidx.compose.ui.window.Popup(
        alignment        = Alignment.TopStart,
        onDismissRequest = { close() },
        properties       = androidx.compose.ui.window.PopupProperties(focusable = true, clippingEnabled = false),
    ) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = fade.value }
                .pointerInput(Unit) { detectTapGestures { close() } },
        ) {
            val w = with(density) { maxWidth.toPx() }
            val h = with(density) { maxHeight.toPx() }
            val p = pos ?: androidx.compose.ui.geometry.Offset(w / 2f, h / 2f)
            // The glow a tap sends out: a ring of light widening and fading.
            if (waves.isNotEmpty()) androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                waves.forEach { wave ->
                    val g = wave.value
                    if (g <= 0f || g >= 1f) return@forEach
                    val r = orbPx * (0.5f + 2.2f * g)
                    drawCircle(
                        brush = androidx.compose.ui.graphics.Brush.radialGradient(
                            0f to com.eumeter.ui.theme.AmberGlow.copy(alpha = 0f),
                            0.7f to com.eumeter.ui.theme.AmberGlow.copy(alpha = 0.45f * (1f - g)),
                            1f to com.eumeter.ui.theme.AmberGlow.copy(alpha = 0f),
                            center = p, radius = r,
                        ),
                        radius = r, center = p,
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.offset { androidx.compose.ui.unit.IntOffset((p.x - orbPx / 2f).toInt(), (p.y - orbPx / 2f).toInt()) },
            ) {
                com.eumeter.ui.panel.NotificationDot(
                    Modifier
                        .graphicsLayer { scaleX = grow.value; scaleY = grow.value }
                        .pointerInput(Unit) {
                            detectTapGestures {
                                val wave = androidx.compose.animation.core.Animatable(0f)
                                waves.add(wave)
                                scope.launch { wave.animateTo(1f, androidx.compose.animation.core.tween(900)); waves.remove(wave) }
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, d ->
                                change.consume()
                                val cur = pos ?: androidx.compose.ui.geometry.Offset(w / 2f, h / 2f)
                                pos = androidx.compose.ui.geometry.Offset((cur.x + d.x).coerceIn(0f, w), (cur.y + d.y).coerceIn(0f, h))
                            }
                        },
                    size = 160.dp,
                )
                Text(
                    "be here now",
                    // Glowing a little, like the orb.
                    style = MaterialTheme.typography.titleMedium.copy(
                        shadow = androidx.compose.ui.graphics.Shadow(
                            color = com.eumeter.ui.theme.ArcHigh.copy(alpha = 0.9f),
                            blurRadius = with(density) { 14.dp.toPx() },
                        ),
                    ),
                    color = com.eumeter.ui.theme.AmberGlow,
                    modifier = Modifier.graphicsLayer { alpha = grow.value.coerceIn(0f, 1f) },
                )
            }
        }
    }
}


/**
 * Another app's widget, live: a SurfaceView into which euhome embeds the
 * widget it hosts (SurfaceControlViewHost). Asks for it once laid out,
 * follows its size, lets it go when it leaves the screen. Touches on it
 * reach the widget directly.
 */
@androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.R)
private class HostedWidgetView(
    context: Context,
    private val widgetId: Int,
    private val ground: Int,
    private val onProblem: (String?) -> Unit,
) : android.view.SurfaceView(context) {
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private var surface: android.view.SurfaceControlViewHost.SurfacePackage? = null
    /** The name of the attach that gave [surface]; its detach carries it, so euhome lets go of that one only. */
    private var ticket: String? = null
    private var sentW = 0
    private var sentH = 0
    private var asking = false
    private var checking = false
    private var watch: kotlinx.coroutines.Job? = null
    // Every call to euhome for a widget goes through one ordered lane (Euhome.widgetLane).
    private val lane get() = com.eumeter.app.data.launcher.Euhome.widgetLane

    init { holder.setFormat(android.graphics.PixelFormat.TRANSLUCENT) }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        com.eumeter.app.data.launcher.Euhome.holdWidgets(context)   // euhome awake while its widget shows
        fetch()
        // WHILE EUMETER STAYS IN FRONT the surface can still die (euhome's
        // process ended and started anew); this used to be noticed only on
        // leaving and coming back. A cheap look now and then — one small
        // call, only while the window is on screen — catches it.
        watch?.cancel()
        watch = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(WATCH_MS)
                if (windowVisibility == VISIBLE && surface != null) recheck()
            }
        }
    }

    private var resizeJob: kotlinx.coroutines.Job? = null

    // BACK IN VIEW: is the surface still alive? Android ends euhome's process
    // when it likes while eumeter is away, and every surface it had handed
    // out dies with it — the widgets then stayed black boxes until the home
    // was rebuilt (2026-11-17, emulator). Asked on each return; attached
    // anew when euhome no longer knows the widget.
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) recheck()
    }

    /** Does euhome still hold this widget? If it says no, the surface here is dead: a new one is asked for. */
    fun recheck() {
        if (checking || surface == null || !isAttachedToWindow) return
        checking = true
        scope.launch {
            try {
                val alive = withContext(lane) { com.eumeter.app.data.launcher.Euhome.widgetShown(context, widgetId) }
                if (alive == false && isAttachedToWindow && surface != null) {
                    surface?.release(); surface = null; ticket = null
                    fetch()
                }
            } finally { checking = false }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (surface == null) fetch()
        else if (w > 0 && h > 0 && (w != sentW || h != sentH)) {
            // Once the size settles, not every frame of a resize: each send
            // makes the widget lay itself out anew.
            resizeJob?.cancel()
            resizeJob = scope.launch {
                kotlinx.coroutines.delay(120)
                sentW = w; sentH = h
                withContext(lane) { com.eumeter.app.data.launcher.Euhome.resizeWidget(context, widgetId, w, h) }
            }
        }
    }

    private fun fetch() {
        if (asking || surface != null || width <= 0 || height <= 0 || !isAttachedToWindow) return
        asking = true
        val w = width; val h = height
        val token = hostToken
        val displayId = display?.displayId ?: 0
        val density = resources.displayMetrics.density
        val mine = java.util.UUID.randomUUID().toString()
        scope.launch {
            val (pkg, err) = try {
                // Not cancellable: an answer that comes after the view left is still given back (below).
                withContext(lane + kotlinx.coroutines.NonCancellable) {
                    com.eumeter.app.data.launcher.Euhome.attachWidget(context, widgetId, w, h, displayId, token, density, ground, mine)
                }
            } finally { asking = false }
            val p = pkg as? android.view.SurfaceControlViewHost.SurfacePackage
            if (p != null && !isAttachedToWindow) {
                // Left the screen while asking: give back what came, or euhome keeps it.
                p.release()
                kotlinx.coroutines.CoroutineScope(lane).launch { com.eumeter.app.data.launcher.Euhome.detachWidget(context, widgetId, mine) }
                return@launch
            }
            if (p == null) { onProblem(err ?: "Widget unavailable"); return@launch }
            surface?.release()   // an earlier answer: euhome's newest attach is the live one
            surface = p; ticket = mine; sentW = w; sentH = h
            setChildSurfacePackage(p)
            onProblem(null)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        com.eumeter.app.data.launcher.Euhome.releaseWidgets()
        val had = surface != null
        val mine = ticket
        surface?.release(); surface = null; ticket = null
        // Queued NOW, on the lane, so it reaches euhome before any attach
        // asked after it; and with this attach's ticket, so arriving after a
        // newer view's attach (a crossfade keeps the old view a moment) it
        // releases nothing of the newer one.
        if (had) kotlinx.coroutines.CoroutineScope(lane).launch {
            com.eumeter.app.data.launcher.Euhome.detachWidget(context, widgetId, mine)
        }
        watch?.cancel(); watch = null
        asking = false; checking = false   // a call cancelled before it ran must not bar the next attach
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancelChildren()
    }

    private companion object {
        /** How often a shown widget's surface is looked at while eumeter stays in front. */
        const val WATCH_MS = 20_000L
    }
}
