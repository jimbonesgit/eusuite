package com.eumeter.keys.core.seal

import com.eumeter.keys.core.Hkdf
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.core.VaultKeys
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * SEALING THE RECORD — BUILT, NOT DEPLOYED (docs/RECORD_SEAL.md).
 *
 * Nothing in eumeter, eusync or any app calls this yet; the one way in is
 * [RecordSealDev], a developer switch that is off, has no screen, and that no
 * app reads. It exists so the format and its fault tests can be trusted long
 * before a single record depends on it.
 */

/**
 * The keys of a sealed record, derived from the phrase like every eusafe key
 * (HKDF-SHA256, salt "eulock/v1"; Keys.kt), so the 24 words alone rebuild them:
 *
 *   record  = HKDF(phrase, "eulock/v1", "record-key", 32)         the main record ("room zero")
 *   room    = HKDF(phrase, "eulock/v1", "room-key/<roomUid>", 32)  a PERSONAL room's own key
 *
 * Shared rooms need a random key wrapped to every member (public-key
 * envelopes, EUSAFE.md §5) — not built; [forSharedRoom] is where it plugs in.
 */
class RecordKey private constructor(val keyId: String, val scope: String, private val key: ByteArray) {
    internal fun raw(): ByteArray = key
    fun wipe() = key.fill(0)
    override fun toString() = "RecordKey($keyId, $scope)"

    companion object {
        private val SALT = "eulock/v1".toByteArray()
        fun record(entropy: ByteArray) = make(entropy, "record", "record-key")
        fun room(entropy: ByteArray, roomUid: String): RecordKey {
            require(roomUid.isNotBlank() && roomUid.none { it.isWhitespace() })
            return make(entropy, "room:$roomUid", "room-key/$roomUid")
        }
        fun record(p: Phrase) = p.entropy().let { e -> try { record(e) } finally { e.fill(0) } }
        fun room(p: Phrase, roomUid: String) = p.entropy().let { e -> try { room(e, roomUid) } finally { e.fill(0) } }

        /** A shared room's key arrives in a member envelope (not built: needs the public-key parts, EUSAFE.md §5–6). */
        fun forSharedRoom(@Suppress("UNUSED_PARAMETER") envelope: ByteArray): RecordKey = throw UnsupportedOperationException("shared-room envelopes are not built")

        private fun make(entropy: ByteArray, scope: String, info: String): RecordKey {
            require(entropy.size == Phrase.ENTROPY_BYTES)
            return RecordKey(VaultKeys.keyIdOf(entropy), scope, Hkdf.derive(entropy, SALT, info.toByteArray(), 32))
        }
    }
}

/**
 * A SEALED FILE (`<name>.enc`), streamed in authenticated segments so it is
 * never held whole (data.json is ~12 MB):
 *
 *   header (32 bytes, plain):  "EUS1" | version 1 | log2(segment) | 0 0 | keyId[8] | salt[16]
 *   segments:                  AES-256-GCM(segment bytes) ‖ tag[16], each [SEGMENT] bytes but the last
 *
 *   file key = HKDF(record or room key, salt = the header's salt, info = "eus1 file" ‖ 0 ‖ the file's name)   — fresh per file
 *
 * THE NAME IS BOUND (2026-12-25, docs/EUSAFE.md §14.48, before anything depends on this format): the name is the
 * file's plain name as its folder knows it ("data.json", "rooms/<uid>/data.json"). Without it whoever carries
 * the folder could put one sealed file under another's name and it opened: yesterday's notes as today's data.
 *   nonce    = 0[7] ‖ segment number (32-bit, big-endian) ‖ 1 if last else 0
 *   AAD      = the whole header
 *
 * The STREAM construction: segment order is in the nonce, and the last
 * segment is marked, so a reordered, dropped, repeated or cut-off file fails
 * its check rather than reading as a shorter one. A fresh key per file means
 * nonces never repeat across files. An empty file is one empty last segment.
 */
object SealedFile {
    private val MAGIC = "EUS1".toByteArray(Charsets.US_ASCII)
    const val HEADER = 32
    const val SEGMENT = 64 * 1024
    private const val TAG = 16
    const val EXT = ".enc"

    fun sealedName(name: String) = name + EXT
    fun plainName(sealed: String): String? = sealed.takeIf { it.endsWith(EXT) }?.removeSuffix(EXT)

    /** True when [head] starts like a sealed file (for the format guard: never read one as plain text). */
    fun looksSealed(head: ByteArray): Boolean = head.size >= 4 && MessageDigest.isEqual(head.copyOf(4), MAGIC)

    /** The key id a sealed file names (hex), without opening it. */
    fun keyIdOf(head: ByteArray): String? = if (head.size >= HEADER && looksSealed(head)) head.copyOfRange(8, 16).joinToString("") { "%02x".format(it) } else null

