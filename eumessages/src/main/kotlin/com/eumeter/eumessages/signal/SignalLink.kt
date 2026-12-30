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
import org.signal.libsignal.zkgroup.auth.AuthCredentialWithPni
import java.util.concurrent.ConcurrentHashMap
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
 * the account allows them, and a read sync), reactions, quoted replies,
 * edits and takings back both ways, pictures received; and the same in
 * GROUPS (2026-12-28, SignalGroups), under the group's own name and picture.
 * NOT YET: sending pictures or files, voice messages and video.
 *
 * Signal's own notifications go on being read beside the link: [SignalRule]
 * says how the two go together, and none is lost when either
 * fails. The settings page lists all of
 * this for the person BEFORE they link (SignalSettings, U22) — when this
 * list changes, that one changes with it.
 */
object SignalLink {

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "eumessages-signal").apply { isDaemon = true } }
    /** Names and pictures of people and groups are asked for here, so nothing a person sends or is sent waits behind them. */
    private val names = Executors.newSingleThreadExecutor { r -> Thread(r, "eumessages-signal-names").apply { isDaemon = true } }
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
    /** The connection that counts, from the moment it is asked for: what an earlier one still says of itself is passed over. */
    @Volatile private var round: SignalRule.Round? = null
    @Volatile private var provisioning: ProvisioningConnection? = null

    private fun network(): Network = network ?: Network(Network.Environment.PRODUCTION, USER_AGENT).also { network = it }

    fun linked(context: Context): Boolean = runCatching { SignalStore.get(context).account() != null }.getOrDefault(false)

    // ── what OwnRoutes asks ─────────────────────────────────────────────────
    fun owns(pkg: String, key: String): Boolean = pkg == SIGNAL && (key.startsWith(ACI) || key.startsWith(GROUP))
    fun canSend(context: Context, key: String): Boolean = linked(context) &&
        (key.startsWith(ACI) || key.startsWith(GROUP) && SignalStore.get(context).account()?.aci?.let { group(context, key)?.mayWrite(it) } == true)
    /** Why a linked group can't be written to from here, in words. */
    fun whyNot(context: Context, key: String): String? = if (!key.startsWith(GROUP) || !linked(context)) null else group(context, key).let { g ->
        val me = SignalStore.get(context).account()?.aci
        when {
            g == null -> "eumessages doesn't know this group's members yet, so it can't write to it. It asks Signal again with the next message."
            g.ended || g.members.none { it.aci == me } -> "You are no longer in this group."
            else -> "Only this group's admins write here."
        }
    }
    fun supersedes(context: Context, pkg: String): Boolean = pkg == SIGNAL && linked(context)

    const val ACI = "aci:"
    const val GROUP = "grp:"
    /** The title of a group the link had to land before Signal could be asked its name. */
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
    private const val LINKED_AT = "linkedAt"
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
        p.authSalt?.let { store.put(SALT, Sealer.seal(it)) }
        val linked = SignalCore.linkedFrom(String(r.body() ?: ByteArray(0)))
        store.saveAccount(SignalStore.Account(linked.aci, linked.pni ?: p.pni, number, linked.deviceId, password, aciIdentity, pniIdentity, regId, pniRegId, p.profileKey, p.readReceipts))
        store.storeSignedPreKey(aciKeys.signed.id, aciKeys.signed); store.storeLastResortKyber(aciKeys.lastResort)
        // what Signal's notifications list by now was sent before this device was there: the link never brings it
        store.put(LINKED_AT, System.currentTimeMillis().toString().toByteArray())
        Store.get(context).let { s -> s.keepHeard(); com.eumeter.eumessages.InboxService.listed(SIGNAL).forEach { s.hear(it, System.currentTimeMillis(), over = true) } }
        say("Linked. Messages arrive here from now on.")
        connect(context, quietly = true)
        refillKeys(context)
        schedule(context)
    }

    /** Unlinks: everything this device held goes. The person removes it from their phone's list too (Signal › Linked devices). */
    fun unlink(context: Context) {
        io.execute {
            round = null; runCatching { chat?.disconnect() }; chat = null
            runCatching { Store.get(context).keepHeard() }
            SignalStore.get(context).wipe(); groups.clear(); right = null; pace.fine()
            WorkManager.getInstance(context).cancelUniqueWork(WORK)
            say("Unlinked here. Remove “eumessages” in Signal › Settings › Linked devices as well.")
        }
    }

    // ── the connection ──────────────────────────────────────────────────────

    /**
     * Connects (if linked and not connected); [drained] is told when the server has nothing more queued. The server
     * says that once a connection, so while a notification waits for that word, a standing connection is made anew
     * (at most once a minute, and not while Signal wants to be left alone: SignalRule.Pace).
     * [quietly] = leave the state line as it stands when it works (just after linking: "Linked." stays).
     */
    @Synchronized
    fun connect(context: Context, quietly: Boolean = false, drained: (() -> Unit)? = null) {
        val app = context.applicationContext
        val acct = SignalStore.get(app).account() ?: return
        val store = Store.get(app); val now = System.currentTimeMillis()
        val rest = pace.rest(now) > 0
        chat?.let { old ->
            if (rest || pace.tooSoon(now, lastRound) || !store.unsettled()) { drained?.invoke(); return }
            round = null; chat = null
            runCatching { old.disconnect() }
        }
        if (rest) { reveal(app); drained?.invoke(); return }
        lastRound = now
        val mine = SignalRule.Round(store); round = mine
        runCatching {
            chat = network().connectAuthChat(acct.username, acct.password, false, object : ChatConnectionListener {
                override fun onIncomingMessage(c: ChatConnection, envelope: ByteArray, serverDeliveryTimestamp: Long, ack: ChatConnectionListener.ServerMessageAck) {
                    io.execute {
                        // acknowledged only once handled: a message that could not be written down is delivered again
                        // (one that can never be opened is handled too — counted and let go, see receive)
                        val ok = runCatching { SignalProtos.envelope(envelope).let { env -> receive(app, env); handled.add(named(env)) } }.isSuccess
                        if (ok) runCatching { ack.send() } else mine.sound = false
                    }
                }
                override fun onQueueEmpty(c: ChatConnection) { io.execute { runCatching { caughtUp(app, mine) }; drained?.invoke() } }
                override fun onConnectionInterrupted(c: ChatConnection, e: ChatServiceException?) {
                    if (round !== mine) return
                    round = null; chat = null
                    // an ordinary drop (the phone slept, the network changed) is not a failure; being turned away is
                    val turnedAway = e != null && SignalWords.turnedAway(e); val wait = e?.let(SignalWords::askedToWait)
                    if (!mine.ended || wait != null) tryAgain(app, wait, turnedAway)
                    if (turnedAway) fail("Signal ended the connection.", e!!)
                    else say("Not connected just now. It connects again when eumessages is opened, when Signal shows a notification, or within about 15 minutes.")
                }
            }).get(30, TimeUnit.SECONDS).also { it.start() }
            if (round !== mine) { runCatching { chat?.disconnect() }; chat = null; throw java.io.IOException("ended at once") }
            if (!quietly) say("Connected.")
            // one-time keys that didn't reach the server last time go now
            if (SignalStore.get(app).counter(KEYS_OWED, 0) == 1) io.execute { refillKeys(app) }
        }.onFailure { round = null; chat = null; fail("Couldn't connect.", it); reveal(app); tryAgain(app, SignalWords.askedToWait(it), SignalWords.turnedAway(it)); drained?.invoke() }
    }

    private val pace = SignalRule.Pace()
    @Volatile private var again: java.util.concurrent.ScheduledFuture<*>? = null
    /** The connection did not get to its end: another, soon, then after longer and longer. */
    private fun tryAgain(app: Context, wait: Long?, turnedAway: Boolean) {
        val after = pace.failed(System.currentTimeMillis(), wait, turnedAway) ?: return
        again?.cancel(false)
        again = timer.schedule({ io.execute { connect(app) } }, after, TimeUnit.MILLISECONDS)
    }

    /** What was brought and handled to the end since eumessages started: brought once more, it is nothing new. */
    private val handled = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(object : LinkedHashMap<String, Boolean>() {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Boolean>?) = size > 2000
    }))
    private fun named(env: SignalProtos.Envelope) = "${env.timestamp} ${env.content?.contentHashCode()}"

    private const val KEYS_OWED = "keysOwed"
    private const val UNOPENED = "unopened"

    /** How many messages came through the link and could not be opened here since linking (they are in Signal itself). */
    fun unopened(context: Context): Int = runCatching { SignalStore.get(context.applicationContext).counter(UNOPENED, 0) }.getOrDefault(0)

    @Volatile private var lastNudge = 0L

    /**
     * Signal on this phone just showed a notification (InboxService tells,
     * while linked): whatever it is about is waiting on the link too, so it
     * is fetched now rather than at the next 15-minute round.
     */
    fun nudge(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        if (now - lastNudge < 20_000) return
        lastNudge = now
        io.execute { connect(app, quietly = true) }
    }

    private fun request(context: Context, method: String, path: String, body: JSONObject? = null): ChatConnection.Response {
        if (chat == null) connect(context)
        val c = chat ?: throw java.io.IOException("not connected")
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
            // libsignal says this message can never be opened (no session for it, damaged): asking the server for it
            // again changes nothing, and unacknowledged it would come back at every connection for ever. It is let go,
            // but never without a word (unopened). Anything else (the store could not write) is thrown on: not
            // acknowledged, delivered again.
            if (e.javaClass.name.startsWith("org.signal.libsignal").not()) throw e
            // opened once, and eumessages was ended before it was written down: its words are gone here, and that is said
            if ("Duplicate" in e.javaClass.simpleName && !env.story && named(env) !in handled && !Store.get(context).landed(env.timestamp)) { nobody(context, sstore, env); return }
            // sent twice, or one's own coming back: nothing is missing. A story is not a message.
            if (e.javaClass.simpleName.let { "Duplicate" in it || "SelfSend" in it } || env.story) return
            unopened(context, sstore, acct.aci, e, env)
            return
        }
        val c = opened.content
        val store = Store.get(context)
        // sent again after it could not be opened: its line is filled below, or goes when it was nothing to read, or stands elsewhere
        val waiting = store.lineFor(opened.senderAci, env.timestamp, SignalRule.UNSHOWN)
        // a group's sender announces the key its group messages are sealed with: kept, so those can be opened
        c.senderKeyDistribution?.let { k ->
            runCatching { GroupSessionBuilder(sstore).process(SignalProtocolAddress(opened.senderAci, opened.senderDevice), SenderKeyDistributionMessage(k)) }
        }
        c.data?.let { d ->
            d.profileKey?.let { k -> sstore.setProfileKey(opened.senderAci, k); learnName(context, opened.senderAci) }
            land(context, store, sstore, opened.senderAci, d, out = false)
        }
        c.sync?.sent?.let { s -> s.message?.let { d -> land(context, store, sstore, s.destinationServiceId ?: if (d.groupMasterKey != null) acct.aci else return@let, d, out = true) } }
        c.edit?.let { (target, d) -> reworded(context, store, sstore, opened.senderAci, target, d, out = false) }
        c.sync?.sent?.let { s -> s.edit?.let { (target, d) -> reworded(context, store, sstore, s.destinationServiceId ?: if (d.groupMasterKey != null) acct.aci else return@let, target, d, out = true) } }
        // (in a group nothing is said of who has read it: "Read" there would be one person's word for everybody)
        c.receipt?.let { r -> store.receipt(SIGNAL, ACI + opened.senderAci, SignalRule.receiptsOfOne(r.timestamps) { sstore.groupOf(acct.aci, it) }, read = r.type != SignalProtos.ReceiptType.DELIVERY, at = env.serverTimestamp) }
        // read on another of the person's devices: read here too
        c.sync?.read?.mapNotNull { m -> m.senderAci?.let { sstore.groupOf(it, m.timestamp) ?: (ACI + it) } }?.distinct()?.forEach { store.markRead(SIGNAL, it) }
        if (waiting != null && !(c.data?.unshown == true && waiting.second == (c.data.groupMasterKey?.let(SignalGroups::key) ?: (ACI + opened.senderAci)))) store.dropLine(waiting.first, SignalRule.UNSHOWN)
    }

    private val askedAgain = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * A message that could not be opened. Where its sender is known it stands in their conversation as one plain line,
     * and the sender's Signal is asked to send it again, once, as Signal's own apps ask. Where nobody can be named, the
     * settings page counts it. What notifications say of it stays, whoever it is from (Store.settle).
     */
    private fun unopened(context: Context, sstore: SignalStore, me: String, e: Exception, env: SignalProtos.Envelope) {
        if (SignalCore.nothingToRead(e)) return
        val u = runCatching { SignalCore.unopened(e, env) }.getOrNull()
        if (u == null || u.from == me) { nobody(context, sstore, env); return }
        Store.get(context).unplaced(env.timestamp, u.from)
        if (askedAgain.add("${u.from} ${env.timestamp}")) io.execute { runCatching { deliver(context, u.from, ByteArray(0), System.currentTimeMillis(), plain = u.ask) } }
        place(context, Store.get(context), sstore, u.groupId?.let { GROUP + SignalCore.enc(it) } ?: (ACI + u.from), u.from, env.timestamp, SignalRule.UNSHOWN, out = false)
    }

    private fun nobody(context: Context, sstore: SignalStore, env: SignalProtos.Envelope) {
        Store.get(context).unplaced(env.timestamp); sstore.setCounter(UNOPENED, sstore.counter(UNOPENED, 0) + 1); runCatching { Store.get(context).bump() }
    }

    // ── what Signal's notifications say meanwhile (SignalRule) ──────────────

    private const val SOMEONE = "Signal contact"
    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eumessages-signal-timer").apply { isDaemon = true } }
    private val catching = java.util.concurrent.atomic.AtomicBoolean(false)
    /** What the listener does with a conversation once its lines are shown (its face, its notification), by the notification's key. */
    private val shown = ConcurrentHashMap<String, (com.eumeter.eumessages.Landed) -> Unit>()
    @Volatile private var lastRound = 0L

    /** A notification of Signal's lists [p]: noted, and the link fetches. If it can't, [then] is told of the rows it became. */
    fun heard(context: Context, p: Parsed, then: (com.eumeter.eumessages.Landed) -> Unit) {
        val app = context.applicationContext; val store = Store.get(app); val now = System.currentTimeMillis()
        // (what came while this device was being linked may have been sent before the sender knew of it: it stays)
        val linking = SignalRule.justLinked(now, SignalStore.get(app).get(LINKED_AT)?.let { String(it).toLongOrNull() })
        if (!store.hear(p, now)) return
        shown[p.key] = then
        if (linking) { reveal(app); store.keepHeard(); return }
        if (!store.unsettled()) return                      // the link had brought it already
        if (pace.rest(now) > 0) reveal(app)
        if (catching.compareAndSet(false, true)) {
            // several at once are one round, and rounds keep apart
            val after = pace.next(now, lastRound, standing = chat != null)
            timer.schedule({ catching.set(false); io.execute { connect(app, quietly = true) } }, after, TimeUnit.MILLISECONDS)
            timer.schedule({ reveal(app, System.currentTimeMillis() - 45_000) }, after + 45_000, TimeUnit.MILLISECONDS)
        }
    }

    /** The link is not getting there: what waited for it is shown. */
    private fun reveal(app: Context, before: Long = Long.MAX_VALUE) {
        val store = Store.get(app)
        for ((key, landed) in runCatching { store.reveal(before) }.getOrDefault(emptyList())) {
            val then = shown.remove(key)
            if (then != null) runCatching { then(landed) }
            else if (landed.fresh > 0 && store.deliver && Notifier.allowed(app)) Notifier.post(app, store, landed.conv, quiet = false)
        }
    }

    /** All the server had is here: what the notifications said by then is over. */
    private fun caughtUp(app: Context, round: SignalRule.Round) {
        val store = Store.get(app); pace.fine()
        val changed = round.complete() ?: return reveal(app)
        if (!store.unsettled()) shown.clear()
        for (c in changed) if ((store.conv(c)?.unread ?: 0) == 0) Notifier.cancel(app, c)
    }

    // ── groups ──────────────────────────────────────────────────────────────

    private const val SALT = "authSalt"
    private const val GROUP_KV = "group:"
    private val groups = ConcurrentHashMap<String, SignalGroups.State>()
    private val asked = ConcurrentHashMap<String, Long>()
    private val zk by lazy { SignalGroups.server() }
    /** Today's right to ask after groups, and the day it is for. */
    private var right: Pair<Long, AuthCredentialWithPni>? = null

    /** The group behind a conversation, as last heard. */
    fun group(context: Context, key: String): SignalGroups.State? = groups[key]
        ?: SignalStore.get(context).get(GROUP_KV + key)?.let { b -> runCatching { SignalGroups.stateOf(String(b, Charsets.UTF_8)) }.getOrNull() }?.also { groups[key] = it }

    /** The members by name, the person first and named "You"; whose name Signal hasn't given yet is said so. */
    fun members(context: Context, key: String): List<String> {
        val sstore = SignalStore.get(context); val me = sstore.account()?.aci
        val g = group(context, key) ?: return emptyList()
        return g.members.sortedWith(compareByDescending<SignalGroups.Member> { it.aci == me }.thenBy { sstore.person(it.aci).second.ifBlank { "\uFFFF" }.lowercase() })
            .map { m -> (if (m.aci == me) "You" else sstore.person(m.aci).second.ifBlank { "Someone whose name isn't here yet" }) + if (m.admin) " · admin" else "" }
    }

    private fun keep(context: Context, key: String, g: SignalGroups.State) { SignalStore.get(context).put(GROUP_KV + key, g.json().toByteArray()); groups[key] = g }

    /**
     * The group with [master], asked of Signal when it is not held, has changed since ([revision]) or was last asked
     * a day ago; what is held otherwise, or when Signal can't be asked (tried again after a few minutes).
     */
    private fun learnGroup(context: Context, master: ByteArray, revision: Int): SignalGroups.State? {
        val key = SignalGroups.key(master)
        val held = group(context, key)
        val now = System.currentTimeMillis()
        if (held != null && revision <= held.revision && now - held.at < 24 * 3_600_000L) return held
        if (now - (asked[key] ?: 0) < 5 * 60_000L) return held
        val sstore = SignalStore.get(context)
        val acct = sstore.account() ?: return held
        return try {
            val day = SignalGroups.day(now)
            val credential = right?.takeIf { it.first == day }?.second ?: run {
                val r = request(context, "GET", SignalGroups.credentialPath(day))
                if (r.status() != 200) throw IllegalStateException("credentials: ${r.status()}")
                SignalGroups.credential(zk, String(r.body()), acct.aci, sstore.get(SALT)?.let { s -> runCatching { Sealer.open(s) }.getOrNull() }, day).also { right = day to it }
            }
            val answer = SignalPictures.get(context, SignalGroups.STORAGE, 16L shl 20, mapOf("Authorization" to SignalGroups.signIn(zk, master, credential), "Content-Type" to "application/x-protobuf"))
            val (g, keys) = SignalGroups.open(master, answer, now)
            keep(context, key, g)
            if (g.revision < revision) asked[key] = now else asked.remove(key)
            for ((aci, k) in keys) if (sstore.person(aci).first == null) sstore.setProfileKey(aci, k)
            for (m in g.members) if (m.aci != acct.aci && sstore.person(m.aci).second.isBlank()) names.execute { learnName(context, m.aci) }
            val store = Store.get(context)
            store.nameGroup(SIGNAL, key, g.title)
            if (g.avatar.isNotEmpty() && g.avatar != held?.avatar) names.execute { groupPicture(context, key, g) }
            g
        } catch (e: Exception) {
            asked[key] = now
            // Signal says this account is not in it: kept as it was, without the person among its members
            if ((SignalWords.root(e) as? SignalWords.Refused)?.status == 403 && held != null)
                SignalGroups.State(master, held.revision, held.title, held.members.filter { it.aci != acct.aci }, held.avatar, held.timer, held.adminsOnly, held.ended, now).also { keep(context, key, it) }
            else held
        }
    }

    /** The group's own picture, as the conversation's face. */
    private fun groupPicture(context: Context, key: String, g: SignalGroups.State) = runCatching {
        val store = Store.get(context)
        val conv = store.convByKey(SIGNAL, key)?.id ?: return@runCatching
        val bytes = SignalGroups.picture(g.master, SignalPictures.get(context, SignalGroups.CDN + java.net.URLEncoder.encode(g.avatar, "UTF-8").replace("+", "%20"), 8L shl 20)) ?: return@runCatching
        val whole = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@runCatching
        val f = store.avatarFile(conv); val tmp = java.io.File(f.parentFile, f.name + ".tmp")
        tmp.outputStream().use { android.graphics.Bitmap.createScaledBitmap(whole, 160, 160, true).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(f); store.bump()
    }

    /** Opening a group's members: names still missing are asked for again. */
    fun askNames(context: Context, key: String, done: () -> Unit) {
        val app = context.applicationContext
        val sstore = SignalStore.get(app)
        for (m in group(app, key)?.members.orEmpty()) if (sstore.person(m.aci).second.isBlank() && m.aci != sstore.account()?.aci) names.execute { learnName(app, m.aci); done() }
    }

    /** Words changed by their sender after they arrived: the message takes them and keeps the ones it came with. */
    private fun reworded(context: Context, store: Store, sstore: SignalStore, other: String, target: Long, d: SignalProtos.DataMessage, out: Boolean) {
        val key = d.groupMasterKey?.let(SignalGroups::key) ?: (ACI + other)
        // in a group, only one's own words can be changed: whose the message was is known by its writer
        if (d.groupMasterKey != null && sstore.writer(key, target)?.let { it != other } == true) return
        val words = words(d, sstore)
        if (words.isBlank()) return
        val conv = store.convByKey(SIGNAL, key)?.id
        // an edit of a message that never came here (it was sent before the link): the new words are all there is to show
        if (conv == null || !store.reword(conv, target, out, words, d.timestamp, if (out) MINE else other)) land(context, store, sstore, other, d, out)
    }

    private fun words(d: SignalProtos.DataMessage, sstore: SignalStore): String = listOfNotNull(
        d.quote?.text?.let { "↩ “$it”" },
        d.body?.takeIf { it.isNotBlank() }?.let { SignalWords.named(it, d.mentions) { aci -> if (aci == sstore.account()?.aci) "You" else sstore.person(aci).second } },
        // a picture is fetched and shown as one (land); a file's line names it
        d.attachments.filterNot(SignalPictures::isPicture).takeIf { it.isNotEmpty() }?.joinToString(" ") { SignalWords.attached(it.fileName, it.contentType) },
    ).joinToString("\n")

    private fun reactLine(emoji: String, remove: Boolean, to: String) = if (remove) "Removed $emoji from “$to”" else "Reacted $emoji to “$to”"

    /** One message, written down as it came (raw), in its conversation. */
    private fun land(context: Context, store: Store, sstore: SignalStore, other: String, d: SignalProtos.DataMessage, out: Boolean) {
        val group = d.groupMasterKey != null
        val g = d.groupMasterKey?.let { learnGroup(context, it, d.groupRevision) }
        val key = if (group) SignalGroups.key(d.groupMasterKey!!) else ACI + other
        d.adminDelete?.let { (author, at) -> if (SignalRule.mayTakeBack(g, other)) store.convByKey(SIGNAL, key)?.let { (author == sstore.account()?.aci).let { mine -> store.takenBack(it.id, at, mine, if (mine) MINE else author) } }; return }
        // the message a reaction is about, named by its author and sent time: no guessing by its words
        val about = d.reaction?.let { r -> store.convByKey(SIGNAL, key)?.let { (if (group) r.targetAuthorAci == sstore.account()?.aci else r.targetAuthorAci != other).let { mine -> store.messageAt(it.id, r.targetSentTimestamp, mine, if (mine) MINE else r.targetAuthorAci) } } }
        val text = when {
            d.reaction != null -> {
                // a reaction, as a line the inbox already knows how to place (a chip under the message it is about)
                reactLine(d.reaction.emoji, d.reaction.remove, about?.text.orEmpty())
            }
            // taken back by its sender: what arrived is kept, and marked
            d.deleteTargetTimestamp != null -> { if (!group || sstore.writer(key, d.deleteTargetTimestamp)?.let { it != other } != true) store.convByKey(SIGNAL, key)?.let { store.takenBack(it.id, d.deleteTargetTimestamp, out, if (out) MINE else other) }; return }
            else -> words(d, sstore)
        }
        val pictures = d.attachments.filter(SignalPictures::isPicture)
        if (text.isBlank() && pictures.isEmpty() && !d.unshown) return
        place(context, store, sstore, key, other, d.timestamp, text.ifBlank { if (pictures.isEmpty()) SignalRule.UNSHOWN else SignalPictures.WAITING }, out, pictures, d.reaction?.emoji, about?.id)
    }

    /** Who wrote it, in Store.land, when it was the person themselves. */
    private const val MINE = "me"

    /**
     * One line of a conversation the link brings, said by [other] (or the person, [out]) at [at], known by those three and
     * the conversation's [key] and by nothing else (Store.land). [emoji] = it is a reaction, to the message [about] where that is here.
     */
    internal fun place(context: Context, store: Store, sstore: SignalStore, key: String, other: String, at: Long, said: String, out: Boolean,
        pictures: List<SignalProtos.Attachment> = emptyList(), emoji: String? = null, about: Long? = null) {
        val group = key.startsWith(GROUP)
        if (group && !out && sstore.person(other).second.isBlank()) learnName(context, other)
        val name = sstore.person(other).second
        val here = store.convByKey(SIGNAL, key)?.title?.ifBlank { null }
        // a group's name is not in its messages, only the group's key (learnGroup): until it is known, the placeholder
        // says so rather than pass for a name
        val title = if (group) group(context, key)?.title?.ifBlank { null } ?: here ?: GROUP_UNNAMED else name.ifBlank { here ?: SOMEONE }
        val sender = if (out) "" else if (group) name.ifBlank { SOMEONE } else title
        if (group) sstore.wrote(key, at, if (out) sstore.account()?.aci ?: other else other)
        // the first picture sits with the words, under the message's own time; any others follow, a moment apart
        val rows = List(pictures.size.coerceAtLeast(1)) { i -> Incoming(sender, if (i == 0) said else SignalPictures.WAITING, at + i, out) }
        // provisional rows were told of while the link was down: what it brings now makes no second sound
        val quiet = store.provisional()
        val landed = store.land(Parsed(key, title, group = group, styled = true, messages = rows, own = true, byKey = true), if (out) MINE else other, SignalRule.UNSHOWN)
        pictures.forEachIndexed { i, a -> landed.rows.getOrNull(i)?.let { SignalPictures.fetch(context.applicationContext, store, it, a) } }
        if (about != null) store.placeOn(landed.conv, at, said, emoji!!, about)
        // Linking IS the consent to be told (no stacked opt-ins, U22): a message the link brings raises eumessages'
        // notification whether or not "eumessages delivers the notifications" is on for the other apps. (Without
        // Android's own permission nothing can show: the settings page says so, with the button that asks.)
        if (landed.fresh > 0 && Notifier.allowed(context)) {
            if (Later.holding(store) && store.conv(landed.conv)?.notify != 2) { Later.hold(store, SIGNAL + landed.conv); Later.arm(context) }
            else Notifier.post(context, store, landed.conv, quiet = quiet)
        }
    }

    /** A person's profile name, opened with the profile key their messages carry. */
    private fun learnName(context: Context, aci: String) {
        val sstore = SignalStore.get(context)
        val (key, known) = sstore.person(aci)
        if (key == null || known.isNotBlank() || chat == null) return
        runCatching {
            val r = request(context, "GET", SignalGroups.profilePath(aci, key))
            if (r.status() != 200) return
            val sealed = JSONObject(String(r.body())).optString("name").ifEmpty { return }
            SignalCore.profileName(key, sealed)?.let { sstore.setName(aci, it) }
        }
    }

    // ── sending ─────────────────────────────────────────────────────────────

    /**
     * Sends [text] to the conversation [key], a person's or a group's: true = taken in hand (it goes on eumessages' own thread;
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
     * What can be said about one message ([m]) of a linked conversation: a reaction to it (or its removal), new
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
        val acct = SignalStore.get(context).account() ?: return false
        val store = Store.get(context)
        val now = System.currentTimeMillis()
        val g = if (conv.group) group(context, conv.key) ?: return false else null
        val went = when (what) {
            is About.React -> carry(context, conv.key, now, SignalProtos.dataMessageBytes(null, now, profileKey = acct.profileKey, groupMasterKey = g?.master, groupRevision = g?.revision ?: 0, timer = g?.timer ?: 0,
                reaction = SignalProtos.Reaction(what.emoji, what.remove, writer(context, conv.key, m) ?: return false, m.stamp)))
            About.Unsend -> carry(context, conv.key, now, SignalProtos.dataMessageBytes(null, now, profileKey = acct.profileKey, groupMasterKey = g?.master, groupRevision = g?.revision ?: 0, unsend = m.stamp))
            is About.Edit -> carry(context, conv.key, now, SignalProtos.dataMessageBytes(what.text, now, profileKey = acct.profileKey, groupMasterKey = g?.master, groupRevision = g?.revision ?: 0, timer = g?.timer ?: 0), edit = m.stamp)
        }
        if (!went) return false
        when (what) {
            is About.React -> {
                val line = reactLine(what.emoji, what.remove, m.text)
                store.ingest(SIGNAL, Parsed(conv.key, conv.title, group = conv.group, styled = true, messages = listOf(Incoming("", line, now, true)), own = true))
                store.placeOn(conv.id, now, line, what.emoji, m.id)
            }
            About.Unsend -> store.takenBack(conv.id, m.time, out = true)
            is About.Edit -> store.reword(conv.id, m.stamp, out = true, text = what.text, rev = now)
        }
        return true
    }

    private val QUOTED = Regex("^↩ “(.*?)”\\n(.+)$", RegexOption.DOT_MATCHES_ALL)

    /** Who wrote [m], as Signal knows them; null = not known for certain. */
    private fun writer(context: Context, key: String, m: com.eumeter.eumessages.Msg): String? {
        val sstore = SignalStore.get(context)
        return when {
            m.out -> sstore.account()?.aci
            key.startsWith(ACI) -> key.removePrefix(ACI)
            else -> sstore.writer(key, m.stamp)
        }
    }

    /**
     * Hands [data] to whom the conversation [key] is with, then to the person's own other devices, so it shows there
     * too. [edit] = the sent time of the message it rewords. To a group each member gets it by itself, once more
     * where it failed (under one sent time, so nobody sees it twice; SignalRule.toEach); it went if it reached
     * anyone, and whom it did not reach is told, but for those who have no Signal account any more.
     */
    private fun carry(context: Context, key: String, now: Long, data: ByteArray, edit: Long? = null): Boolean {
        val sstore = SignalStore.get(context)
        val acct = sstore.account() ?: return false
        val theirs = if (edit != null) SignalProtos.contentWithEdit(edit, data) else SignalProtos.contentWithData(data)
        val mine = if (key.startsWith(ACI)) {
            val to = key.removePrefix(ACI)
            if (deliver(context, to, theirs, now) != SignalRule.Went.YES) return false
            if (edit != null) SignalProtos.contentWithSentEdit(to, now, edit, data) else SignalProtos.contentWithSentTranscript(to, now, data)
        } else {
            val others = (group(context, key) ?: return false).members.map { it.aci }.filter { it != acct.aci }
            val sent = SignalRule.toEach(others) { deliver(context, it, theirs, now) }
            val missed = sent.missed
            if (others.isNotEmpty() && sent.reached.isEmpty()) return false
            sstore.wrote(key, now, acct.aci)
            if (missed.isNotEmpty()) runCatching {
                val store = Store.get(context)
                val who = missed.map { sstore.person(it).second }.filter { it.isNotBlank() }.takeIf { it.size == missed.size && it.size <= 4 }?.joinToString() ?: "${missed.size} of ${others.size} people"
                store.convByKey(SIGNAL, key)?.let { Notifier.note(context, store, it.id, "What you sent to ${it.title} didn't reach $who.") }
            }
            SignalProtos.contentWithGroupTranscript(sent.reached, now, data, edit)
        }
        runCatching { deliver(context, acct.aci, mine, now, excludeSelf = true) }
        return true
    }

    private fun sendNow(context: Context, key: String, text: String, now: Long): Boolean {
        val acct = SignalStore.get(context).account() ?: return false
        // an answer to one message (kept as "↩ “its words”", then the answer): sent as Signal's own quoted reply
        val quoted = QUOTED.matchEntire(text)
        val about = quoted?.let { q -> Store.get(context).let { st -> st.convByKey(SIGNAL, key)?.let { c -> st.page(c.id, 400).msgs.lastOrNull { !it.gone && quoteOf(it) == q.groupValues[1] } } } }
        val whose = about?.let { writer(context, key, it) }
        // the group as it stands now: someone who joined or left since is told, or not told, rightly
        val g = if (key.startsWith(GROUP)) group(context, key)?.let { runCatching { learnGroup(context, it.master, it.revision) }.getOrNull() ?: it } ?: return false else null
        if (g != null && !g.mayWrite(acct.aci)) return false
        val quote = if (about != null && whose != null) SignalProtos.Quote(about.stamp, whose, about.text) else null
        return carry(context, key, now, SignalProtos.dataMessageBytes(if (quote != null) quoted!!.groupValues[2] else text, now, profileKey = acct.profileKey,
            quote = quote, groupMasterKey = g?.master, groupRevision = g?.revision ?: 0, timer = g?.timer ?: 0))
    }

    /** The words an answer shows of the message it answers: its own, without what it quoted itself, on one line. */
    fun quoteOf(m: com.eumeter.eumessages.Msg): String = (QUOTED.matchEntire(m.text)?.groupValues?.get(2) ?: m.text).replace(Regex("\\s+"), " ").replace("”", "\"").trim().let { if (it.length > 120) it.take(119).trimEnd() + "…" else it }
    fun answering(m: com.eumeter.eumessages.Msg, text: String) = "↩ “${quoteOf(m)}”\n$text"

    /**
     * Seals [content] for each device of [to] and hands it to the server, starting sessions and correcting the device list
     * as the server says; its 404 is that there is no such account. [plain] goes unsealed in place of [content] (SignalCore.unopened).
     */
    private fun deliver(context: Context, to: String, content: ByteArray, timestamp: Long, excludeSelf: Boolean = false, plain: ByteArray? = null): SignalRule.Went {
        val sstore = SignalStore.get(context)
        val acct = sstore.account() ?: return SignalRule.Went.NO
        val self = SignalProtocolAddress(acct.aci, acct.deviceId)
        val skip = if (excludeSelf) acct.deviceId else null
        repeat(3) {
            var devices = SignalCore.devicesOf(sstore, to, skip)
            if (devices.isEmpty()) {
                val r = request(context, "GET", "/v2/keys/$to/*")
                if (r.status() != 200) return if (r.status() == 404) SignalRule.Went.GONE else SignalRule.Went.NO
                val bundles = SignalCore.bundles(String(r.body())).filter { it.deviceId != skip }
                SignalCore.startSessions(sstore, self, to, bundles)
                devices = bundles.map { it.deviceId }
                if (devices.isEmpty()) return if (excludeSelf) SignalRule.Went.YES else SignalRule.Went.NO      // no other devices of one's own: nothing to sync to
            }
            val r = request(context, "PUT", "/v1/messages/$to", SignalCore.messagesJson(sstore, self, to, devices, content, timestamp, plain))
            when (r.status()) {
                in 200..299 -> return SignalRule.Went.YES
                404 -> return SignalRule.Went.GONE
                409, 410 -> {
                    val m = SignalCore.mismatch(String(r.body()))
                    for (d in m.extra + m.stale) sstore.deleteSession(SignalProtocolAddress(to, d))
                    for (d in m.missing) {
                        val k = request(context, "GET", "/v2/keys/$to/$d")
                        if (k.status() == 200) SignalCore.startSessions(sstore, self, to, SignalCore.bundles(String(k.body())))
                    }
                }
                else -> return SignalRule.Went.NO
            }
        }
        return SignalRule.Went.NO
    }

    /** Read here: the sender is told when the account sends read receipts, and the person's other devices mark it read. */
    fun markRead(context: Context, conv: Conv) {
        val store = Store.get(context)
        // which messages were unread, read NOW (before the count here goes to 0: Reading.markRead calls this first)
        val unread = runCatching { store.unreadMessages(conv.id, max = conv.unread.coerceIn(1, 50), count = conv.unread) }.getOrDefault(emptyList())
        if (unread.isEmpty()) return
        io.execute {
            runCatching {
                val acct = SignalStore.get(context).account() ?: return@runCatching
                val now = System.currentTimeMillis()
                // each to its own writer: in a group they are several (one that came by a notification names nobody: left out)
                val by = unread.mapNotNull { m -> writer(context, conv.key, m)?.let { it to m.time } }.groupBy({ it.first }, { it.second })
                if (acct.readReceipts) for ((to, times) in by) runCatching { deliver(context, to, SignalProtos.contentWithReceipt(SignalProtos.ReceiptType.READ, times), now) }
                val marks = by.flatMap { (to, times) -> times.map { SignalProtos.ReadMark(to, it) } }
                if (marks.isNotEmpty()) deliver(context, acct.aci, SignalProtos.contentWithReadSync(marks), now, excludeSelf = true)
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
