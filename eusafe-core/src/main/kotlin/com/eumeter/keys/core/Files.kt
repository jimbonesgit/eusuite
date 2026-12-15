package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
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

/**
 * FILES KEPT WITH AN ENTRY (2026-12-15; docs/EUSAFE.md §14.8, docs/EUSAFE_FORMAT.md §15): a scan of a passport
 * with an identity, a licence file, a page of recovery codes, a key file.
 *
 * A file's bytes are NOT in the vault's lines. They are one sealed file of their own, `files/<id>.eufile`
 * beside `vault/` ([Blob]), under a key made for that one file. The entry's line says of each file what is
 * needed to find, open and check it ([FileRef]): its id, name, size, type, SHA-256 and that key. So the line
 * stays small, a large file is never whole in memory, and what opens the line opens the file.
 *
 * WHICH FILES AN ENTRY HAS is not one version's word but every version's together ([FileSet]): putting a file
 * on an entry and taking one off are STATEMENTS, each with its time and writer, and for each file the latest
 * statement counts. Two devices that each add a file to the same entry while apart therefore end with both,
 * where everything else in an entry is the newest version's alone.
 */
class FileRef(val json: JSONObject) {
    /** The blob: 32 hex letters, random. Also this attachment's identity in the entry. */
    val id: String = json.optString("id")
    val name: String get() = json.optString("name")
    val size: Long get() = (json.opt("size") as? Number)?.toLong() ?: -1
    /** A media type ("application/pdf"), told from the name when it was added; "" when not known. A hint for the viewer only. */
    val type: String get() = json.optString("type")
    val sha256: String get() = json.optString("sha256")
    /** When it was first put on the entry (ms). */
    val added: Long get() = json.optLong("added", at)
    /** This statement's own time and writer: what [FileSet] orders by. */
    val at: Long get() = json.optLong("at", 0)
    val by: String get() = json.optString("by")

    /** The file's own key (32 bytes); null where the line does not hold one this eusafe can use. */
    fun key(): ByteArray? = runCatching { Base64.getDecoder().decode(json.optString("key")) }.getOrNull()?.takeIf { it.size == 32 }

    /** False for a file a later eusafe attached in a way this one does not read: it is kept and named, never opened and never dropped. */
    val usable: Boolean get() = isId(id) && size >= 0 && SHA.matches(sha256) && key() != null && json.optInt("v", 1) <= 1

    /** The blob's file name in `files/`. Only for an [id] that [isId] passed: it becomes a path. */
    val blobName: String get() = blobName(id)

    /** Never the key: what is printed of a file (an error's words, a failed test) must not open it. */
    override fun toString(): String = "FileRef($id, ${json.optString("name").length} letters of name)"

    companion object {
        const val EXT = ".eufile"
        private val ID = Regex("[0-9a-f]{32}")
        private val SHA = Regex("[0-9a-f]{64}")
        fun isId(s: String) = ID.matches(s)
        fun blobName(id: String) = "$id$EXT"
        /** The id a blob's file name gives; null for any other name (a temp file, a conflict copy, a stranger). */
        fun idOf(blobName: String): String? = blobName.removeSuffix(EXT).takeIf { it != blobName && isId(it) }

        fun make(id: String, name: String, size: Long, type: String, sha256: String, key: ByteArray, added: Long): FileRef =
            FileRef(JSONObject().put("id", id).put("name", cleanName(name)).put("size", size).put("type", type).put("sha256", sha256)
                .put("key", Base64.getEncoder().encodeToString(key)).put("added", added))

        /**
         * A file's name as it is kept: its last path part, no control characters, at most 200 characters (the
         * ending kept), never empty, never "." or "..". What is written to a disk from it is cleaned again there.
         */
        fun cleanName(raw: String): String {
            var n = raw.substringAfterLast('/').substringAfterLast('\\').filter { it >= ' ' && it != '\u007f' }.trim()
            if (n.length > 200) { val ext = n.substringAfterLast('.', "").take(16); n = n.take(200 - ext.length - 1) + "." + ext }
            return if (n.isEmpty() || n == "." || n == "..") "file" else n
        }

        /** A media type from a name's ending, for the common things people attach; "" for the rest (the viewer decides by itself). */
        fun typeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"; "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"; "webp" -> "image/webp"
            "heic" -> "image/heic"; "tif", "tiff" -> "image/tiff"; "svg" -> "image/svg+xml"; "bmp" -> "image/bmp"
            "txt", "log", "md", "asc", "pub", "pem", "key", "crt", "cer", "csr", "conf", "ini" -> "text/plain"
            "csv" -> "text/csv"; "json" -> "application/json"; "xml" -> "application/xml"; "html", "htm" -> "text/html"
            "zip" -> "application/zip"; "gz" -> "application/gzip"; "7z" -> "application/x-7z-compressed"; "tar" -> "application/x-tar"
            "doc" -> "application/msword"; "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"; "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"; "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "odt" -> "application/vnd.oasis.opendocument.text"; "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
            "rtf" -> "application/rtf"; "epub" -> "application/epub+zip"; "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; "wav" -> "audio/wav"
            "mp4" -> "video/mp4"; "mov" -> "video/quicktime"; "webm" -> "video/webm"; "p12", "pfx" -> "application/x-pkcs12"
            "kdbx" -> "application/octet-stream"
            else -> ""
        }

