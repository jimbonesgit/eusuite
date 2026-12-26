package com.eumeter.keys

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.eumeter.common.EuApps
import com.eumeter.common.EuTar
import com.eumeter.keys.core.protect.BackupLayout
import com.eumeter.keys.core.protect.BackupStore
import com.eumeter.keys.core.protect.DirStore
import com.eumeter.keys.ui.ProtectPlatform
import com.eumeter.keys.ui.TreeSink
import com.eumeter.seam.EuBackup
import com.eumeter.seam.EuCarry
import com.eumeter.seam.EuSeam
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * eusafe › Protect on the phone (docs/EUSAFE_PROTECT.md). Its own files:
 *
 *   files/protect.json      what is switched on, how each run went
 *   files/protect.key       the backup keys, sealed by an Android keystore key that needs NO
 *                           fingerprint (backups run while eusafe is locked); they open backups, never the vault
 *   files/carry/backups/    eusafe's carry folder (EuCarry), which eusync carries as eusuite/eulock/backups
 *
 * Apps are asked over their family doors (EuSeam hello; EuBackup's pipe),
 * which never shows anything in them.
 */
class AndroidProtect(context: Context) : ProtectPlatform {
    private val ctx = context.applicationContext

    override val deviceName: String =
        android.provider.Settings.Global.getString(ctx.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
            ?: android.os.Build.MODEL ?: "phone"

    override fun installed(): List<EuApps.App> =
        EuApps.WITH_DOOR.filter { it != EuApps.EUSAFE && it.androidPackage != null && EuSeam.installed(ctx, it) }

    override fun offers(app: EuApps.App): Set<String>? = EuSeam.hello(ctx, app)?.offers?.toSet()

    /** Sealed carry (P4): the app's own key, through its family door (eu-seam: family-signed apps only), to that app alone. */
    override fun giveCarryKey(app: EuApps.App, key: ByteArray): Boolean {
        // the door that answers must be the family app's own: its package, signed as eusafe is. An app squatting the
        // authority while the real one is not installed (Android keeps authorities unique, not reserved) gets nothing.
        // (EuSeam.call checks it for every call now; said here too, as this hands a key)
        if (!EuSeam.isFamilyDoor(ctx, app)) return false
        return EuSeam.call(ctx, app, com.eumeter.common.SealedCarry.KEY_IN, null, android.os.Bundle().apply { putByteArray("key", key) })?.getBoolean("ok") == true
    }

    override fun openBackup(app: EuApps.App): ProtectPlatform.Fetched {
        val s = EuBackup.openBackup(ctx, app)
        return ProtectPlatform.Fetched(s, if (s == null) "${app.name} didn't answer (is it set up?)" else null)
    }

    override fun restoreInto(app: EuApps.App, write: (OutputStream) -> Unit): String = EuBackup.restoreInto(ctx, app, write)

    override fun carryStore(): BackupStore = DirStore(File(EuCarry.root(ctx), BackupLayout.DIR).also { it.mkdirs() }, "eusync")

    override fun setCarry(on: Boolean) = CarryWants.set(ctx, CarryWants.PROTECT, on)

    override fun folderStore(ref: String): BackupStore? = runCatching {
        val tree = Uri.parse(ref)
        val s = SafTree(ctx, tree)
        val top = s.children(s.rootId)
        if ("data.json" in top) return null   // eumeter's record: backups never go inside the live record
        val dir = if (s.name(s.rootId) == BackupLayout.DIR) s.rootId else top[BackupLayout.DIR] ?: s.mkdir(s.rootId, BackupLayout.DIR)
        SafStore(s, dir, s.name(s.rootId) ?: "your folder")
    }.getOrNull()

    override fun emptyFolder(ref: String): TreeSink? = runCatching {
        val s = SafTree(ctx, Uri.parse(ref))
        if (s.children(s.rootId).isNotEmpty()) return null
        object : TreeSink {
            override val label = s.name(s.rootId) ?: "the folder"
            override fun write(path: String, input: InputStream) {
                if (!EuTar.safePath(path)) throw IOException("an unsafe path in the backup: $path")
                var dir = s.rootId
                val parts = path.split('/')
                for (d in parts.dropLast(1)) dir = s.children(dir)[d] ?: s.mkdir(dir, d)
                s.writeStream(dir, parts.last()) { out -> input.copyTo(out) }
            }
        }
    }.getOrNull()

    private val stateFile get() = AtomicFile(File(ctx.filesDir, "protect.json"))
    private val keyFile get() = AtomicFile(File(ctx.filesDir, "protect.key"))

    override fun loadState(): String? = runCatching { stateFile.readFully().toString(Charsets.UTF_8) }.getOrNull()
    override fun saveState(text: String) = write(stateFile, text.toByteArray())

    override fun loadKeys(): ByteArray? = runCatching {
        val blob = keyFile.readFully()
        val key = keystore().getKey(ALIAS, null) as SecretKey
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, 12)); doFinal(blob, 12, blob.size - 12)
        }
    }.getOrNull()

    override fun saveKeys(bytes: ByteArray?) {
        if (bytes == null) { keyFile.delete(); runCatching { keystore().deleteEntry(ALIAS) }; return }
        val ks = keystore()
        val key = (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        write(keyFile, c.iv + c.doFinal(bytes))
    }

    private fun write(f: AtomicFile, b: ByteArray) {
        val out = f.startWrite()
        try { out.write(b); f.finishWrite(out) } catch (e: IOException) { f.failWrite(out); throw e }
    }

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    companion object { const val ALIAS = "eulock.protect" }
}

