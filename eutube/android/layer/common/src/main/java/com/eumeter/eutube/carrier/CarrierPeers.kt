package com.eumeter.eutube.carrier

import java.security.KeyPair
import java.security.PrivateKey

/** Where an end keeps its identity key and the devices it paired with: private files of the app. */
interface CarrierStore {
    fun read(key: String): String?
    fun write(key: String, text: String)
}

/** This end's identity key, made at first need and kept. */
class CarrierIdentity(private val store: CarrierStore, private val key: String) {
    val pub: ByteArray
    val private: PrivateKey

    init {
        val saved = store.read(key)?.split(' ')?.takeIf { it.size == 2 }?.let { parts -> CarrierCrypto.unhex(parts[0])?.let { a -> CarrierCrypto.unhex(parts[1])?.let { b -> a to b } } }
        val pair: Pair<ByteArray, ByteArray> = saved ?: CarrierCrypto.newPair().let { made: KeyPair ->
            (made.public.encoded to made.private.encoded).also { store.write(key, CarrierCrypto.hex(it.first) + " " + CarrierCrypto.hex(it.second)) }
        }
        pub = pair.first
        private = CarrierCrypto.privateKey(pair.second)
    }
}

/** A device this end paired with: its key's fingerprint, the name it gave, its identity key. */
class Paired(val id: String, val name: String, val pub: ByteArray) {
    override fun equals(other: Any?) = other is Paired && other.id == id && other.name == name && other.pub.contentEquals(pub)
    override fun hashCode() = id.hashCode()
    override fun toString() = "Paired($id, $name)"
}

/** The devices paired with, newest first. */
class CarrierBook(private val store: CarrierStore, private val key: String) {
    @get:Synchronized var list: List<Paired> = load()
        private set

    @Synchronized fun find(id: String): Paired? = list.firstOrNull { it.id == id }
    @Synchronized fun add(device: Paired) { save(listOf(device) + list.filter { it.id != device.id }) }
    @Synchronized fun remove(id: String): Paired? = find(id)?.also { save(list.filter { d -> d.id != id }) }
    @Synchronized fun rename(id: String, name: String) {
        val wanted = CarrierWire.words(name, CarrierWire.MAX_NAME).ifEmpty { return }
        save(list.map { if (it.id == id) Paired(it.id, wanted, it.pub) else it })
    }

    private fun load(): List<Paired> = store.read(key).orEmpty().split('\n').mapNotNull { line ->
        val f = CarrierWire.fields(line) ?: return@mapNotNull null
        val pub = CarrierCrypto.unhex(f["pub"] ?: return@mapNotNull null) ?: return@mapNotNull null
        Paired(CarrierCrypto.fingerprint(pub), CarrierWire.words(f["name"], CarrierWire.MAX_NAME).ifEmpty { "?" }, pub)
    }

    private fun save(next: List<Paired>) {
        list = next
        store.write(key, next.joinToString("\n") { CarrierWire.form(linkedMapOf("name" to it.name, "pub" to CarrierCrypto.hex(it.pub))) })
    }
}

/**
 * Pairing attempts that came to a code and were not completed are counted; after [FREE] of them
 * the screen takes no pairing for a wait that doubles each time, up to [MAX_WAIT_MS]. A completed
 * pairing clears the count. (A guess at the code is one in a million and needs the person at the
 * TV to press Allow on a code that does not match; this bounds how often anyone can make them look.)
 */
class PairGate(private val now: () -> Long) {
    private var failures = 0
    private var lockedUntil = 0L

    @Synchronized fun open(): Boolean = now() >= lockedUntil
    @Synchronized fun waitMs(): Long = (lockedUntil - now()).coerceAtLeast(0)
    @Synchronized fun failed() {
        failures++
        if (failures >= FREE) lockedUntil = now() + (FIRST_WAIT_MS shl (failures - FREE).coerceAtMost(8)).coerceAtMost(MAX_WAIT_MS)
    }
    @Synchronized fun succeeded() { failures = 0; lockedUntil = 0 }

    companion object { const val FREE = 3; const val FIRST_WAIT_MS = 60_000L; const val MAX_WAIT_MS = 15 * 60_000L }
}

