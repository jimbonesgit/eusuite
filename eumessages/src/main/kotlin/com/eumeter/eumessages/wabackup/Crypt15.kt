package com.eumeter.eumessages.wabackup

import com.eumeter.eumessages.signal.ProtoReader
import com.eumeter.eumessages.signal.bytes
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.InflaterOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * WHATSAPP'S END-TO-END ENCRYPTED BACKUP, OPENED WITH THE PERSON'S OWN KEY (MSG-3, 2026-11-23). Pure JVM: no
 * Android, no network. Written from the format as the open tool wa-crypt-tools publishes it (ElDavoo/wa-crypt-tools:
 * lib/db/dbfactory.py, lib/db/db15.py, lib/key/key15.py, lib/utils.py, proto/backup_prefix.proto, proto/C15_IV.proto),
 * read 2026-11-23; never checked against a real backup here.
 *
 * The file, `msgstore.db.crypt15`:
 *  - a varint: the length of the header that follows (wa-crypt-tools reads it as a varint; older tools read one byte
 *    and then skipped a "feature" byte 0x01, which is the same thing for headers of 128 to 255 bytes);
 *  - the header, a protobuf `BackupPrefix`: field 3 `e2ee_key_data` (a `C15IV`, whose field 1 is the 16-byte IV) is
 *    set for crypt15; field 2 (`wa_provided_key_data`) would be crypt14, which needs WhatsApp's own key file: refused;
 *  - the database, zlib-compressed, then encrypted with AES-256-GCM under the IV above, no associated data;
 *  - the 16-byte GCM tag;
 *  - 16 bytes of MD5 over everything before them (header included). A "multi-file" backup has no MD5: its last 16
 *    bytes are the tag. Told apart by whether the MD5 matches, as wa-crypt-tools does.
 *
 * The key: the 64 hex digits WhatsApp shows when end-to-end encrypted backup is set up with a key (not a password)
 * are 32 bytes, the root key. The AES key is HKDF-SHA256 of it with no salt (32 zero bytes), info "backup
 * encryption", one block: HMAC(HMAC(zeros, root), "backup encryption" || 0x01).
 *
 * STREAMED: a backup can be hundreds of megabytes, and the platform's GCM holds the whole message before it gives
 * anything back. So GCM is done here from its parts: the counter mode with AES (the platform's AES, block by block
 * in batches) and the tag's GHASH (below), checked at the end. Nothing is trusted before the tag matched: the caller
 * writes into a file it deletes when [decrypt] throws.
 */
object Crypt15 {

    class NotABackup(why: String) : Exception(why)
    class WrongKey : Exception("The key does not open this backup.")

    /** The 64 hex digits as typed or pasted (spaces, dashes and line breaks between groups allowed); null = not 64 hex digits. */
    fun parseKey(typed: String): ByteArray? {
        val hex = typed.filter { !it.isWhitespace() && it != '-' }
        if (hex.length != 64 || hex.any { Character.digit(it, 16) < 0 }) return null
        return ByteArray(32) { i -> ((Character.digit(hex[2 * i], 16) shl 4) or Character.digit(hex[2 * i + 1], 16)).toByte() }
    }

