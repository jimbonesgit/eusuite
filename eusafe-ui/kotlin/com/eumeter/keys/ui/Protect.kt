package com.eumeter.keys.ui

import com.eumeter.common.EuApps
import com.eumeter.common.TarIn
import com.eumeter.keys.core.protect.BackupStore
import com.eumeter.keys.core.protect.BackupVersion
import com.eumeter.keys.core.protect.Keep
import com.eumeter.keys.core.protect.ProtectKeys
import com.eumeter.keys.core.protect.ProtectState
import com.eumeter.keys.core.protect.Protector
import java.io.InputStream
import java.io.OutputStream
import java.time.ZoneId

/**
 * What the phone and the desktop each provide for eusafe › Protect
 * (docs/EUSAFE_PROTECT.md). Everything else — the list, the rules, sealing,
 * versions, restore — is shared ([ProtectRunner], [ProtectPage]).
 */
interface ProtectPlatform {
    /** "this phone" / "this computer"'s name as backups record it (shown when restoring elsewhere). */
    val deviceName: String

    /** The family apps installed here (never eusafe itself: its vault is already sealed and carried). */
    fun installed(): List<EuApps.App>

    /**
     * What [app] offers through its family door now; null when it can't be
     * asked now (on the desktop, an app that isn't running). Never prompts the app.
     */
    fun offers(app: EuApps.App): Set<String>?

    /** [app]'s backup as a stream; null stream with a plain reason when it can't be had. */
    fun openBackup(app: EuApps.App): Fetched

    /** Hands a backup to [app] through its door; returns the app's own sentence, or throws why not. */
    fun restoreInto(app: EuApps.App, write: (OutputStream) -> Unit): String

    /** eusafe's carry folder's `backups/`, which eusync carries as eusuite/eulock/backups. Its label is "eusync". */
    fun carryStore(): BackupStore
    /** Turning carrying on/off (the phone's EuCarry switch; the desktop has nothing to switch). */
    fun setCarry(on: Boolean) {}
    /** How the carry folder is named to the person. */
    val carryWhere: String get() = "eusync (eusuite/eulock/backups)"

    /** The `backups/` folder inside a picked folder; null when it can't be reached now. */
    fun folderStore(ref: String): BackupStore?

    /** A NEW, EMPTY folder to restore eumeter's record into; null when it isn't empty or can't be written. */
    fun emptyFolder(ref: String): TreeSink?

    fun loadState(): String?
    fun saveState(text: String)
    /** The backup keys, kept privately on this device so backups run while the vault is locked. */
    fun loadKeys(): ByteArray?
    fun saveKeys(bytes: ByteArray?)

    /**
     * SEALED CARRY (docs/EUSAFE_PROTECT.md, P4; eu-common SealedCarry): at an unlock, each family app that asks for
     * its carry key (its hello offers [com.eumeter.common.SealedCarry.WANTED]) is handed its own, and only its
     * own, key: app name → 32 bytes, derived from the words just opened. Nothing is kept by eusafe; an app that
     * isn't there now is handed it at a later unlock. Returns the apps handed one.
     */
    fun handCarryKeys(keys: Map<String, ByteArray>): List<String> = keys.mapNotNull { (name, key) ->
        val app = EuApps.byName(name) ?: return@mapNotNull null
        // only an app that says it wants one now, and only through its own door (the phone's signature-only seam,
        // the computer's socket in the person's own runtime folder)
        // (or holds one: handed again, so a key follows the words; the app keeps the one it has when it is the same)
        val said = offers(app).orEmpty()
        if (com.eumeter.common.SealedCarry.WANTED !in said && com.eumeter.common.SealedCarry.HAS !in said) null
        else name.takeIf { runCatching { giveCarryKey(app, key) }.getOrDefault(false) }
    }

    /** Hands [app] its carry key through its family door ([com.eumeter.common.SealedCarry.KEY_IN]); true when it took it. */
    fun giveCarryKey(app: EuApps.App, key: ByteArray): Boolean = false

    class Fetched(val stream: InputStream?, val why: String?)
}

/** Somewhere a restored record is written file by file. */
interface TreeSink {
    val label: String
    fun write(path: String, input: InputStream)
}

/**
 * THE RULES OF PROTECTING, without any screen: which apps are due, running
 * each backup into every destination, saying how it went, listing versions
 * and restoring. Used by the Protect page and by the phone's background job.
 * One run at a time (synchronized): a backup is never raced by another.
 */
class ProtectRunner(val platform: ProtectPlatform, private val clock: () -> Long = System::currentTimeMillis, private val zone: () -> ZoneId = ZoneId::systemDefault) {

    @Volatile var state: ProtectState = ProtectState.parse(platform.loadState()); private set
    @Volatile var running: String? = null; private set

    fun reload() { state = ProtectState.parse(platform.loadState()) }

    @Synchronized
    fun update(f: (ProtectState) -> ProtectState) {
        state = f(ProtectState.parse(platform.loadState()))
        platform.saveState(state.toJson())
    }

    fun keys(): ProtectKeys? = platform.loadKeys()?.let(ProtectKeys::import)

    /** The device id under which this device's backups are filed (eusafe's own device id). */
    var deviceId: String = ""

