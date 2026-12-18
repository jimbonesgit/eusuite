package com.eumeter.common

import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A FAMILY APP'S CARRY FILES, SEALED (docs/EUSUITE.md rule 6; docs/EUSAFE_PROTECT.md, P4). An app whose data is
 * sensitive (eumessages first) seals every line of its carry journal ([CarryJournal]) before eusync ever sees it,
 * with a key eusafe handed it: eusync, the place it carries to, and anyone holding those files see sealed lines
 * only. One format, one place (EUSAFE.md §4, "apps never write their own crypto").
 *
 * THE KEY. eusafe derives one key per app from the 24 words (eusafe-core `ProtectKeys.carryKey`), so every device
 * of the person's gets the same key for an app without the words being typed again: eusafe hands it to the app
 * when it is unlocked on that device ([KEY_IN]), to the app alone. The app keeps it on the device (the phone: under
 * a keystore key; the computer: a file only the person reads), as Protect's backup keys are kept (Jim,
 * 2026-11-19: backups run without unlocking the vault). The key opens that app's carry and nothing else: never the
 * vault, never a backup, never another app's carry. From the 32 bytes handed over:
 *
 *   seal  = HMAC-SHA256(key, "eu-carry seal" ‖ 0x01)     AES-256-GCM
 *   keyId = hex(HMAC-SHA256(key, "eu-carry id" ‖ 0x01))[0, 16)   (public: tells "other words" from "damaged")
 *
 * ONE SEALED LINE:
 *
 *   EUC1 <keyId> <base64( nonce[12] ‖ AES-256-GCM(plain) ‖ tag[16] )>
 *   associated data = "EUC1 <keyId> <scope>",  scope = "<app>/<kind>/<device>"
 *
 * The plain text is one [CarryJournal] line (its uid, time and device inside the seal). The scope binds a line to
 * the file it was written in: moved into another device's file, another kind or another app's folder it fails its
 * check, and a reader also refuses a line whose `by` is not the file's device.
 *
 * THE FILES ([append], [pieces]): `<kind>/<device><EXT>`, then `<device>.2<EXT>`, `.3`, … — a file is closed once
 * the next line would take it past [PIECE] bytes (the phone's family door hands at most 512 KB), and only the last
 * one grows, so what eusync carried once it never carries again.
 */
object SealedCarry {
    const val VERSION = "EUC1"
    const val EXT = ".eucl"
    const val PIECE = 256 * 1024
    /** What the phone's family door hands at most (eu-seam EuCarry.MAX_BYTES): a reader refuses any file longer. */
    const val DOOR = 512 * 1024
    private const val NONCE = 12

    /** The apps eusafe hands a carry key to. A key is only ever handed to the app it is named for. */
    val KEYED_APPS: Set<String> = setOf(EuApps.EUMESSAGES.name)

    /** Offered in an app's hello while its carry is switched on and it holds no key yet: eusafe hands one at its next unlock. */
    const val WANTED = "carryKeyWanted"
    /**
     * Offered in an app's hello while its carry is switched on and it holds a key: eusafe hands the key again at each
     * unlock, so a key follows the words (eusafe recovered with other words, after old ones were seen by someone): the
     * app takes the new one in place of the old, from eusafe alone (fresh review 2026-12-19).
     */
    const val HAS = "carryKeyHas"
    /** eusafe → the app: `key` (32 bytes; base64 on the computer's socket). The app takes it from eusafe alone. */
    const val KEY_IN = "carryKeyIn"
    /** The app → eusafe on the computer: "hand it again if you are open now" (eusafe then answers by [KEY_IN], to the app's own socket). */
    const val ASK = "carryKeyAsk"

    class Key private constructor(val id: String, private val seal: ByteArray) {
        internal fun spec() = SecretKeySpec(seal, "AES")
        fun wipe() = seal.fill(0)
        override fun toString() = "SealedCarry.Key($id)"

        companion object {
            /** From the 32 bytes eusafe handed over; null for anything else. */
            fun of(raw: ByteArray?): Key? {
                if (raw == null || raw.size != 32) return null
                val id = hmac(raw, "eu-carry id\u0001").copyOf(8).joinToString("") { "%02x".format(it) }
                return Key(id, hmac(raw, "eu-carry seal\u0001"))
            }

            private fun hmac(k: ByteArray, s: String): ByteArray =
                Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(s.toByteArray(Charsets.UTF_8)) }
        }
    }

    fun scope(app: String, kind: String, device: String) = "$app/$kind/$device"

    fun seal(key: Key, scope: String, plain: String, random: SecureRandom): String {
        val nonce = ByteArray(NONCE).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key.spec(), GCMParameterSpec(128, nonce))
        c.updateAAD(aad(key.id, scope))
        return "$VERSION ${key.id} " + Base64.getEncoder().encodeToString(nonce + c.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    sealed interface Opened {
        class Ok(val plain: String) : Opened
        /** Sealed with another key (the carry of a vault recovered with other words). */
        data class OtherKey(val keyId: String) : Opened
        /** Not a sealed carry line, or one from a newer format. */
        data object Foreign : Opened
        /** The right key, but it fails its check: damaged, cut off, edited, or moved from another file. */
        data object Damaged : Opened
    }

    fun open(key: Key, scope: String, line: String): Opened {
        val parts = line.trim().split(' ')
        if (parts.size != 3 || parts[0] != VERSION || !parts[1].matches(Regex("[0-9a-f]{16}"))) return Opened.Foreign
        if (!MessageDigest.isEqual(parts[1].toByteArray(), key.id.toByteArray())) return Opened.OtherKey(parts[1])
        val raw = try { Base64.getDecoder().decode(parts[2]) } catch (_: IllegalArgumentException) { return Opened.Damaged }
        if (raw.size < NONCE + 16) return Opened.Damaged
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key.spec(), GCMParameterSpec(128, raw, 0, NONCE))
            c.updateAAD(aad(key.id, scope))
            Opened.Ok(String(c.doFinal(raw, NONCE, raw.size - NONCE), Charsets.UTF_8))
        } catch (_: AEADBadTagException) { Opened.Damaged }
    }

    private fun aad(keyId: String, scope: String) = "$VERSION $keyId $scope".toByteArray(Charsets.UTF_8)

    // ── the files ───────────────────────────────────────────────────────────

    private val NAME = Regex("([A-Za-z0-9_-]{1,64})(?:\\.([0-9]{1,6}))?" + Regex.escape(EXT))

    /** The device and the place in its run of files (1 for the first) that a file name stands for; null for any other name. */
    fun pieceOf(name: String): Pair<String, Int>? {
        val m = NAME.matchEntire(name) ?: return null
        val n = m.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 1
        if (m.groupValues[2].isNotEmpty() && n < 2) return null
        return m.groupValues[1] to n
    }

    fun pieceName(device: String, n: Int) = if (n <= 1) "$device$EXT" else "$device.$n$EXT"

    /** A device id fit for a file name: letters, digits, '-' and '_' only. */
    fun isDevice(s: String) = s.matches(Regex("[A-Za-z0-9_-]{1,64}"))

    /** Every device's files in [dir], in order. */
    fun pieces(dir: File): Map<String, List<File>> = dir.listFiles().orEmpty()
        .filter { it.isFile && !it.name.startsWith(".") }
        .mapNotNull { f -> pieceOf(f.name)?.let { (d, n) -> Triple(d, n, f) } }
        .groupBy({ it.first }, { it.second to it.third })
        .mapValues { (_, fs) -> fs.sortedBy { it.first }.map { it.second } }

    /** Appends sealed [lines] to [device]'s run of files in [dir], opening a new file when the last would pass [max]. */
    fun append(dir: File, device: String, lines: List<String>, max: Int = PIECE) {
        require(isDevice(device))
        if (lines.isEmpty()) return
        dir.mkdirs()
        // the device's own run, from its first file on without a gap: a file put further on by someone else (one
        // numbered near the name's limit, past which the next name would be one no reader takes) is never continued
        var n = 0
        for (f in pieces(dir)[device].orEmpty()) if (pieceOf(f.name)!!.second == n + 1) n++ else break
        if (n == 0) n = 1
        var size = File(dir, pieceName(device, n)).let { if (it.isFile) it.length() else 0L }
        val batch = ArrayList<String>()
        fun flush() { if (batch.isNotEmpty()) { SafeFile.appendLines(File(dir, pieceName(device, n)), batch.toList()); batch.clear() } }
        for (l in lines) {
            val bytes = l.toByteArray(Charsets.UTF_8).size + 1
            if (size > 0 && size + bytes > max) { flush(); n++; size = 0 }
            batch += l; size += bytes
        }
        flush()
    }
}
