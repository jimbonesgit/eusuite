package com.eumeter.eumessages.signal

import org.json.JSONArray
import org.json.JSONObject
import org.signal.libsignal.protocol.message.PlaintextContent
import org.signal.libsignal.protocol.message.DecryptionErrorMessage
import org.signal.libsignal.metadata.protocol.UnidentifiedSenderMessageContent
import org.signal.libsignal.metadata.ProtocolException
import org.signal.libsignal.metadata.SealedSessionCipher
import org.signal.libsignal.metadata.certificate.CertificateValidator
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * SIGNAL AS A LINKED DEVICE — the part free of Android (SignalCoreTest runs
 * it against libsignal's own in-memory stores, offline): keys, the link
 * request, the device name, profile names, taking an envelope apart, and
 * sealing a message for each of a person's devices.
 *
 * Everything cryptographic is libsignal's (Signal's own official library,
 * AGPL-3.0, Jim accepted 2026-11-20). What is written here is only the
 * shape of requests and the order of calls. The REST shapes (paths, JSON
 * fields) follow Signal's server as publicly documented and as Signal's own
 * clients use it; they could not be exercised here (no real server is ever
 * contacted from the development machine) and are listed for checking in
 * docs/EUMESSAGES_CLIENTS.md §S.
 */
object SignalCore {

    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()
    private val random = SecureRandom()
    fun enc(b: ByteArray): String = b64.encodeToString(b)
    fun dec(s: String): ByteArray = unb64.decode(s)

    fun registrationId(): Int = random.nextInt(16380) + 1

    /** A random password for this device's account login (Signal's clients use 18 random bytes, base64). */
    fun newPassword(): String = enc(ByteArray(18).also(random::nextBytes))

    // ── keys ────────────────────────────────────────────────────────────────

    class SignedKeys(val signed: SignedPreKeyRecord, val lastResort: KyberPreKeyRecord)

    fun signedKeys(identity: IdentityKeyPair, signedId: Int, kyberId: Int, now: Long = System.currentTimeMillis()): SignedKeys {
        val ec = ECKeyPair.generate()
        val signed = SignedPreKeyRecord(signedId, now, ec, identity.privateKey.calculateSignature(ec.publicKey.serialize()))
        val kem = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val kyber = KyberPreKeyRecord(kyberId, now, kem, identity.privateKey.calculateSignature(kem.publicKey.serialize()))
        return SignedKeys(signed, kyber)
    }

    fun oneTimePreKeys(firstId: Int, count: Int): List<PreKeyRecord> = (0 until count).map { PreKeyRecord(firstId + it, ECKeyPair.generate()) }
    fun oneTimeKyberKeys(identity: IdentityKeyPair, firstId: Int, count: Int, now: Long = System.currentTimeMillis()): List<KyberPreKeyRecord> = (0 until count).map {
        val kem = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        KyberPreKeyRecord(firstId + it, now, kem, identity.privateKey.calculateSignature(kem.publicKey.serialize()))
    }

    fun signedJson(r: SignedPreKeyRecord) = JSONObject().put("keyId", r.id).put("publicKey", enc(r.keyPair.publicKey.serialize())).put("signature", enc(r.signature))
    fun kyberJson(r: KyberPreKeyRecord) = JSONObject().put("keyId", r.id).put("publicKey", enc(r.keyPair.publicKey.serialize())).put("signature", enc(r.signature))
    fun preKeyJson(r: PreKeyRecord) = JSONObject().put("keyId", r.id).put("publicKey", enc(r.keyPair.publicKey.serialize()))

    /** PUT /v2/keys?identity=aci|pni: one-time keys for others to start sessions with. */
    fun uploadKeysJson(preKeys: List<PreKeyRecord>, kyber: List<KyberPreKeyRecord>): JSONObject =
        JSONObject().put("preKeys", JSONArray(preKeys.map(::preKeyJson))).put("pqPreKeys", JSONArray(kyber.map(::kyberJson)))

