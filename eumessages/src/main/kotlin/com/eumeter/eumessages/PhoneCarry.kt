package com.eumeter.eumessages

import android.content.Context
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.eumeter.common.EuApps
import com.eumeter.common.SafeFile
import com.eumeter.common.SealedCarry
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuSeam
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.File
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Settings › Computer › "Carry with eusync" (docs/EUSAFE_PROTECT.md, P4): the phone's chats and answer-later list,
 * sealed here with eumessages' own key from eusafe, in eumessages' carry folder (eu-seam EuCarry, `files/carry/`),
 * which eusync alone reads over the family door and carries to the person's computer. OFF until switched on; while
 * off nothing is written, the door answers nothing, and the key is forgotten.
 *
 * THE KEY: eusafe hands it at an unlock while this phone says it wants one ([SealedCarry.WANTED] in hello), through
 * the family door, from eusafe alone (the package Android names). Kept under a keystore key of eumessages' own
 * (no fingerprint: the journal is written while the phone is locked), never in the carry folder, never to eusync.
 *
 * The journal is brought up to date ([ThreadCarry.Writer]) when the store changes (a little after, so a burst of
 * messages makes one write), when eusync asks for the folder's list, and when the key arrives.
 */
object PhoneCarry {
    private const val ALIAS = "eumessages-carry"
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "eumessages-carry").apply { isDaemon = true } }
    @Volatile private var watching = false

    fun on(ctx: Context): Boolean = EuCarry.enabled(ctx)

    fun setOn(ctx: Context, v: Boolean) {
        EuCarry.setEnabled(ctx, v)
        if (!v) saveKey(ctx, null) else { start(ctx); kick(ctx) }
    }

    /** A key held that this phone can open (one wrapped by a keystore no longer here, e.g. brought by a restore, is dropped: a key is then wanted again). */
    fun hasKey(ctx: Context): Boolean {
        val f = keyFile(ctx)
        if (!f.isFile) return false
        val raw = loadKey(ctx) ?: run { f.delete(); return false }
        raw.fill(0)
        return true
    }

    /** Said in hello: switched on and no key yet. */
    fun wanted(ctx: Context): Boolean = on(ctx) && !hasKey(ctx)

    /** Whether eusync on this phone carries the family's folders (its "carrier" offer): the switch shows only then. */
    fun carrierPresent(ctx: Context): Boolean = EuSeam.offers(ctx, EuApps.EUSYNC, "carrier")
    fun eusafePresent(ctx: Context): Boolean = EuSeam.installed(ctx, EuApps.EUSAFE)

    /**
     * eusafe handing the key ([SealedCarry.KEY_IN]): taken only from eusafe (the package Android names, behind the
     * signature-only door), only while switched on, only a key of the right size. eusafe hands it at each unlock
     * while this app says it wants or holds one: the same key changes nothing; another (eusafe recovered with other
     * words) takes the old one's place, and the journal is sealed again under it (ThreadCarry.Writer).
     */
    fun keyIn(ctx: Context, extras: Bundle?, caller: String?): Bundle? {
        if (caller != EuApps.EUSAFE.androidPackage || !on(ctx)) return null
        val raw = extras?.getByteArray("key") ?: return null
        SealedCarry.Key.of(raw)?.wipe() ?: return null
        val held = if (keyFile(ctx).isFile) loadKey(ctx) else null
        val same = held != null && java.security.MessageDigest.isEqual(held, raw)
        held?.fill(0)
        if (!same) saveKey(ctx, raw)
        raw.fill(0)
        if (!same) kick(ctx)
        return Bundle().apply { putBoolean("ok", true) }
    }

    /**
     * The phone's device id for its journal's file name: random, made once, kept with what was carried (never in
     * a backup: ThreadCarry.keptOutOfBackup), so a backup put back elsewhere starts as a device of its own.
     */
    fun device(ctx: Context): String {
        val f = File(stateDir(ctx), "device")
        runCatching { f.readText().trim() }.getOrNull()?.takeIf(SealedCarry::isDevice)?.let { return it }
        val id = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        SafeFile.writeText(f, id, ownerOnly = true)
        return id
    }

    private fun stateDir(ctx: Context) = File(ctx.filesDir, "carry-state").apply { mkdirs() }

    /** How many messages the journal holds (for Settings). */
    fun carried(ctx: Context): Int = runCatching {
        org.json.JSONObject(File(stateDir(ctx), "carry-state.json").readText()).optInt("carried")
    }.getOrDefault(0)

    /** The journal brought up to date, off the caller's thread; nothing at all while off or without a key. */
    fun kick(ctx: Context) {
        val app = ctx.applicationContext
        work.execute {
            runCatching {
                if (!on(app)) return@runCatching
                val key = SealedCarry.Key.of(loadKey(app) ?: return@runCatching) ?: return@runCatching
                try {
                    ThreadCarry.Writer(EuCarry.root(app), stateDir(app), device(app), key).bringUpToDate(Store.get(app).carrySource)
                } finally { key.wipe() }
            }
        }
    }

    /** While switched on: a change in the store brings the journal up to date a little later. Started by App. */
    @OptIn(FlowPreview::class)
    fun start(ctx: Context) {
        if (watching || !on(ctx)) return
        watching = true
        val app = ctx.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            Store.get(app).version.drop(1).debounce(20_000).collect { if (on(app)) kick(app) }
        }
        kick(app)
    }

    // ── the key, under a keystore key of eumessages' own ────────────────────

    private fun keyFile(ctx: Context) = File(ctx.filesDir, "carry-key.bin")

    private fun keystore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun loadKey(ctx: Context): ByteArray? = runCatching {
        val blob = keyFile(ctx).readBytes()
        val k = keystore().getKey(ALIAS, null) as SecretKey
        Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, blob, 0, 12)); doFinal(blob, 12, blob.size - 12) }
    }.getOrNull()

    private fun saveKey(ctx: Context, raw: ByteArray?) {
        if (raw == null) { keyFile(ctx).delete(); runCatching { keystore().deleteEntry(ALIAS) }; return }
        val ks = keystore()
        val k = (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k) }
        SafeFile.write(keyFile(ctx), c.iv + c.doFinal(raw), ownerOnly = true)
    }
}