        /** "812 bytes", "3.4 KB", "12 MB": a size as it is said (1 KB = 1024 bytes). */
        fun sizeWords(n: Long): String = when {
            n < 0 -> "size not known"
            n < 1024 -> "$n byte${if (n == 1L) "" else "s"}"
            n < 1024 * 1024 -> tenth(n / 1024.0) + " KB"
            n < 1024L * 1024 * 1024 -> tenth(n / (1024.0 * 1024)) + " MB"
            else -> tenth(n / (1024.0 * 1024 * 1024)) + " GB"
        }
        private fun tenth(x: Double): String = if (x >= 100) "%.0f".format(java.util.Locale.ROOT, x) else "%.1f".format(java.util.Locale.ROOT, x).removeSuffix(".0")
    }
}

/**
 * The files of one entry, worked out from ALL its versions. A version says, in "files", every file its writer
 * saw on the entry (each carrying the statement that put it there: "at", "by"); in "nofiles", the files that
 * version took off (`{"id","at","by"}`); in "erased", the files it erased for good. For each file id the
 * LATEST statement counts (by time, then writer; a taking-off before a putting-on of the very same stamp), and
 * an erased file is gone whatever else is said. Repeating a statement (a version carried by an eusafe that
 * does not know these keys) changes nothing: the same on every device, in any order, and in Recover.java.
 */
class FileSet(
    /** On the entry now, oldest first. */
    val present: List<FileRef>,
    /** Taken off and still kept (put back from the entry's page), the last taken off first. */
    val removed: List<FileRef>,
    /** Erased for good, with when: what is left is the name. */
    val erased: List<Pair<FileRef, Long>>,
    /** Every file id any version of the entry names that is not erased: the blobs this entry keeps. */
    val kept: List<FileRef>,
    val erasedIds: Set<String>,
) {
    companion object {
        val EMPTY = FileSet(emptyList(), emptyList(), emptyList(), emptyList(), emptySet())

        private class Says(val at: Long, val by: String, val off: Boolean, val ref: FileRef?)

        fun of(versions: List<EntryVersion>): FileSet {
            if (versions.none { it.json.has("files") || it.json.has("nofiles") || it.json.has("erased") }) return EMPTY
            val last = HashMap<String, Says>(); val known = HashMap<String, FileRef>(); val erased = HashMap<String, Long>()
            fun later(a: Says, b: Says?): Boolean = b == null || a.at > b.at || (a.at == b.at && (a.by > b.by || (a.by == b.by && a.off && !b.off)))
            for (v in versions) {
                for (r in v.filesStated) {
                    val s = Says(r.at.takeIf { it > 0 } ?: v.at, r.by.ifEmpty { v.dev }, false, r)
                    if (later(s, last[r.id])) last[r.id] = s
                    val k = known[r.id]
                    if (k == null || (r.usable && !k.usable) || (r.usable == k.usable && s.at >= (k.at.takeIf { it > 0 } ?: 0))) known[r.id] = r
                }
                for (g in v.json.optJSONArray("nofiles").objs()) {
                    val id = g.optString("id"); if (!FileRef.isId(id)) continue
                    val s = Says(g.optLong("at", 0).takeIf { it > 0 } ?: v.at, g.optString("by").ifEmpty { v.dev }, true, null)
                    if (later(s, last[id])) last[id] = s
                }
                for (e in v.json.optJSONArray("erased").objs()) {
                    val id = e.optString("id"); if (!FileRef.isId(id)) continue
                    val at = e.optLong("at", 0).takeIf { it > 0 } ?: v.at
                    erased[id] = minOf(at, erased[id] ?: Long.MAX_VALUE)
                }
            }
            val present = ArrayList<FileRef>(); val removed = ArrayList<Pair<Long, FileRef>>()
            for ((id, s) in last) {
                if (id in erased) continue
                if (!s.off) present += s.ref!! else known[id]?.let { removed += s.at to it }
            }
            return FileSet(
                present.sortedWith(compareBy({ it.added }, { it.id })),
                removed.sortedWith(compareBy({ -it.first }, { it.second.id })).map { it.second },
                erased.mapNotNull { (id, at) -> known[id]?.let { it to at } }.sortedWith(compareBy({ -it.second }, { it.first.id })),
                known.values.filter { it.id !in erased }.sortedBy { it.id },
                erased.keys.toSet(),
            )
        }

        internal fun JSONArray?.objs(): List<JSONObject> = this?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
    }
}

