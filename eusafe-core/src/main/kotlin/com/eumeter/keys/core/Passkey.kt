package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * PASSKEYS (2026-12-15; docs/EUSAFE.md §14.10, the bytes in
 * docs/EUSAFE_FORMAT.md §17). A passkey is a WebAuthn credential: a private
 * key that signs a site's challenge, so that nothing typed or kept can be
 * given to a look-alike site. eusafe makes them, keeps them and signs with
 * them; this file is the stored form and every byte a site is handed.
 *
 * WHERE ONE IS KEPT: in the line of a LOGIN, as one object of its "passkeys"
 * array. A login and the passkey for the same account are one entry to the
 * person; a site that only ever had a passkey is a login with no password.
 * An eusafe from before passkeys carries the array as it carries any key it
 * does not know, shows nothing of it and never hands the key to anyone.
 *
 * THE PRIVATE KEY IS IN THE VAULT, SEALED WITH EVERYTHING ELSE, and it syncs
 * with the vault: whoever opens the vault has the passkeys. It is never
 * shown, never copied, and leaves eusafe only inside eusafe's own sealed
 * export (and, since it is the person's key and their only way out, in what
 * Recover.java prints from the 24 words).
 */
class Passkey(val json: JSONObject) {
    /** The credential id as sites and eusafe name it: base64url, no padding. */
    val id: String = json.optString("id")
    val credentialId: ByteArray? get() = Passkeys.unb64(id)
    /** The site's id for itself (a host name): the ONLY thing that says where this key may sign. */
    val rpId: String = json.optString("rp")
    /** What the site called itself when the passkey was made; only shown. */
    val rpName: String get() = json.optString("rpName")
    /** The site's own id for the account (up to 64 bytes it chose), base64url: handed back at a sign-in that named no account. */
    val userHandle: String get() = json.optString("uh")
    /** The account as the site named it (a username, an email) and as it wants it shown. */
    val userName: String get() = json.optString("user")
    val displayName: String get() = json.optString("name")
    /** The COSE algorithm: -7 (ES256) is the only one eusafe makes or signs with. */
    val alg: Int = json.optInt("alg", 0)
    val created: Long get() = json.optLong("created", 0)
    /** When it last signed, to the day ([Passkeys.USED_STEP_MS]); 0: never, or not said. */
    val used: Long get() = json.optLong("used", 0)
    /** A sign-in that names no account can find it. Every passkey eusafe makes is. */
    val discoverable: Boolean get() = json.optBoolean("disc", true)
    /**
     * The site was told "user verified" when this passkey was made (eusafe had checked the person, [Passkeys.UV_FRESH_MS]).
     * Not said for one made before 2026-12-23 or brought in from elsewhere: unknown, read as no.
     */
    val madeVerified: Boolean get() = json.optBoolean("uv", false)
    /** The statement that put it on the entry ([PasskeySet]). */
    val at: Long get() = json.optLong("at", 0)
    val by: String get() = json.optString("by")
    /** The phone apps (not browsers) the person let use it: package and SHA-256 of the signing certificate, hex. */
    val apps: List<Pair<String, String>> get() = json.optJSONArray("apps")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        .map { it.optString("pkg") to it.optString("cert").lowercase() }.filter { it.first.isNotBlank() && Regex("[0-9a-f]{64}").matches(it.second) }

    /** One this eusafe can sign with: a credential id of 1 to 1023 bytes, a site, ES256, and a key that is there. */
    val usable: Boolean get() = (credentialId?.size ?: 0) in 1..Passkeys.MAX_ID && Passkeys.isRpId(rpId) && alg == Passkeys.ES256 && json.optString("key").isNotEmpty()

    /** The private key; null when it does not read as a P-256 key. */
    fun privateKey(): PrivateKey? = Passkeys.readKey(json.optString("key"))

    /** The account in one line, for a list: the name the site knows it by, else how it is shown, else nothing. */
    val account: String get() = userName.ifBlank { displayName }

    fun allows(pkg: String, cert: String): Boolean = apps.any { it.first == pkg && it.second == cert.lowercase() }

    /** Never the key: what is printed of a passkey (an error's words, a failed test) must not be a secret. */
    override fun toString(): String = "Passkey($rpId)"
}