/**
 * A picked folder through DocumentsContract: one query per folder listing
 * (cached), never a query per file name — a backups folder holds thousands
 * of pieces, and per-name lookups made eumeter's own folder walks O(n²).
 */
class SafTree(private val ctx: Context, private val tree: Uri) {
    val rootId: String = DocumentsContract.getTreeDocumentId(tree)
    private val listings = HashMap<String, MutableMap<String, String>>()

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    fun name(id: String): String? = ctx.contentResolver.query(uri(id), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }

    /** name → document id. */
    @Synchronized
    fun children(dirId: String): Map<String, String> = listings.getOrPut(dirId) {
        val out = HashMap<String, String>()
        ctx.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId),
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(1)?.let { out[it] = c.getString(0) }
        } ?: throw IOException("the folder can't be read")
        out
    }

    @Synchronized
    fun mkdir(parentId: String, name: String): String {
        val u = DocumentsContract.createDocument(ctx.contentResolver, uri(parentId), Document.MIME_TYPE_DIR, name) ?: throw IOException("can't create $name")
        val id = DocumentsContract.getDocumentId(u)
        listings.getOrPut(parentId) { HashMap() }[name] = id
        return id
    }

    /** The length the folder's provider gives for [name], without reading it; -1: not there, or not said. */
    fun size(dirId: String, name: String): Long {
        val id = children(dirId)[name] ?: return -1
        return ctx.contentResolver.query(uri(id), arrayOf(Document.COLUMN_SIZE), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1 } ?: -1
    }

    fun read(dirId: String, name: String): ByteArray? {
        val id = children(dirId)[name] ?: return null
        return ctx.contentResolver.openInputStream(uri(id))?.use { it.readBytes() }
    }

    fun writeStream(dirId: String, name: String, fill: (OutputStream) -> Unit) {
        val existing = children(dirId)[name]
        val u = if (existing != null) uri(existing) else {
            val made = DocumentsContract.createDocument(ctx.contentResolver, uri(dirId), "application/octet-stream", name) ?: throw IOException("can't create $name")
            val id = DocumentsContract.getDocumentId(made)
            if (name(id) != name) { DocumentsContract.deleteDocument(ctx.contentResolver, made); throw IOException("the folder renamed $name") }
            synchronized(this) { listings.getOrPut(dirId) { HashMap() }[name] = id }
            made
        }
        val out = runCatching { ctx.contentResolver.openOutputStream(u, "wt") }.getOrNull() ?: ctx.contentResolver.openOutputStream(u, "w") ?: throw IOException("can't write $name")
        out.use(fill)
    }

    fun delete(dirId: String, name: String): Boolean {
        val id = children(dirId)[name] ?: return false
        val ok = runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, uri(id)) }.getOrDefault(false)
        if (ok) synchronized(this) { listings[dirId]?.remove(name) }
        return ok
    }
}

/** A [BackupStore] in a picked folder's backups/; every write read back by size. */
class SafStore(private val t: SafTree, private val rootId: String, override val label: String) : BackupStore {
    private fun dirId(dir: String, create: Boolean): String? {
        var id = rootId
        if (dir.isEmpty()) return id
        for (part in dir.split('/')) id = t.children(id)[part] ?: if (create) t.mkdir(id, part) else return null
        return id
    }
    private fun split(path: String) = path.substringBeforeLast('/', "") to path.substringAfterLast('/')

    override fun list(dir: String): List<String> = dirId(dir, false)?.let { t.children(it).keys.filter { n -> !n.startsWith(".") }.sorted() }.orEmpty()
    override fun dirs(dir: String): List<String> = list(dir).filter { !it.contains('.') }
    override fun read(path: String): ByteArray? { val (d, n) = split(path); return dirId(d, false)?.let { t.read(it, n) } }
    override fun size(path: String): Long { val (d, n) = split(path); return dirId(d, false)?.let { t.size(it, n) } ?: -1 }
    override fun write(path: String, bytes: ByteArray) {
        val (d, n) = split(path)
        val id = dirId(d, true)!!
        t.writeStream(id, n) { it.write(bytes) }
        if (t.read(id, n)?.size != bytes.size) throw IOException("$n didn't save whole")
    }
    override fun delete(path: String): Boolean { val (d, n) = split(path); return dirId(d, false)?.let { t.delete(it, n) } ?: false }
}