/** What [Edits.next] is to do about an entry's files: [have] is what the entry has now ([FileSet.present]), [want] what it is to have. */
class FileEdit(val have: List<FileRef>, val want: List<FileRef>, val erase: List<String> = emptyList())

/** The sizes and waits of files; other values only in tests (a "large" file there is a small one in small chunks). */
class FileRules(
    /** Plain bytes sealed per chunk. */
    val chunk: Int = Blob.CHUNK,
    /** A file is padded to at least this before sealing ([Blob.padded]). */
    val padFloor: Long = Blob.PAD_FLOOR,
    /** The most one file may hold. */
    val maxFile: Long = 100L * 1024 * 1024,
    /** The most all kept files of a vault may hold together (taken-off ones count until they are erased). */
    val maxTotal: Long = 1024L * 1024 * 1024,
    /** The most files on one entry. */
    val maxPerEntry: Int = 50,
    /** A blob in this device's own copy that no line names is removed once it is this old (an add that never finished). */
    val localMarginMs: Long = 24L * 3600 * 1000,
    /** The same in the synced folder, where the line may still be on its way from another device. */
    val folderMarginMs: Long = 30L * 24 * 3600 * 1000,
)

/** Why a blob did not open. Always said in words; never a crash, never a silent empty file. */
class BlobException(val problem: Problem, message: String) : IOException(message) {
    enum class Problem {
        /** No blob at all: too short, or it does not begin as one. */
        NOT_A_BLOB,
        /** A blob in a later format ("EUF2"). */
        NEWER,
        /** A whole blob, of another file (of this vault or any other), under this file's name. */
        ANOTHER_FILE,
        /** Cut short, changed, chunks moved, dropped or added: some chunk fails its check, or the end is not the end. */
        DAMAGED,
        /** Every chunk opens and the content is not what the entry says (its length or its SHA-256). */
        NOT_AS_SAID,
        /** More than a file may hold. */
        TOO_LARGE,
        /** Its line is here and its sealed bytes are not (on this device, yet or any more). */
        NOT_HERE,
    }
}

/**
 * ONE SEALED FILE, `files/<id>.eufile`:
 *
 *   "EUF1" (4 bytes) ‖ id (16 bytes) ‖ chunk (4 bytes, big-endian: plain bytes per chunk)      24 bytes
 *   then chunks, each:  nonce (12 bytes) ‖ AES-256-GCM(key, nonce, aad, plain) ‖ tag (16 bytes)
 *   aad = "EUF1" ‖ id (16) ‖ chunk (4) ‖ index (8 bytes, big-endian, from 0) ‖ last (1 byte: 1 on the final chunk, else 0)
 *
 * key: 32 random bytes made for this one file, kept in the entry's sealed line. plain: the file's bytes, then
 * zero bytes up to [padded] of its length, cut into pieces of `chunk` bytes; every chunk but the last is full,
 * the last holds 0 to `chunk` bytes and is the only one marked last. So a chunk moved, repeated or taken from
 * another file fails (its index, its id, its key), a file cut at a chunk's edge fails (its new last chunk is
 * not marked last), and bytes after the last chunk are refused. The file's true length and SHA-256 are in the
 * entry's line and are checked at the end.
 */