    fun output(out: OutputStream, key: RecordKey, name: String, random: SecureRandom = SecureRandom()): OutputStream {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val header = MAGIC + byteArrayOf(1, 16, 0, 0) + hexBytes(key.keyId) + salt
        out.write(header)
        return Writer(out, fileKey(key, salt, name), header)
    }

    fun input(input: InputStream, key: RecordKey, name: String): InputStream {
        val header = ByteArray(HEADER)
        readFully(input, header, 0, HEADER).let { if (it < HEADER) throw IOException("not a sealed file (too short)") }
        if (!looksSealed(header)) throw IOException("not a sealed file")
        if (header[4].toInt() != 1) throw IOException("sealed by a newer eusafe (format ${header[4]})")
        if (header[5].toInt() != 16) throw IOException("an unknown segment size")
        if (keyIdOf(header) != key.keyId) throw IOException("sealed with another recovery phrase (${keyIdOf(header)})")
        return Reader(input, fileKey(key, header.copyOfRange(16, 32), name), header)
    }

    fun seal(plain: ByteArray, key: RecordKey, name: String, random: SecureRandom = SecureRandom()): ByteArray =
        ByteArrayOutputStream(plain.size + plain.size / SEGMENT * TAG + 64).also { b -> output(b, key, name, random).use { it.write(plain) } }.toByteArray()

    fun open(sealed: ByteArray, key: RecordKey, name: String): ByteArray = input(sealed.inputStream(), key, name).use { it.readBytes() }

    private fun fileKey(key: RecordKey, salt: ByteArray, name: String): SecretKeySpec {
        require(name.isNotEmpty()) { "a sealed file is sealed under its name" }
        return SecretKeySpec(Hkdf.derive(key.raw(), salt, "eus1 file".toByteArray() + byteArrayOf(0) + name.toByteArray(Charsets.UTF_8), 32), "AES")
    }

    private fun nonce(n: Long, last: Boolean): ByteArray {
        require(n < (1L shl 32)) { "file too large to seal" }
        val b = ByteArray(12)
        b[7] = (n ushr 24).toByte(); b[8] = (n ushr 16).toByte(); b[9] = (n ushr 8).toByte(); b[10] = n.toByte()
        b[11] = if (last) 1 else 0
        return b
    }

    private fun hexBytes(h: String) = ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun readFully(input: InputStream, b: ByteArray, off: Int, len: Int): Int {
        var o = 0
        while (o < len) { val n = input.read(b, off + o, len - o); if (n < 0) break; o += n }
        return o
    }

    private class Writer(out: OutputStream, private val key: SecretKeySpec, private val header: ByteArray) : FilterOutputStream(out) {
        private val buf = ByteArray(SEGMENT)
        private var len = 0
        private var n = 0L
        private var closed = false

        override fun write(b: Int) { write(byteArrayOf(b.toByte()), 0, 1) }
        override fun write(b: ByteArray, off: Int, l: Int) {
            check(!closed)
            var o = off; var left = l
            while (left > 0) {
                // a full segment is written only once more bytes arrive: the last one must be marked last
                if (len == SEGMENT) { emit(false); len = 0 }
                val k = minOf(left, SEGMENT - len)
                System.arraycopy(b, o, buf, len, k); len += k; o += k; left -= k
            }
        }
        private fun emit(last: Boolean) {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce(n++, last)))
            c.updateAAD(header)
            out.write(c.doFinal(buf, 0, len))
        }
        override fun flush() { out.flush() }
        override fun close() {
            if (closed) return
            emit(true); closed = true
            java.util.Arrays.fill(buf, 0)
            out.flush(); out.close()
        }
    }

    private class Reader(private val input: InputStream, private val key: SecretKeySpec, private val header: ByteArray) : InputStream() {
        private val sealedBuf = ByteArray(SEGMENT + TAG + 1)
        private var have = 0          // bytes in sealedBuf (read ahead by one to know "last")
        private var plain = ByteArray(0)
        private var pos = 0
        private var n = 0L
        private var done = false

        private fun fill(): Boolean {
            if (done) return false
            // need SEGMENT+TAG bytes plus one more to know whether this segment is the last
            have += readFully(input, sealedBuf, have, sealedBuf.size - have)
            val last = have <= SEGMENT + TAG
            val take = if (last) have else SEGMENT + TAG
            if (take < TAG) throw IOException("the sealed file is cut off")
            plain = try {
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce(n++, last)))
                c.updateAAD(header)
                c.doFinal(sealedBuf, 0, take)
            } catch (_: AEADBadTagException) {
                throw IOException("the sealed file is damaged, cut off or reordered (segment ${n - 1})")
            }
            pos = 0
            if (last) done = true
            else { System.arraycopy(sealedBuf, take, sealedBuf, 0, have - take); have -= take }
            return true
        }

        override fun read(): Int {
            while (pos >= plain.size) if (!fill()) return -1
            return plain[pos++].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (pos >= plain.size) if (!fill()) return -1
            val k = minOf(len, plain.size - pos)
            System.arraycopy(plain, pos, b, off, k); pos += k
            return k
        }

        override fun close() { java.util.Arrays.fill(plain, 0); input.close() }
    }
}

