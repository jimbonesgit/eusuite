package com.eumeter.eusync.nearby

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.LinkFamily
import com.eumeter.common.LinkFrames
import com.eumeter.common.LinkHome
import com.eumeter.common.LinkHost
import com.eumeter.common.LinkSession
import com.eumeter.common.LinkState
import com.eumeter.eusync.EusyncStore
import com.eumeter.eusync.MainActivity
import com.eumeter.eusync.R
import com.eumeter.seam.EuSeam
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors

/**
 * NEARBY, THE PHONE'S END (docs/DEVICE_LINK.md). eusync owns the device link:
 * one Bluetooth connection (RFCOMM, [LinkFrames.SERVICE_UUID]) to the ONE
 * paired computer the person chose, carrying the family's channels
 * (eu-common [LinkSession]: pairing with a code on both screens, sealed
 * frames, each channel on at both ends, a message never behind a file).
 *
 * The computer listens (eusync's helper, on mains); this phone connects —
 * when the computer knocks (ACL_CONNECTED, [NearbyReceiver]), when eusync
 * opens, when something is to be sent, when Nearby is switched on, and
 * every few minutes while [NearbyService] runs; at most one try per 30 s.
 *
 * What arrives: `msg` goes to eumessages through its door (LinkFamily.IN);
 * `open`, `clip` and `file` land here with one notification each.
 */
object NearbyLink {
    private val SERVICE: UUID = UUID.fromString(LinkFrames.SERVICE_UUID)
    const val EXTRA_OPEN_SCREEN = "eusync_nearby"

    private const val CH_SERVICE = "nearby"
    private const val CH_ARRIVED = "nearby_arrived"
    private const val CH_QUIET = "nearby_quiet"
    /** The codes of a first link: they wait on the person, so this one may come over what is in front. */
    private const val CH_PAIRING = "nearby_pairing"
    /** The share sheet's own row for the chosen computer (res/xml/shortcuts.xml names the same category). */
    private const val SHARE_ID = "nearby-computer"
    private const val SHARE_CATEGORY = "com.eumeter.eusync.category.SEND_TO_COMPUTER"
    const val NOTIF_SERVICE = 7301
    private const val NOTIF_PAIRING = 7302