/**
 * THE SCREEN'S END (a TV). Text lines in, text lines out; no sockets here, so every rule is
 * tested in memory. One [Session] per connection.
 *
 * What a stranger learns from it: nothing. A connection that is not a known remote's gets the
 * same greeting back as a known one's and then silence and the end; pairing is answered only
 * while the person has the pairing screen open on the TV and the gate is open.
 *
 * A connection from OUTSIDE the local network (remote.md §27; there is none unless the person
 * turned that on at the TV) is held to less: pairing is never answered, a greeting that names
 * its sender is never answered, and the only thing that is, is the knock of a phone already
 * paired ("hi2"), checked before a word goes back. Anything else ends without one.
 */
class CarrierScreen(private val identity: CarrierIdentity, val book: CarrierBook, now: () -> Long, private val name: () -> String, private val host: Host) {
    interface Host {
        /** The person has "Pair a remote" open on the screen right now. */
        fun pairingOpen(): Boolean
        /** Show the code beside the name the remote gave; call [decide] with the person's answer (from any thread). */
        fun showCode(code: String, remoteName: String, decide: (Boolean) -> Unit)
        /** The code is no longer wanted (paired, refused, or the remote went away). */
        fun codeDone(paired: Paired?)
        fun joined(session: Session)
        fun left(session: Session)
        fun command(session: Session, command: CarrierCommand)
    }

    val gate = PairGate(now)
    private var pairing: Session? = null
    private val knockKeys = HashMap<String, ByteArray>()          // per paired remote, worked out once
    private val knocked = LinkedHashSet<String>()                 // the knocks answered: one recorded and sent again is not

    /** [outside]: the connection did not come from the local network. */
    fun session(out: (String) -> Unit, close: () -> Unit, outside: Boolean = false): Session = Session(out, close, outside)

    /** Which paired remote made this knock, if any did, and only the first time it is heard. */
    private fun knocker(eph: ByteArray, nonce: ByteArray, tag: ByteArray): Paired? = synchronized(knocked) {
        val paired = book.list.take(MAX_KNOCKERS)
        knockKeys.keys.retainAll(paired.map { it.id }.toSet())
        val who = paired.firstOrNull { device ->
            val key = knockKeys[device.id] ?: (try { CarrierCrypto.knockKey(identity.private, device.pub) } catch (e: Exception) { null })?.also { knockKeys[device.id] = it }
            key != null && CarrierCrypto.same(CarrierCrypto.knock(key, eph, nonce), tag)
        } ?: return null
        if (!knocked.add(CarrierCrypto.hex(nonce))) return null
        if (knocked.size > MAX_KNOCKS) knocked.iterator().let { it.next(); it.remove() }
        who
    }

    private enum class Step { START, PAIR_SENT, CODE_SHOWN, GREETED, OPEN, OVER }

