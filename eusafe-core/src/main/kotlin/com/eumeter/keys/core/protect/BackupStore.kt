package com.eumeter.keys.core.protect

import com.eumeter.common.SafeFile
import java.io.File
import java.io.IOException

/**
 * WHERE SEALED BACKUPS ARE KEPT, rooted at a `backups/` folder:
 *
 *   backups/
 *     README.txt
 *     <app>/<device>/chunks/<id>.euc        sealed pieces, written once, never changed
 *     <app>/<device>/versions/<stamp>.eum   one sealed list per version, written once
 *
 * Every file is written once under a name no other device uses, so a sync
 * tool (eusync's suite pass, which merges `.jsonl` and never deletes) has
 * nothing to merge and nothing to choose between. A version is complete
 * when its list exists; its list is written LAST, after every piece.
 *
 * Kinds: a plain folder (the desktop, the phone's private carry folder) and,
 * on the phone, a folder picked through Android's storage access ([:eusafe]).
 */
interface BackupStore {
    val label: String
    /** File names in [dir] (relative to the root); empty when it doesn't exist. */
    fun list(dir: String): List<String>
    /** Sub-folder names in [dir]. */
    fun dirs(dir: String): List<String>
    fun read(path: String): ByteArray?
    /** How long the file at [path] is, WITHOUT reading it; -1 where the store cannot say or it is not there. */
    fun size(path: String): Long = -1
    /** Whole or not at all (safe write). */
    fun write(path: String, bytes: ByteArray)
    fun delete(path: String): Boolean
}

class DirStore(val root: File, override val label: String = root.path) : BackupStore {
    private fun f(path: String): File {
        require(path.split('/').none { it == ".." || it.isEmpty() }) { "bad path $path" }
        return File(root, path)
    }
    override fun list(dir: String): List<String> =
        f(dir).listFiles()?.filter { it.isFile && !SafeFile.isTemp(it.name) }?.map { it.name }?.sorted().orEmpty()
    override fun dirs(dir: String): List<String> =
        (if (dir.isEmpty()) root else f(dir)).listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted().orEmpty()
    override fun read(path: String): ByteArray? = f(path).takeIf { it.isFile }?.readBytes()
    override fun size(path: String): Long = f(path).takeIf { it.isFile }?.length() ?: -1
    override fun write(path: String, bytes: ByteArray) {
        val t = f(path)
        SafeFile.write(t, bytes)
        if (t.length() != bytes.size.toLong()) throw IOException("$path didn't save whole")
    }
    override fun delete(path: String): Boolean = f(path).delete()
}

object BackupLayout {
    const val DIR = "backups"
    const val README = "README.txt"
    const val CHUNK_EXT = ".euc"
    const val VERSION_EXT = ".eum"

    fun deviceDir(app: String, device: String) = "$app/$device"
    fun chunks(app: String, device: String) = "$app/$device/chunks"
    fun versions(app: String, device: String) = "$app/$device/versions"
    fun chunkFile(id: String) = "$id$CHUNK_EXT"

    /** The id a chunk file name carries (also from a sync tool's conflict copy "abc… (1).euc"). */
    fun idOf(name: String): String? = Regex("^([0-9a-f]{32})").find(name)?.groupValues?.get(1)?.takeIf { name.endsWith(CHUNK_EXT) }

    val README_TEXT = """
        eusafe — sealed backups
        =======================

        These are sealed (encrypted) backups of the eu family's apps, made by
        eusafe. Only the 24-word recovery phrase can open them; without it they
        are unreadable, to anyone, including us.

        To restore: install eusafe, open it with your 24 words, then
        Settings › Protect › Restore. Choose the app and the day.

        PLEASE DON'T edit or rename files here. Each version is a list
        (<app>/<device>/versions/*.eum) of pieces (<app>/<device>/chunks/*.euc);
        a piece is shared by every version that has it. eusafe itself removes
        what no kept version needs.

        Format, for the record: each file is "EUB1" | nonce[12] | AES-256-GCM
        ciphertext | tag[16], with associated data "EUB1 <keyId> chunk <id>" or
        "EUB1 <keyId> version". The key is HKDF-SHA256 of the phrase's 32 bytes
        (BIP39, English) with salt "eulock/v1" and info "backup-key". A piece's
        plaintext is one byte (0 stored, 1 deflate) and the bytes; a version's
        is JSON listing its pieces in order. Joined, they are a plain tar.
    """.trimIndent() + "\n"
}