    /** The AES key for the backup's contents (see the class note). */
    fun backupKey(root: ByteArray): ByteArray {
        require(root.size == 32)
        val prk = hmac(ByteArray(32), root)
        return hmac(prk, "backup encryption".toByteArray() + byteArrayOf(1))
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    /**
     * Reads a crypt15 file from [input] and writes the database it holds (plain SQLite) to [out]. Throws [NotABackup]
     * for a file that is not one (or crypt14), [WrongKey] when the tag does not match (a wrong key, or a damaged file).
     */
    fun decrypt(input: InputStream, root: ByteArray, out: OutputStream) {
        // a wrong key shows first as words that do not inflate, before the tag is reached: the same answer
        try { open(input, root, out) } catch (e: java.util.zip.ZipException) { throw WrongKey() }
    }

    private fun open(input: InputStream, root: ByteArray, out: OutputStream) {
        val md5 = MessageDigest.getInstance("MD5")
        // the header's length, a varint
        var len = 0; var shift = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw NotABackup("The file ends before its header.")
            md5.update(b.toByte())
            len = len or ((b and 0x7f) shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 28) throw NotABackup("The header's length is not readable.")
        }
        if (len <= 0 || len > 1 shl 20) throw NotABackup("The header's length is not readable.")
        val header = ByteArray(len)
        var got = 0
        while (got < len) { val n = input.read(header, got, len - got); if (n < 0) throw NotABackup("The file ends inside its header."); got += n }
        md5.update(header)
        val prefix = runCatching { ProtoReader.read(header) }.getOrElse { throw NotABackup("The header is not WhatsApp's.") }
        val iv = prefix.bytes(3)?.let { runCatching { ProtoReader.read(it).bytes(1) }.getOrNull() }
        if (iv == null) {
            if (prefix.bytes(2) != null) throw NotABackup("This backup is not end-to-end encrypted with a key (crypt14): it can't be opened with a 64-digit key.")
            throw NotABackup("This is not a crypt15 backup.")
        }
        if (iv.size != 16) throw NotABackup("The backup's IV is not 16 bytes.")

        val gcm = Gcm(backupKey(root), iv)
        val inflate = InflaterOutputStream(out)
        // everything but the last 32 bytes is surely ciphertext; those 32 are decided at the end
        val buf = ByteArray(1 shl 16)
        var held = ByteArray(0)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            val all = held + buf.copyOf(n)
            val cut = (all.size - 32).coerceAtLeast(0) and 15.inv()      // whole blocks only, until the end
            if (cut > 0) {
                md5.update(all, 0, cut)
                inflate.write(gcm.step(all.copyOfRange(0, cut)))
            }
            held = all.copyOfRange(cut, all.size)
        }
        if (held.size < 32) throw NotABackup("The file is too short to be a backup.")
        val body = held.copyOfRange(0, held.size - 32)
        val tagOrLast = held.copyOfRange(held.size - 32, held.size - 16)
        val last = held.copyOfRange(held.size - 16, held.size)
        val withMd5 = (md5.clone() as MessageDigest).apply { update(body); update(tagOrLast) }.digest()
        val tag: ByteArray
        if (withMd5.contentEquals(last)) {
            inflate.write(gcm.step(body))
            tag = tagOrLast
        } else {
            // no checksum: a multi-file backup, its last 16 bytes are the tag
            inflate.write(gcm.step(body + tagOrLast))
            tag = last
        }
        if (!MessageDigest.isEqual(gcm.tag(), tag)) throw WrongKey()
        runCatching { inflate.finish() }.getOrElse { throw WrongKey() }
        inflate.flush()
    }

    /** "SQLite format 3\u0000": what the start of a plain database reads. */
    val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray()

    /**
     * AES-GCM decryption from its parts (NIST SP 800-38D), for a 16-byte IV and no associated data: J0 = GHASH(IV ‖
     * 0^64 ‖ [128]_64), the counter starts at inc32(J0) and only its last 32 bits count up, the tag is
     * E(J0) xor GHASH(C ‖ [0]_64 ‖ [len(C)]_64). [step] takes whole blocks except at the very end.
     */
    internal class Gcm(key: ByteArray, iv: ByteArray) {
        private val aes = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }
        private val gh = GHash(aes.doFinal(ByteArray(16)))
        private val j0: ByteArray
        private val counter: ByteArray
        private var cLen = 0L
        private val acc = GHash.Acc()

        init {
            val a = GHash.Acc()
            gh.absorb(a, iv)
            val lens = ByteArray(16).also { putLong(it, 8, iv.size * 8L) }
            gh.absorb(a, lens)
            j0 = a.bytes()
            counter = j0.copyOf().also { inc32(it) }
        }

        fun step(c: ByteArray): ByteArray {
            if (c.isEmpty()) return c
            // the tag reads the ciphertext as it came, padded at the very end with zeros
            var i = 0
            while (i + 16 <= c.size) { gh.absorb(acc, c, i); i += 16 }
            if (i < c.size) gh.absorb(acc, c.copyOfRange(i, c.size).copyOf(16), 0)
            cLen += c.size
            // the key stream: counter blocks encrypted in one go
            val blocks = (c.size + 15) / 16
            val ctrs = ByteArray(blocks * 16)
            for (b in 0 until blocks) { System.arraycopy(counter, 0, ctrs, b * 16, 16); inc32(counter) }
            val ks = aes.update(ctrs)
            return ByteArray(c.size) { (c[it].toInt() xor ks[it].toInt()).toByte() }
        }

        fun tag(): ByteArray {
            val lens = ByteArray(16).also { putLong(it, 8, cLen * 8) }
            gh.absorb(acc, lens)
            val s = acc.bytes()
            val e = aes.doFinal(j0)
            return ByteArray(16) { (s[it].toInt() xor e[it].toInt()).toByte() }
        }

        private fun inc32(b: ByteArray) {
            for (i in 15 downTo 12) { b[i] = (b[i] + 1).toByte(); if (b[i].toInt() != 0) return }
        }
        private fun putLong(b: ByteArray, at: Int, v: Long) { for (i in 0 until 8) b[at + i] = (v ushr (56 - 8 * i)).toByte() }
    }

    /**
     * GHASH in GF(2^128), four bits at a time (Shoup's tables, as mbed TLS's gcm.c lays them out): the multiplication
     * by H that the tag needs per 16 bytes, fast enough for a backup of hundreds of megabytes.
     */
    internal class GHash(h: ByteArray) {
        class Acc { var hi = 0L; var lo = 0L
            fun bytes() = ByteArray(16) { i -> (if (i < 8) hi ushr (56 - 8 * i) else lo ushr (56 - 8 * (i - 8))).toByte() }
        }
        private val hh = LongArray(16); private val hl = LongArray(16)

        init {
            var vh = be(h, 0); var vl = be(h, 8)
            hl[8] = vl; hh[8] = vh
            var i = 4
            while (i > 0) {
                val t = (vl and 1L) * 0xe1000000L
                vl = (vh shl 63) or (vl ushr 1)
                vh = (vh ushr 1) xor (t shl 32)
                hl[i] = vl; hh[i] = vh
                i = i shr 1
            }
            i = 2
            while (i <= 8) {
                val ah = hh[i]; val al = hl[i]
                for (j in 1 until i) { hh[i + j] = ah xor hh[j]; hl[i + j] = al xor hl[j] }
                i *= 2
            }
        }

        /** acc = (acc xor block) · H, the block being the 16 bytes of [src] from [off]. */
        fun absorb(a: Acc, src: ByteArray, off: Int = 0) {
            val xh = a.hi xor be(src, off); val xl = a.lo xor be(src, off + 8)
            fun byte(i: Int): Int = ((if (i < 8) xh ushr (56 - 8 * i) else xl ushr (56 - 8 * (i - 8))) and 0xff).toInt()
            var lo = byte(15) and 0xf
            var zh = hh[lo]; var zl = hl[lo]
            for (i in 15 downTo 0) {
                val x = byte(i)
                lo = x and 0xf
                val hi = (x shr 4) and 0xf
                if (i != 15) {
                    val rem = (zl and 0xf).toInt()
                    zl = (zh shl 60) or (zl ushr 4)
                    zh = (zh ushr 4) xor (LAST4[rem] shl 48)
                    zh = zh xor hh[lo]; zl = zl xor hl[lo]
                }
                val rem = (zl and 0xf).toInt()
                zl = (zh shl 60) or (zl ushr 4)
                zh = (zh ushr 4) xor (LAST4[rem] shl 48)
                zh = zh xor hh[hi]; zl = zl xor hl[hi]
            }
            a.hi = zh; a.lo = zl
        }

        private fun be(b: ByteArray, at: Int): Long {
            var v = 0L
            for (i in 0 until 8) v = (v shl 8) or (b[at + i].toLong() and 0xff)
            return v
        }

        companion object {
            private val LAST4 = longArrayOf(0x0000, 0x1c20, 0x3840, 0x2460, 0x7080, 0x6ca0, 0x48c0, 0x54e0, 0xe100, 0xfd20, 0xd940, 0xc560, 0x9180, 0x8da0, 0xa9c0, 0xb5e0)
        }
    }
}