object Blob {
    const val MAGIC = "EUF1"
    const val CHUNK = 64 * 1024
    const val MAX_CHUNK = 1024 * 1024
    const val PAD_FLOOR = 4096L
    const val HEADER = 24
    private const val NONCE = 12
    private const val TAG = 16

    /**
     * The length a file of [n] bytes is padded to before it is sealed, so that the blob's size says less than the
     * file's: never under [floor], and above it "Padmé" (Nikitin et al., 2019), which keeps only the top bits of
     * the length: with E = floor(log2 n) and S = floor(log2 E) + 1, the last E − S bits are rounded up to zero.
     * At most about 12 % is added, and less the larger the file.
     */
    fun padded(n: Long, floor: Long = PAD_FLOOR): Long {
        require(n >= 0)
        if (n < 2) return maxOf(n, floor)
        val e = 63 - java.lang.Long.numberOfLeadingZeros(n)
        val s = (31 - Integer.numberOfLeadingZeros(e)) + 1
        val z = e - s
        if (z <= 0) return maxOf(n, floor)
        val mask = (1L shl z) - 1
        return maxOf((n + mask) and mask.inv(), floor)
    }

    /** The size of the blob of a file of [n] bytes: what someone holding the folder sees. */
    fun blobSize(n: Long, chunk: Int = CHUNK, floor: Long = PAD_FLOOR): Long {
        val p = padded(n, floor)
        val chunks = maxOf(1L, (p + chunk - 1) / chunk)
        return HEADER + p + chunks * (NONCE + TAG)
    }

    class Written(val size: Long, val sha256: String)

    private fun aad(id: ByteArray, chunk: Int, index: Long, last: Boolean): ByteArray {
        val a = java.nio.ByteBuffer.allocate(4 + 16 + 4 + 8 + 1)
        a.put(MAGIC.toByteArray(Charsets.US_ASCII)).put(id).putInt(chunk).putLong(index).put(if (last) 1 else 0)
        return a.array()
    }

