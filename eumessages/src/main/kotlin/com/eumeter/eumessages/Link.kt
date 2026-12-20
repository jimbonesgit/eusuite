package com.eumeter.eumessages

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors

/**
 * THE COMPUTER. eumessages on the person's computer cannot answer anybody by
 * itself: a desktop notification has no reply door, and eumessages speaks no
 * service's protocol. This phone can — through each notification's own reply
 * action, exactly as it does from its own screen. So the two are joined
 * directly: one Bluetooth connection to the ONE paired computer the person
 * chose. The phone tells it every message it writes down; the computer hands
 * back what the person typed there, and this phone sends it.
 *
 * No network is involved (the app still has no INTERNET): Bluetooth, between
 * two devices the person paired themselves, encrypted by that pairing.
 * Nothing is answered that is not the chosen computer. Off unless asked.
 *
 * The computer listens (it is on mains); the phone connects — when there is
 * something to tell, when the computer comes into reach, when the app opens.
 * Lines of JSON, one per message; the words on the wire are in docs of the
 * desktop twin (eumessages-desktop/…/Link.kt), which must agree with this.
 */
object Link {
    /** The service both ends name. */
    val SERVICE: UUID = UUID.fromString("9ae33b5c-bde3-405e-bcb5-b32ecbf2c245")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val work = Executors.newSingleThreadExecutor()
    private val _state = MutableStateFlow("")
    /** Where the link stands, in words for Settings; "" = nothing to say. */
    val state: StateFlow<String> = _state

    @Volatile private var app: Context? = null
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var out: OutputStream? = null
    /** The last message row the computer has been told. */
    @Volatile private var told = Long.MAX_VALUE
    @Volatile private var lastTry = 0L
    @Volatile private var lastState = ""
    private var watching = false

    // ── riding eusync's Nearby (docs/DEVICE_LINK.md) ─────────────────────
    // When eusync on this phone has its Nearby link on, it owns the Bluetooth
    // service both would claim: this link stands down, and the same lines go
    // through eusync's door (its `msg` channel) when Messages is switched on
    // there. eusync absent or its Nearby off: this link exactly as before.
    /** eusync's Nearby is on: messages go through it, never this link's own socket. */
    @Volatile var riding = false; private set
    /** …and its Messages switch is on (else nothing goes, and settings say so). */
    @Volatile private var rideMsg = false
    /** eusync says its msg channel carries now (its `linkIn` event "up"). */
    @Volatile private var rideUp = false
    @Volatile private var lastRideCheck = 0L

    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** The computers this phone is paired with (address, name) — what the person chooses from. */
    @SuppressLint("MissingPermission")
    fun paired(context: Context): List<Pair<String, String>> = runCatching {
        if (!allowed(context)) return emptyList()
        context.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            .filter { it.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER }
            .map { it.address to (it.name ?: it.address) }
    }.getOrDefault(emptyList())

