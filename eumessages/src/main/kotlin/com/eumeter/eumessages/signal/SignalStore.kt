package com.eumeter.eumessages.signal

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * WHAT A LINKED SIGNAL DEVICE KEEPS, in its own private database
 * (signal.db, never backed up by Android: allowBackup is off).
 *
 * The ACCOUNT — identity private keys, the device password, the profile
 * key — is sealed with a key held in the Android Keystore (it never leaves
 * the phone's secure hardware where there is one) and never logged. The
 * protocol's working state (sessions, one-time keys) is libsignal's own
 * serialised records, kept as they are.
 */
class SignalStore private constructor(context: Context) : SQLiteOpenHelper(context, "signal.db", null, 2), SignalProtocolStore {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v BLOB NOT NULL)")
        db.execSQL("CREATE TABLE identity(addr TEXT PRIMARY KEY, key BLOB NOT NULL)")
        db.execSQL("CREATE TABLE session(addr TEXT PRIMARY KEY, name TEXT NOT NULL, device INTEGER NOT NULL, rec BLOB NOT NULL)")
        db.execSQL("CREATE TABLE prekey(id INTEGER PRIMARY KEY, rec BLOB NOT NULL)")
        db.execSQL("CREATE TABLE signed(id INTEGER PRIMARY KEY, rec BLOB NOT NULL)")
        db.execSQL("CREATE TABLE kyber(id INTEGER PRIMARY KEY, rec BLOB NOT NULL, last_resort INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE kyber_used(id INTEGER NOT NULL, signed INTEGER NOT NULL, base BLOB NOT NULL, PRIMARY KEY(id, signed, base))")
        db.execSQL("CREATE TABLE senderkey(addr TEXT NOT NULL, dist TEXT NOT NULL, rec BLOB NOT NULL, PRIMARY KEY(addr, dist))")
        // people: profile key and name learnt from their messages, so threads carry names
        db.execSQL("CREATE TABLE person(aci TEXT PRIMARY KEY, profile_key BLOB, name TEXT NOT NULL DEFAULT '')")
        authors(db)
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) { if (oldVersion < 2) authors(db) }
    /** Who wrote which group message (by its sent time): a reaction, an answer and a read receipt name the writer, not the name shown. */
    private fun authors(db: SQLiteDatabase) = db.execSQL("CREATE TABLE IF NOT EXISTS author(grp TEXT NOT NULL, ts INTEGER NOT NULL, aci TEXT NOT NULL, PRIMARY KEY(grp, ts, aci))")

    fun wrote(group: String, ts: Long, aci: String) { writableDatabase.execSQL("INSERT OR IGNORE INTO author(grp, ts, aci) VALUES(?, ?, ?)", arrayOf(group, ts, aci)) }
    fun writer(group: String, ts: Long): String? = readableDatabase.rawQuery("SELECT aci FROM author WHERE grp=? AND ts=?", arrayOf(group, ts.toString())).use { if (it.moveToFirst() && it.count == 1) it.getString(0) else null }
    /** The group [aci] wrote to at [ts]; null = not to a group. */
    fun groupOf(aci: String, ts: Long): String? = readableDatabase.rawQuery("SELECT grp FROM author WHERE aci=? AND ts=?", arrayOf(aci, ts.toString())).use { if (it.moveToFirst()) it.getString(0) else null }

    // ── the account, sealed ─────────────────────────────────────────────────

    data class Account(
        val aci: String, val pni: String?, val number: String?, val deviceId: Int, val password: String,
        val aciIdentity: IdentityKeyPair, val pniIdentity: IdentityKeyPair?, val registrationId: Int, val pniRegistrationId: Int,
        val profileKey: ByteArray?, val readReceipts: Boolean,
    ) {
        /** The login the server knows this device by. */
        val username: String get() = if (deviceId == 1) aci else "$aci.$deviceId"
    }

    @Volatile private var cached: Account? = null

    fun account(): Account? = cached ?: runCatching {
        val sealed = get("account") ?: return null
        val o = JSONObject(String(Sealer.open(sealed), Charsets.UTF_8))
        Account(
            o.getString("aci"), o.optString("pni").ifEmpty { null }, o.optString("number").ifEmpty { null }, o.getInt("deviceId"), o.getString("password"),
            IdentityKeyPair(SignalCore.dec(o.getString("aciIdentity"))), o.optString("pniIdentity").ifEmpty { null }?.let { IdentityKeyPair(SignalCore.dec(it)) },
            o.getInt("registrationId"), o.optInt("pniRegistrationId"), o.optString("profileKey").ifEmpty { null }?.let(SignalCore::dec), o.optBoolean("readReceipts"),
        )
    }.getOrNull().also { cached = it }

    fun saveAccount(a: Account) {
        val o = JSONObject().put("aci", a.aci).put("pni", a.pni ?: "").put("number", a.number ?: "").put("deviceId", a.deviceId).put("password", a.password)
            .put("aciIdentity", SignalCore.enc(a.aciIdentity.serialize())).put("pniIdentity", a.pniIdentity?.let { SignalCore.enc(it.serialize()) } ?: "")
            .put("registrationId", a.registrationId).put("pniRegistrationId", a.pniRegistrationId)
            .put("profileKey", a.profileKey?.let(SignalCore::enc) ?: "").put("readReceipts", a.readReceipts)
        put("account", Sealer.seal(o.toString().toByteArray(Charsets.UTF_8)))
        cached = a
    }

    /** Unlinking: everything this device held goes (the account itself lives on in the person's phone). */
    fun wipe() {
        val db = writableDatabase
        for (t in listOf("kv", "identity", "session", "prekey", "signed", "kyber", "kyber_used", "senderkey", "person", "author")) db.delete(t, null, null)
        cached = null
    }

    fun get(k: String): ByteArray? = readableDatabase.rawQuery("SELECT v FROM kv WHERE k=?", arrayOf(k)).use { if (it.moveToFirst()) it.getBlob(0) else null }
    fun put(k: String, v: ByteArray) { writableDatabase.insertWithOnConflict("kv", null, ContentValues().apply { put("k", k); put("v", v) }, SQLiteDatabase.CONFLICT_REPLACE) }
    /** The names of the groups held under [prefix] (SignalLink.group). */
    fun groupTitles(prefix: String): List<String> = readableDatabase.rawQuery("SELECT v FROM kv WHERE k LIKE ?", arrayOf("$prefix%")).use { c ->
        buildList { while (c.moveToNext()) runCatching { JSONObject(String(c.getBlob(0), Charsets.UTF_8)).getString("title") }.getOrNull()?.let { add(it) } }
    }
    fun counter(k: String, start: Int): Int = get(k)?.let { String(it).toIntOrNull() } ?: start
    fun setCounter(k: String, v: Int) = put(k, v.toString().toByteArray())

    // ── people ──────────────────────────────────────────────────────────────
    fun person(aci: String): Pair<ByteArray?, String> = readableDatabase.rawQuery("SELECT profile_key, name FROM person WHERE aci=?", arrayOf(aci)).use {
        if (it.moveToFirst()) (if (it.isNull(0)) null else it.getBlob(0)) to it.getString(1) else null to ""
    }
    fun setProfileKey(aci: String, key: ByteArray) {
        writableDatabase.execSQL("INSERT INTO person(aci, profile_key) VALUES(?, ?) ON CONFLICT(aci) DO UPDATE SET profile_key=excluded.profile_key", arrayOf(aci, key))
    }
    fun setName(aci: String, name: String) {
        writableDatabase.execSQL("INSERT INTO person(aci, name) VALUES(?, ?) ON CONFLICT(aci) DO UPDATE SET name=excluded.name", arrayOf(aci, name))
    }

    // ── IdentityKeyStore ────────────────────────────────────────────────────
    override fun getIdentityKeyPair(): IdentityKeyPair = account()!!.aciIdentity
    override fun getLocalRegistrationId(): Int = account()!!.registrationId
    override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
        val before = getIdentity(address)
        writableDatabase.insertWithOnConflict("identity", null, ContentValues().apply { put("addr", address.name); put("key", identityKey.serialize()) }, SQLiteDatabase.CONFLICT_REPLACE)
        return if (before != null && before != identityKey) IdentityKeyStore.IdentityChange.REPLACED_EXISTING else IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
    }
    /** Trust on first use, and on change (as Signal's own linked devices do; the phone is where safety numbers are verified). */
    override fun isTrustedIdentity(address: SignalProtocolAddress, identityKey: IdentityKey, direction: IdentityKeyStore.Direction): Boolean = true
    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? =
        readableDatabase.rawQuery("SELECT key FROM identity WHERE addr=?", arrayOf(address.name)).use { if (it.moveToFirst()) IdentityKey(it.getBlob(0)) else null }

    // ── PreKeyStore ─────────────────────────────────────────────────────────
    override fun loadPreKey(preKeyId: Int): PreKeyRecord = blob("prekey", preKeyId)?.let(::PreKeyRecord) ?: throw InvalidKeyIdException("no prekey $preKeyId")
    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) = putBlob("prekey", preKeyId, record.serialize())
    override fun containsPreKey(preKeyId: Int): Boolean = blob("prekey", preKeyId) != null
    override fun removePreKey(preKeyId: Int) { writableDatabase.delete("prekey", "id=?", arrayOf(preKeyId.toString())) }

    // ── SignedPreKeyStore ───────────────────────────────────────────────────
    override fun loadSignedPreKey(signedPreKeyId: Int): SignedPreKeyRecord = blob("signed", signedPreKeyId)?.let(::SignedPreKeyRecord) ?: throw InvalidKeyIdException("no signed prekey $signedPreKeyId")
    override fun loadSignedPreKeys(): List<SignedPreKeyRecord> = all("signed").map(::SignedPreKeyRecord)
    override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) = putBlob("signed", signedPreKeyId, record.serialize())
    override fun containsSignedPreKey(signedPreKeyId: Int): Boolean = blob("signed", signedPreKeyId) != null
    override fun removeSignedPreKey(signedPreKeyId: Int) { writableDatabase.delete("signed", "id=?", arrayOf(signedPreKeyId.toString())) }

    // ── KyberPreKeyStore ────────────────────────────────────────────────────
    override fun loadKyberPreKey(kyberPreKeyId: Int): KyberPreKeyRecord = blob("kyber", kyberPreKeyId)?.let(::KyberPreKeyRecord) ?: throw InvalidKeyIdException("no kyber prekey $kyberPreKeyId")
    override fun loadKyberPreKeys(): List<KyberPreKeyRecord> = all("kyber").map(::KyberPreKeyRecord)
    override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) = putBlob("kyber", kyberPreKeyId, record.serialize())
    fun storeLastResortKyber(record: KyberPreKeyRecord) {
        writableDatabase.insertWithOnConflict("kyber", null, ContentValues().apply { put("id", record.id); put("rec", record.serialize()); put("last_resort", 1) }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    override fun containsKyberPreKey(kyberPreKeyId: Int): Boolean = blob("kyber", kyberPreKeyId) != null
    /** A one-time Kyber key goes once used; the last-resort one stays, but never takes the same base key twice. */
    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
        val lastResort = readableDatabase.rawQuery("SELECT last_resort FROM kyber WHERE id=?", arrayOf(kyberPreKeyId.toString())).use { it.moveToFirst() && it.getInt(0) == 1 }
        if (!lastResort) { writableDatabase.delete("kyber", "id=?", arrayOf(kyberPreKeyId.toString())); return }
        val row = writableDatabase.insertWithOnConflict("kyber_used", null, ContentValues().apply { put("id", kyberPreKeyId); put("signed", signedPreKeyId); put("base", baseKey.serialize()) }, SQLiteDatabase.CONFLICT_IGNORE)
        if (row == -1L) throw ReusedBaseKeyException("base key reused")
    }

    // ── SessionStore ────────────────────────────────────────────────────────
    override fun loadSession(address: SignalProtocolAddress): SessionRecord? =
        readableDatabase.rawQuery("SELECT rec FROM session WHERE addr=?", arrayOf(address.toString())).use { if (it.moveToFirst()) SessionRecord(it.getBlob(0)) else null }
    override fun loadExistingSessions(addresses: List<SignalProtocolAddress>): List<SessionRecord> =
        addresses.map { loadSession(it) ?: throw NoSessionException("no session for $it") }
    override fun getSubDeviceSessions(name: String): List<Int> =
        readableDatabase.rawQuery("SELECT device FROM session WHERE name=? AND device!=1", arrayOf(name)).use { c -> buildList { while (c.moveToNext()) add(c.getInt(0)) } }
    override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) {
        writableDatabase.insertWithOnConflict("session", null, ContentValues().apply {
            put("addr", address.toString()); put("name", address.name); put("device", address.deviceId); put("rec", record.serialize())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    override fun containsSession(address: SignalProtocolAddress): Boolean = loadSession(address)?.hasSenderChain() == true
    override fun deleteSession(address: SignalProtocolAddress) { writableDatabase.delete("session", "addr=?", arrayOf(address.toString())) }
    override fun deleteAllSessions(name: String) { writableDatabase.delete("session", "name=?", arrayOf(name)) }

    // ── SenderKeyStore (group messages) ─────────────────────────────────────
    override fun storeSenderKey(sender: SignalProtocolAddress, distributionId: UUID, record: SenderKeyRecord) {
        writableDatabase.insertWithOnConflict("senderkey", null, ContentValues().apply { put("addr", sender.toString()); put("dist", distributionId.toString()); put("rec", record.serialize()) }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    override fun loadSenderKey(sender: SignalProtocolAddress, distributionId: UUID): SenderKeyRecord? =
        readableDatabase.rawQuery("SELECT rec FROM senderkey WHERE addr=? AND dist=?", arrayOf(sender.toString(), distributionId.toString())).use { if (it.moveToFirst()) SenderKeyRecord(it.getBlob(0)) else null }

    private fun blob(table: String, id: Int): ByteArray? = readableDatabase.rawQuery("SELECT rec FROM $table WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getBlob(0) else null }
    private fun all(table: String): List<ByteArray> = readableDatabase.rawQuery("SELECT rec FROM $table", null).use { c -> buildList { while (c.moveToNext()) add(c.getBlob(0)) } }
    private fun putBlob(table: String, id: Int, rec: ByteArray) {
        writableDatabase.insertWithOnConflict(table, null, ContentValues().apply { put("id", id); put("rec", rec) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    companion object {
        @Volatile private var instance: SignalStore? = null
        fun get(context: Context): SignalStore = instance ?: synchronized(this) { instance ?: SignalStore(context.applicationContext).also { instance = it } }
    }
}

/** Seals small secrets with an AES key that lives in the Android Keystore (never exported, never logged). */
internal object Sealer {
    private const val ALIAS = "eumessages-signal-account"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return byteArrayOf(c.iv.size.toByte()) + c.iv + c.doFinal(plain)
    }

    fun open(sealed: ByteArray): ByteArray {
        val n = sealed[0].toInt()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 1, n)) }
        return c.doFinal(sealed, 1 + n, sealed.size - 1 - n)
    }
}