    // ── linking ─────────────────────────────────────────────────────────────

    /**
     * The link address the primary phone scans as a QR code:
     * sgnl://linkdevice?uuid=<the provisioning socket's address>&pub_key=<our provisioning public key>.
     */
    fun linkUrl(address: String, provisioningPublicKey: ByteArray): String =
        "sgnl://linkdevice?uuid=" + java.net.URLEncoder.encode(address, "UTF-8") + "&pub_key=" + java.net.URLEncoder.encode(enc(provisioningPublicKey), "UTF-8")

    /** PUT /v1/devices/link (basic auth "<number>:<password>"): the new device presents itself with the code the phone gave it. */
    fun linkRequestJson(
        provisioningCode: String, registrationId: Int, pniRegistrationId: Int, encryptedName: String,
        aci: SignedKeys, pni: SignedKeys,
    ): JSONObject = JSONObject()
        .put("verificationCode", provisioningCode)
        .put("accountAttributes", JSONObject()
            .put("fetchesMessages", true)
            .put("registrationId", registrationId)
            .put("pniRegistrationId", pniRegistrationId)
            .put("name", encryptedName)
            // The server turns away a new device that lacks usernameChangeSyncMessage (409), and an ability that
            // EVERY device must have is lost to the whole account by one that doesn't say it: the last two are
            // what a message here may bring and is read (a quote from elsewhere, a group admin's delete).
            .put("capabilities", JSONObject().put("usernameChangeSyncMessage", true).put("spqr", true).put("replyPrivately", true).put("adminRemoveAndDelete", true)))
        .put("aciSignedPreKey", signedJson(aci.signed))
        .put("pniSignedPreKey", signedJson(pni.signed))
        .put("aciPqLastResortPreKey", kyberJson(aci.lastResort))
        .put("pniPqLastResortPreKey", kyberJson(pni.lastResort))

    data class Linked(val aci: String, val pni: String?, val deviceId: Int)
    fun linkedFrom(json: String): Linked = JSONObject(json).let { Linked(it.getString("uuid"), it.optString("pni").ifEmpty { null }, it.getInt("deviceId")) }

    /**
     * The device's name as the person's phone lists it ("eumessages"),
     * sealed so only the account's own devices can read it: a synthetic-IV
     * AES-CTR scheme keyed by an agreement with the account's identity key.
     */
    fun deviceName(name: String, identityPublic: ECPublicKey): String {
        val eph = ECKeyPair.generate()
        val master = eph.privateKey.calculateAgreement(identityPublic)
        val plain = name.toByteArray(Charsets.UTF_8)
        val syntheticIv = hmac(hmac(master, "auth".toByteArray()), plain).copyOf(16)
        val cipherKey = hmac(hmac(master, "cipher".toByteArray()), syntheticIv)
        val c = Cipher.getInstance("AES/CTR/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(cipherKey, "AES"), IvParameterSpec(ByteArray(16))) }
        val ct = c.doFinal(plain)
        return enc(ProtoWriter().bytes(1, eph.publicKey.serialize()).bytes(2, syntheticIv).bytes(3, ct).toBytes())
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    /** A profile's name field (GET /v1/profile/<aci> → "name"), opened with the person's profile key: "given\u0000family", zero-padded. */
    fun profileName(profileKey: ByteArray, sealedB64: String): String? = runCatching {
        val b = dec(sealedB64)
        if (b.size < 12 + 16) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(profileKey, "AES"), GCMParameterSpec(128, b, 0, 12)) }
        val plain = c.doFinal(b, 12, b.size - 12)
        val end = plain.indexOfLast { it != 0.toByte() } + 1
        val parts = String(plain, 0, end, Charsets.UTF_8).split('\u0000')
        parts.filter { it.isNotBlank() }.joinToString(" ").ifBlank { null }
    }.getOrNull()