    inner class Session(private val out: (String) -> Unit, private val close: () -> Unit, /** Not from the local network. */ val outside: Boolean = false) {
        private var step = Step.START
        private var newer = false                     // the remote said it knows the words added since the first version
        private var commit: ByteArray? = null
        private var myR: ByteArray? = null
        private var tentative: ByteArray? = null      // the key of a remote pairing on this connection
        private var tentativeName = ""
        private var allowed = false
        private var asked: String? = null             // the name the remote signed, once it has said "paired"
        private var box: CarrierCrypto.Box? = null
        private var counted = false
        private var candidate: Paired? = null         // who the greeting claims to be; nothing until a frame opens
        /** The remote, once the session is open. */
        var remote: Paired? = null
            private set

        /** One line from the remote. False: the connection is over and must be closed. */
        @Synchronized fun line(text: String): Boolean {
            val ok = try { take(text) } catch (e: Exception) { false }
            if (!ok) end()
            return ok
        }

        private fun take(text: String): Boolean {
            if (text.length > CarrierWire.MAX_LINE) return false
            val parts = text.split(' ')
            return when (step) {
                Step.START -> when (parts[0]) {
                    "pair1" -> {
                        // Pairing is consent at the screen, on the screen's own network: never from outside it.
                        if (outside || parts.size != 3 || !host.pairingOpen() || !gate.open()) return false
                        synchronized(this@CarrierScreen) { if (pairing != null) return false; pairing = this }
                        commit = CarrierCrypto.unhex(parts[1])?.takeIf { it.size == 32 } ?: return false
                        tentativeName = CarrierWire.words(CarrierWire.dec(parts[2]), CarrierWire.MAX_NAME)
                        myR = CarrierCrypto.randomBytes(16)
                        out("pair2 ${CarrierCrypto.hex(identity.pub)} ${CarrierCrypto.hex(myR!!)}")
                        step = Step.PAIR_SENT
                        true
                    }
                    "hi" -> if (outside) false else greet(parts)
                    "hi2" -> knock(parts)
                    else -> false
                }
                Step.PAIR_SENT -> {
                    if (parts.size != 3 || parts[0] != "pair3") return false
                    val pub = CarrierCrypto.unhex(parts[1]) ?: return false
                    val r = CarrierCrypto.unhex(parts[2])?.takeIf { it.size == 16 } ?: return false
                    if (pub.size > 200 || !CarrierCrypto.commit(pub, r).contentEquals(commit!!)) return false
                    CarrierCrypto.publicKey(pub)                      // a key, or the end
                    tentative = pub
                    counted = true
                    step = Step.CODE_SHOWN
                    host.showCode(CarrierCrypto.code(pub, identity.pub, r, myR!!), tentativeName) { yes -> decided(yes) }
                    true
                }
                Step.CODE_SHOWN -> if (parts[0] == "hi") greet(parts) else false
                Step.GREETED -> {
                    val plain = sealed(parts) ?: return false
                    val f = CarrierWire.fields(plain) ?: return false
                    val pub = tentative
                    if (pub != null) {
                        if (f["t"] != "paired") return false
                        newer = f["v"] == CarrierWire.VERSION
                        asked = CarrierWire.words(f["name"], CarrierWire.MAX_NAME).ifEmpty { "?" }
                        finishPairing()
                        true
                    } else {
                        if (f["t"] != "hello") return false
                        newer = f["v"] == CarrierWire.VERSION
                        open(candidate ?: return false)
                        true
                    }
                }
                Step.OPEN -> {
                    val command = sealed(parts)?.let { CarrierWire.command(it) } ?: return false
                    // A remote turned away meanwhile is not heard again.
                    if (book.find(remote!!.id) == null) return false
                    host.command(this, command)
                    true
                }
                Step.OVER -> false
            }
        }

        private fun sealed(parts: List<String>): String? = if (parts.size == 2 && parts[0] == "s") box?.open(parts[1]) else null

        /** Every greeting is answered alike; whether the remote is known shows only in what opens afterwards. */
        private fun greet(parts: List<String>): Boolean {
            if (parts.size != 4) return false
            val eph = CarrierCrypto.unhex(parts[2]) ?: return false
            val nonce = CarrierCrypto.unhex(parts[3])?.takeIf { it.size == 16 } ?: return false
            if (parts[1].length != 32 || eph.size > 200) return false
            val pub = tentative
            val known = if (pub != null) pub.takeIf { CarrierCrypto.fingerprint(it) == parts[1] } else book.find(parts[1])?.also { candidate = it }?.pub
            if (pub != null && known == null) return false
            val mine = CarrierCrypto.newPair()
            val myNonce = CarrierCrypto.randomBytes(16)
            box = if (known != null) try { CarrierCrypto.session(false, mine.private, eph, identity.private, known, nonce, myNonce) } catch (e: Exception) { null } else null
            out("hi ${CarrierCrypto.hex(mine.public.encoded)} ${CarrierCrypto.hex(myNonce)}")
            step = Step.GREETED
            return true
        }

        /**
         * A paired remote that does not name itself: "hi2 <fresh key> <nonce> <knock>". Answered, as a
         * greeting is, only when the knock is one a paired remote alone could have made and it was
         * not heard before; otherwise not a word, whoever asks and from wherever.
         */
        private fun knock(parts: List<String>): Boolean {
            if (parts.size != 4) return false
            val eph = CarrierCrypto.unhex(parts[1])?.takeIf { it.size in 1..200 } ?: return false
            val nonce = CarrierCrypto.unhex(parts[2])?.takeIf { it.size == 16 } ?: return false
            val tag = CarrierCrypto.unhex(parts[3])?.takeIf { it.size == 32 } ?: return false
            val who = knocker(eph, nonce, tag) ?: return false
            val mine = CarrierCrypto.newPair()
            val myNonce = CarrierCrypto.randomBytes(16)
            box = try { CarrierCrypto.session(false, mine.private, eph, identity.private, who.pub, nonce, myNonce) } catch (e: Exception) { return false }
            candidate = who
            out("hi ${CarrierCrypto.hex(mine.public.encoded)} ${CarrierCrypto.hex(myNonce)}")
            step = Step.GREETED
            return true
        }

        private fun decided(yes: Boolean) {
            val over = synchronized(this) {
                if (step == Step.OVER || tentative == null || remote != null) return
                if (yes) { allowed = true; finishPairing(); false } else true
            }
            if (over) end()
        }

        /** Both halves are in: the person allowed the code here, and the remote proved it holds the key the code was made from. */
        private fun finishPairing() {
            val name = asked ?: return
            if (!allowed) return
            val pub = tentative ?: return
            val device = Paired(CarrierCrypto.fingerprint(pub), name, pub)
            book.add(device)
            gate.succeeded(); counted = false
            synchronized(this@CarrierScreen) { if (pairing === this) pairing = null }
            host.codeDone(device)
            open(device)
        }

        private fun open(device: Paired) {
            remote = device
            step = Step.OPEN
            out("s " + box!!.seal(CarrierWire.form(linkedMapOf("t" to "welcome", "name" to CarrierWire.words(name(), CarrierWire.MAX_NAME), "v" to CarrierWire.VERSION))))
            host.joined(this)
        }

        /** To the remote; nothing before the session is open. */
        @Synchronized fun report(report: CarrierReport) {
            if (report is CarrierReport.Reach && !newer) return      // a remote of the first version would take the word for the end
            if (step == Step.OPEN) out("s " + box!!.seal(CarrierWire.encode(report)))
        }

        /** The connection is over, from either side. */
        fun end() {
            val was = synchronized(this) { step.also { step = Step.OVER } }
            if (was == Step.OVER) return
            val wasPairing = synchronized(this@CarrierScreen) { (pairing === this).also { if (it) pairing = null } }
            if (wasPairing) { if (counted) gate.failed(); host.codeDone(null) }
            if (was == Step.OPEN) host.left(this)
            close()
        }

        /** Said to a remote being turned away or a screen being switched off, then the end. */
        fun dismiss() { report(CarrierReport.Bye); end() }
    }