/**
 * A SEALED JOURNAL LINE. The record's journals (journal/<writer>.jsonl,
 * core-sync Journal.kt) are append-only, one writer each; sealing keeps that
 * shape, line by line:
 *
 *   ER1 <keyId> <stamp> <base64(nonce[12] ‖ AES-256-GCM(row JSON) ‖ tag[16])>
 *   AAD = "ER1 <keyId> <writer> <stamp>"
 *
 * The writer (from the file name) and the stamp stay readable, so eusync's
 * gap detection and the watermarks still work without a key; the row itself
 * is sealed. The writer is in the AAD, so a line moved into another writer's
 * journal fails its check. A damaged line fails alone and visibly; its
 * neighbours still read (unreadable never means empty: the caller stops and
 * says so, EUSAFE.md §7). The header line stays plain JSON with
 * "seal":"ER1" and the key id, so an app that doesn't know sealing refuses
 * the file instead of reading it as empty.
 */
object SealedJournal {
    const val VERSION = "ER1"

    sealed interface Line {
        class Row(val stamp: Long, val json: String) : Line
        /** A plain line (the header, or an unsealed journal's row). */
        class Plain(val text: String) : Line
        data class OtherKey(val keyId: String) : Line
        data class Damaged(val stamp: Long?) : Line
    }

    fun headerFields(key: RecordKey): Map<String, String> = mapOf("seal" to VERSION, "sealKeyId" to key.keyId, "sealScope" to key.scope)

    fun seal(key: RecordKey, writer: String, stamp: Long, rowJson: String, random: SecureRandom = SecureRandom()): String {
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.raw(), "AES"), GCMParameterSpec(128, nonce))
        c.updateAAD(aad(key.keyId, writer, stamp))
        return "$VERSION ${key.keyId} $stamp " + Base64.getEncoder().encodeToString(nonce + c.doFinal(rowJson.toByteArray(Charsets.UTF_8)))
    }

    fun open(key: RecordKey, writer: String, line: String): Line {
        val t = line.trim()
        if (!t.startsWith("$VERSION ")) return Line.Plain(line)
        val parts = t.split(' ')
        val stamp = parts.getOrNull(2)?.toLongOrNull()
        if (parts.size != 4 || stamp == null) return Line.Damaged(stamp)
        if (parts[1] != key.keyId) return Line.OtherKey(parts[1])
        val raw = runCatching { Base64.getDecoder().decode(parts[3]) }.getOrNull() ?: return Line.Damaged(stamp)
        if (raw.size < 28) return Line.Damaged(stamp)
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.raw(), "AES"), GCMParameterSpec(128, raw, 0, 12))
            c.updateAAD(aad(parts[1], writer, stamp))
            Line.Row(stamp, String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8))
        } catch (_: AEADBadTagException) { Line.Damaged(stamp) }
    }

    /** The stamp a sealed line shows, without a key (eusync's gap detection). */
    fun stampOf(line: String): Long? = line.trim().split(' ').takeIf { it.size == 4 && it[0] == VERSION }?.get(2)?.toLongOrNull()

    private fun aad(keyId: String, writer: String, stamp: Long) = "$VERSION $keyId $writer $stamp".toByteArray(Charsets.UTF_8)
}

/**
 * A RECORD FOLDER READ AND WRITTEN THROUGH THE SEAL — how eumeter would use
 * it: plaintext exists only in the process (decrypt on read, seal on
 * write), at the storage boundary, so loading, merging (MergeCore needs
 * plaintext) and journals work exactly as today above it. On disk, and so
 * in everything eusync carries, there is only ciphertext under distinct
 * names (`data.json.enc`, journal lines `ER1 …`).
 *
 * [migrateIn] / [migrateOut] turn a folder sealed / plain and back, file by
 * file, each new file written whole before its old one is removed.
 */
class SealedFolder(val root: File, private val key: RecordKey, private val random: SecureRandom = SecureRandom()) {

    fun exists(name: String) = File(root, SealedFile.sealedName(name)).isFile

    fun openRead(name: String): InputStream = SealedFile.input(File(root, SealedFile.sealedName(name)).inputStream().buffered(), key, name)

