package com.eumeter.eumessages.signal

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.eumeter.eumessages.Conv
import com.eumeter.eumessages.Incoming
import com.eumeter.eumessages.Later
import com.eumeter.eumessages.Notifier
import com.eumeter.eumessages.Parsed
import com.eumeter.eumessages.SIGNAL
import com.eumeter.eumessages.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.signal.libsignal.net.AuthenticatedChatConnection
import org.signal.libsignal.net.ChatConnection
import org.signal.libsignal.net.ChatConnectionListener
import org.signal.libsignal.net.ChatServiceException
import org.signal.libsignal.net.Network
import org.signal.libsignal.net.ProvisioningConnection
import org.signal.libsignal.net.ProvisioningConnectionListener
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECPrivateKey
import org.signal.libsignal.provisioning.RecvProvisionCiphertextState
import org.signal.libsignal.zkgroup.groups.GroupMasterKey
import org.signal.libsignal.zkgroup.groups.GroupSecretParams
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * SIGNAL, LINKED TO EUMESSAGES AS ONE OF THE PERSON'S DEVICES (stage S1;
 * Jim 2026-11-20: "signal license fine, go ahead with signal too").
 *
 * The person scans a code with Signal on their phone (Settings › Linked
 * devices), as they would for Signal Desktop. From then on eumessages is
 * one of their devices: messages arrive here encrypted and are opened here,
 * and what is written here leaves from here — no notification in between,
 * at any time, not only while a notification is up.
 *
 * Built only on libsignal (Signal's official library, AGPL-3.0): its
 * provisioning, chat connection and protocol. NEVER RUN AGAINST SIGNAL'S
 * SERVERS: nothing here could be exercised from the development machine.
 * The first link is Jim's, on his phone, after the checks listed in
 * docs/EUMESSAGES_CLIENTS.md §S.
 *
 * S1 carries: one-to-one text both ways, messages sent from the person's
 * other devices, read state both ways (read here sends a read receipt when
 * the account allows them, and a read sync), reactions and quoted replies
 * as they arrive (shown as lines), group messages as they arrive. NOT YET:
 * sending to groups, sending a reaction or a quote, attachments' contents,
 * group names, edits.
 */
object SignalLink {

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "eumessages-signal").apply { isDaemon = true } }
    private val _state = MutableStateFlow("")
    /** What the link is doing, in words, for Settings. */
    val state: StateFlow<String> = _state
    private val _linkUrl = MutableStateFlow<String?>(null)
    /** While linking: the address to show as a QR code. */
    val linkUrl: StateFlow<String?> = _linkUrl

    private const val USER_AGENT = "eumessages"
    @Volatile private var network: Network? = null
    @Volatile private var chat: AuthenticatedChatConnection? = null
    @Volatile private var provisioning: ProvisioningConnection? = null

    private fun network(): Network = network ?: Network(Network.Environment.PRODUCTION, USER_AGENT).also { network = it }

    fun linked(context: Context): Boolean = runCatching { SignalStore.get(context).account() != null }.getOrDefault(false)

    // ── what OwnRoutes asks ─────────────────────────────────────────────────
    fun owns(pkg: String, key: String): Boolean = pkg == SIGNAL && (key.startsWith(ACI) || key.startsWith(GROUP))
    fun canSend(context: Context, key: String): Boolean = linked(context) && key.startsWith(ACI)
    fun supersedes(context: Context, pkg: String): Boolean = pkg == SIGNAL && linked(context)

    const val ACI = "aci:"
    const val GROUP = "grp:"

    // ── linking ─────────────────────────────────────────────────────────────

    /** Opens the provisioning socket; [linkUrl] then carries the code to scan. */
    fun startLink(context: Context) {
        val app = context.applicationContext
        _state.value = "Asking Signal for a code…"
        io.execute {
            runCatching {
                val keys = RecvProvisionCiphertextState.generate()
                provisioning = network().connectProvisioning(object : ProvisioningConnectionListener {
                    override fun onReceivedAddress(conn: ProvisioningConnection, address: String, ack: ChatConnectionListener.ServerMessageAck) {
                        _linkUrl.value = SignalCore.linkUrl(address, keys.publicKey.serialize())
                        _state.value = "Scan this with Signal on your phone: Settings › Linked devices › Link new device."
                        runCatching { ack.send() }
                    }
                    override fun onReceivedEnvelope(conn: ProvisioningConnection, envelope: ByteArray, ack: ChatConnectionListener.ServerMessageAck) {
                        runCatching { ack.send() }
                        _linkUrl.value = null
                        _state.value = "Linking…"
                        io.execute {
                            runCatching { finishLink(app, SignalProtos.provisionMessage(keys.decryptEnvelope(envelope))) }
                                .onFailure { _state.value = "Linking didn't finish: ${it.javaClass.simpleName}. Nothing was kept." ; SignalStore.get(app).wipe() }
                            runCatching { conn.disconnect() }
                        }
                    }
                    override fun onConnectionInterrupted(conn: ProvisioningConnection, e: ChatServiceException) {
                        if (_linkUrl.value != null) { _linkUrl.value = null; _state.value = "The code expired. Ask for a new one." }
                    }
                }).get(30, TimeUnit.SECONDS).also { it.start() }
            }.onFailure { _state.value = "Couldn't reach Signal: ${it.javaClass.simpleName}." }
        }
    }

    /** eumessages came to the front: connect while it is open (and keep the 15-minute fetch in place). */
    fun wake(context: Context) {
        val app = context.applicationContext
        io.execute { if (linked(app)) { schedule(app); connect(app) } }
    }

    fun cancelLink() { runCatching { provisioning?.disconnect() }; provisioning = null; _linkUrl.value = null; _state.value = "" }

    private fun finishLink(context: Context, p: SignalProtos.ProvisionMessage) {
        val store = SignalStore.get(context)
        val aciPub = p.aciIdentityPublic ?: error("no identity"); val aciPriv = p.aciIdentityPrivate ?: error("no identity")
        val aciIdentity = IdentityKeyPair(IdentityKey(aciPub), ECPrivateKey(aciPriv))
        val pniIdentity = if (p.pniIdentityPublic != null && p.pniIdentityPrivate != null) IdentityKeyPair(IdentityKey(p.pniIdentityPublic), ECPrivateKey(p.pniIdentityPrivate)) else null
        val number = p.number ?: error("no number")
        val password = SignalCore.newPassword()
        val regId = SignalCore.registrationId(); val pniRegId = SignalCore.registrationId()
        val aciKeys = SignalCore.signedKeys(aciIdentity, 1, 0xFFFFFF)
        val pniKeys = SignalCore.signedKeys(pniIdentity ?: aciIdentity, 2, 0xFFFFFE)
        val body = SignalCore.linkRequestJson(p.provisioningCode ?: error("no code"), regId, pniRegId,
            SignalCore.deviceName("eumessages", aciIdentity.publicKey.publicKey), aciKeys, pniKeys)
        val auth = "Basic " + SignalCore.enc("$number:$password".toByteArray())
        val unauth = network().connectUnauthChat(object : ChatConnectionListener {
            override fun onIncomingMessage(c: ChatConnection, e: ByteArray, t: Long, ack: ChatConnectionListener.ServerMessageAck) = Unit
        }).get(30, TimeUnit.SECONDS).also { it.start() }
        val r = unauth.send(ChatConnection.Request("PUT", "/v1/devices/link", mapOf("Authorization" to auth, "Content-Type" to "application/json"), body.toString().toByteArray(), 30_000)).get(40, TimeUnit.SECONDS)
        runCatching { unauth.disconnect() }
        if (r.status() !in 200..299) error("the server said ${r.status()}")
        val linked = SignalCore.linkedFrom(String(r.body() ?: ByteArray(0)))
        store.saveAccount(SignalStore.Account(linked.aci, linked.pni ?: p.pni, number, linked.deviceId, password, aciIdentity, pniIdentity, regId, pniRegId, p.profileKey, p.readReceipts))
        store.storeSignedPreKey(aciKeys.signed.id, aciKeys.signed); store.storeLastResortKyber(aciKeys.lastResort)
        _state.value = "Linked. Messages arrive here from now on."
        connect(context)
        refillKeys(context)
        schedule(context)
    }

    /** Unlinks: everything this device held goes. The person removes it from their phone's list too (Signal › Linked devices). */
    fun unlink(context: Context) {
        io.execute {
            runCatching { chat?.disconnect() }; chat = null
            SignalStore.get(context).wipe()
            WorkManager.getInstance(context).cancelUniqueWork(WORK)
            _state.value = "Unlinked here. Remove “eumessages” in Signal › Settings › Linked devices on your phone as well."
        }
    }

    // ── the connection ──────────────────────────────────────────────────────

    /** Connects (if linked and not connected); [drained] is told when the server has nothing more queued. */
    fun connect(context: Context, drained: (() -> Unit)? = null) {
        val app = context.applicationContext
        val acct = SignalStore.get(app).account() ?: return
        if (chat != null) { drained?.invoke(); return }
        runCatching {
            chat = network().connectAuthChat(acct.username, acct.password, false, object : ChatConnectionListener {
                override fun onIncomingMessage(c: ChatConnection, envelope: ByteArray, serverDeliveryTimestamp: Long, ack: ChatConnectionListener.ServerMessageAck) {
                    io.execute {
                        // acknowledged only once handled: a message that could not be written down is delivered again
                        val ok = runCatching { receive(app, SignalProtos.envelope(envelope)) }.isSuccess
                        if (ok) runCatching { ack.send() }
                    }
                }
                override fun onQueueEmpty(c: ChatConnection) { io.execute { drained?.invoke() } }
                override fun onConnectionInterrupted(c: ChatConnection, e: ChatServiceException?) { chat = null; _state.value = "Not connected just now; it reconnects by itself." }
            }).get(30, TimeUnit.SECONDS).also { it.start() }
            _state.value = "Connected."
        }.onFailure { chat = null; _state.value = "Couldn't connect: ${it.javaClass.simpleName}."; drained?.invoke() }
    }

    private fun request(context: Context, method: String, path: String, body: JSONObject? = null): ChatConnection.Response {
        if (chat == null) connect(context)
        val c = chat ?: error("not connected")
        return c.send(ChatConnection.Request(method, path, if (body != null) mapOf("Content-Type" to "application/json") else emptyMap(), body?.toString()?.toByteArray() ?: ByteArray(0), 30_000)).get(40, TimeUnit.SECONDS)
    }

    /** Keeps one-time keys on the server so people can start sessions with this device. */
    private fun refillKeys(context: Context) {
        val store = SignalStore.get(context)
        val acct = store.account() ?: return
        val next = store.counter("nextPreKey", 100)
        val pre = SignalCore.oneTimePreKeys(next, 50).onEach { store.storePreKey(it.id, it) }
        val ky = SignalCore.oneTimeKyberKeys(acct.aciIdentity, next, 50).onEach { store.storeKyberPreKey(it.id, it) }
        store.setCounter("nextPreKey", next + 50)
        runCatching { request(context, "PUT", "/v2/keys?identity=aci", SignalCore.uploadKeysJson(pre, ky)) }
    }

    // ── receiving ───────────────────────────────────────────────────────────

    private fun receive(context: Context, env: SignalProtos.Envelope) {
        val sstore = SignalStore.get(context)
        val acct = sstore.account() ?: return
        val opened = SignalCore.open(sstore, acct.aci, acct.number, acct.deviceId, SignalCore.trust(), env) ?: return
        val c = opened.content
        val store = Store.get(context)
        c.data?.let { d ->
            d.profileKey?.let { k -> sstore.setProfileKey(opened.senderAci, k); learnName(context, opened.senderAci) }
            land(context, store, sstore, opened.senderAci, d, out = false)
        }
        c.sync?.sent?.let { s -> s.message?.let { d -> land(context, store, sstore, s.destinationServiceId ?: return@let, d, out = true) } }
        // read on another of the person's devices: read here too
        c.sync?.read?.mapNotNull { it.senderAci }?.distinct()?.forEach { aci -> store.markRead(SIGNAL, ACI + aci) }
    }

    private fun groupKey(master: ByteArray): String =
        GROUP + SignalCore.enc(GroupSecretParams.deriveFromMasterKey(GroupMasterKey(master)).publicParams.groupIdentifier.serialize())

    /** One message, written down as it came (raw), in its conversation. */
    private fun land(context: Context, store: Store, sstore: SignalStore, other: String, d: SignalProtos.DataMessage, out: Boolean) {
        val group = d.groupMasterKey != null
        val key = if (group) groupKey(d.groupMasterKey!!) else ACI + other
        val name = sstore.person(other).second.ifBlank { store.convByKey(SIGNAL, ACI + other)?.title ?: "" }
        val title = if (group) store.convByKey(SIGNAL, key)?.title ?: "Signal group" else name.ifBlank { "Signal contact" }
        val text = when {
            d.reaction != null -> {
                // a reaction, as a line the inbox already knows how to place (a chip under the message it is about)
                val target = store.convByKey(SIGNAL, key)?.let { cv -> store.messages(cv.id).lastOrNull { it.time == d.reaction.targetSentTimestamp }?.text }
                if (d.reaction.remove) "Removed ${d.reaction.emoji} from “${target.orEmpty()}”" else "Reacted ${d.reaction.emoji} to “${target.orEmpty()}”"
            }
            d.deleteTargetTimestamp != null -> return     // a remote delete: S1 keeps what arrived (marking it is S2)
            else -> listOfNotNull(
                d.quote?.text?.let { "↩ “$it”" },
                d.body?.takeIf { it.isNotBlank() },
                d.attachments.takeIf { it.isNotEmpty() }?.joinToString(" ") { "[attachment: ${it.fileName ?: it.contentType ?: "file"}]" },
            ).joinToString("\n")
        }
        if (text.isBlank()) return
        val sender = if (out) "" else if (group) sstore.person(other).second.ifBlank { "Signal contact" } else title
        val landed = store.ingest(SIGNAL, Parsed(key, title, group = group, styled = true, messages = listOf(Incoming(sender, text, d.timestamp, out))))
        if (landed.fresh > 0 && store.deliver && Notifier.allowed(context)) {
            if (Later.holding(store) && store.conv(landed.conv)?.notify != 2) { Later.hold(store, SIGNAL + landed.conv); Later.arm(context) }
            else Notifier.post(context, store, landed.conv, quiet = false)
        }
    }

    /** A person's profile name, opened with the profile key their messages carry. */
    private fun learnName(context: Context, aci: String) {
        val sstore = SignalStore.get(context)
        val (key, known) = sstore.person(aci)
        if (key == null || known.isNotBlank()) return
        runCatching {
            val r = request(context, "GET", "/v1/profile/$aci")
            if (r.status() != 200) return
            val sealed = JSONObject(String(r.body())).optString("name").ifEmpty { return }
            SignalCore.profileName(key, sealed)?.let { sstore.setName(aci, it) }
        }
    }

    // ── sending ─────────────────────────────────────────────────────────────

    /**
     * Sends [text] to the one-to-one conversation [key]: true = taken in hand (it goes on eumessages' own thread;
     * if it then can't go, the conversation's notification line says so, and the words stay in the thread).
     */
    fun send(context: Context, key: String, text: String): Boolean {
        if (!canSend(context, key) || text.isBlank()) return false
        val app = context.applicationContext
        io.execute {
            if (!sendNow(app, key, text)) runCatching {
                val store = Store.get(app)
                store.convByKey(SIGNAL, key)?.let { Notifier.note(app, store, it.id, "A message didn't go through Signal. Your words are in the conversation.") }
            }
        }
        return true
    }

    private fun sendNow(context: Context, key: String, text: String): Boolean {
        val to = key.removePrefix(ACI)
        val acct = SignalStore.get(context).account() ?: return false
        val now = System.currentTimeMillis()
        val data = SignalProtos.dataMessageBytes(text, now, profileKey = acct.profileKey)
        val ok = runCatching { deliver(context, to, SignalProtos.contentWithData(data), now) }.getOrDefault(false)
        // the person's own other devices get the transcript, so the message shows there too
        if (ok) runCatching { deliver(context, acct.aci, SignalProtos.contentWithSentTranscript(to, now, data), now, excludeSelf = true) }
        return ok
    }

    /** Seals [content] for each device of [to] and hands it to the server, starting sessions and correcting the device list as the server says. */
    private fun deliver(context: Context, to: String, content: ByteArray, timestamp: Long, excludeSelf: Boolean = false): Boolean {
        val sstore = SignalStore.get(context)
        val acct = sstore.account() ?: return false
        val self = SignalProtocolAddress(acct.aci, acct.deviceId)
        val skip = if (excludeSelf) acct.deviceId else null
        repeat(3) {
            var devices = SignalCore.devicesOf(sstore, to, skip)
            if (devices.isEmpty()) {
                val r = request(context, "GET", "/v2/keys/$to/*")
                if (r.status() != 200) return false
                val bundles = SignalCore.bundles(String(r.body())).filter { it.deviceId != skip }
                SignalCore.startSessions(sstore, self, to, bundles)
                devices = bundles.map { it.deviceId }
                if (devices.isEmpty()) return excludeSelf      // no other devices of one's own: nothing to sync to
            }
            val r = request(context, "PUT", "/v1/messages/$to", SignalCore.messagesJson(sstore, self, to, devices, content, timestamp))
            when (r.status()) {
                in 200..299 -> return true
                409, 410 -> {
                    val m = SignalCore.mismatch(String(r.body()))
                    for (d in m.extra + m.stale) sstore.deleteSession(SignalProtocolAddress(to, d))
                    for (d in m.missing) {
                        val k = request(context, "GET", "/v2/keys/$to/$d")
                        if (k.status() == 200) SignalCore.startSessions(sstore, self, to, SignalCore.bundles(String(k.body())))
                    }
                }
                else -> return false
            }
        }
        return false
    }

    /** Read here: the sender is told when the account sends read receipts, and the person's other devices mark it read. */
    fun markRead(context: Context, conv: Conv) {
        if (!conv.key.startsWith(ACI)) return
        val to = conv.key.removePrefix(ACI)
        val store = Store.get(context)
        // which messages were unread, read NOW (before the count here goes to 0: Reading.markRead calls this first)
        val times = runCatching { store.unreadMessages(conv.id, max = conv.unread.coerceIn(1, 50), count = conv.unread).map { it.time } }.getOrDefault(emptyList())
        if (times.isEmpty()) return
        io.execute {
            runCatching {
                val acct = SignalStore.get(context).account() ?: return@runCatching
                val now = System.currentTimeMillis()
                if (acct.readReceipts) deliver(context, to, SignalProtos.contentWithReceipt(SignalProtos.ReceiptType.READ, times), now)
                deliver(context, acct.aci, SignalProtos.contentWithReadSync(times.map { SignalProtos.ReadMark(to, it) }), now, excludeSelf = true)
            }
        }
    }

    // ── in the background ───────────────────────────────────────────────────

    private const val WORK = "signal-fetch"

    /**
     * Every 15 minutes (Android's shortest period), with a network: connect,
     * take what is queued, let go. Kept to that rather than a standing
     * connection in a foreground service (battery); while eumessages is open
     * the connection stays and messages arrive at once.
     */
    fun schedule(context: Context) {
        if (!linked(context)) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SignalWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }

    class SignalWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            val done = CountDownLatch(1)
            connect(applicationContext) { done.countDown() }
            done.await(60, TimeUnit.SECONDS)
            return Result.success()
        }
    }
}
