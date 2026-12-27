package com.eumeter.keys.core

import org.bouncycastle.math.ec.rfc7748.X25519
import org.bouncycastle.math.ec.rfc8032.Ed25519
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * SHARING (docs/EUSAFE.md §14.11; the bytes: docs/EUSAFE_FORMAT.md §18, §19).
 *
 * A person, to others, is two public keys: X25519 (to be handed a collection's key) and Ed25519 (to sign what
 * they write). Both private halves come from the 24 words ([VaultKeys]), so every device of a person has the
 * same pair and the words alone recover it. A shared collection has a key of its own, handed to each member in
 * a KEY LINE its owner signs; every entry line is signed by its writer. Nothing here knows of a vault's key.
 *
 * The curve work is Bouncy Castle's plain classes (the dependency Argon2id brought): the same code on the phone
 * and the computer, with no provider registered and no need of Android's own X25519 (API 33+).
 */
object Sharing {
    /** A person the vault's owner knows: an ordinary entry of this kind (EUSAFE_FORMAT §18.3). */
    const val KIND_PERSON = "person"
    /** What the vault's owner said of a collection (joined, declined, left): an ordinary entry of this kind. */
    const val KIND_SHARE = "share"
    const val DIR = "shared"
    const val EXT = ".eushare"
    const val KEY_LINE = "ESK1"
    const val ENTRY_LINE = "ESL1"
    /** The first line of a hand-over file (EUSAFE_FORMAT §19.7): `eusafe-share 1 <cid>`. */
    const val FILE_HEAD = "eusafe-share"
    const val MAX_MEMBERS = 64
    const val FORMAT = 1

    const val F_THEIR_NAME = "Their name"
    const val F_X = "Agreement key"
    const val F_E = "Signing key"
    const val F_CHECKED = "Checked"
    const val F_STATE = "State"
    /** In what was said of a collection: the ids of the collections that are right over it, where both claim an entry ([VaultSession.vouch]). */
    const val F_UNDER = "Under"
    /** On a person: the tag of the eusync room this vault's owner shares with them (EUSAFE_FORMAT §21); absent: none. */
    const val F_ROOM = "Room"
    /** [F_ROOM]'s value for "asked, and it goes as a file": so the person is not asked again. */
    const val ROOM_FILE = "file"
    fun isRoomTag(s: String): Boolean = s.length == 24 && s.all { it in '0'..'9' || it in 'a'..'f' }
    const val JOINED = "joined"
    const val DECLINED = "declined"
    const val LEFT = "left"

    internal val SALT = "eusafe-share v1".toByteArray(Charsets.US_ASCII)
    private val B64U = Base64.getUrlEncoder().withoutPadding()

    fun b64u(b: ByteArray): String = B64U.encodeToString(b)