/**
 * THE PASSKEYS OF AN ENTRY, from every version's word together, exactly as
 * its files are reckoned ([FileSet]): a version states the passkeys it puts
 * on the entry ("passkeys": each object with the time and device of that
 * statement, "at" and "by") and those it takes off ("nopasskeys"). For each
 * credential id the LATEST statement counts, whichever version carries it.
 * So a passkey made on one device while a password was changed on another
 * is on the entry once both are read, on every device alike; the whole-entry
 * rule (the newest version is the entry) decides everything else, not this.
 */
class PasskeySet(
    /** On the entry now, the first made first. */
    val present: List<Passkey>,
    /** Taken off, the last taken off first: kept in the entry's history, and put back from its page. */
    val removed: List<Passkey>,
) {
    companion object {
        val EMPTY = PasskeySet(emptyList(), emptyList())

        private class Says(val at: Long, val by: String, val off: Boolean, val key: Passkey?)

        fun of(versions: List<EntryVersion>): PasskeySet {
            if (versions.none { it.json.has("passkeys") || it.json.has("nopasskeys") }) return EMPTY
            val last = HashMap<String, Says>(); val known = HashMap<String, Passkey>()
            fun later(a: Says, b: Says?): Boolean = b == null || a.at > b.at || (a.at == b.at && (a.by > b.by || (a.by == b.by && a.off && !b.off)))
            for (v in versions) {
                for (p in v.passkeysStated) {
                    val s = Says(p.at.takeIf { it > 0 } ?: v.at, p.by.ifEmpty { v.dev }, false, p)
                    if (later(s, last[p.id])) last[p.id] = s
                    val k = known[p.id]
                    if (k == null || s.at >= (k.at.takeIf { it > 0 } ?: 0)) known[p.id] = p
                }
                for (g in v.json.optJSONArray("nopasskeys")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()) {
                    val id = g.optString("id"); if (!Passkeys.isId(id)) continue
                    val s = Says(g.optLong("at", 0).takeIf { it > 0 } ?: v.at, g.optString("by").ifEmpty { v.dev }, true, null)
                    if (later(s, last[id])) last[id] = s
                }
            }
            val present = ArrayList<Passkey>(); val removed = ArrayList<Pair<Long, Passkey>>()
            for ((id, s) in last) if (!s.off) present += s.key!! else known[id]?.let { removed += s.at to it }
            return PasskeySet(present.sortedWith(compareBy({ it.created }, { it.id })), removed.sortedWith(compareBy({ -it.first }, { it.second.id })).map { it.second })
        }
    }
}

/** What [Edits.next] is to do about an entry's passkeys: [have] is what the entry has now ([PasskeySet.present]), [want] what it is to have. */
class PasskeyEdit(val have: List<Passkey>, val want: List<Passkey>)

/**
 * The WebAuthn side: what a site is handed when a passkey is made and when
 * it signs, byte for byte (W3C Web Authentication Level 3; CTAP 2.1 for the
 * CBOR), and the rule for where a passkey may be used.
 */