    private fun idBytes(id: String): ByteArray { require(FileRef.isId(id)) { "not a file id" }; return ByteArray(16) { id.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }

    private fun readFully(input: InputStream, buf: ByteArray, off: Int = 0, len: Int = buf.size - off): Int {
        var n = 0
        while (n < len) { val k = input.read(buf, off + n, len - n); if (k < 0) break; n += k }
        return n
    }

    /**
     * Seal what [input] gives into [out] as the blob of file [id] under [key]. Reads to the end of [input];
     * closes neither. More than [maxSize] bytes: [BlobException.Problem.TOO_LARGE] (what was written so far is
     * the caller's to throw away).
     */
    fun write(id: String, key: ByteArray, input: InputStream, out: OutputStream, random: SecureRandom,
              chunk: Int = CHUNK, padFloor: Long = PAD_FLOOR, maxSize: Long = Long.MAX_VALUE): Written {
        require(key.size == 32 && chunk in 1..MAX_CHUNK)
        val idb = idBytes(id)
        val spec = SecretKeySpec(key, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val sha = MessageDigest.getInstance("SHA-256")
        out.write(MAGIC.toByteArray(Charsets.US_ASCII)); out.write(idb)
        out.write(java.nio.ByteBuffer.allocate(4).putInt(chunk).array())
        val buf = ByteArray(chunk); val nonce = ByteArray(NONCE)
        var size = 0L; var emitted = 0L; var target = -1L       // target: the padded length, known once the input has ended
        var ahead = -1; var index = 0L
        try {
            while (true) {
                var n = 0
                if (target < 0) {
                    if (ahead >= 0) { buf[0] = ahead.toByte(); n = 1; ahead = -1 }
                    n += readFully(input, buf, n, chunk - n)
                    if (n < chunk) target = -2                   // ended inside this piece
                    else { ahead = input.read(); if (ahead < 0) target = -2 }
                    sha.update(buf, 0, n); size += n
                    if (size + (if (ahead >= 0) 1 else 0) > maxSize) throw BlobException(BlobException.Problem.TOO_LARGE, "the file is larger than ${FileRef.sizeWords(maxSize)}, the most eusafe keeps as one file")
                    if (target == -2L) target = padded(size, padFloor)
                }
                if (target >= 0 && n < chunk) {
                    val pad = minOf((chunk - n).toLong(), target - emitted - n).toInt()
                    java.util.Arrays.fill(buf, n, n + pad, 0); n += pad
                }
                val last = target >= 0 && emitted + n == target
                random.nextBytes(nonce)
                cipher.init(Cipher.ENCRYPT_MODE, spec, GCMParameterSpec(TAG * 8, nonce))
                cipher.updateAAD(aad(idb, chunk, index, last))
                out.write(nonce); out.write(cipher.doFinal(buf, 0, n))
                emitted += n; index++
                if (last) break
            }
        } finally { buf.fill(0) }
        return Written(size, sha.digest().toHex())
    }

    /**
     * Open the blob in [input] as the file [ref] says, writing its bytes to [out] (null: only check it). Throws
     * [BlobException] for anything that is not exactly that file, whole. WHAT WAS WRITTEN TO [out] BEFORE A
     * FAILURE IS NOT THE FILE: every caller writes to a place it throws away on failure. Closes neither.
     */
    fun read(ref: FileRef, input: InputStream, out: OutputStream?) {
        val key = ref.key()
        if (!ref.usable || key == null) throw BlobException(BlobException.Problem.NEWER, "this file was attached by a newer eusafe in a way this one does not read")
        val idb = idBytes(ref.id)
        val head = ByteArray(HEADER)
        val got = readFully(input, head)
        val magic = String(head, 0, minOf(got, 4), Charsets.ISO_8859_1)
        if (got >= 4 && magic != MAGIC && Regex("EUF[2-9]").matches(magic)) throw BlobException(BlobException.Problem.NEWER, "this file was sealed by a newer eusafe")
        if (got < HEADER || magic != MAGIC) throw BlobException(BlobException.Problem.NOT_A_BLOB, if (got == 0) "the file is empty" else "this is not a sealed file of eusafe's, or it is cut off at its start")
        if (!head.copyOfRange(4, 20).contentEquals(idb)) throw BlobException(BlobException.Problem.ANOTHER_FILE, "this is another file's sealed copy, not this one's")
        val chunk = java.nio.ByteBuffer.wrap(head, 20, 4).int
        if (chunk !in 1..MAX_CHUNK) throw BlobException(BlobException.Problem.DAMAGED, "the sealed file is damaged at its start")
        val spec = SecretKeySpec(key, "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val sha = MessageDigest.getInstance("SHA-256")
        val piece = NONCE + chunk + TAG
        val buf = ByteArray(piece)
        var index = 0L; var left = ref.size; var total = 0L
        var ahead = input.read()
        while (true) {
            var n = 0
            if (ahead >= 0) { buf[0] = ahead.toByte(); n = 1 }
            n += readFully(input, buf, n, piece - n)
            ahead = if (n == piece) input.read() else -1
            val last = ahead < 0
            if (n < NONCE + TAG) throw BlobException(BlobException.Problem.DAMAGED, "the sealed file is cut off")
            val plain = try {
                cipher.init(Cipher.DECRYPT_MODE, spec, GCMParameterSpec(TAG * 8, buf, 0, NONCE))
                cipher.updateAAD(aad(idb, chunk, index, last))
                cipher.doFinal(buf, NONCE, n - NONCE)
            } catch (_: AEADBadTagException) {
                throw BlobException(BlobException.Problem.DAMAGED, "the sealed file is damaged or cut off (its piece ${index + 1} does not check)")
            } catch (e: java.security.GeneralSecurityException) {
                throw BlobException(BlobException.Problem.DAMAGED, "the sealed file is damaged (${e.javaClass.simpleName})")
            }
            total += plain.size
            val take = minOf(left, plain.size.toLong()).toInt()
            if (take > 0) { sha.update(plain, 0, take); out?.write(plain, 0, take); left -= take }
            plain.fill(0)
            index++
            if (last) break
        }
        if (left > 0 || !sha.digest().toHex().equals(ref.sha256, ignoreCase = true))
            throw BlobException(BlobException.Problem.NOT_AS_SAID, "the sealed file opens but is not the file the entry names (its length or its check sum differs)")
    }
}