    companion object {
        /** So many paired remotes are tried for a knock (the newest), and so many knocks remembered. */
        const val MAX_KNOCKERS = 32
        const val MAX_KNOCKS = 4096
    }
}

/**
 * THE REMOTE'S END (a phone), one [Link] per connection: pairing with a screen for the first
 * time ([Link.pair], then [Link.confirm] when the person says the two codes are the same), or
 * opening a session with a screen already paired ([Link.open]).
 */
class CarrierRemote(private val identity: CarrierIdentity, private val name: () -> String) {
    interface Events {
        /** Pairing: show this code; the person compares it with the TV's. */
        fun code(code: String)
        /** The session is open with this screen (newly paired, or known). */
        fun opened(screen: Paired)
        fun report(report: CarrierReport)
    }

    fun link(out: (String) -> Unit, events: Events): Link = Link(out, events)

    private enum class Step { NEW, PAIR_SENT, CODE_SHOWN, GREETED, SAID, OPEN, OVER }

    inner class Link(private val out: (String) -> Unit, private val events: Events) {
        private var step = Step.NEW
        private var pairing = false
        private var r: ByteArray? = null
        private var screenPub: ByteArray? = null
        private var eph: KeyPair? = null
        private var nonce: ByteArray? = null
        private var box: CarrierCrypto.Box? = null

        @Synchronized fun pair() {
            check(step == Step.NEW)
            pairing = true
            r = CarrierCrypto.randomBytes(16)
            out("pair1 ${CarrierCrypto.hex(CarrierCrypto.commit(identity.pub, r!!))} ${CarrierWire.enc(CarrierWire.words(name(), CarrierWire.MAX_NAME))}")
            step = Step.PAIR_SENT
        }

        /** [hidden]: for a way that leaves the local network: this phone's name is not said, it knocks (the screen must know the knock: [CarrierWire.VERSION]). */
        @Synchronized fun open(screen: Paired, hidden: Boolean = false) {
            check(step == Step.NEW)
            screenPub = screen.pub
            greet(hidden)
        }

        /** The person says the code here and the code on the TV are the same. */
        @Synchronized fun confirm() { if (step == Step.CODE_SHOWN) greet() }

        private fun greet(hidden: Boolean = false) {
            eph = CarrierCrypto.newPair(); nonce = CarrierCrypto.randomBytes(16)
            val fresh = eph!!.public.encoded
            if (hidden) out("hi2 ${CarrierCrypto.hex(fresh)} ${CarrierCrypto.hex(nonce!!)} ${CarrierCrypto.hex(CarrierCrypto.knock(CarrierCrypto.knockKey(identity.private, screenPub!!), fresh, nonce!!))}")
            else out("hi ${CarrierCrypto.fingerprint(identity.pub)} ${CarrierCrypto.hex(fresh)} ${CarrierCrypto.hex(nonce!!)}")
            step = Step.GREETED
        }

        /** One line from the screen. False: the connection is over. */
        @Synchronized fun line(text: String): Boolean {
            val ok = try { take(text) } catch (e: Exception) { false }
            if (!ok) step = Step.OVER
            return ok
        }

        private fun take(text: String): Boolean {
            if (text.length > CarrierWire.MAX_LINE) return false
            val parts = text.split(' ')
            return when (step) {
                Step.PAIR_SENT -> {
                    if (parts.size != 3 || parts[0] != "pair2") return false
                    val pub = CarrierCrypto.unhex(parts[1])?.takeIf { it.size <= 200 } ?: return false
                    val theirR = CarrierCrypto.unhex(parts[2])?.takeIf { it.size == 16 } ?: return false
                    CarrierCrypto.publicKey(pub)
                    screenPub = pub
                    out("pair3 ${CarrierCrypto.hex(identity.pub)} ${CarrierCrypto.hex(r!!)}")
                    step = Step.CODE_SHOWN
                    events.code(CarrierCrypto.code(identity.pub, pub, r!!, theirR))
                    true
                }
                Step.GREETED -> {
                    if (parts.size != 3 || parts[0] != "hi") return false
                    val theirEph = CarrierCrypto.unhex(parts[1])?.takeIf { it.size <= 200 } ?: return false
                    val theirNonce = CarrierCrypto.unhex(parts[2])?.takeIf { it.size == 16 } ?: return false
                    box = CarrierCrypto.session(true, eph!!.private, theirEph, identity.private, screenPub!!, nonce!!, theirNonce)
                    val hello = if (pairing) linkedMapOf("t" to "paired", "name" to CarrierWire.words(name(), CarrierWire.MAX_NAME), "v" to CarrierWire.VERSION) else linkedMapOf("t" to "hello", "v" to CarrierWire.VERSION)
                    out("s " + box!!.seal(CarrierWire.form(hello)))
                    step = Step.SAID
                    true
                }
                Step.SAID -> {
                    val f = sealed(parts)?.let { CarrierWire.fields(it) } ?: return false
                    if (f["t"] != "welcome") return false
                    step = Step.OPEN
                    events.opened(Paired(CarrierCrypto.fingerprint(screenPub!!), CarrierWire.words(f["name"], CarrierWire.MAX_NAME).ifEmpty { "TV" }, screenPub!!))
                    true
                }
                Step.OPEN -> {
                    val report = sealed(parts)?.let { CarrierWire.report(it) } ?: return false
                    events.report(report)
                    report != CarrierReport.Bye
                }
                else -> false
            }
        }

        private fun sealed(parts: List<String>): String? = if (parts.size == 2 && parts[0] == "s") box?.open(parts[1]) else null

        /** False when the session is not open (nothing is sent). */
        @Synchronized fun send(command: CarrierCommand): Boolean {
            if (step != Step.OPEN) return false
            out("s " + box!!.seal(CarrierWire.encode(command)))
            return true
        }

        val isOpen: Boolean @Synchronized get() = step == Step.OPEN
    }
}