    private fun stores(s: ProtectState): List<BackupStore> = buildList {
        if (s.folderRef.isNotEmpty()) platform.folderStore(s.folderRef)?.let { add(it) }
        if (s.carry) add(platform.carryStore())
    }

    fun whereWords(s: ProtectState = state): String = listOfNotNull(
        s.folderLabel.takeIf { s.folderRef.isNotEmpty() }, if (s.carry) "eusync" else null,
    ).joinToString(" and ")

    /** Every app switched on and due today. Returns the apps that failed. */
    @Synchronized
    fun runDue(): List<String> {
        reload()
        val s = state
        val failed = ArrayList<String>()
        for ((name, a) in s.apps) if (a.on && s.due(name, clock(), zone())) {
            val app = EuApps.byName(name) ?: continue
            if (!protect(app)) failed += name
        }
        return failed
    }

    /** Backs [app] up now into every destination. False on failure, which is kept for the row to say. */
    @Synchronized
    fun protect(app: EuApps.App): Boolean {
        val now = clock()
        fun fail(why: String): Boolean {
            update { it.with(app.name) { a -> a.copy(lastError = why, lastErrorAt = now, errorShown = false) } }
            return false
        }
        val keys = keys() ?: return fail("eusafe needs to be unlocked once to start protecting")
        val s = ProtectState.parse(platform.loadState())
        if (!s.hasDestination()) return fail("no place chosen for backups")
        val stores = stores(s)
        if (stores.isEmpty()) return fail("${s.folderLabel} can't be reached")
        if (deviceId.isEmpty()) return fail("this device has no eusafe vault yet")
        running = app.name
        try {
            val got = platform.openBackup(app)
            val stream = got.stream ?: return fail(got.why ?: "${app.name} didn't hand over its backup")
            val outcome = stream.use { Protector(keys, clock = clock).backup(app.name, deviceId, platform.deviceName, it, stores, s.keep, zone()) }
            val okWhere = outcome.results.filter { it.ok }.joinToString(" and ") { if (it.store.label == "eusync") "eusync" else s.folderLabel.ifEmpty { it.store.label } }
            val bad = outcome.results.filter { !it.ok }
            update { st -> st.with(app.name) { a ->
                if (outcome.anyOk) a.copy(lastOk = now, lastWhere = okWhere, lastSize = outcome.size,
                    lastError = bad.joinToString("; ") { "${it.store.label}: ${it.error}" }, lastErrorAt = if (bad.isEmpty()) 0 else now, errorShown = bad.isEmpty())
                else a.copy(lastError = bad.joinToString("; ") { "${it.store.label}: ${it.error}" }, lastErrorAt = now, errorShown = false)
            } }
            return outcome.allOk
        } catch (e: Exception) {
            return fail(e.message ?: e.javaClass.simpleName)
        } finally { running = null; keys.wipe() }
    }

    /** Sources a restore can read from: the picked folder and the carry folder. */
    fun sources(): List<BackupStore> = stores(state.copy(carry = true))

    fun versions(keys: ProtectKeys, store: BackupStore, app: String): Protector.Listing = Protector(keys).versions(store, app)

    fun apps(keys: ProtectKeys, store: BackupStore): List<String> = Protector(keys).apps(store)

    /**
     * Restores [v]. eumeter's record goes into [into], a new empty folder,
     * never over the live one; every other app is handed it through its door.
     * Returns one sentence for the person.
     */
    fun restore(keys: ProtectKeys, store: BackupStore, v: BackupVersion, into: TreeSink?): String {
        val p = Protector(keys)
        if (v.app == EuApps.EUMETER.name) {
            val sink = into ?: throw java.io.IOException("choose a new, empty folder for the record")
            // through a pipe: pieces are checked as they come, files written as they finish
            val pipeIn = java.io.PipedInputStream(1 shl 16)
            val pipeOut = java.io.PipedOutputStream(pipeIn)
            var err: Throwable? = null
            val t = Thread({ try { pipeOut.use { p.restore(store, v, it) } } catch (e: Throwable) { err = e; runCatching { pipeOut.close() } } }, "eusafe-restore")
            t.start()
            var n = 0
            try {
                val tar = TarIn(pipeIn)
                while (true) { val e = tar.next() ?: break; sink.write(e.path, e.data); n++ }
            } catch (e: Exception) { runCatching { pipeIn.close() }; t.join(); throw (err as? Exception) ?: e }
            t.join()
            err?.let { throw it }
            return "$n files restored into ${sink.label}. In eumeter, choose that folder (Settings › Folder) to use it."
        }
        val app = EuApps.byName(v.app) ?: throw java.io.IOException("unknown app ${v.app}")
        return platform.restoreInto(app) { out -> p.restore(store, v, out) }
    }

    companion object {
        /** What can be protected: everything installed except the networked carrier's secrets (eusync, later). */
        fun rowsFor(installed: List<EuApps.App>, state: ProtectState): List<EuApps.App> {
            val newOnes = state.newOnes(installed.map { it.name }).toSet()
            return installed.sortedWith(compareBy<EuApps.App> { it.name !in newOnes }.thenBy { EuApps.ALL.indexOf(it) })
        }
        val KEEP_CHOICES = listOf(Keep(7, 4, 12), Keep(14, 8, 24), Keep(3, 2, 6))
    }
}