    @Volatile private var app: Context? = null
    @Volatile private var homeRef: LinkHome? = null
    @Volatile private var sessionRef: LinkSession? = null

    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "eusync-nearby").apply { isDaemon = true } }
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var lastTry = 0L
    @Volatile private var note = ""

    private val _state = MutableStateFlow<LinkState?>(null)
    /** Where the link stands (null until first asked). */
    val state: StateFlow<LinkState?> = _state
    /** Bumped whenever a setting here changes, so screens re-read [home]. */
    val version = MutableStateFlow(0)
    /** Set when a notification asked for the Nearby screen; eusync's app opens it. */
    val screenOpen = MutableStateFlow(false)
    /** How many Nearby pages are on screen (NearbyBody): the codes are in front of the person already. */
    val bodyShown = java.util.concurrent.atomic.AtomicInteger()
    /** The Nearby screen was opened by a code arriving, not by the person: it closes again if the code goes unanswered. */
    @Volatile private var openedForCode = false

    /** Readies the link's engine (idempotent). Nothing connects until [poke]. */
    fun init(ctx: Context): LinkSession {
        sessionRef?.let { return it }
        synchronized(this) {
            sessionRef?.let { return it }
            val c = ctx.applicationContext
            app = c
            val home = LinkHome(File(c.filesDir, "nearby"))
            homeRef = home
            val s = LinkSession(home, phone = true, myName = { myName(c) }, host = Host(c))
            sessionRef = s
            _state.value = s.state
            work.execute { shareTarget(c) }
            return s
        }
    }

    fun home(ctx: Context): LinkHome { init(ctx); return homeRef!! }
    fun session(ctx: Context): LinkSession = init(ctx)

    private fun myName(c: Context) = runCatching { EusyncStore.get(c).deviceName }.getOrNull() ?: Build.MODEL ?: "Phone"

    fun allowed(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /**
     * The devices this phone is paired with (address, name): what the person chooses from. Every one of them, those
     * that say they are a computer first (a laptop that calls itself something else could never be chosen before).
     */
    @SuppressLint("MissingPermission")
    fun paired(ctx: Context): List<Pair<String, String>> = runCatching {
        if (!allowed(ctx)) return emptyList()
        NearbyShare.computersFirst(
            ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty().map {
                NearbyShare.Paired(it.address, it.name ?: it.address, it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER)
            },
        ).map { it.addr to it.name }
    }.getOrDefault(emptyList())

    // ── what the screen and the family call ───────────────────────────────

    fun setOn(ctx: Context, on: Boolean) {
        val home = home(ctx)
        home.on = on
        bump()
        if (on) { NearbyService.start(ctx); poke(ctx, force = true) }
        else { NearbyService.stop(ctx); work.execute { drop("") } }
    }

    fun choose(ctx: Context, addr: String, name: String) {
        val home = home(ctx)
        if (home.deviceAddr == addr) return
        home.chooseDevice(addr, name)
        bump()
        work.execute { drop("") }
        poke(ctx, force = true)
    }

    fun setChannel(ctx: Context, ch: String, on: Boolean) {
        home(ctx).setChannel(ch, on)
        session(ctx).switchesChanged()
        bump()
    }

    /** Forgets the computer's key: the next connection is a pairing with a fresh code. */
    fun forgetKey(ctx: Context) {
        home(ctx).forgetPeer()
        bump()
        work.execute { drop("") }
        poke(ctx, force = true)
    }

    fun confirm(ctx: Context, same: Boolean) {
        session(ctx).confirmPairing(same)
        cancelPairingNote(ctx)
    }

    /** The name the computer goes by here. */
    fun peer(ctx: Context): String = home(ctx).let { h -> h.peerName.ifBlank { h.deviceName }.ifBlank { "the computer" } }

    /** One plain line for settings and the service's notification. */
    fun line(ctx: Context): String {
        val h = home(ctx)
        val st = session(ctx).state
        return when {
            !h.on -> ""
            h.deviceAddr.isBlank() -> "Choose your computer."
            !allowed(ctx) -> "Needs the Nearby devices permission."
            st.phase != LinkSession.Phase.IDLE -> st.line
            else -> note.ifBlank { st.line }.ifBlank { "Looking for ${peer(ctx)}…" }
        }
    }

    /**
     * Sends [frame] on [ch] (`msg`: [line] instead); null when it went, else
     * why not. Not linked: a connection is tried, for the next send.
     */
    fun send(ctx: Context, ch: String, frame: JSONObject?, line: String? = null): String? {
        val s = session(ctx)
        val ok = if (ch == LinkFrames.MSG) line != null && s.sendMsgLine(line) else frame != null && s.send(ch, frame)
        if (ok) return null
        val st = s.state
        if (!st.linked) poke(ctx)
        return LinkFamily.whyNot(home(ctx).on, st.linked, ch in st.chs, ch, peer(ctx), phone = true)
            .ifBlank { "${LinkFrames.label(ch)} can't go from here." }
    }

    /** The computer knocked (it came into reach): try now. */
    fun knocked(ctx: Context) {
        init(ctx)
        lastTry = 0
        if (home(ctx).on) { NearbyService.start(ctx); poke(ctx, force = true) }
    }

    /** Connects if it should and can (off the caller's thread). */
    fun poke(ctx: Context, force: Boolean = false) {
        init(ctx)
        work.execute { runCatching { connect(force) } }
    }

    // ── the connection ───────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    private fun connect(force: Boolean) {
        val c = app ?: return
        val home = homeRef ?: return
        val session = sessionRef ?: return
        if (!home.on || home.deviceAddr.isBlank()) { drop(""); return }
        if (socket != null) return
        if (!allowed(c)) { note = "Needs the Nearby devices permission."; publish(); return }
        val now = System.currentTimeMillis()
        if (!force && now - lastTry < 30_000) return
        lastTry = now
        val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { note = "Bluetooth is off."; publish(); return }
        val device = adapter.bondedDevices.orEmpty().firstOrNull { it.address == home.deviceAddr }
        if (device == null) { note = "${home.deviceName} is no longer paired with this phone."; publish(); return }
        val s = try {
            device.createRfcommSocketToServiceRecord(SERVICE).also { it.connect() }
        } catch (t: Throwable) {
            note = "${peer(c)} is not in reach, or eusync's Nearby is not on there."
            publish()
            return
        }
        socket = s
        note = ""
        val out: OutputStream = s.outputStream
        val conn = session.attach({ line ->
            val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
            synchronized(out) { out.write(bytes); out.flush() }
        }, { runCatching { s.close() } })
        Thread({
            runCatching { LinkFrames.readLines(s.inputStream) { session.heard(it, conn) } }
            runCatching { s.close() }
            session.detached(conn)
            work.execute { if (socket === s) socket = null }
        }, "eusync-nearby-read").apply { isDaemon = true }.start()
    }

    private fun drop(why: String) {
        val s = socket
        socket = null
        runCatching { s?.close() }
        sessionRef?.detached()
        note = why
        publish()
    }

    private fun bump() { version.value = version.value + 1; publish(); app?.let { c -> work.execute { shareTarget(c) } } }

    /**
     * THE COMPUTER, AMONG THE SHARE SHEET'S OWN TARGETS (Jim, 2026-12-23: "share photo on mobile i dont see send to
     * computer"). The entry "Send to computer" was there, but among every app that takes a share, in the order
     * Android ranks them, so a new app stands far along the row or under More. A sharing shortcut puts the chosen
     * computer, by its name and with eusync's icon, in the row of direct targets at the top. Only while Nearby is
     * on and a computer is chosen; gone when either stops. The same row shows under a long press on eusync's icon,
     * where it opens the Nearby page: so it carries the computer's name alone, which is true in both places.
     */
    private fun shareTarget(c: Context) {
        runCatching {
            val h = homeRef ?: return
            if (!h.on || h.deviceAddr.isBlank()) {
                androidx.core.content.pm.ShortcutManagerCompat.removeLongLivedShortcuts(c, listOf(SHARE_ID))
                return
            }
            val name = h.peerName.ifBlank { h.deviceName }.ifBlank { "Computer" }
            val shortcut = androidx.core.content.pm.ShortcutInfoCompat.Builder(c, SHARE_ID)
                .setShortLabel(name)
                .setLongLabel(name)
                .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(c, R.mipmap.ic_launcher))
                .setCategories(setOf(SHARE_CATEGORY))
                .setLongLived(true)
                .setIntent(Intent(c, MainActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(EXTRA_OPEN_SCREEN, true))
                .build()
            androidx.core.content.pm.ShortcutManagerCompat.pushDynamicShortcut(c, shortcut)
        }
    }

    private fun publish() {
        val s = sessionRef ?: return
        _state.value = s.state
        app?.let { NearbyService.refresh(it) }
    }

    // ── what arrives ─────────────────────────────────────────────────────

    private class Host(private val c: Context) : LinkHost {
        override fun deliver(ch: String, frame: JSONObject) {
            when (ch) {
                LinkFrames.MSG -> EuSeam.call(c, EuApps.EUMESSAGES, LinkFamily.IN, null, Bundle().apply { putString("line", frame.toString()) }, timeoutMs = 4_000)
                LinkFrames.OPEN -> opened(c, frame.optString("url"), frame.optString("title"))
                LinkFrames.CLIP -> copied(c, frame.optString("text"))
            }
        }

        override fun msgUp(up: Boolean) {
            EuSeam.call(c, EuApps.EUMESSAGES, LinkFamily.IN, null, Bundle().apply { putString("event", if (up) "up" else "down") }, timeoutMs = 4_000)
        }

        override fun fileArrived(part: File, name: String, mime: String) = landed(c, part, name, mime)

        override fun fileSent(name: String) {}
        override fun fileFailed(name: String, why: String) {
            notify(c, CH_ARRIVED, name.hashCode(), "$name did not go to ${peer(c)}", why, null)
        }

        override fun pairing(code: String) {
            // it waits on the person (Jim, 2026-12-23: codes confirmed on one device and never seen on the other):
            // with eusync in front on another page, the Nearby page takes its place; otherwise a notice that may
            // come over what is in front (Android lets nothing more be brought forward from the background)
            if (bodyShown.get() == 0) { openedForCode = true; screenOpen.value = true }
            notify(c, CH_PAIRING, NOTIF_PAIRING, "Pairing with ${peer(c)}", "Check that the computer shows $code, then tap to confirm in eusync.", screenIntent(c))
        }

        override fun changed(state: LinkState) {
            _state.value = state
            if (state.code == null) {
                cancelPairingNote(c)
                // a code that left unanswered while eusync was not looked at: the page it opened is not left standing
                if (openedForCode && bodyShown.get() == 0) screenOpen.value = false
                openedForCode = false
            }
            NearbyService.refresh(c)
        }
    }

    fun screenIntent(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 7310,
        Intent(c, MainActivity::class.java).putExtra(EXTRA_OPEN_SCREEN, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun cancelPairingNote(c: Context) {
        runCatching { c.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_PAIRING) }
    }

    /** `open`: a tap opens it, as the person's phone opens such a thing (eu:// in the family app it names). */
    private fun opened(c: Context, sent: String, title: String) {
        // whatever the computer sent: only a web address or a family link, and exactly what was checked
        val url = LinkFrames.openTarget(sent) ?: return
        val link = EuLink.parse(url)
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        link?.target?.androidPackage?.let { view.setPackage(it) }
        val pi = PendingIntent.getActivity(c, url.hashCode(), view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // a web page's title is the sender's word: the address it really opens stands under it
        val what = if (link != null) title.ifBlank { link.title() } else if (title.isBlank()) url else "$title\n$url"
        notify(c, CH_ARRIVED, url.hashCode(), "Open from ${peer(c)}", what, pi)
    }

    /** `clip`: onto this phone's clipboard, with one quiet notification. */
    private fun copied(c: Context, text: String) {
        if (text.isEmpty()) return
        runCatching {
            val cm = c.getSystemService(ClipboardManager::class.java)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                runCatching { cm?.setPrimaryClip(ClipData.newPlainText("From ${peer(c)}", text)) }
            }
        }
        notify(c, CH_QUIET, 7320, "Copied from ${peer(c)}", LinkFrames.firstLine(text), null)
    }

    /** `file`: into Download › From computer, with a notification that opens it. */
    private fun landed(c: Context, part: File, name: String, mime: String) {
        val type = mime.ifBlank { "application/octet-stream" }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, LinkFrames.safeName(name))
                    put(MediaStore.Downloads.MIME_TYPE, type)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/From computer")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val r = c.contentResolver
                val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("no place")
                r.openOutputStream(uri)!!.use { out -> part.inputStream().use { it.copyTo(out) } }
                r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                part.delete()
                val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                val pi = PendingIntent.getActivity(c, uri.hashCode(), view, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                notify(c, CH_ARRIVED, uri.hashCode(), "Received $name from ${peer(c)}", "In Download › From computer.", pi)
            } else {
                // Android 8–9: the shared Download folder would need a storage permission; kept with eusync instead
                val dir = File(c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "From computer").apply { mkdirs() }
                val dest = LinkFrames.freeFile(dir, name)
                part.copyTo(dest); part.delete()
                notify(c, CH_ARRIVED, dest.hashCode(), "Received $name from ${peer(c)}",
                    "This Android keeps it in eusync's own folder: Android › data › com.eumeter.eusync › files › Download › From computer.", null)
            }
        } catch (t: Throwable) {
            part.delete()
            notify(c, CH_ARRIVED, name.hashCode(), "$name from ${peer(c)} could not be saved", t.message ?: "No room for it.", null)
        }
    }

    // ── notifications ────────────────────────────────────────────────────

    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT < 26) return
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "Nearby link", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while Nearby keeps the link with your computer."
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_ARRIVED, "From your computer", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "A page to open, a file received."
        })
        nm.createNotificationChannel(NotificationChannel(CH_PAIRING, "Pairing code to confirm", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "The first time this phone and your computer link: the code to compare on both."
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_QUIET, "Copied from your computer", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Text the computer put on this phone's clipboard."
            setShowBadge(false)
        })
    }

    fun serviceNotification(c: Context): android.app.Notification {
        channels(c)
        val line = line(c).ifBlank { "Nearby is on." }
        return NotificationCompat.Builder(c, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_plane)
            .setContentTitle("Nearby")
            .setContentText(line)
            .setStyle(NotificationCompat.BigTextStyle().bigText(line))
            .setOngoing(true).setSilent(true).setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(screenIntent(c))
            .build()
    }

    private fun notify(c: Context, channel: String, id: Int, title: String, text: String, tap: PendingIntent?) {
        runCatching {
            channels(c)
            val n = NotificationCompat.Builder(c, channel)
                .setSmallIcon(R.drawable.ic_plane)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .apply {
                    if (tap != null) setContentIntent(tap)
                    if (channel == CH_QUIET) setSilent(true)
                    if (channel == CH_PAIRING) { setPriority(NotificationCompat.PRIORITY_HIGH); setOnlyAlertOnce(true) }
                }
                .build()
            c.getSystemService(NotificationManager::class.java)?.notify(id, n)
        }
    }
}