    /** Strict: the one spelling of a value (EUSAFE_FORMAT §17.1), or null. */
    fun unb64u(text: String): ByteArray? {
        if (text.isEmpty() || text.any { !(it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_') }) return null
        val out = runCatching { Base64.getUrlDecoder().decode(text) }.getOrNull() ?: return null
        return out.takeIf { b64u(it) == text }
    }

    /** Kinds that are eusafe's own records and never among the person's entries, lists, CSV or filling. */
    fun inner(kind: String): Boolean = kind == EntryVersion.KIND_SITE || kind == Breach.KIND || kind == KIND_PERSON || kind == KIND_SHARE || kind == LocalSeals.KIND

    /**
     * THE IDS OF EUSAFE'S OWN RECORDS (docs/EUSAFE.md §14.12): a person (`person-…`), what was said of a
     * collection (`share-…`), a site's settings (`site-…`), the breach answers (`breach-…`). An entry under one
     * of them is read as that record only from the vault's own lines: never from a collection, and never under
     * another kind from a file brought in.
     */
    fun reserved(uid: String): Boolean = RESERVED.any { uid.startsWith(it) }
    private val RESERVED = listOf("person-", "share-", "site-", "breach-", "seals-")

    /** An entry's id as eusafe makes one (EUSAFE_FORMAT §5): 32 hex letters. The only ids a collection's entries may have (§19.5). */
    fun isEntryUid(uid: String): Boolean = uid.length == 32 && uid.all { it in '0'..'9' || it in 'a'..'f' }

    /**
     * WHAT A COLLECTION MAY HOLD (EUSAFE_FORMAT §19.5, rule 4): an entry of the person's own kinds under an id
     * eusafe makes. Never one of eusafe's own records (a member could otherwise write the reader's people, the
     * state of their other collections, their sites' settings), and never a password "held for a site", which
     * is the vault's own and is offered at that site's boxes.
     */
    fun mayBeShared(v: EntryVersion): Boolean = isEntryUid(v.uid) && !inner(v.kind) && v.kind != EntryVersion.KIND_MADE

    /** Standard base64, read strictly: only the one spelling of the bytes (else one line could be written many ways). */
    internal fun unb64(text: String): ByteArray? {
        val out = runCatching { Base64.getDecoder().decode(text) }.getOrNull() ?: return null
        return out.takeIf { Base64.getEncoder().encodeToString(it) == text }
    }

    fun isCid(s: String): Boolean = s.length == 32 && s.all { it in '0'..'9' || it in 'a'..'f' }
    fun isShareFile(name: String): Boolean = !name.startsWith(".") && name.contains(EXT)
    fun ownFile(deviceId: String): String = deviceId + EXT

    /** SHA-256 of a line's text, hex: how lines name each other. */
    fun lineHash(line: String): String = sha256(line.toByteArray(Charsets.US_ASCII)).toHex()

    fun cidOf(ownerE: ByteArray, salt: ByteArray): String =
        sha256("eusafe-share id v1\u0000".toByteArray(Charsets.US_ASCII) + ownerE + salt).copyOf(16).toHex()

    /** A name as it is kept: no control characters, no marks that turn text round, at most 64 characters. */
    fun cleanName(s: String): String = s.filter { c -> c.code >= 0x20 && c.code != 0x7f && c.code !in 0x80..0x9f && c !in "‎‏‪‫‬‭‮⁦⁧⁨⁩" }.trim().take(64)

    internal fun hexToBytes(s: String): ByteArray = ByteArray(s.length / 2) { ((Character.digit(s[2 * it], 16) shl 4) or Character.digit(s[2 * it + 1], 16)).toByte() }

    internal fun gcm(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray, data: ByteArray, off: Int = 0, len: Int = data.size - off): ByteArray? = try {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD(aad)
        c.doFinal(data, off, len)
    } catch (_: java.security.GeneralSecurityException) { null }
}

/** One person as others know them: the two public keys, and the name they give themselves. */
class Person(x: ByteArray, e: ByteArray, name: String = "") {
    val x: ByteArray = x.copyOf()
    val e: ByteArray = e.copyOf()
    val name: String = Sharing.cleanName(name)
    init { require(x.size == 32 && e.size == 32) }

    val id: ByteArray = sha256("eusafe-person-id v1\u0000".toByteArray(Charsets.US_ASCII) + x + e)
    /** The signing key as text: how members are named inside a collection. */
    val eKey: String = Sharing.b64u(e)
    val xKey: String = Sharing.b64u(x)
    /** The entry that keeps this person in a vault. */
    val uid: String get() = "person-" + id.toHex().take(32)

    /** THE CHECK WORDS: the first 110 bits of [id] as 10 words. What two people compare (docs/EUSAFE.md §14.11). */
    val words: List<String> get() = List(10) { w ->
        var idx = 0
        for (b in 0 until 11) { val i = w * 11 + b; idx = (idx shl 1) or ((id[i / 8].toInt() shr (7 - i % 8)) and 1) }
        Bip39.words[idx]
    }

    fun json(): JSONObject = JSONObject().put("x", xKey).put("e", eKey).put("name", name)

    override fun equals(other: Any?): Boolean = other is Person && other.x.contentEquals(x) && other.e.contentEquals(e)
    override fun hashCode(): Int = id.contentHashCode()
    override fun toString(): String = "Person(${words.take(2).joinToString(" ")}…)"

    companion object {
        fun of(o: JSONObject?): Person? {
            val x = Sharing.unb64u(o?.optString("x").orEmpty())?.takeIf { it.size == 32 } ?: return null
            val e = Sharing.unb64u(o?.optString("e").orEmpty())?.takeIf { it.size == 32 } ?: return null
            return Person(x, e, o?.optString("name").orEmpty())
        }
    }
}

/**
 * A person's CODE, as text and as what a QR picture holds (EUSAFE_FORMAT §18.2):
 * `eusafe-person:1:<b64u(x ‖ e)>:<b64u(sig)>:<b64u(name)>`, signed by the Ed25519 key it carries, so nobody can
 * put their own agreement key beside another's signing key. It says nothing of who sent it: the check words do.
 */
object PersonCode {
    const val PREFIX = "eusafe-person:"
    private val LABEL = "eusafe-person v1\u0000".toByteArray(Charsets.US_ASCII)

    fun make(me: ShareIdentity, name: String): String {
        val n = Sharing.cleanName(name).toByteArray(Charsets.UTF_8)
        val sig = me.sign(LABEL + me.xPub + me.ePub + n)
        return PREFIX + "1:" + Sharing.b64u(me.xPub + me.ePub) + ":" + Sharing.b64u(sig) + ":" + (if (n.isEmpty()) "" else Sharing.b64u(n))
    }

    /** The person a code names, or null for anything that is not a whole, self-signed code of this format. Never throws. */
    fun parse(text: String): Person? = runCatching {
        val t = text.trim()
        if (!t.startsWith(PREFIX) || t.length > 600) return null
        val parts = t.removePrefix(PREFIX).split(':')
        if (parts.size != 4 || parts[0] != "1") return null
        val keys = Sharing.unb64u(parts[1])?.takeIf { it.size == 64 } ?: return null
        val sig = Sharing.unb64u(parts[2])?.takeIf { it.size == 64 } ?: return null
        val n = if (parts[3].isEmpty()) ByteArray(0) else Sharing.unb64u(parts[3]) ?: return null
        val name = String(n, Charsets.UTF_8)
        if (Sharing.cleanName(name) != name || !name.toByteArray(Charsets.UTF_8).contentEquals(n)) return null
        val x = keys.copyOfRange(0, 32); val e = keys.copyOfRange(32, 64)
        if (!ShareIdentity.verify(e, LABEL + x + e + n, sig)) return null
        Person(x, e, name)
    }.getOrNull()
}

/** The vault owner's own two key pairs. Made by [VaultKeys] from the words; wiped with them. */
class ShareIdentity internal constructor(private val xPriv: ByteArray, private val eSeed: ByteArray) {
    val xPub: ByteArray = ByteArray(32).also { X25519.scalarMultBase(xPriv, 0, it, 0) }
    val ePub: ByteArray = ByteArray(32).also { Ed25519.generatePublicKey(eSeed, 0, it, 0) }
    @Volatile private var wiped = false

    fun person(name: String = ""): Person = Person(xPub, ePub, name)
    val eKey: String get() = Sharing.b64u(ePub)

    // Each use of the private halves is one step with the wipe ([VaultKeys.secretKey], 2026-12-23): an agreement made
    // with a key half zeroed by a lock on another thread would seal a collection's key under a secret that can be guessed.
    fun sign(message: ByteArray): ByteArray = synchronized(xPriv) {
        check(!wiped) { "the vault is locked" }
        ByteArray(64).also { Ed25519.sign(eSeed, 0, message, 0, message.size, it, 0) }
    }

    /** X25519 with [theirPub]; null when the answer is all zeros (a key made to give that), which is never used. */
    fun agree(theirPub: ByteArray): ByteArray? = synchronized(xPriv) {
        check(!wiped) { "the vault is locked" }
        if (theirPub.size != 32) return null
        val out = ByteArray(32)
        if (X25519.calculateAgreement(xPriv, 0, theirPub, 0, out, 0)) out else null
    }

    fun wipe() = synchronized(xPriv) { wiped = true; xPriv.fill(0); eSeed.fill(0) }

    /**
     * The signing key of ONE collection this person owns (EUSAFE_FORMAT §19.2): from their own signing key and
     * the collection's salt, so each of their devices has it. Its public half is known to members only, and it
     * signs each key line on the outside: a member can then tell a key line the owner made and did not hand
     * them from a line someone merely put there, and whoever carries the files can tell nothing.
     */
    internal fun collectionSeed(salt: ByteArray): ByteArray = synchronized(xPriv) {
        check(!wiped) { "the vault is locked" }
        Hkdf.derive(eSeed, Sharing.SALT, "collection-sign".toByteArray(Charsets.US_ASCII) + salt, 32)
    }

    companion object {
        internal fun publicOf(seed: ByteArray): ByteArray = ByteArray(32).also { Ed25519.generatePublicKey(seed, 0, it, 0) }
        internal fun signWith(seed: ByteArray, message: ByteArray): ByteArray = ByteArray(64).also { Ed25519.sign(seed, 0, message, 0, message.size, it, 0) }

        fun verify(ePub: ByteArray, message: ByteArray, sig: ByteArray): Boolean =
            ePub.size == 32 && sig.size == 64 && runCatching { Ed25519.verify(sig, 0, ePub, 0, message, 0, message.size) }.getOrDefault(false)

        /** From the PRK of the vault's keys (EUSAFE_FORMAT §18.1). */
        internal fun of(prk: ByteArray): ShareIdentity =
            ShareIdentity(Hkdf.expand(prk, "share-x25519".toByteArray(Charsets.US_ASCII), 32), Hkdf.expand(prk, "share-ed25519".toByteArray(Charsets.US_ASCII), 32))
    }
}

/** One key of a collection, and what is derived from it (EUSAFE_FORMAT §19.2). */
class ShareKey(k: ByteArray) {
    val k: ByteArray = k.copyOf()
    init { require(k.size == 32) }
    private val prk = Hkdf.extract(Sharing.SALT, k)
    val kid: String = Hkdf.expand(prk, "key-id".toByteArray(Charsets.US_ASCII), 8).toHex()
    internal val lineKey: ByteArray = Hkdf.expand(prk, "line-key".toByteArray(Charsets.US_ASCII), 32)
    internal val ctlKey: ByteArray = Hkdf.expand(prk, "control-key".toByteArray(Charsets.US_ASCII), 32)
    override fun toString(): String = "ShareKey($kid)"
}

/** What a removal says of the removed (EUSAFE_FORMAT §19.3, `closed`): only lines on these chains count. */
class Closure(val e: String, val until: Int, val heads: Map<String, Set<String>>) {
    fun json(): JSONObject = JSONObject().put("e", e).put("until", until)
        .put("heads", JSONObject().also { h -> for ((dev, hs) in heads.toSortedMap()) h.put(dev, JSONArray(hs.sorted())) })
    val canon: String get() = VaultReader.canon(json())

    companion object {
        fun of(o: JSONObject?): Closure? {
            o ?: return null
            val e = o.optString("e").takeIf { Sharing.unb64u(it)?.size == 32 } ?: return null
            val until = o.optInt("until", -1).takeIf { it >= 1 } ?: return null
            val h = o.optJSONObject("heads") ?: JSONObject()
            val heads = h.keys().asSequence().associateWith { dev -> h.optJSONArray(dev)?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() }.orEmpty() }
            return Closure(e, until, heads)
        }
    }
}

/** A key line that opened and holds (EUSAFE_FORMAT §19.3). */
class KeyLine internal constructor(val line: String, val cid: String, val key: ShareKey, val body: JSONObject) {
    val hash: String = Sharing.lineHash(line)
    val kid: String get() = key.kid
    val v: Int = body.optInt("v", 0)
    val n: Int = body.optInt("n", 0)
    val prev: List<String> = body.optJSONArray("prev")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    val name: String = Sharing.cleanName(body.optString("name"))
    val single: Boolean = body.optBoolean("single", false)
    val owner: String = body.optString("owner")
    /** The collection's own signing key, public half (b64u): what the outside of every key line is signed with. */
    val csign: String = body.optString("csign")
    val members: List<Person> = body.optJSONArray("members")?.let { a -> (0 until a.length()).mapNotNull { Person.of(a.optJSONObject(it)) } }.orEmpty()
    val old: Map<String, ByteArray> = body.optJSONObject("old")?.let { o -> o.keys().asSequence().mapNotNull { k -> Sharing.unb64u(o.optString(k))?.takeIf { it.size == 32 }?.let { k to it } }.toMap() }.orEmpty()
    val closed: List<Closure> = body.optJSONArray("closed")?.let { a -> (0 until a.length()).mapNotNull { Closure.of(a.optJSONObject(it)) } }.orEmpty()
    val at: Long = body.optLong("at", 0)
    val dev: String = body.optString("dev")
    fun has(eKey: String): Boolean = members.any { it.eKey == eKey }
}

object ShareWriter {
    private fun label(s: String) = (s + "\u0000").toByteArray(Charsets.US_ASCII)

    /**
     * A KEY LINE: a new key handed to every one of [members], and under it the collection as it now is. Only
     * the owner can make one that holds: the id is a hash of the owner's key, and the body carries their signature.
     */
    fun keyLine(
        owner: ShareIdentity, salt: ByteArray, n: Int, prev: List<String>, name: String, single: Boolean, members: List<Person>,
        old: Map<String, ByteArray>, closed: List<Closure>, at: Long, dev: String, random: SecureRandom,
    ): Pair<String, ShareKey> {
        require(members.size in 1..Sharing.MAX_MEMBERS) { "a collection has 1 to ${Sharing.MAX_MEMBERS} members" }
        require(members.distinctBy { it.eKey }.size == members.size && members.distinctBy { it.xKey }.size == members.size) { "a member twice" }
        require(members.any { it.e.contentEquals(owner.ePub) }) { "the owner is a member" }
        val cid = Sharing.cidOf(owner.ePub, salt)
        val key = ShareKey(ByteArray(32).also { random.nextBytes(it) })
        val ephPriv = ByteArray(32).also { random.nextBytes(it) }
        val eph = ByteArray(32).also { X25519.scalarMultBase(ephPriv, 0, it, 0) }
        val slotAad = "${Sharing.KEY_LINE} $cid ${key.kid}".toByteArray(Charsets.US_ASCII)
        val slots = members.map { m ->
            val s = ByteArray(32)
            require(X25519.calculateAgreement(ephPriv, 0, m.x, 0, s, 0)) { "a member's key cannot be used" }
            val (wrapKey, mark) = handedKeys(s, cid, eph, m.x)
            val nonce = ByteArray(12).also { random.nextBytes(it) }
            mark + nonce + Sharing.gcm(Cipher.ENCRYPT_MODE, wrapKey, nonce, slotAad, key.k)!!
        }.shuffled(random)
        ephPriv.fill(0)
        val handed = Base64.getEncoder().encodeToString(slots.fold(eph) { a, b -> a + b })
        val cseed = owner.collectionSeed(salt)
        val body = JSONObject().put("v", Sharing.FORMAT).put("owner", owner.eKey).put("salt", Sharing.b64u(salt)).put("csign", Sharing.b64u(ShareIdentity.publicOf(cseed)))
            .put("n", n).put("prev", JSONArray(prev))
            .put("name", Sharing.cleanName(name)).put("single", single).put("members", JSONArray(members.map { it.json() }))
            .put("old", JSONObject().also { o -> for ((kid, k) in old.toSortedMap()) o.put(kid, Sharing.b64u(k)) })
            .put("closed", JSONArray(closed.distinctBy { it.canon }.map { it.json() })).put("at", at).put("dev", dev)
            .toString().toByteArray(Charsets.UTF_8)
        val head = "$cid ${key.kid} $handed"
        val sig = owner.sign(label("eusafe-share key v1") + head.toByteArray(Charsets.US_ASCII) + byteArrayOf(0) + body)
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val sealed = Sharing.gcm(Cipher.ENCRYPT_MODE, key.ctlKey, nonce, "${Sharing.KEY_LINE} $head".toByteArray(Charsets.US_ASCII), sig + body)!!
        val inner = "${Sharing.KEY_LINE} $head " + Base64.getEncoder().encodeToString(nonce + sealed)
        val outer = ShareIdentity.signWith(cseed, outerSigned(inner)); cseed.fill(0)
        return inner + " " + Base64.getEncoder().encodeToString(outer) to key
    }

    internal fun outerSigned(firstFive: String): ByteArray = label("eusafe-share outer v1") + firstFive.toByteArray(Charsets.US_ASCII)

    /** The key that wraps a member's slot, and the mark that lets only them find it. */
    internal fun handedKeys(shared: ByteArray, cid: String, eph: ByteArray, memberX: ByteArray): Pair<ByteArray, ByteArray> {
        val okm = Hkdf.derive(shared, Sharing.SALT, "handed".toByteArray(Charsets.US_ASCII) + Sharing.hexToBytes(cid) + eph + memberX, 40)
        return okm.copyOfRange(0, 32) to okm.copyOfRange(32, 40)
    }

    internal fun keySigned(head: String, body: ByteArray): ByteArray = label("eusafe-share key v1") + head.toByteArray(Charsets.US_ASCII) + byteArrayOf(0) + body
    internal fun lineSigned(cid: String, kid: String, json: ByteArray): ByteArray = label("eusafe-share line v1") + "$cid $kid".toByteArray(Charsets.US_ASCII) + byteArrayOf(0) + json

    /** An ENTRY LINE: [json] (one version of one entry, with "by" and "prev" in it) signed by [me] and sealed under [key]. */
    fun entryLine(me: ShareIdentity, cid: String, key: ShareKey, json: JSONObject, random: SecureRandom): String {
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        val sig = me.sign(lineSigned(cid, key.kid, bytes))
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val sealed = Sharing.gcm(Cipher.ENCRYPT_MODE, key.lineKey, nonce, "${Sharing.ENTRY_LINE} $cid ${key.kid}".toByteArray(Charsets.US_ASCII), sig + bytes)!!
        bytes.fill(0)
        return "${Sharing.ENTRY_LINE} $cid ${key.kid} " + Base64.getEncoder().encodeToString(nonce + sealed)
    }
}

/** A collection as one reader sees it: what [ShareReader] makes of a set of lines. */
class ShareView(
    val cid: String,
    /** Every key line that opened and holds, by its hash. */
    val keyLines: Map<String, KeyLine>,
    /** Those no other names in `prev`. More than one: two of the owner's devices changed it apart ([Shares] joins them). */
    val heads: List<KeyLine>,
    val entries: List<EntryHistory>,
    /** Every entry line that counts. */
    val accepted: List<Accepted>,
    /** Plain sentences. Never fatal. */
    val problems: List<String>,
    /** Key lines this reader was not handed and no line it holds opens. After a removal, the new key's. */
    val notForMe: Int,
    newer: Boolean,
    val lines: Set<String>,
    private val me: String,
) {
    /** Lines of a later eusafe, here or where it is carried ([Shares]), or a tip that says so: read as far as it goes, never written. */
    var newer: Boolean = newer; internal set
    /** The signing key of whoever reads it: this person's. */
    val reader: String get() = me
    class Accepted(val hash: String, val by: String, val dev: String, val prev: String, val gen: Int, val version: EntryVersion)

    /** The key line that says what the collection is now: the head with the largest generation, then the largest hash. */
    val tip: KeyLine? = heads.maxWithOrNull(compareBy<KeyLine>({ it.n }, { it.hash }))
    val name: String get() = tip?.name.orEmpty()
    val single: Boolean get() = tip?.single == true
    val members: List<Person> get() = tip?.members.orEmpty()
    val owner: Person? get() = tip?.let { t -> t.members.firstOrNull { it.eKey == t.owner } }
    val mine: Boolean get() = tip?.owner == me
    val member: Boolean get() = tip?.has(me) == true
    /** Everyone in it but this reader. */
    val others: List<Person> get() = members.filter { it.eKey != me }
    /**
     * A key line exists that this reader was not handed. Every key line is handed to every member, so this
     * reader is no longer one (or someone put a line there that is no key line: it cannot be told apart).
     */
    val shutOut: Boolean get() = notForMe > 0 && tip != null
    val canWrite: Boolean get() = member && !newer && !shutOut
    val live: List<EntryHistory> get() = entries.filter { !it.deleted }
    /** The entries this reader signed a version of, on any of their devices: their own hand, which nobody else can write and which holds for this collection alone (the signature is over its id). */
    val byMe: Set<String> by lazy { accepted.filter { it.by == me }.mapTo(HashSet()) { it.version.uid } }
    val maxSeq: Map<String, Long> by lazy { accepted.groupBy { it.dev }.mapValues { (_, a) -> a.maxOf { it.version.seq } } }
    fun closedFor(eKey: String): Boolean = tip?.has(eKey) == false && keyLines.values.any { k -> k.closed.any { it.e == eKey } }
}

object ShareReader {
    private class RawKey(val line: String, val cid: String, val kid: String, val handedText: String, val sealedText: String, val outerText: String) {
        fun outerHolds(csign: ByteArray): Boolean = Sharing.unb64(outerText)?.let { ShareIdentity.verify(csign, ShareWriter.outerSigned("${Sharing.KEY_LINE} $cid $kid $handedText $sealedText"), it) } == true
    }

    /**
     * READ A COLLECTION (EUSAFE_FORMAT §19.5): [files] are (name, text) of everything held for [cid]. Keys first
     * (the reader's own slot, then what opened key lines hand on), then the key line that is the tip, then every
     * entry line that is signed by a member of the key it is sealed under and is not shut out by a removal.
     */
    fun read(me: ShareIdentity, cid: String, files: List<Pair<String, String>>): ShareView {
        val lines = LinkedHashSet<String>()
        var damaged = 0; var newerLines = 0; var foreign = 0
        val rawKeys = ArrayList<RawKey>(); val rawEntries = ArrayList<List<String>>()
        for ((_, text) in files) for (l0 in text.lineSequence()) {
            val l = l0.trim().removePrefix("﻿").trim()
            if (l.isEmpty() || !lines.add(l)) continue
            val p = l.split(' ')
            when {
                p[0] == Sharing.FILE_HEAD -> lines.remove(l)
                p[0] == Sharing.KEY_LINE && p.size == 6 -> if (p[1] == cid) rawKeys += RawKey(l, p[1], p[2], p[3], p[4], p[5]) else foreign++
                p[0] == Sharing.ENTRY_LINE && p.size == 4 -> if (p[1] == cid) rawEntries += p + l else foreign++
                Regex("ES[KL][0-9]+").matches(p[0]) && p[0] != Sharing.KEY_LINE && p[0] != Sharing.ENTRY_LINE -> newerLines++
                else -> damaged++
            }
        }
        // ---- keys ----
        val keys = HashMap<String, ShareKey>()       // every key this reader holds, by its id
        val valid = LinkedHashMap<String, KeyLine>() // by line hash
        val byKid = HashMap<String, KeyLine>()
        val waiting = ArrayList<RawKey>()
        var badKey = 0
        fun take(r: RawKey, key: ShareKey): Boolean {
            val k = openKeyLine(r, key) ?: return false
            valid[k.hash] = k; byKid.putIfAbsent(k.kid, k)
            keys.putIfAbsent(key.kid, key)
            for ((kid, old) in k.old) if (kid !in keys) runCatching { ShareKey(old) }.getOrNull()?.takeIf { it.kid == kid }?.let { keys[kid] = it }
            return true
        }
        for (r in rawKeys) {
            val key = unwrap(me, r)
            if (key == null) { waiting += r; continue }
            if (!take(r, key)) badKey++
        }
        var again = true
        while (again) {
            again = false
            val it = waiting.iterator()
            while (it.hasNext()) {
                val r = it.next()
                val key = keys[r.kid] ?: continue
                it.remove()
                if (take(r, key)) again = true else badKey++
            }
        }
        // A key line that did not open: the owner's, made after this reader was removed (its outside is signed with
        // the collection's own key, which every member knows), or something that is no key line at all.
        val csigns = valid.values.mapNotNull { Sharing.unb64u(it.csign) }.distinctBy { it.toHex() }
        val notMine = waiting.count { r -> csigns.any { r.outerHolds(it) } }
        damaged += waiting.size - notMine
        val named = valid.values.flatMapTo(HashSet()) { it.prev }
        val heads = valid.values.filter { it.hash !in named }
        // ---- entry lines ----
        var unreadable = 0; var noKey = 0; var refused = 0; var forged = 0; var notShared = 0
        val pre = ArrayList<ShareView.Accepted>()
        for (p in rawEntries) {
            val kid = p[2]; val line = p[4]
            val kl = byKid[kid]
            if (kl == null) { noKey++; continue }
            val raw = Sharing.unb64(p[3])
            val plain = raw?.takeIf { it.size >= 12 + 16 + 64 }?.let {
                Sharing.gcm(Cipher.DECRYPT_MODE, kl.key.lineKey, it.copyOf(12), "${Sharing.ENTRY_LINE} $cid $kid".toByteArray(Charsets.US_ASCII), it, 12)
            }
            if (plain == null || plain.size < 64) { damaged++; continue }
            val sig = plain.copyOf(64); val json = plain.copyOfRange(64, plain.size)
            val v = runCatching { EntryVersion(JSONObject(String(json, Charsets.UTF_8)), cid, line) }.getOrNull()
            if (v == null || !v.isValid) { unreadable++; plain.fill(0); continue }
            val by = v.json.optString("by")
            val e = Sharing.unb64u(by)?.takeIf { it.size == 32 }
            if (e == null || !ShareIdentity.verify(e, ShareWriter.lineSigned(cid, kid, json), sig)) { forged++; plain.fill(0); continue }
            plain.fill(0)
            // (signed, but by someone the key it is sealed under was never handed to by the owner's word)
            if (!kl.has(by)) { refused++; continue }
            // (a member's, and not a thing a collection holds: one of eusafe's own records, or an id of theirs. Refused
            //  whole, so that nothing a member writes is ever read as the reader's own people, collections or settings.)
            if (!Sharing.mayBeShared(v)) { notShared++; continue }
            pre += ShareView.Accepted(Sharing.lineHash(line), by, v.dev, v.json.optString("prev"), kl.n, v)
        }
        // ---- removals: of a removed member only the chains the owner named count ----
        val out = HashSet<String>()
        val closures = valid.values.flatMap { it.closed }.distinctBy { it.canon }
        for (c in closures) {
            val theirs = pre.filter { it.by == c.e && it.gen <= c.until }
            if (theirs.isEmpty()) continue
            val byHash = theirs.associateBy { it.hash }
            val ok = HashSet<String>()
            for ((dev, hs) in c.heads) for (h in hs) {
                var at = byHash[h]
                while (at != null && at.dev == dev && ok.add(at.hash)) at = byHash[at.prev]
            }
            for (t in theirs) if (t.hash !in ok) out += t.hash
        }
        val accepted = pre.filter { it.hash !in out }
        // ---- versions into entries, by the vault's own rules (EUSAFE_FORMAT §6) ----
        val byIdentity = LinkedHashMap<String, MutableList<EntryVersion>>()
        var clash = 0
        for (a in accepted) {
            val v = a.version
            val known = byIdentity.getOrPut(v.identity) { ArrayList(1) }
            if (known.isEmpty()) { known += v; continue }
            val content = VaultReader.canon(v.json)
            val same = known.indexOfFirst { VaultReader.canon(it.json) == content }
            if (same >= 0) { if (v.line < known[same].line) known[same] = v } else { known += v; clash++ }
        }
        val entries = byIdentity.values.flatten().groupBy { it.uid }
            .map { (uid, vs) -> EntryHistory(uid, vs.sortedWith(EntryVersion.ORDER), cid) }
            .sortedWith(compareBy({ it.current.title.lowercase() }, { it.uid }))
        fun s(n: Int) = if (n == 1) "" else "s"
        val bits = buildList {
            if (damaged > 0) add("$damaged line${s(damaged)} damaged or cut off")
            if (badKey > 0) add("$badKey key line${s(badKey)} that do${if (badKey == 1) "es" else ""} not hold (not the owner's, or damaged)")
            if (unreadable > 0) add("$unreadable line${s(unreadable)} unreadable inside")
            if (forged > 0) add("$forged line${s(forged)} whose signature does not hold")
            if (refused > 0) add("$refused line${s(refused)} by someone who was not a member")
            if (notShared > 0) add("$notShared line${s(notShared)} by a member that ${if (notShared == 1) "is" else "are"} not an entry a collection may hold (refused)")
            if (out.isNotEmpty()) add("${out.size} line${s(out.size)} by a removed member that the owner had not seen before the removal")
            if (noKey > 0 && valid.isNotEmpty()) add("$noKey line${s(noKey)} under a key not handed to you")
            if (newerLines > 0) add("$newerLines line${s(newerLines)} from a newer eusafe")
            if (foreign > 0) add("$foreign line${s(foreign)} of another collection")
            if (clash > 0) add("$clash version${s(clash)} numbered like another that says something else (both are kept)")
            if (heads.size > 1) add("changed on two of the owner's devices apart: the owner's eusafe joins them when it next reads this")
        }
        val tip = heads.maxWithOrNull(compareBy<KeyLine>({ it.n }, { it.hash }))
        return ShareView(cid, valid, heads, entries, accepted, bits, notMine, newerLines > 0 || (tip?.v ?: 0) > Sharing.FORMAT, lines, me.eKey)
    }

    private val LATER = Regex("ES[KL][0-9]+")
    /** A line of a form this eusafe does not know, by its first word. */
    internal fun isLater(line: String): Boolean = line.trim().substringBefore(' ').let { it != Sharing.KEY_LINE && it != Sharing.ENTRY_LINE && LATER.matches(it) }

    /** How one line stands with a collection: its own; one that cannot be judged yet (under a key that is not here, or a later eusafe's); neither. */
    internal enum class Line { HOLDS, UNKNOWN, BAD }

    /**
     * Whether a line is [v]'s collection's: a key line that holds or that the collection's own key signed (one made
     * after this reader was removed), or an entry line that a key of the collection opens. [v] must have been read
     * WITH the line among its files, so that a key brought beside it counts (2026-12-25, docs/EUSAFE.md §14.48):
     * whoever holds the storage can write any number of others. A LATER EUSAFE'S LINE ("ESL2 …") counts only where the
     * collection's own signed key line says that format is used (§14.51): the word alone is anyone's to write.
     */
    internal fun judge(v: ShareView): (String) -> Line {
        val cid = v.cid
        val csigns = v.keyLines.values.mapNotNull { Sharing.unb64u(it.csign) }.distinctBy { it.toHex() }
        val byKid = HashMap<String, KeyLine>().also { m -> for (k in v.keyLines.values) m.putIfAbsent(k.kid, k) }
        val accepted = v.accepted.mapTo(HashSet()) { it.hash }
        val later = (v.tip?.v ?: 0) > Sharing.FORMAT
        return judge@{ l ->
            val p = l.split(' ')
            when {
                p[0] == Sharing.KEY_LINE && p.size == 6 -> if (p[1] != cid) Line.BAD
                    else if (Sharing.lineHash(l) in v.keyLines || RawKey(l, p[1], p[2], p[3], p[4], p[5]).let { r -> csigns.any { r.outerHolds(it) } }) Line.HOLDS
                    else if (csigns.isEmpty()) Line.UNKNOWN else Line.BAD
                p[0] == Sharing.ENTRY_LINE && p.size == 4 -> {
                    if (p[1] != cid) return@judge Line.BAD
                    if (Sharing.lineHash(l) in accepted) return@judge Line.HOLDS
                    val kl = byKid[p[2]] ?: return@judge Line.UNKNOWN
                    val raw = Sharing.unb64(p[3])?.takeIf { it.size >= 12 + 16 + 64 } ?: return@judge Line.BAD
                    val plain = Sharing.gcm(Cipher.DECRYPT_MODE, kl.key.lineKey, raw.copyOf(12), "${Sharing.ENTRY_LINE} $cid ${p[2]}".toByteArray(Charsets.US_ASCII), raw, 12)
                    plain?.fill(0)
                    if (plain != null) Line.HOLDS else Line.BAD
                }
                LATER.matches(p[0]) -> if (later) Line.HOLDS else Line.UNKNOWN
                else -> Line.BAD
            }
        }
    }

    /** The key this reader was handed in a key line, or null when no slot is theirs. */
    private fun unwrap(me: ShareIdentity, r: RawKey): ShareKey? {
        val handed = Sharing.unb64(r.handedText) ?: return null
        if (handed.size < 32 + 68 || (handed.size - 32) % 68 != 0 || (handed.size - 32) / 68 > Sharing.MAX_MEMBERS) return null
        val eph = handed.copyOf(32)
        val s = me.agree(eph) ?: return null
        val (wrapKey, mark) = ShareWriter.handedKeys(s, r.cid, eph, me.xPub)
        s.fill(0)
        val aad = "${Sharing.KEY_LINE} ${r.cid} ${r.kid}".toByteArray(Charsets.US_ASCII)
        var off = 32
        while (off < handed.size) {
            if (java.security.MessageDigest.isEqual(handed.copyOfRange(off, off + 8), mark)) {
                val k = Sharing.gcm(Cipher.DECRYPT_MODE, wrapKey, handed.copyOfRange(off + 8, off + 20), aad, handed, off + 20, 48)
                if (k != null && k.size == 32) { val key = ShareKey(k); k.fill(0); if (key.kid == r.kid) return key }
            }
            off += 68
        }
        return null
    }

    private fun openKeyLine(r: RawKey, key: ShareKey): KeyLine? {
        if (!Sharing.isCid(r.cid) || key.kid != r.kid) return null
        val raw = Sharing.unb64(r.sealedText)?.takeIf { it.size >= 12 + 16 + 64 } ?: return null
        val head = "${r.cid} ${r.kid} ${r.handedText}"
        val plain = Sharing.gcm(Cipher.DECRYPT_MODE, key.ctlKey, raw.copyOf(12), "${Sharing.KEY_LINE} $head".toByteArray(Charsets.US_ASCII), raw, 12) ?: return null
        if (plain.size < 64) return null
        val sig = plain.copyOf(64); val body = plain.copyOfRange(64, plain.size)
        val o = runCatching { JSONObject(String(body, Charsets.UTF_8)) }.getOrNull() ?: return null
        val owner = Sharing.unb64u(o.optString("owner"))?.takeIf { it.size == 32 } ?: return null
        val salt = Sharing.unb64u(o.optString("salt"))?.takeIf { it.size == 16 } ?: return null
        if (Sharing.cidOf(owner, salt) != r.cid) return null
        if (!ShareIdentity.verify(owner, ShareWriter.keySigned(head, body), sig)) return null
        val csign = Sharing.unb64u(o.optString("csign"))?.takeIf { it.size == 32 } ?: return null
        if (!r.outerHolds(csign)) return null
        val k = KeyLine(r.line, r.cid, key, o)
        if (k.n < 1 || k.members.size !in 1..Sharing.MAX_MEMBERS || !k.has(k.owner)) return null
        if (k.members.size != o.optJSONArray("members")?.length() || k.members.distinctBy { it.eKey }.size != k.members.size) return null
        return k
    }
}
