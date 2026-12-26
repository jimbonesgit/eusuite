package com.eumeter.keys.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.EuTar
import com.eumeter.common.SafeFile
import com.eumeter.desk.DeskBackup
import com.eumeter.desk.FamilySocket
import com.eumeter.keys.core.protect.BackupLayout
import com.eumeter.keys.core.protect.BackupStore
import com.eumeter.keys.core.protect.DirStore
import com.eumeter.keys.ui.ProtectPlatform
import com.eumeter.keys.ui.TreeSink
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * eusafe › Protect on the desktop (docs/EUSAFE_PROTECT.md). Its own files:
 *
 *   ~/.local/share/eusafe/protect.json     what is switched on, how each run went
 *   ~/.local/share/eusafe/protect.key      the backup keys (0600) — they open backups, never the vault
 *   ~/.local/share/eusafe/carry/backups/   carried by eusync as eusuite/eulock/backups (EUSUITE.md)
 *
 * Apps are asked over their family sockets, so only RUNNING apps can be
 * backed up; one that isn't running is said so on its row and tried again
 * later. [askApp] stands in for the socket in tests.
 */
class DesktopProtect(
    private val dataDir: File,
    private val askApp: (EuApps.App, JSONObject, Long) -> JSONObject? = { a, r, t -> FamilySocket.ask(a, r, t) },
    private val isInstalled: (EuApps.App) -> Boolean = ::installedHere,
    private val workRoot: File = DeskBackup.workRoot(),
) : ProtectPlatform {

    override val deviceName: String =
        runCatching { File("/etc/hostname").readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() } ?: "computer"

    override fun installed(): List<EuApps.App> =
        EuApps.WITH_DOOR.filter { it != EuApps.EUSAFE && it.desktopProgram != null && isInstalled(it) }

    override fun offers(app: EuApps.App): Set<String>? =
        askApp(app, JSONObject().put("op", "hello"), 800)?.optJSONArray("offers")?.let { a -> List(a.length()) { a.getString(it) }.toSet() }

    /** Sealed carry (P4): the app's own key, to its own socket in the person's runtime folder (0700), to that app alone. */
    override fun giveCarryKey(app: EuApps.App, key: ByteArray): Boolean =
        askApp(app, JSONObject().put("op", com.eumeter.common.SealedCarry.KEY_IN).put("key", java.util.Base64.getEncoder().encodeToString(key)), 1500)?.optBoolean("ok") == true

    override fun openBackup(app: EuApps.App): ProtectPlatform.Fetched {
        val f = DeskBackup.fetch(app, root = workRoot) { r, t -> askApp(app, r, t) }
        return ProtectPlatform.Fetched(f.stream, f.why)
    }

    override fun restoreInto(app: EuApps.App, write: (OutputStream) -> Unit): String =
        DeskBackup.restore(app, write, root = workRoot) { r, t -> askApp(app, r, t) }

    override fun carryStore(): BackupStore = DirStore(File(dataDir, "carry/${BackupLayout.DIR}").also { it.mkdirs() }, "eusync")

    override fun folderStore(ref: String): BackupStore? {
        val picked = File(ref)
        if (!picked.isDirectory || isRecord(picked)) return null
        val dir = if (picked.name == BackupLayout.DIR) picked else File(picked, BackupLayout.DIR)
        return runCatching { dir.mkdirs(); check(dir.canWrite()); DirStore(dir, picked.path.replace(System.getProperty("user.home"), "~")) }.getOrNull()
    }

    /** Never eumeter's record folder: backups inside the live record would be carried and walked as record files. */
    private fun isRecord(f: File): Boolean =
        File(f, "data.json").isFile || com.eumeter.desk.EumeterDesktop.folder()?.let { File(it).canonicalPath == f.canonicalPath } == true

    override fun emptyFolder(ref: String): TreeSink? {
        val root = File(ref)
        if (!root.isDirectory || root.listFiles()?.isNotEmpty() != false || !root.canWrite()) return null
        // WHAT A BACKUP GIVES BACK IS THE OWNER'S ALONE (2026-12-25, the fifth read's finding 14): the folder, every
        // folder made in it and every file are made closed to others (0700 / 0600) BEFORE anything is written, where
        // they used to be made as the account's umask has it, readable by every account of the computer on most.
        // The person opens them to others afterwards if they mean to. A folder that cannot be closed is not written to.
        if (!ownerOnly(root, true)) return null
        return object : TreeSink {
            override val label = root.path.replace(System.getProperty("user.home"), "~")
            override fun write(path: String, input: InputStream) {
                if (!EuTar.safePath(path)) throw IOException("an unsafe path in the backup: $path")
                val f = File(root, path)
                generateSequence(f.parentFile) { it.parentFile }.takeWhile { it != root && it.path.startsWith(root.path) }.toList().asReversed().forEach { d ->
                    if (!d.isDirectory) { if (!d.mkdir()) throw IOException("a folder could not be made: $path"); ownerOnly(d, true) }
                }
                if (f.exists()) f.delete()
                runCatching { java.nio.file.Files.createFile(f.toPath(), java.nio.file.attribute.PosixFilePermissions.asFileAttribute(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"))) }
                    .onFailure { if (it is UnsupportedOperationException) { f.createNewFile(); ownerOnly(f, false) } else throw it }
                f.outputStream().buffered(64 * 1024).use { input.copyTo(it) }
            }
        }
    }

    private fun ownerOnly(f: File, dir: Boolean): Boolean = runCatching {
        java.nio.file.Files.setPosixFilePermissions(f.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString(if (dir) "rwx------" else "rw-------")); true
    }.getOrElse { it is UnsupportedOperationException }

    private val stateFile get() = File(dataDir, "protect.json")
    private val keyFile get() = File(dataDir, "protect.key")

    override fun loadState(): String? = stateFile.takeIf { it.isFile }?.readText()
    override fun saveState(text: String) { dataDir.mkdirs(); SafeFile.writeText(stateFile, text, ownerOnly = true) }
    override fun loadKeys(): ByteArray? = keyFile.takeIf { it.isFile }?.readBytes()
    override fun saveKeys(bytes: ByteArray?) {
        if (bytes == null) { keyFile.delete(); return }
        dataDir.mkdirs(); SafeFile.write(keyFile, bytes, ownerOnly = true)
    }

    companion object {
        /** A family program is installed when it is laid where the family lays programs (eu-desk FamilyOpen.program), is on the PATH, or answers on its socket. */
        fun installedHere(app: EuApps.App): Boolean {
            val prog = app.desktopProgram ?: return false
            if (com.eumeter.desk.FamilyOpen.program(prog) != null || File("/opt/$prog").isDirectory) return true
            if (System.getenv("PATH").orEmpty().split(':').any { it.isNotEmpty() && File(it, prog).canExecute() }) return true
            return FamilySocket.isRunning(app.name, 300)
        }
    }
}