    /** Writes [name] whole or not at all: sealed into a temp file, flushed, moved over. */
    fun write(name: String, fill: (OutputStream) -> Unit) {
        val target = File(root, SealedFile.sealedName(name))
        target.parentFile.mkdirs()
        val tmp = com.eumeter.common.SafeFile.tmpFor(target)
        try {
            val fos = java.io.FileOutputStream(tmp)
            SealedFile.output(object : FilterOutputStream(fos) {
                override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len) }
                override fun close() { out.flush(); fos.fd.sync(); out.close() }
            }, key, name, random).use(fill)
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) { tmp.delete(); throw e }
    }

    fun readText(name: String): String = openRead(name).use { it.readBytes().toString(Charsets.UTF_8) }
    fun writeText(name: String, text: String) = write(name) { it.write(text.toByteArray(Charsets.UTF_8)) }

    /** Appends rows to a writer's journal (journal/<writer>.jsonl), sealed line by line. */
    fun appendRows(writer: String, rows: List<Pair<Long, String>>) {
        val f = File(root, "journal/$writer.jsonl")
        val lines = ArrayList<String>()
        if (!f.isFile || f.length() == 0L) lines += "{\"writerId\":\"$writer\",\"seal\":\"${SealedJournal.VERSION}\",\"sealKeyId\":\"${key.keyId}\"}"
        rows.mapTo(lines) { (stamp, json) -> SealedJournal.seal(key, writer, stamp, json, random) }
        com.eumeter.common.SafeFile.appendLines(f, lines)
    }

    class JournalRead(val rows: List<Pair<Long, String>>, val damaged: Int, val otherKey: Int)

    fun readJournal(writer: String): JournalRead {
        val f = File(root, "journal/$writer.jsonl")
        val rows = ArrayList<Pair<Long, String>>(); var damaged = 0; var other = 0
        if (f.isFile) f.useLines { ls ->
            ls.drop(1).filter { it.isNotBlank() }.forEach { l ->
                when (val o = SealedJournal.open(key, writer, l)) {
                    is SealedJournal.Line.Row -> rows += o.stamp to o.json
                    is SealedJournal.Line.Damaged -> damaged++
                    is SealedJournal.Line.OtherKey -> other++
                    is SealedJournal.Line.Plain -> damaged++   // a plain row in a sealed journal is not trusted
                }
            }
        }
        return JournalRead(rows, damaged, other)
    }

    /** Plain → sealed for whole files ([names]); each sealed copy is written and read back before the plain one goes. */
    fun migrateIn(names: List<String>) {
        for (n in names) {
            val plain = File(root, n)
            if (!plain.isFile) continue
            write(n) { out -> plain.inputStream().use { it.copyTo(out) } }
            val back = MessageDigest.getInstance("SHA-256").let { d -> openRead(n).use { s -> val b = ByteArray(65536); while (true) { val k = s.read(b); if (k < 0) break; d.update(b, 0, k) } }; d.digest() }
            val orig = MessageDigest.getInstance("SHA-256").let { d -> plain.inputStream().use { s -> val b = ByteArray(65536); while (true) { val k = s.read(b); if (k < 0) break; d.update(b, 0, k) } }; d.digest() }
            if (!MessageDigest.isEqual(back, orig)) { File(root, SealedFile.sealedName(n)).delete(); throw IOException("$n didn't seal faithfully; left plain") }
            plain.delete()
        }
    }

    /** Sealed → plain (switching sealing off): each plain copy written whole first. */
    fun migrateOut(names: List<String>) {
        for (n in names) {
            if (!exists(n)) continue
            val plain = File(root, n)
            com.eumeter.common.SafeFile.tmpFor(plain).let { tmp ->
                openRead(n).use { s -> tmp.outputStream().use { s.copyTo(it) } }
                java.nio.file.Files.move(tmp.toPath(), plain.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            File(root, SealedFile.sealedName(n)).delete()
        }
    }
}

/**
 * THE DEVELOPER SWITCH, off and hidden: true only when BOTH the JVM property
 * `eu.recordSeal.dev=on` is set AND the flag file exists (by default
 * `~/.config/eusafe/record-seal-dev`). No screen shows it; no app reads it
 * yet. It is where a test build would turn the sealed record on for a
 * throwaway folder — never for the person's record (docs/RECORD_SEAL.md §8).
 */
object RecordSealDev {
    const val PROPERTY = "eu.recordSeal.dev"
    fun flagFile(): File = File(System.getProperty("user.home"), ".config/eusafe/record-seal-dev")
    fun enabled(flag: File = flagFile(), property: String? = System.getProperty(PROPERTY)): Boolean = property == "on" && flag.isFile
}