object Passkeys {
    /** ECDSA over P-256 with SHA-256: the one algorithm eusafe offers. Every site that takes passkeys takes it. */
    const val ES256 = -7
    /** What eusafe can make, in its order of preference; the site's own order among these decides. */
    val OFFERED = listOf(ES256)
    /**
     * THE MODEL OF AUTHENTICATOR A SITE IS TOLD (WebAuthn §6.5.1, the AAGUID): eusafe's own, one fixed value made
     * once at random (2026-12-23) and the same in every eusafe on every device. Until that day it was sixteen zero
     * bytes, "not said", and a large site read the zeros of a passkey that syncs as another maker's (Jim's first
     * passkey was listed as "iCloud Keychain"). It says "eusafe", as every password manager's says which manager;
     * it is shared by everyone who uses eusafe, so it says nothing of who, which device or which vault. The
     * attestation stays "none" (below): eusafe still proves nothing about itself, and a site may not rely on the
     * value. A passkey made before keeps working: a site read the value once, at the making, and a sign-in does
     * not carry it.
     */
    const val AAGUID_TEXT = "0b200d29-d2bb-435e-9238-e37db822e0dd"
    /** [AAGUID_TEXT] as its sixteen bytes; a fresh array at every reading, so nothing can change it for the next. */
    val AAGUID: ByteArray get() = AAGUID_TEXT.replace("-", "").let { h -> ByteArray(16) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }
    /** A credential id eusafe makes: 32 random bytes. One it brings in from elsewhere may be up to [MAX_ID]. */
    const val ID_BYTES = 32
    const val MAX_ID = 1023
    const val MAX_HANDLE = 64
    /** Names are the site's words: kept up to this many characters, shown without control characters. */
    const val MAX_NAME = 256
    /**
     * USER VERIFICATION (the "UV" bit a site reads): set ONLY when eusafe itself checked who is at the device (the
     * passphrase, the PIN, the fingerprint, the words) no longer ago than this before signing. An open vault alone
     * is not that.
     */
    const val UV_FRESH_MS = 120_000L
    /**
     * The same on the phone: ONE MINUTE (2026-12-24, docs/EUSAFE.md §14.42). The proof there is a finger on the
     * reader, a second's work, so it need not be stretched as a typed passphrase is; and a minute is exactly how
     * long the phone keeps the vault it opened for a sign-in while the person picks the passkey in Android's list
     * (PasskeyHold): shorter, and the unlock that opened the list would be asked for again at the pick, twice
     * within seconds; longer serves nothing, because no passkey request on the phone ever reaches a vault that was
     * opened for anything else.
     */
    const val UV_FRESH_PHONE_MS = 60_000L

    /**
     * WHAT THE SITE SAID OF THE CHECK (WebAuthn §5.4.4, §5.5), as one of three words: "required", "discouraged",
     * and "preferred" for that word, for nothing said and for any word eusafe does not know (the standard's own
     * reading). The computer's bridge and the phone's sheet both read it here.
     */
    fun uvWord(said: Any?): String = when (said) { "required" -> "required"; "discouraged" -> "discouraged"; else -> "preferred" }

    /** What eusafe must have from the person before it answers a passkey request. */
    enum class UvNeed {
        /** Nothing more: the site discourages the check, or eusafe checked the person a moment ago. */
        NONE,
        /** The proof (the unlock, again). Without it nothing is made and nothing is signed. */
        PROOF,
        /** The proof; or, by the person's own choice, said in words, a sign-in that tells the site "not checked". */
        PROOF_OR_WITHOUT,
    }

    /**
     * THE ONE RULE OF THE CHECK, for the computer and the phone (docs/EUSAFE.md §14.37): the proof is needed
     * whenever the site requires OR prefers it and eusafe has not just checked the person ([proved], which is only
     * ever LockModel.provedWithin). [madeVerified]: for a sign-in, whether the passkey was made checked; null for
     * a making. A making never goes on without the proof. A sign-in may, by the person's choice, only where the
     * site merely prefers the check AND the passkey was made unchecked (so the site took it that way already).
     */
    fun uvNeed(word: String, proved: Boolean, madeVerified: Boolean?): UvNeed = when {
        uvWord(word) == "discouraged" || proved -> UvNeed.NONE
        madeVerified == false && uvWord(word) == "preferred" -> UvNeed.PROOF_OR_WITHOUT
        else -> UvNeed.PROOF
    }

    /**
     * Whether the request may be answered now. [without]: the person chose "Sign in without the check" in eusafe's
     * own sheet. The UV bit of what is then signed is [proved] and nothing else: never this answer, the site's word
     * or the asking app's.
     */
    fun uvMay(word: String, proved: Boolean, madeVerified: Boolean?, without: Boolean): Boolean = when (uvNeed(word, proved, madeVerified)) {
        UvNeed.NONE -> true
        UvNeed.PROOF -> false
        UvNeed.PROOF_OR_WITHOUT -> without
    }
    /** "Last used" is written to the vault at most once in this long for one passkey: a line per sign-in would grow the vault for nothing. */
    const val USED_STEP_MS = 24L * 3600 * 1000

    const val FLAG_UP = 0x01
    const val FLAG_UV = 0x04
    /** Backup eligible: this passkey is made to live on more than one device. Always set: the vault is a folder that syncs. */
    const val FLAG_BE = 0x08
    /** Backed up now: set while the vault has a folder beside this device's own copy. */
    const val FLAG_BS = 0x10
    const val FLAG_AT = 0x40

