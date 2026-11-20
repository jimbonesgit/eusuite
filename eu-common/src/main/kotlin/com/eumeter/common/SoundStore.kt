package com.eumeter.common

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * CUSTOM RING SOUNDS, KEPT BY THE APP THAT RINGS THEM (Jim, 2026-11-20: "store
 * them in shared place where both access or copy it if needed to the app that
 * doesnt have it, i dont see any reason why custom sounds should be the
 * roadblock … they can talk to each other and share the audio").
 *
 * A custom file picked on the phone used to be kept as the picker's content
 * URI plus a read grant held by the app that picked it. When euclock picked it
 * for one of eumeter's alarms, eumeter — the app that rings — held no grant,
 * and a grant can also be lost later (the file moved, the provider changed).
 * An alarm must ring, so the AUDIO ITSELF is now copied into the app that rings
 * it, into a private folder, named by what it is:
 *
 *     files/sounds/<sha-256 of the bytes>.<ext>      the sound
 *     files/sounds/.<sha-256>.name                   the words the picker shows
 *     files/sounds/aliases.json                      old picker URI → copy (lazy migration)
 *
 * and the alarm's config says `alarmSound = "eusound:<sha-256>.<ext>"` ([Ref]),
 * a reference every app reads the same way and the ring path turns into a file
 * it can always open. The same bytes picked twice, in either app, are ONE file
 * (named by the hash); a copy streamed over the family seam is checked against
 * the hash it says it is ([Library.putExpecting]) before it is kept.
 *
 * Plain Kotlin, tested on the JVM: no Android here. The Android side (reading a
 * picked URI, the seam pipe) is ui-core/src/phone RingSoundStore.
 */
object SoundStore {
    /** The reference's prefix in a config's `alarmSound`. */
    const val SCHEME = "eusound:"

    /** Bigger than any ring sound needs; a stream past it is refused (a disk is not filled by a mistake). */
    const val MAX_BYTES = 50L * 1024 * 1024

    /** The folder's name inside an app's files dir. */
    const val DIR = "sounds"

    private val HASH = Regex("^[0-9a-f]{64}$")
    private val EXT = Regex("^[a-z0-9]{1,8}$")

    /** A stored sound: its content hash and its file extension. */
    data class Ref(val hash: String, val ext: String) {
        init {
            require(HASH.matches(hash)) { "not a sha-256: $hash" }
            require(EXT.matches(ext)) { "not an extension: $ext" }
        }
        /** The file's name in the folder (also the seam pipe's last path segment). */
        val fileName: String get() = "$hash.$ext"
        /** The config value: `eusound:<hash>.<ext>`. */
        override fun toString(): String = SCHEME + fileName
    }

    /** Is [setting] (an `alarmSound`) a stored-sound reference? */
    fun isRef(setting: String?): Boolean = setting?.startsWith(SCHEME) == true

    /** The reference in [setting] (`eusound:<hash>.<ext>`), or null when it isn't a valid one. */
    fun parse(setting: String?): Ref? {
        if (!isRef(setting)) return null
        return ofFileName(setting!!.removePrefix(SCHEME))
    }

    /** A reference from a bare file name `<hash>.<ext>` — strict: no paths, nothing else gets through. */
    fun ofFileName(name: String?): Ref? {
        name ?: return null
        val dot = name.indexOf('.')
        if (dot <= 0 || dot != name.lastIndexOf('.')) return null
        return runCatching { Ref(name.substring(0, dot), name.substring(dot + 1)) }.getOrNull()
    }

    /** The extension to keep a sound under: the picked file's own when it has a plain one, else from its type, else "audio". */
    fun extOf(displayName: String?, mime: String? = null): String {
        val fromName = displayName?.substringAfterLast('.', "")?.lowercase()?.takeIf { EXT.matches(it) && it != displayName.lowercase() }
        if (fromName != null) return fromName
        val fromMime = when (mime?.lowercase()?.substringBefore(';')?.trim()) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/x-wav", "audio/wav", "audio/wave" -> "wav"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/amr" -> "amr"
            "audio/midi", "audio/x-midi", "audio/sp-midi" -> "mid"
            else -> null
        }
        return fromMime ?: "audio"
    }

    /** The words for a picked file: its name without the extension, else "Custom sound". */
    fun nameOf(displayName: String?): String =
        displayName?.trim()?.let { n -> if (n.contains('.')) n.substringBeforeLast('.') else n }?.trim()?.ifBlank { null } ?: "Custom sound"

    /** sha-256 of [bytes], lowercase hex. */
    fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    internal fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    /** One sound in the library, as the picker lists it. */
    data class Entry(val ref: Ref, val name: String, val size: Long, val at: Long)

    /**
     * ONE APP'S SOUNDS: the folder [dir] (`files/sounds`). Thread-safe enough for
     * its use: every write lands in a temp file first and is moved into place
     * under its hash name in one step, so two writers of the same sound end
     * with the same file and a reader never sees half of one.
     */
    class Library(val dir: File) {

        fun file(ref: Ref): File = File(dir, ref.fileName)

        /** The stored file for [ref] when it is here (non-empty). */
        fun has(ref: Ref): Boolean = file(ref).let { it.isFile && it.length() > 0 }

        /** A stored sound with these bytes, under any extension (dedupe: one file per sound). */
        fun byHash(hash: String): Ref? = dir.listFiles()?.asSequence()
            ?.filter { it.isFile && it.name.startsWith("$hash.") && it.length() > 0 }
            ?.mapNotNull { ofFileName(it.name) }
            ?.firstOrNull()

        /**
         * Keeps the sound read from [input] (to its end; not closed here) and
         * returns its reference. The same bytes already here are not written
         * twice: the existing reference comes back. [name] = the words shown
         * for it (kept the first time). Throws past [MAX_BYTES] or on an empty
         * stream.
         */
        fun put(input: InputStream, name: String?, ext: String): Ref {
            val (tmp, hash) = spool(input)
            return settle(tmp, hash, ext, name)
        }

        /**
         * Keeps a sound that says it is [expected] (a copy over the seam): its
         * bytes must hash to [expected]'s hash, or nothing is kept and this
         * throws. Already here: the stream is read and dropped.
         */
        fun putExpecting(input: InputStream, expected: Ref, name: String?): Ref {
            val (tmp, hash) = spool(input)
            if (hash != expected.hash) {
                tmp.delete()
                throw IOException("the sound isn't what it says it is")
            }
            return settle(tmp, hash, expected.ext, name)
        }

        private fun spool(input: InputStream): Pair<File, String> {
            dir.mkdirs()
            val tmp = File.createTempFile(".in-", ".part", dir)
            try {
                val md = MessageDigest.getInstance("SHA-256")
                var total = 0L
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_BYTES) throw IOException("too big for a ring sound")
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                    out.flush()
                    runCatching { out.fd.sync() }
                }
                if (total == 0L) throw IOException("empty")
                return tmp to hex(md.digest())
            } catch (e: Throwable) {
                tmp.delete()
                throw e
            }
        }

        private fun settle(tmp: File, hash: String, ext: String, name: String?): Ref {
            val existing = byHash(hash)
            val ref = existing ?: Ref(hash, ext)
            if (existing != null) tmp.delete()
            else {
                val target = file(ref)
                if (!tmp.renameTo(target)) {
                    // another writer got there first with the same bytes, or the disk refused a move
                    if (!has(ref)) { tmp.copyTo(target, overwrite = true) }
                    tmp.delete()
                }
            }
            val nameFile = nameFile(ref.hash)
            if (!name.isNullOrBlank() && !nameFile.isFile) runCatching { SafeFile.writeText(nameFile, name.trim()) }
            return ref
        }

        private fun nameFile(hash: String) = File(dir, ".$hash.name")   // a dot-name: never read as a sound

        /** The words shown for [ref] (the picked file's name), or null. */
        fun name(ref: Ref): String? = runCatching { nameFile(ref.hash).takeIf { it.isFile }?.readText()?.trim()?.ifBlank { null } }.getOrNull()

        /** Every sound here, newest first. */
        fun list(): List<Entry> = (dir.listFiles() ?: emptyArray()).asSequence()
            .filter { it.isFile && it.length() > 0 }
            .mapNotNull { f -> ofFileName(f.name)?.let { r -> Entry(r, name(r) ?: "Custom sound", f.length(), f.lastModified()) } }
            .sortedWith(compareByDescending<Entry> { it.at }.thenBy { it.ref.hash })
            .toList()

        // ---- the lazy migration: an old picker URI → its copy here ------------------

        private val aliasFile get() = File(dir, "aliases.json")

        /** The copy kept for an old picker URI, when one was made. */
        fun alias(original: String): Ref? = runCatching {
            parse(org.json.JSONObject(aliasFile.readText()).optString(original, ""))
        }.getOrNull()

        /** Notes that [original] (an old picker URI) is now kept as [ref]. */
        @Synchronized fun setAlias(original: String, ref: Ref) {
            val o = runCatching { org.json.JSONObject(aliasFile.readText()) }.getOrElse { org.json.JSONObject() }
            if (o.optString(original) == ref.toString()) return
            o.put(original, ref.toString())
            dir.mkdirs()
            SafeFile.writeText(aliasFile, o.toString())
        }
    }
}