    /** Idempotent: begins watching for things to tell and for the computer coming into reach. */
    fun start(context: Context) {
        val c = context.applicationContext
        app = c
        if (!watching) {
            watching = true
            val store = Store.get(c)
            scope.launch { store.version.collect { poke() } }
            runCatching {
                ContextCompat.registerReceiver(c, object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        val d = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        if (d?.address == store.linkPeer) { lastTry = 0; poke() }      // the computer knocked, or came into reach
                    }
                }, IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED), ContextCompat.RECEIVER_EXPORTED)
            }
        }
        lastTry = 0
        poke()
    }

    /** Something may have changed (a message, a read, a reply door): tell the computer, connecting first if need be. */
    fun poke() { if (app != null) work.execute { runCatching { turn() } } }

    fun stop() { work.execute { drop("") } }

    /** Looks again whether eusync's Nearby is on (settings call it on opening; otherwise at most every half minute). */
    fun recheck() { lastRideCheck = 0; poke() }

    private fun checkRide(c: Context) {
        val now = System.currentTimeMillis()
        if (now - lastRideCheck < 30_000) return
        lastRideCheck = now
        val offers = com.eumeter.seam.EuSeam.hello(c, com.eumeter.common.EuApps.EUSYNC)?.offers.orEmpty()
        val was = riding
        riding = com.eumeter.common.LinkFamily.OFFER in offers
        rideMsg = com.eumeter.common.LinkFamily.offer(com.eumeter.common.LinkFrames.MSG) in offers
        if (riding && !was) {
            // eusync's link may already carry messages: its status says so, and the computer then hears hello
            val st = com.eumeter.seam.EuSeam.call(c, com.eumeter.common.EuApps.EUSYNC, com.eumeter.common.LinkFamily.STATUS)
            rideUp = st?.getBoolean("linked") == true && st.getStringArrayList("chs")?.contains(com.eumeter.common.LinkFrames.MSG) == true
            told = Long.MAX_VALUE; lastState = ""
            if (rideUp) sayHello(Store.get(c))
        }
        if (!riding) rideUp = false
    }

    private fun sayHello(store: Store) =
        send(JSONObject().put("t", "hello").put("v", 1).put("epoch", store.linkEpoch).put("name", Build.MODEL))

    /** What eusync handed over (its door's `linkIn`, eusync alone): a line from the computer, or the msg channel up / down. */
    fun fromEusync(context: Context, line: String?, event: String?) {
        if (app == null) app = context.applicationContext
        work.execute {
            val c = app ?: return@execute
            val store = Store.get(c)
            when (event) {
                "up" -> { riding = true; rideMsg = true; rideUp = true; told = Long.MAX_VALUE; lastState = ""; _state.value = rideLine(store); sayHello(store) }
                "down" -> { rideUp = false; told = Long.MAX_VALUE; _state.value = rideLine(store) }
                else -> if (line != null && riding) runCatching { handle(c, store, line) }
            }
        }
    }

    private fun rideLine(store: Store): String = when {
        !rideMsg -> "Messages go through eusync's Nearby now: switch Messages on there (eusync › Settings › Nearby)."
        rideUp -> "Linked through eusync's Nearby."
        else -> "Through eusync's Nearby: the computer is not linked right now."
    }

    private fun turn() {
        val c = app ?: return
        val store = Store.get(c)
        checkRide(c)
        if (riding) {
            if (socket != null) drop("")
            _state.value = rideLine(store)
            if (rideUp && told != Long.MAX_VALUE) pump(store)
            return
        }
        if (!store.link || store.linkPeer.isBlank()) { if (socket != null) drop(""); _state.value = ""; return }
        if (!allowed(c)) { _state.value = "Needs the Nearby devices permission."; return }
        if (out == null) {
            // one try per half minute at most: an absent computer costs a failed connect, not a busy radio
            val now = System.currentTimeMillis()
            if (now - lastTry < 30_000) return
            lastTry = now
            connect(c, store)
        }
        if (out != null && told != Long.MAX_VALUE) pump(store)
    }

    @SuppressLint("MissingPermission")
    private fun connect(c: Context, store: Store) {
        val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) { _state.value = "Bluetooth is off."; return }
        val device = adapter.bondedDevices.orEmpty().firstOrNull { it.address == store.linkPeer }
        if (device == null) { _state.value = "${store.linkPeerName} is no longer paired with this phone."; return }
        val s = try {
            device.createRfcommSocketToServiceRecord(SERVICE).also { it.connect() }
        } catch (t: Throwable) {
            _state.value = "${store.linkPeerName} is not in reach, or eumessages is not running there."
            return
        }
        socket = s; out = s.outputStream; told = Long.MAX_VALUE; lastState = ""
        _state.value = "Linked with ${store.linkPeerName}."
        send(JSONObject().put("t", "hello").put("v", 1).put("epoch", store.linkEpoch).put("name", Build.MODEL))
        Thread({ read(c, s) }, "eumessages-link").apply { isDaemon = true }.start()
    }

    private fun drop(why: String) {
        runCatching { socket?.close() }
        socket = null; out = null; told = Long.MAX_VALUE
        if (why.isNotBlank()) _state.value = why
    }

    private fun send(o: JSONObject): Boolean = if (riding) sendThroughEusync(o) else try {
        val bytes = (o.toString() + "\n").toByteArray()
        synchronized(this) { out?.apply { write(bytes); flush() } ?: return false }
        true
    } catch (t: Throwable) { false }

    private fun sendThroughEusync(o: JSONObject): Boolean {
        val c = app ?: return false
        if (!rideUp) return false
        return com.eumeter.seam.EuSeam.call(c, com.eumeter.common.EuApps.EUSYNC, com.eumeter.common.LinkFamily.SEND, com.eumeter.common.LinkFrames.MSG,
            android.os.Bundle().apply { putString("line", o.toString()) }, timeoutMs = 4_000)?.getBoolean("ok") == true
    }

    /** Everything written down since the computer's last row, then how each conversation stands. */
    private fun pump(store: Store) {
        while (true) {
            val rows = store.msgsAfter(told)
            if (rows.isEmpty()) break
            for (r in rows) {
                val ok = send(JSONObject().put("t", "msg").put("id", r.id).put("pkg", r.pkg).put("key", r.key).put("title", r.title).put("group", r.group)
                    .put("addr", r.addr).put("sender", r.sender).put("text", r.text).put("time", r.time).put("out", r.out))
                if (!ok) { drop("The link dropped."); return }
                told = r.id
            }
        }
        // unread counts, and which conversations this phone can answer right now (their reply door is in hand)
        val convs = JSONArray()
        for ((pkg, key, unread) in store.convStates()) {
            val reply = InboxService.canReply(pkg, key)
            if (unread > 0 || reply) convs.put(JSONObject().put("pkg", pkg).put("key", key).put("unread", unread).put("reply", reply))
        }
        // each conversation's notifications (quiet / always through): one choice on both ends
        val notify = JSONArray()
        for ((pkg, key, n) in store.notifyConvs()) notify.put(JSONObject().put("pkg", pkg).put("key", key).put("n", n))
        // the community each group stands under (shared/Communities.kt)
        val filed = JSONArray()
        for ((pkg, key, c) in store.filedConvs()) filed.put(JSONObject().put("pkg", pkg).put("key", key).put("c", c))
        val state = convs.toString() + notify.toString() + filed.toString()
        if (state != lastState) {
            if (send(JSONObject().put("t", "state").put("convs", convs).put("label", labels(store)).put("notify", notify).put("filed", filed))) lastState = state else drop("The link dropped.")
        }
    }

    /** What each app is called here, so the computer names sources as the phone does. */
    private fun labels(store: Store): JSONObject = JSONObject().also { o ->
        val c = app ?: return@also
        for (s in store.sources()) runCatching { o.put(s.pkg, c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(s.pkg, 0)).toString()) }
    }

    private fun read(c: Context, s: BluetoothSocket) {
        val store = Store.get(c)
        try {
            s.inputStream.bufferedReader().forEachLine { line -> handle(c, store, line) }
        } catch (_: Throwable) { }
        work.execute { if (socket === s) drop("${store.linkPeerName} went out of reach.") }
    }

    /** One line from the computer, by this link's socket or through eusync's Nearby. */
    private fun handle(c: Context, store: Store, line: String) {
                val o = runCatching { JSONObject(line) }.getOrNull() ?: return
                when (o.optString("t")) {
                    // the computer (through eusync) asks for hello again: it came up after the link did
                    "again" -> work.execute { if (riding) { told = Long.MAX_VALUE; lastState = ""; sayHello(store) } }
                    // the computer says where it stands: the last row it has, if it knows this store at all
                    "since" -> work.execute { told = if (o.optString("epoch") == store.linkEpoch) o.optLong("id") else 0; lastState = ""; runCatching { pump(store) } }
                    "send" -> work.execute {
                        val pkg = o.optString("pkg"); val key = o.optString("key"); val text = o.optString("text")
                        val conv = store.convByKey(pkg, key)
                        // by the one door every message leaves by (Sending): its row here says how it went
                        val ok = conv != null && Sending.send(c, store, conv, text)
                        send(JSONObject().put("t", "sent").put("n", o.optLong("n")).put("ok", ok))
                    }
                    // the person set a conversation's notifications on the computer: the same here
                    "notify" -> work.execute {
                        val n = o.optInt("n", -1)
                        if (n in 0..2) store.convByKey(o.optString("pkg"), o.optString("key"))?.let { if (it.notify != n) store.setNotify(it.id, n) }
                    }
                    "read" -> work.execute {
                        val pkg = o.optString("pkg"); val key = o.optString("key")
                        // read on the computer = read here, by the same route as reading here (Reading)
                        store.convByKey(pkg, key)?.let { Reading.markRead(c, store, it) }
                    }
                    "face" -> work.execute {
                        val conv = store.convByKey(o.optString("pkg"), o.optString("key")) ?: return@execute
                        val f = store.avatarFile(conv.id)
                        if (f.exists() && f.length() in 1..120_000) send(JSONObject().put("t", "face").put("pkg", conv.pkg).put("key", conv.key).put("png", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)))
                    }
                }
    }
}