    private val B64 = Base64.getUrlEncoder().withoutPadding()

    fun b64(bytes: ByteArray): String = B64.encodeToString(bytes)

    /** Strict base64url without padding (what WebAuthn's JSON uses); null for anything else, never an exception. */
    fun unb64(text: String): ByteArray? {
        if (text.length > 8192 || text.length % 4 == 1 || !text.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }) return null
        val out = runCatching { Base64.getUrlDecoder().decode(text) }.getOrNull() ?: return null
        // (one text for one run of bytes: spare bits that are not zero are another spelling of the same bytes)
        return out.takeIf { b64(it) == text }
    }

    /** A credential id as text: base64url of 1 to [MAX_ID] bytes. */
    fun isId(text: String): Boolean = (unb64(text)?.size ?: 0) in 1..MAX_ID

    // ---- where a passkey may be used ----------------------------------------------------

    /** A site's id: a host name ([Psl.isName]), not a number address. Lower case, as browsers hand it on. */
    fun isRpId(rpId: String): Boolean = Psl.isName(rpId) && !rpId.split('.').last().all { it.isDigit() }

    /** Where a page is: scheme, host and port as its browser says them. */
    class Origin(val scheme: String, val host: String, val port: Int?) {
        /** As WebAuthn writes an origin (and as it is signed into clientDataJSON): no path, the port only when it is not the scheme's own. */
        val text: String get() = "$scheme://$host" + (port?.let { ":$it" } ?: "")
        override fun equals(other: Any?): Boolean = other is Origin && other.text == text
        override fun hashCode(): Int = text.hashCode()
        override fun toString(): String = text
    }

    /**
     * The origin of an address a browser gave, read strictly: `https://host[:port]` then nothing, `/`, `?` or `#`.
     * `http` only for `localhost` itself (a browser calls that secure; a page on this very machine). No user
     * names, no brackets, no number addresses but none is refused here ([refusal] refuses them): null for
     * anything that is not such an address.
     */
    fun origin(url: String): Origin? {
        val m = Regex("^(https?)://([^/?#\\\\@\\s]*)(?:[/?#].*)?$", RegexOption.DOT_MATCHES_ALL).find(url) ?: return null
        val scheme = m.groupValues[1]
        val hostPort = m.groupValues[2].lowercase()
        val host = hostPort.substringBefore(':')
        val portText = if (hostPort.contains(':')) hostPort.substringAfter(':') else null
        if (portText != null && (portText.isEmpty() || portText.length > 5 || !portText.all { it in '0'..'9' })) return null
        val port = portText?.toInt()?.also { if (it !in 1..65535) return null }
        // (a host written with a dot at its end is another origin to a browser and no site's id: not taken)
        val h = host
        if (!Psl.isName(h)) return null
        if (scheme == "http" && h != "localhost") return null
        val standard = if (scheme == "https") 443 else 80
        return Origin(scheme, h, port.takeIf { it != standard })
    }

    /**
     * WHY A PASSKEY FOR [rpId] MAY NOT BE MADE OR USED ON [origin]; null when it may. WebAuthn's rule and no
     * looser: the page's host IS the site's id, or ends in "." + the id and the id is not a public suffix
     * ([Psl]: a passkey for `example.co.uk` signs on `login.example.co.uk`, never one for `co.uk`, and never one
     * for `other.example.co.uk` on `example.co.uk`). A number address is never a site's id. This is not
     * [Matching]'s rule for passwords, which also lets a parent's login be offered on a subdomain's parent.
     */
    fun refusal(origin: Origin, rpId: String): String? {
        if (!isRpId(rpId)) return "not-a-site-id"
        if (origin.host.split('.').last().all { it.isDigit() }) return "a-number-address"
        if (origin.host == rpId) return null
        if (!origin.host.endsWith(".$rpId")) return "not-this-site"
        // the id must be a registrable domain or below one: not an ending anyone can register under
        if (Psl.isPublicSuffix(rpId)) return "a-public-suffix"
        // nor a name INSIDE the page's own shared ending (the list's wildcards: `kawasaki.jp` is no rule's ending, yet every
        // name under it but one is; HTML's "is a registrable domain suffix of or equal to" refuses it, and so does this)
        val ending = Psl.publicSuffix(origin.host) ?: return "not-this-site"
        if (ending == rpId || ending.endsWith(".$rpId")) return "a-public-suffix"
        return null
    }

    // ---- the key ------------------------------------------------------------------------

    private val P256_ORDER = java.math.BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)

    /** A PKCS#8 private key in base64url, if it is a P-256 key; null otherwise (too long, not a key, another curve). */
    fun readKey(text: String): PrivateKey? {
        if (text.length > 1024) return null
        val der = unb64(text) ?: runCatching { Base64.getDecoder().decode(text) }.getOrNull() ?: return null
        return try {
            val k = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(der))
            (k as? ECPrivateKey)?.takeIf { it.params.order == P256_ORDER && it.s.signum() > 0 && it.s < P256_ORDER }
        } catch (e: Exception) { null } finally { der.fill(0) }
    }

    /** A public key's COSE_Key (RFC 9052 §7; WebAuthn §6.5.1.1): {1: 2 (EC2), 3: -7 (ES256), -1: 1 (P-256), -2: x, -3: y}, canonical CBOR. */
    fun cose(pub: ECPublicKey): ByteArray = Cbor.write(mapOf(1L to 2L, 3L to ES256.toLong(), -1L to 1L, -2L to fixed32(pub.w.affineX), -3L to fixed32(pub.w.affineY)))

    private fun fixed32(n: java.math.BigInteger): ByteArray {
        val b = n.toByteArray()
        return when {
            b.size == 32 -> b
            b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
            else -> ByteArray(32 - b.size) + b
        }
    }

    // ---- what a site is handed ----------------------------------------------------------

    /**
     * Authenticator data (WebAuthn §6.1): SHA-256 of the site's id, one byte of flags, a 4-byte counter, and (at a
     * making) the new credential. THE COUNTER IS ALWAYS 0. A counter says "this key lives in one device, and a
     * number going backwards means it was copied"; a passkey in a vault lives on every device the vault is on,
     * which could not keep one number in step, and a site that saw it go backwards would lock the account. 0 is
     * WebAuthn's word for "no counter", and what the synced passkeys of the large managers send.
     */
    fun authData(rpId: String, flags: Int, attested: ByteArray? = null): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(rpId.toByteArray(Charsets.UTF_8)) + byteArrayOf(flags.toByte(), 0, 0, 0, 0) + (attested ?: ByteArray(0))

    fun flags(uv: Boolean, backedUp: Boolean, attested: Boolean = false): Int =
        FLAG_UP or (if (uv) FLAG_UV else 0) or FLAG_BE or (if (backedUp) FLAG_BS else 0) or (if (attested) FLAG_AT else 0)

    /** A passkey just made: what is kept ([passkey], the private key inside) and what the site gets. */
    class Made(
        val passkey: Passkey,
        val authData: ByteArray,
        /** {"fmt": "none", "attStmt": {}, "authData": …}: no attestation. eusafe vouches for nothing about itself, and says so. */
        val attestationObject: ByteArray,
        val cose: ByteArray,
        /** The public key as SubjectPublicKeyInfo (what `getPublicKey()` gives a page). */
        val spki: ByteArray,
    )

    /**
     * MAKE A PASSKEY for the account [userHandle] / [userName] at [rpId]. The caller has already settled that
     * this page may ([refusal]), that the person said yes, and whether they were verified ([uv]).
     */
    fun make(rpId: String, rpName: String, userHandle: ByteArray, userName: String, displayName: String, uv: Boolean, backedUp: Boolean, now: Long, random: SecureRandom = SecureRandom()): Made {
        require(isRpId(rpId)) { "not a site's id" }
        require(userHandle.size in 1..MAX_HANDLE) { "the site's id for the account must be 1 to $MAX_HANDLE bytes" }
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()
        val id = ByteArray(ID_BYTES).also { random.nextBytes(it) }
        val cose = cose(pair.public as ECPublicKey)
        val auth = authData(rpId, flags(uv, backedUp, attested = true), attested(id, cose))
        val pkcs8 = pair.private.encoded
        val json = try {
            JSONObject().put("id", b64(id)).put("rp", rpId).put("rpName", clean(rpName)).put("uh", b64(userHandle))
                .put("user", clean(userName)).put("name", clean(displayName)).put("alg", ES256).put("key", b64(pkcs8)).put("created", now).put("disc", true)
                .also { if (uv) it.put("uv", true) }
        } finally { pkcs8.fill(0) }
        return Made(Passkey(json), auth, attestationObject(auth), cose, pair.public.encoded)
    }

    /** Attested credential data (WebAuthn §6.5.1): the authenticator's model ([AAGUID]), the id's length in two bytes, the id, the public key. */
    fun attested(id: ByteArray, cose: ByteArray): ByteArray = AAGUID + byteArrayOf((id.size shr 8).toByte(), id.size.toByte()) + id + cose

    /** The attestation object of attestation "none" (WebAuthn §8.7): eusafe proves nothing about itself, and the site is told exactly that. */
    fun attestationObject(authData: ByteArray): ByteArray = Cbor.write(mapOf("fmt" to "none", "attStmt" to emptyMap<String, Any>(), "authData" to authData))

    class Signed(val authData: ByteArray, /** ECDSA, as ASN.1 DER (WebAuthn §6.5.5). */ val signature: ByteArray)

    /**
     * SIGN IN: the signature over authenticator data ‖ [clientDataHash] (SHA-256 of the client data the site will
     * read). Null when the key does not read. The caller has already settled where ([refusal]) and that the
     * person chose this passkey; [uv] must be the truth ([UV_FRESH_MS]).
     */
    fun sign(p: Passkey, clientDataHash: ByteArray, uv: Boolean, backedUp: Boolean): Signed? {
        if (!p.usable || clientDataHash.size != 32) return null
        val key = p.privateKey() ?: return null
        val auth = authData(p.rpId, flags(uv, backedUp))
        val sig = Signature.getInstance("SHA256withECDSA").apply { initSign(key); update(auth); update(clientDataHash) }.sign()
        return Signed(auth, sig)
    }

    const val TYPE_CREATE = "webauthn.create"
    const val TYPE_GET = "webauthn.get"

    /**
     * The client data a site verifies (WebAuthn §5.8.1.1, its exact serialization, so that a site that reads it
     * the limited way reads it too): type, the site's challenge, the page's origin, and that the page was not in
     * a frame of another site. eusafe writes it ITSELF from the origin it checked, so what is signed is that
     * origin and no other. [androidPackage]: an app's own name, added as Android's password managers add it.
     */
    fun clientData(type: String, challenge: ByteArray, origin: String, crossOrigin: Boolean = false, androidPackage: String? = null): ByteArray {
        val s = StringBuilder()
        s.append("{\"type\":").append(ccd(type)).append(",\"challenge\":").append(ccd(b64(challenge)))
            .append(",\"origin\":").append(ccd(origin)).append(",\"crossOrigin\":").append(if (crossOrigin) "true" else "false")
        if (androidPackage != null) s.append(",\"androidPackageName\":").append(ccd(androidPackage))
        s.append('}')
        return s.toString().toByteArray(Charsets.UTF_8)
    }

    /** WebAuthn's CCDToString: a JSON string with only `"` and `\` escaped by a backslash and controls as \u00xx. */
    private fun ccd(text: String): String {
        val s = StringBuilder("\"")
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            when {
                cp == 0x22 -> s.append("\\\"")
                cp == 0x5C -> s.append("\\\\")
                cp == 0x20 || cp == 0x21 || cp in 0x23..0x5B || (cp in 0x5D..0x10FFFF && cp !in 0xD800..0xDFFF) -> s.appendCodePoint(cp)
                else -> s.append("\\u").append("%04x".format(cp))
            }
            i += Character.charCount(cp)
        }
        return s.append('"').toString()
    }

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    /**
     * A site's word as it is KEPT: no control characters, no line breaks, no marks that only steer the text, no more
     * than [MAX_NAME]. Where it is SHOWN it goes through [Shown.name] as every foreign name does (quotes, length;
     * 2026-12-24, docs/EUSAFE.md §14.46): until then the sheet showed it as kept, zero-width marks and 256 characters and all.
     */
    fun clean(text: String): String = text.filter { c ->
        val t = Character.getType(c)
        !c.isISOControl() && t != Character.FORMAT.toInt() && t != Character.LINE_SEPARATOR.toInt() && t != Character.PARAGRAPH_SEPARATOR.toInt()
    }.trim().take(MAX_NAME)

    // ---- the vault --------------------------------------------------------------------------

    /** One passkey with the login that holds it. */
    class Held(val entry: EntryHistory, val passkey: Passkey)

    /** Every passkey that can sign: on a login the person keeps (not archived, not deleted), and readable by this eusafe. */
    fun all(state: VaultState): List<Held> = state.logins.flatMap { h -> h.passkeys.filter { it.usable }.map { Held(h, it) } }

    /**
     * The passkeys for the site whose id is [rpId] (EXACTLY that id: a passkey belongs to the id it was made
     * for). [allow]: the credential ids the site named (base64url); empty means it named none, and only
     * discoverable ones answer.
     */
    fun forSite(state: VaultState, rpId: String, allow: Collection<String> = emptyList()): List<Held> =
        all(state).filter { it.passkey.rpId == rpId && (if (allow.isEmpty()) it.passkey.discoverable else it.passkey.id in allow) }

    /**
     * THE LOGIN A NEW PASSKEY GOES INTO: the one login kept for this site with this username (its address's
     * host is the site's id or under it; the names compared without case). None, or more than one: a login of
     * its own ([newLogin]). Nothing is guessed across sites or names.
     */
    fun home(state: VaultState, rpId: String, userName: String): EntryHistory? {
        val name = userName.trim()
        if (name.isEmpty()) return null
        val found = state.logins.filter { h ->
            h.share == null && h.current.user.trim().equals(name, ignoreCase = true) &&
                h.current.urls.any { u -> Import.hostOf(u)?.let { it == rpId || it.endsWith(".$rpId") || "www.$it" == rpId } == true }
        }
        return found.singleOrNull()
    }

    /** A login of its own for a passkey with no login to go into: named for the site, no password. */
    fun newLogin(rpId: String, rpName: String, userName: String): EntryDraft =
        EntryDraft(kind = EntryVersion.KIND_LOGIN, title = clean(rpName).ifBlank { rpId }, user = clean(userName), urls = listOf("https://$rpId"))

    /** [p] as stated again with another "last used" (nothing else of it changes). */
    fun used(p: Passkey, now: Long): Passkey = Passkey(JSONObject(p.json.toString()).put("used", now).also { it.remove("at"); it.remove("by") })

    /** [p] with the app [pkg] (signed by [cert], SHA-256 hex) among those the person let use it. */
    fun withApp(p: Passkey, pkg: String, cert: String): Passkey {
        if (p.allows(pkg, cert)) return p
        val o = JSONObject(p.json.toString()); o.remove("at"); o.remove("by")
        val apps = o.optJSONArray("apps") ?: JSONArray()
        return Passkey(o.put("apps", apps.put(JSONObject().put("pkg", pkg).put("cert", cert.lowercase()))))
    }

    /**
     * A passkey brought in from another manager's file: the stored form, when what the file says is a P-256
     * private key for a site. Null (and the caller says so) for any other algorithm or a key that does not read.
     */
    fun imported(credentialId: ByteArray, rpId: String, rpName: String, userHandle: ByteArray?, userName: String, displayName: String, pkcs8: ByteArray, created: Long, discoverable: Boolean): Passkey? {
        val rp = rpId.trim().lowercase()
        if (credentialId.size !in 1..MAX_ID || !isRpId(rp) || (userHandle?.size ?: 0) > MAX_HANDLE) return null
        val key = b64(pkcs8)
        if (readKey(key) == null) return null
        return Passkey(JSONObject().put("id", b64(credentialId)).put("rp", rp).put("rpName", clean(rpName)).put("uh", userHandle?.let { b64(it) } ?: "")
            .put("user", clean(userName)).put("name", clean(displayName)).put("alg", ES256).put("key", key).put("created", created).put("disc", discoverable))
    }
}