    /** The other half, for tests and for writing our own profile later: seals [name] as a profile name field. */
    fun sealProfileName(profileKey: ByteArray, given: String, family: String = "", padTo: Int = 53): String {
        val raw = (if (family.isEmpty()) given else "$given\u0000$family").toByteArray(Charsets.UTF_8)
        val padded = raw.copyOf(maxOf(padTo, raw.size))
        val nonce = ByteArray(12).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(profileKey, "AES"), GCMParameterSpec(128, nonce)) }
        return enc(nonce + c.doFinal(padded))
    }

    // ── receiving ───────────────────────────────────────────────────────────

    /** An envelope opened: who sent it (their ACI and device), the group it went to, and its content. */
    data class Opened(val senderAci: String, val senderDevice: Int, val content: SignalProtos.Content, val groupId: ByteArray? = null)

    /**
     * Opens an envelope: sealed-sender (the usual case), or a plain
     * session message. Null for what carries no content (a server receipt).
     * Throws what libsignal throws for a message that cannot be opened.
     */
    fun open(store: SignalProtocolStore, ownAci: String, ownNumber: String?, ownDevice: Int, trust: CertificateValidator, env: SignalProtos.Envelope): Opened? {
        val body = env.content ?: return null
        return when (env.type) {
            SignalProtos.EnvelopeType.UNIDENTIFIED_SENDER -> {
                val r = SealedSessionCipher(store, UUID.fromString(ownAci), ownNumber, ownDevice).decrypt(trust, body, env.serverTimestamp)
                Opened(r.senderUuid, r.deviceId, SignalProtos.content(SignalProtos.unpad(r.paddedMessage)), r.groupId.orElse(null))
            }
            SignalProtos.EnvelopeType.PREKEY_BUNDLE, SignalProtos.EnvelopeType.CIPHERTEXT -> {
                val from = env.sourceServiceId ?: return null
                val cipher = SessionCipher(store, SignalProtocolAddress(ownAci, ownDevice), SignalProtocolAddress(from, env.sourceDevice))
                val plain = if (env.type == SignalProtos.EnvelopeType.PREKEY_BUNDLE) cipher.decrypt(PreKeySignalMessage(body)) else cipher.decrypt(SignalMessage(body))
                Opened(from, env.sourceDevice, SignalProtos.content(SignalProtos.unpad(plain)))
            }
            else -> null
        }
    }

    /**
     * A message that could not be opened: whose it was, the group it went to, and the library's own request to its sender
     * to send it again ([ask]; it holds the message's time and nothing of its words, and goes unsealed). Null = its sender
     * isn't known.
     */
    class Unopened(val from: String, val groupId: ByteArray?, val ask: ByteArray)

    /** It was nothing for a reader (a typing sign, a receipt): its sender marked it so. */
    fun nothingToRead(e: Exception): Boolean = e is ProtocolException && e.contentHint == UnidentifiedSenderMessageContent.CONTENT_HINT_IMPLICIT

    fun unopened(e: Exception, env: SignalProtos.Envelope): Unopened? {
        fun ask(body: ByteArray, type: Int, device: Int) = PlaintextContent(DecryptionErrorMessage.forOriginalMessage(body, type, env.timestamp, device)).serialize()
        if (e is ProtocolException) {
            val inner = e.unidentifiedSenderMessageContent.orElse(null) ?: return null
            return Unopened(e.sender, e.groupId.orElse(null), ask(inner.content, inner.type, e.senderDevice))
        }
        val from = env.sourceServiceId ?: return null
        return Unopened(from, null, ask(env.content ?: return null, if (env.type == SignalProtos.EnvelopeType.PREKEY_BUNDLE) CiphertextMessage.PREKEY_TYPE else CiphertextMessage.WHISPER_TYPE, env.sourceDevice))
    }

    // ── sending ─────────────────────────────────────────────────────────────

    /** GET /v2/keys/<serviceId>/(every device) → one bundle per device. */
    fun bundles(json: String): List<PreKeyBundle> {
        val o = JSONObject(json)
        val identity = IdentityKey(dec(o.getString("identityKey")))
        val devices = o.getJSONArray("devices")
        return (0 until devices.length()).map { i ->
            val d = devices.getJSONObject(i)
            val signed = d.getJSONObject("signedPreKey")
            val pre = d.optJSONObject("preKey")
            val pq = d.getJSONObject("pqPreKey")
            PreKeyBundle(
                d.getInt("registrationId"), d.getInt("deviceId"),
                pre?.getInt("keyId") ?: PreKeyBundle.NULL_PRE_KEY_ID, pre?.let { ECPublicKey(dec(it.getString("publicKey"))) },
                signed.getInt("keyId"), ECPublicKey(dec(signed.getString("publicKey"))), dec(signed.getString("signature")),
                identity,
                pq.getInt("keyId"), KEMPublicKey(dec(pq.getString("publicKey"))), dec(pq.getString("signature")),
            )
        }
    }

    /** Starts a session with each device from its bundle (the first message to someone, or to a new device of theirs). */
    fun startSessions(store: SignalProtocolStore, self: SignalProtocolAddress, to: String, bundles: List<PreKeyBundle>) {
        // (libsignal: SessionBuilder takes the REMOTE address first, SessionCipher the local one)
        for (b in bundles) SessionBuilder(store, SignalProtocolAddress(to, b.deviceId), self).process(b)
    }

    /**
     * PUT /v1/messages/<to>: [content] sealed for each of [devices] (over
     * sessions already held), as the server takes it.
     */
    fun messagesJson(store: SignalProtocolStore, self: SignalProtocolAddress, to: String, devices: List<Int>, content: ByteArray, timestamp: Long, plain: ByteArray? = null): JSONObject {
        val padded = SignalProtos.pad(content)
        val list = JSONArray()
        for (d in devices.distinct().sorted()) {
            val cipher = SessionCipher(store, self, SignalProtocolAddress(to, d))
            val m = if (plain == null) cipher.encrypt(padded) else null
            list.put(JSONObject()
                .put("type", if (m == null) SignalProtos.EnvelopeType.PLAINTEXT_CONTENT else if (m.type == CiphertextMessage.PREKEY_TYPE) SignalProtos.EnvelopeType.PREKEY_BUNDLE else SignalProtos.EnvelopeType.CIPHERTEXT)
                .put("destinationDeviceId", d)
                .put("destinationRegistrationId", cipher.remoteRegistrationId)
                .put("content", enc(m?.serialize() ?: plain!!)))
        }
        return JSONObject().put("messages", list).put("timestamp", timestamp).put("online", false).put("urgent", true)
    }

    /** The devices to send to: every device a session is held with (device 1, the phone, always). */
    fun devicesOf(store: SignalProtocolStore, to: String, exclude: Int? = null): List<Int> =
        (listOf(1) + store.getSubDeviceSessions(to)).distinct().filter { d ->
            d != exclude && runCatching { store.loadSession(SignalProtocolAddress(to, d))?.hasSenderChain() == true }.getOrDefault(false)
        }

    /** The server's answer to a send that named the wrong devices (409 missing/extra, 410 stale). */
    data class Mismatch(val missing: List<Int>, val extra: List<Int>, val stale: List<Int>)
    fun mismatch(json: String): Mismatch = JSONObject(json).let { o ->
        fun ints(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map(a::getInt) }.orEmpty()
        Mismatch(ints("missingDevices"), ints("extraDevices"), ints("staleDevices"))
    }

    /**
     * The production trust roots for sealed-sender certificates: both of
     * them, as in Signal-Android's own build file (checked 2026-12-16).
     */
    private val TRUST_ROOTS = listOf("BXu6QIKVz5MA8gstzfOgRQGqyLqOwNKHL6INkv3IHWMF", "BUkY0I+9+oPgDCn4+Ac6Iu813yvqkDr/ga8DzLxFxuk6")
    fun trust(): CertificateValidator = CertificateValidator(TRUST_ROOTS.map { ECPublicKey(dec(it)) })
}
