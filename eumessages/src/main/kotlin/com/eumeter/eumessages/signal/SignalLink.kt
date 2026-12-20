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
import com.eumeter.eumessages.InboxService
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
import org.signal.libsignal.protocol.groups.GroupSessionBuilder
import org.signal.libsignal.protocol.message.SenderKeyDistributionMessage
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
 * as they arrive (shown as lines). NOT YET: sending to groups, sending a
 * reaction or a quote, attachments' contents, group names, edits.
 *
 * What the link cannot carry whole keeps coming from Signal's own
 * notifications (groups): [SignalRule] says which route each kind
 * of message takes, so nothing shows twice. The settings page lists all of
 * this for the person BEFORE they link (SignalSettings, U22) — when this
 * list changes, that one changes with it.
 */
object SignalLink {

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "eumessages-signal").apply { isDaemon = true } }
    private val _state = MutableStateFlow("")
    /** What the link is doing, in words, for Settings. */
    val state: StateFlow<String> = _state
    private val _detail = MutableStateFlow("")
    /** The raw failure behind [state] when it tells of one ("" otherwise): shown only when the person asks for details. */
    val detail: StateFlow<String> = _detail
    private val _linkUrl = MutableStateFlow<String?>(null)
    /** While linking: the address to show as a QR code. */
    val linkUrl: StateFlow<String?> = _linkUrl
    private val _busy = MutableStateFlow(false)
    /** Linking is under way without a code on screen (asking for one, or finishing): nothing to press meanwhile. */
    val busy: StateFlow<Boolean> = _busy

    private fun say(text: String) { _detail.value = ""; _state.value = text }
    /** A failure, told: [lead] says what was being done, [SignalWords.why] why it didn't — never a class name. */
    private fun fail(lead: String, e: Throwable, linking: Boolean = false, after: String = "") {
        _detail.value = SignalWords.detail(e)
        _state.value = listOf(lead, SignalWords.why(e, linking), after).filter { it.isNotBlank() }.joinToString(" ")
    }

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
    /** The title of a group the link had to land itself: its real name is not in what the link receives. */
    const val GROUP_UNNAMED = "Signal group (name not known here)"

    // ── linking ─────────────────────────────────────────────────────────────

    /**
     * Opens the provisioning socket; [linkUrl] then carries the code to scan.
     * Everything about a link under way lives in this object, not in the
     * settings page: it survives rotation and leaving the page (F2). What it
     * cannot survive is the process ending — [interrupted] says so afterwards.
     */
    fun startLink(context: Context) { renewals = 0; again(context.applicationContext) }

    @Volatile private var renewals = 0

    private fun again(app: Context) {
        if (_busy.value || _linkUrl.value != null) return
        _busy.value = true
        say("Asking Signal for a code…")
        io.execute {
            runCatching {
                runCatching { SignalStore.get(app).setCounter(LINKING, 1) }
                val keys = RecvProvisionCiphertextState.generate()
                provisioning = network().connectProvisioning(object : ProvisioningConnectionListener {
                    override fun onReceivedAddress(conn: ProvisioningConnection, address: String, ack: ChatConnectionListener.ServerMessageAck) {
                        _linkUrl.value = SignalCore.linkUrl(address, keys.publicKey.serialize())
                        _busy.value = false
                        say("")
                        runCatching { ack.send() }
                    }
                    override fun onReceivedEnvelope(conn: ProvisioningConnection, envelope: ByteArray, ack: ChatConnectionListener.ServerMessageAck) {
                        runCatching { ack.send() }
                        _linkUrl.value = null
                        _busy.value = true
                        say("Linking…")
                        io.execute {
                            runCatching { finishLink(app, SignalProtos.provisionMessage(keys.decryptEnvelope(envelope))) }
                                .onFailure { fail("Linking didn't finish.", it, linking = true, after = "Nothing was kept."); SignalStore.get(app).wipe() }
                            _busy.value = false
                            linkingOver(app)
                            runCatching { Store.get(app).bump() }      // the settings page reads "linked" again
                            runCatching { conn.disconnect() }
                        }
                    }
                    override fun onConnectionInterrupted(conn: ProvisioningConnection, e: ChatServiceException) {
                        if (provisioning !== conn && provisioning != null) return       // an earlier, cancelled try
                        // shown on another screen: a fresh code by itself, a few times, so nobody races a clock
                        if (_linkUrl.value != null && CodePage.running && renewals < 12) { renewals++; _linkUrl.value = null; linkingOver(app); provisioning = null; again(app) }
                        else if (_linkUrl.value != null) { _linkUrl.value = null; say("The code ran out, or the connection dropped, before Signal scanned it. Ask for a new one."); linkingOver(app) }
                        // the line dropped before any code came: said, or the page would wait on "Asking…" for ever
                        else if (_busy.value && _state.value.startsWith("Asking")) { _busy.value = false; say("The connection to Signal dropped before a code came. Try again."); linkingOver(app) }
                    }
                }).get(30, TimeUnit.SECONDS).also { it.start() }
            }.onFailure { _busy.value = false; fail("Couldn't get a code from Signal.", it, linking = true); linkingOver(app) }
        }
    }

    private const val LINKING = "linking"
    /** A try at linking has ended, one way or another, with the person told: nothing is left to report as interrupted. */
    private fun linkingOver(app: Context) { runCatching { SignalStore.get(app).let { st -> if (st.account() == null) st.setCounter(LINKING, 0) } } }

    /**
     * True once when a link was begun and eumessages was closed before it
     * finished (the code and the waiting connection lived only in memory):
     * the settings page says so instead of showing a blank start (F2).
     */
    fun interrupted(context: Context): Boolean = runCatching {
        if (_busy.value || _linkUrl.value != null) return false
        val st = SignalStore.get(context.applicationContext)
        (st.account() == null && st.counter(LINKING, 0) == 1).also { if (it) st.setCounter(LINKING, 0) }
    }.getOrDefault(false)

    /** eumessages came to the front: connect while it is open (and keep the 15-minute fetch in place). */
    fun wake(context: Context) {
        val app = context.applicationContext
        io.execute { if (linked(app)) { schedule(app); connect(app) } }
    }

    fun cancelLink(context: Context) {
        val gone = provisioning; provisioning = null
        _linkUrl.value = null; _busy.value = false; say("")
        val app = context.applicationContext
        io.execute { runCatching { gone?.disconnect() }; linkingOver(app) }
    }

    private fun finishLink(context: Context, p: SignalProtos.ProvisionMessage) {
        val store = SignalStore.get(context)
        val aciPub = p.aciIdentityPublic ?: throw SignalWords.Unreadable("no identity"); val aciPriv = p.aciIdentityPrivate ?: throw SignalWords.Unreadable("no identity")
        val aciIdentity = IdentityKeyPair(IdentityKey(aciPub), ECPrivateKey(aciPriv))
        val pniIdentity = if (p.pniIdentityPublic != null && p.pniIdentityPrivate != null) IdentityKeyPair(IdentityKey(p.pniIdentityPublic), ECPrivateKey(p.pniIdentityPrivate)) else null
        val number = p.number ?: throw SignalWords.Unreadable("no number")
        val password = SignalCore.newPassword()
        val regId = SignalCore.registrationId(); val pniRegId = SignalCore.registrationId()
        val aciKeys = SignalCore.signedKeys(aciIdentity, 1, 0xFFFFFF)
        val pniKeys = SignalCore.signedKeys(pniIdentity ?: aciIdentity, 2, 0xFFFFFE)
        val body = SignalCore.linkRequestJson(p.provisioningCode ?: throw SignalWords.Unreadable("no code"), regId, pniRegId,
            SignalCore.deviceName("eumessages", aciIdentity.publicKey.publicKey), aciKeys, pniKeys)
        val auth = "Basic " + SignalCore.enc("$number:$password".toByteArray())
        val unauth = network().connectUnauthChat(object : ChatConnectionListener {
            override fun onIncomingMessage(c: ChatConnection, e: ByteArray, t: Long, ack: ChatConnectionListener.ServerMessageAck) = Unit
        }).get(30, TimeUnit.SECONDS).also { it.start() }
        val r = unauth.send(ChatConnection.Request("PUT", "/v1/devices/link", mapOf("Authorization" to auth, "Content-Type" to "application/json"), body.toString().toByteArray(), 30_000)).get(40, TimeUnit.SECONDS)
        runCatching { unauth.disconnect() }
        if (r.status() !in 200..299) throw SignalWords.Refused(r.status())
        val linked = SignalCore.linkedFrom(String(r.body() ?: ByteArray(0)))
        store.saveAccount(SignalStore.Account(linked.aci, linked.pni ?: p.pni, number, linked.deviceId, password, aciIdentity, pniIdentity, regId, pniRegId, p.profileKey, p.readReceipts))
        store.storeSignedPreKey(aciKeys.signed.id, aciKeys.signed); store.storeLastResortKyber(aciKeys.lastResort)
        say("Linked. One-to-one messages arrive here from now on.")
        connect(context, quietly = true)
        refillKeys(context)
        schedule(context)
    }

    /** Unlinks: everything this device held goes. The person removes it from their phone's list too (Signal › Linked devices). */
    fun unlink(context: Context) {
        io.execute {
            runCatching { chat?.disconnect() }; chat = null
            SignalStore.get(context).wipe()
            WorkManager.getInstance(context).cancelUniqueWork(WORK)
            say("Unlinked here. Remove “eumessages” in Signal › Settings › Linked devices as well.")
        }
    }

    // ── the connection ──────────────────────────────────────────────────────

    /**
     * Connects (if linked and not connected); [drained] is told when the server has nothing more queued.
     * [quietly] = leave the state line as it stands when it works (just after linking: "Linked." stays).
     */
    fun connect(context: Context, quietly: Boolean = false, drained: (() -> Unit)? = null) {
        val app = context.applicationContext
        val acct = SignalStore.get(app).account() ?: return
        if (chat != null) { drained?.invoke(); return }
        runCatching {
            chat = network().connectAuthChat(acct.username, acct.password, false, object : ChatConnectionListener {
                override fun onIncomingMessage(c: ChatConnection, envelope: ByteArray, serverDeliveryTimestamp: Long, ack: ChatConnectionListener.ServerMessageAck) {
                    io.execute {
                        // acknowledged only once handled: a message that could not be written down is delivered again
                        // (one that can never be opened is handled too — counted and let go, see receive)
                        val ok = runCatching { receive(app, SignalProtos.envelope(envelope)) }.isSuccess
                        if (ok) runCatching { ack.send() }
                    }
                }
                override fun onQueueEmpty(c: ChatConnection) { io.execute { drained?.invoke() } }
                override fun onConnectionInterrupted(c: ChatConnection, e: ChatServiceException?) {
                    chat = null
                    // an ordinary drop (the phone slept, the network changed) is not a failure; being turned away is
                    if (e != null && SignalWords.turnedAway(e)) fail("Signal ended the connection.", e)
                    else say("Not connected just now. It connects again when eumessages is opened, when Signal shows a notification, or within about 15 minutes.")
                }
            }).get(30, TimeUnit.SECONDS).also { it.start() }
            if (!quietly) say("Connected.")
            // one-time keys that didn't reach the server last time go now
            if (SignalStore.get(app).counter(KEYS_OWED, 0) == 1) io.execute { refillKeys(app) }
        }.onFailure { chat = null; fail("Couldn't connect.", it); drained?.invoke() }
    }

    private const val KEYS_OWED = "keysOwed"
    private const val UNOPENED = "unopened"
    private const val SAW_NOTIFICATION = "sawNotification"

    /** How many messages came through the link and could not be opened here since linking (they are in Signal itself). */
    fun unopened(context: Context): Int = runCatching { SignalStore.get(context.applicationContext).counter(UNOPENED, 0) }.getOrDefault(0)

    @Volatile private var lastNudge = 0L

    /**
     * Signal on this phone just showed a notification (InboxService tells,
     * while linked): whatever it is about is waiting on the link too, so it
     * is fetched now rather than at the next 15-minute round. Also the
     * evidence [SignalRule.linkLandsGroups] goes by: Signal's notifications
     * do reach eumessages on this device.
     */
    fun nudge(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        if (now - lastNudge < 20_000) return
        lastNudge = now
        io.execute {
            runCatching { SignalStore.get(app).let { if (it.counter(SAW_NOTIFICATION, 0) != 1) it.setCounter(SAW_NOTIFICATION, 1) } }
            connect(app, quietly = true)
        }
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
        // not something the person can act on, so not told: owed, and sent at the next connection (people can still
        // write to this device meanwhile, with the signed and last-resort keys the link itself put there)
        val went = runCatching { request(context, "PUT", "/v2/keys?identity=aci", SignalCore.uploadKeysJson(pre, ky)).status() in 200..299 }.getOrDefault(false)
        runCatching { store.setCounter(KEYS_OWED, if (went) 0 else 1) }
    }

    // ── receiving ───────────────────────────────────────────────────────────

    private fun receive(context: Context, env: SignalProtos.Envelope) {
        val sstore = SignalStore.get(context)
        val acct = sstore.account() ?: return
        // the server's own word that a message of the person's reached the other phone: named by that message's time
        if (env.type == SignalProtos.EnvelopeType.RECEIPT) {
            env.sourceServiceId?.let { Store.get(context).receipt(SIGNAL, ACI + it, listOf(env.timestamp), read = false, at = env.serverTimestamp) }
            return
        }
        val opened = try { SignalCore.open(sstore, acct.aci, acct.number, acct.deviceId, SignalCore.trust(), env) ?: return } catch (e: Exception) {
            // libsignal says this message can never be opened (no session for it, damaged, sent twice): asking the
            // server for it again changes nothing, and unacknowledged it would come back at every connection for
            // ever. Counted (the settings page says how many, and that Signal has them) and let go. Anything else
            // (the store could not write) is thrown on: not acknowledged, delivered again.
            if (e.javaClass.name.startsWith("org.signal.libsignal").not()) throw e
            if (!e.javaClass.simpleName.contains("Duplicate")) { sstore.setCounter(UNOPENED, sstore.counter(UNOPENED, 0) + 1); runCatching { Store.get(context).bump() } }
            return
        }
        val c = opened.content
        val store = Store.get(context)
        // a group's sender announces the key its group messages are sealed with: kept, so those can be opened
        c.senderKeyDistribution?.let { k ->
            runCatching { GroupSessionBuilder(sstore).process(SignalProtocolAddress(opened.senderAci, opened.senderDevice), SenderKeyDistributionMessage(k)) }
        }
        c.data?.let { d ->
            d.profileKey?.let { k -> sstore.setProfileKey(opened.senderAci, k); learnName(context, opened.senderAci) }
            land(context, store, sstore, opened.senderAci, d, out = false)
        }
        c.sync?.sent?.let { s -> s.message?.let { d -> land(context, store, sstore, s.destinationServiceId ?: return@let, d, out = true) } }
        c.edit?.let { (target, d) -> reworded(store, opened.senderAci, target, d, out = false) }
        c.sync?.sent?.let { s -> s.edit?.let { (target, d) -> reworded(store, s.destinationServiceId ?: return@let, target, d, out = true) } }
        c.receipt?.let { r -> store.receipt(SIGNAL, ACI + opened.senderAci, r.timestamps, read = r.type != SignalProtos.ReceiptType.DELIVERY, at = env.serverTimestamp) }
        // read on another of the person's devices: read here too
        c.sync?.read?.mapNotNull { it.senderAci }?.distinct()?.forEach { aci -> store.markRead(SIGNAL, ACI + aci) }
    }

    private fun groupKey(master: ByteArray): String =
        GROUP + SignalCore.enc(GroupSecretParams.deriveFromMasterKey(GroupMasterKey(master)).publicParams.groupIdentifier.serialize())

    /** Words changed by their sender after they arrived: the message takes them and keeps the ones it came with. (A group's edits come by its notification.) */
    private fun reworded(store: Store, other: String, target: Long, d: SignalProtos.DataMessage, out: Boolean) {
        if (d.groupMasterKey != null) return
        val conv = store.convByKey(SIGNAL, ACI + other)?.id ?: return
        val words = words(d)
        // an edit of a message that never came here (it was sent before the link): the new words are all there is to show
        if (words.isNotBlank()) store.reword(conv, target, out, words, d.timestamp)
    }

    private fun words(d: SignalProtos.DataMessage): String = listOfNotNull(
        d.quote?.text?.let { "↩ “$it”" },
        d.body?.takeIf { it.isNotBlank() },
        // a picture is fetched and shown as one (land); a file's line names it
        d.attachments.filterNot(SignalPictures::isPicture).takeIf { it.isNotEmpty() }?.joinToString(" ") { SignalWords.attached(it.fileName, it.contentType) },
    ).joinToString("\n")

    private fun reactLine(emoji: String, remove: Boolean, to: String) = if (remove) "Removed $emoji from “$to”" else "Reacted $emoji to “$to”"

    /** One message, written down as it came (raw), in its conversation. */
    private fun land(context: Context, store: Store, sstore: SignalStore, other: String, d: SignalProtos.DataMessage, out: Boolean) {
        val group = d.groupMasterKey != null
        // one message, one route (SignalRule): a group's messages come from Signal's notification, which knows the
        // group's name — unless that route isn't there on this device, when they land here under a plain placeholder
        if (group && !SignalRule.linkLandsGroups(InboxService.enabled(context), SIGNAL !in store.excluded(), sstore.counter(SAW_NOTIFICATION, 0) == 1)) return
        val key = if (group) groupKey(d.groupMasterKey!!) else ACI + other
        val name = sstore.person(other).second.ifBlank { store.convByKey(SIGNAL, ACI + other)?.title ?: "" }
        // a group's name is not in its messages (only the group's key; the name sits sealed on Signal's server, a
        // fetch S1 does not make): the placeholder says so rather than pass for a name
        val title = if (group) store.convByKey(SIGNAL, key)?.title ?: GROUP_UNNAMED else name.ifBlank { "Signal contact" }
        d.adminDelete?.let { (author, at) -> store.convByKey(SIGNAL, key)?.let { store.takenBack(it.id, at, out = author == sstore.account()?.aci) }; return }
        // the message a reaction is about, named by its author and sent time: no guessing by its words
        val about = d.reaction?.let { r -> if (group) null else store.convByKey(SIGNAL, key)?.let { store.messageAt(it.id, r.targetSentTimestamp, out = r.targetAuthorAci != other) } }
        val text = when {
            d.reaction != null -> {
                // a reaction, as a line the inbox already knows how to place (a chip under the message it is about)
                reactLine(d.reaction.emoji, d.reaction.remove, about?.text.orEmpty())
            }
            // taken back by its sender: what arrived is kept, and marked
            d.deleteTargetTimestamp != null -> { store.convByKey(SIGNAL, key)?.let { store.takenBack(it.id, d.deleteTargetTimestamp, out) }; return }
            else -> words(d)
        }
        val pictures = d.attachments.filter(SignalPictures::isPicture)
        if (text.isBlank() && pictures.isEmpty()) return
        val sender = if (out) "" else if (group) sstore.person(other).second.ifBlank { "Signal contact" } else title
        fun parsed(vararg m: Incoming) = Parsed(key, title, group = group, styled = true, messages = m.toList(), own = true)
        // the first picture sits with the words, under the message's own time; any others follow, a moment apart
        val rows = List(pictures.size.coerceAtLeast(1)) { i -> Incoming(sender, if (i == 0) text.ifBlank { SignalPictures.WAITING } else SignalPictures.WAITING, d.timestamp + i, out) }
        val landed = store.ingest(SIGNAL, parsed(*rows.toTypedArray()))
        pictures.forEachIndexed { i, a -> SignalPictures.fetch(context.applicationContext, store, parsed(rows[i]), a) }
        if (about != null) store.placeOn(landed.conv, d.timestamp, text, d.reaction!!.emoji, about.id)
        // Linking IS the consent to be told (no stacked opt-ins, U22): a message the link brings raises eumessages'
        // notification whether or not "eumessages delivers the notifications" is on for the other apps. (Without
        // Android's own permission nothing can show: the settings page says so, with the button that asks.)
        if (landed.fresh > 0 && Notifier.allowed(context)) {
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
    fun send(context: Context, key: String, text: String, row: Long = -1): Boolean {
        if (!canSend(context, key) || text.isBlank()) return false
        val app = context.applicationContext
        io.execute {
            // the message's own time is the time it is sent under: receipts, reactions and edits name it by that
            val ok = sendNow(app, key, text, runCatching { Store.get(app).timeOf(row) }.getOrNull() ?: System.currentTimeMillis())
            runCatching {
                val store = Store.get(app)
                // on the message's own row first (its bubble: sent, or "Not sent · Retry" — Sending); the
                // notification is for when the thread isn't on screen, never the only word
                store.sendResult(row, ok)
                if (!ok) store.convByKey(SIGNAL, key)?.let { Notifier.note(app, store, it.id, "A message didn't go through Signal. It is in the conversation, marked Not sent.") }
            }
        }
        return true
    }

    /**
     * What can be said about one message ([m]) of a one-to-one conversation: a reaction to it (or its removal), new
     * words for one's own, or taking one's own back. [done] is told on eumessages' own thread whether it went; only
     * then is it written down here.
     */
    sealed interface About {
        class React(val emoji: String, val remove: Boolean) : About
        class Edit(val text: String) : About
        data object Unsend : About
    }

    /** Signal's apps take an edit or an unsend for a day after the message, and at most ten edits of one. */
    fun canChange(m: com.eumeter.eumessages.Msg): Boolean =
        m.out && !m.gone && m.state == com.eumeter.eumessages.Sending.SENT && System.currentTimeMillis() - m.time < 24 * 3_600_000L
    fun canReword(m: com.eumeter.eumessages.Msg): Boolean = canChange(m) && m.revs.size < 10

    fun say(context: Context, conv: Conv, m: com.eumeter.eumessages.Msg, what: About, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        io.execute {
            val ok = canSend(app, conv.key) && runCatching { sayNow(app, conv, m, what) }.getOrDefault(false)
            done(ok)
        }
    }

    private fun sayNow(context: Context, conv: Conv, m: com.eumeter.eumessages.Msg, what: About): Boolean {
        val to = conv.key.removePrefix(ACI)
        val acct = SignalStore.get(context).account() ?: return false
        val store = Store.get(context)
        val now = System.currentTimeMillis()
        // what the other side gets, and the same told to the person's own other devices
        val (theirs, mine) = when (what) {
            is About.React -> SignalProtos.dataMessageBytes(null, now, profileKey = acct.profileKey,
                reaction = SignalProtos.Reaction(what.emoji, what.remove, if (m.out) acct.aci else to, m.stamp))
                .let { SignalProtos.contentWithData(it) to SignalProtos.contentWithSentTranscript(to, now, it) }
            About.Unsend -> SignalProtos.dataMessageBytes(null, now, profileKey = acct.profileKey, unsend = m.stamp)
                .let { SignalProtos.contentWithData(it) to SignalProtos.contentWithSentTranscript(to, now, it) }
            is About.Edit -> SignalProtos.dataMessageBytes(what.text, now, profileKey = acct.profileKey)
                .let { SignalProtos.contentWithEdit(m.stamp, it) to SignalProtos.contentWithSentEdit(to, now, m.stamp, it) }
        }
        if (!deliver(context, to, theirs, now)) return false
        runCatching { deliver(context, acct.aci, mine, now, excludeSelf = true) }
        when (what) {
            is About.React -> {
                val line = reactLine(what.emoji, what.remove, m.text)
                store.ingest(SIGNAL, Parsed(conv.key, conv.title, group = false, styled = true, messages = listOf(Incoming("", line, now, true)), own = true))
                store.placeOn(conv.id, now, line, what.emoji, m.id)
            }
            About.Unsend -> store.takenBack(conv.id, m.time, out = true)
            is About.Edit -> store.reword(conv.id, m.stamp, out = true, text = what.text, rev = now)
        }
        return true
    }

    private val QUOTED = Regex("^↩ “(.*?)”\\n(.+)$", RegexOption.DOT_MATCHES_ALL)

    private fun sendNow(context: Context, key: String, text: String, now: Long): Boolean {
        val to = key.removePrefix(ACI)
        val acct = SignalStore.get(context).account() ?: return false
        // an answer to one message (kept as "↩ “its words”", then the answer): sent as Signal's own quoted reply
        val quoted = QUOTED.matchEntire(text)
        val about = quoted?.let { q -> Store.get(context).let { st -> st.convByKey(SIGNAL, key)?.let { c -> st.page(c.id, 400).msgs.lastOrNull { !it.gone && quoteOf(it) == q.groupValues[1] } } } }
        val data = if (about != null) SignalProtos.dataMessageBytes(quoted.groupValues[2], now, profileKey = acct.profileKey,
            quote = SignalProtos.Quote(about.stamp, if (about.out) acct.aci else to, about.text))
        else SignalProtos.dataMessageBytes(text, now, profileKey = acct.profileKey)
        val ok = runCatching { deliver(context, to, SignalProtos.contentWithData(data), now) }.getOrDefault(false)
        // the person's own other devices get the transcript, so the message shows there too
        if (ok) runCatching { deliver(context, acct.aci, SignalProtos.contentWithSentTranscript(to, now, data), now, excludeSelf = true) }
        return ok
    }

    /** The words an answer shows of the message it answers: its own, without what it quoted itself, on one line. */
    fun quoteOf(m: com.eumeter.eumessages.Msg): String = (QUOTED.matchEntire(m.text)?.groupValues?.get(2) ?: m.text).replace(Regex("\\s+"), " ").replace("”", "\"").trim().let { if (it.length > 120) it.take(119).trimEnd() + "…" else it }
    fun answering(m: com.eumeter.eumessages.Msg, text: String) = "↩ “${quoteOf(m)}”\n$text"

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
            connect(applicationContext, quietly = true) { done.countDown() }
            done.await(60, TimeUnit.SECONDS)
            return Result.success()
        }
    }
}
