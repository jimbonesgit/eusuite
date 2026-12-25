package com.eumeter.eusync.desktop

import com.eumeter.common.VaultCarry
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.XdgPaths
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.LocalTree
import com.eumeter.eusync.core.VaultAsk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/**
 * eusafe's ask over the family socket ([VaultCarry]): carry its vault now, and how that stands. The answer is
 * eusync-core's [VaultAsk], the same rules as the phone's and run by the tests; here is only what this computer gives
 * it: its settings ([DeskPrefs]), eusafe's folder ([DeskSuite]), and the two requests the window's runs answer
 * ([SyncManager.serveEusafe]).
 */
object DeskVault {
    /** Asked, and not started yet: said as "running" so the one who asked never sees a gap. */
    @Volatile var asked = 0L
    @Volatile var running = false
    @Volatile var why: String? = null
    @Volatile var line = ""
    /** The same for what eusafe shares through rooms ([VaultCarry.PEOPLE]): asked and not started, and being carried. */
    @Volatile var peopleAsked = 0L
    @Volatile var peopleRunning = false

    /** eusafe asked for its vault to be carried now (the family socket's `vault` op): the nth request. */
    val vaultRequests = MutableStateFlow(0L)
    /** eusafe asked for what it shares through rooms to be carried now ([VaultCarry.PEOPLE]). */
    val peopleRequests = MutableStateFlow(0L)

    private fun elsewhere() = com.eumeter.eusync.core.FileTree(DeskSuite.elsewhereDir(XdgPaths.data).apply { mkdirs() })

    private val ask = VaultAsk(object : VaultAsk.Host {
        override fun rooms(): List<VaultAsk.Room> = DeskPrefs.rooms().map { VaultAsk.Room(it.key, it.kind == "main", it.localDir.isNotBlank()) }
        override fun eusafe(): LocalTree? = DeskSuite.eusafe(XdgPaths.data)
        override fun vault(): LocalTree? = DeskSuite.vault(XdgPaths.data)
        override fun elsewhere(): LocalTree = this@DeskVault.elsewhere()
        override fun agreed(stateKey: String): Map<String, FileState> = DeskPrefs.loadSyncState(stateKey)
        override fun forget(stateKey: String) = DeskPrefs.dropSyncState(stateKey)
        override fun forgetVault(recordKey: String) {
            val key = com.eumeter.eusync.core.SuitePass.stateKey(recordKey); val state = DeskPrefs.loadSyncState(key)
            if (com.eumeter.eusync.core.VaultPass.forget(state)) DeskPrefs.saveSyncState(key, state)
            DeskPrefs.setVaultAt(recordKey, 0L); DeskPrefs.forgetHistoryPaths(com.eumeter.eusync.core.VaultPass::isVault)
        }
        override fun askRooms(keys: List<String>) { peopleAsked = System.currentTimeMillis(); peopleRequests.update { it + 1 } }
        override fun roomsRunning(): Boolean = peopleRunning || peopleAsked > 0
        override fun askVault(recordKey: String) = synchronized(this@DeskVault) { asked = System.currentTimeMillis(); why = null; vaultRequests.update { it + 1 } }
        override fun vaultRunning(): Boolean = running || asked > 0
        override fun vaultLine(): String = line
        override fun vaultAt(recordKey: String): Long = DeskPrefs.vaultAt(recordKey)
        override fun vaultWhy(recordKey: String): String? = why
    })

    /**
     * The run for the [nth] request ended, however it ended (also one that never started: no connection, no record).
     * Only while no later request waits: that one is still "asked", so the one who asked sees no gap before its run.
     */
    fun vaultDone(nth: Long) = synchronized(this) { if (vaultRequests.value == nth) asked = 0L }

    fun answer(req: JSONObject): JSONObject = FamilySocket.ok().put("state", ask.answer(req.optString("act")).toJson())

    /** Travel took what is shared through rooms off this computer: the people agreements go ([VaultAsk.forgetPeople]). */
    fun forgetPeople() = ask.forgetPeople()

    /** The rooms with a storage of their own: the ones the people pass carries eusafe's collections through. */
    internal fun peopleRooms(): List<DeskPrefs.Room> = ask.peopleRooms().map { it.key }.toSet().let { keys -> DeskPrefs.rooms().filter { it.key in keys } }

    /** Is something eusafe shares through one of this computer's rooms here and not sent ([VaultAsk.peopleWaiting])? */
    fun peopleWaiting(): Boolean = ask.peopleWaiting()

    fun state(): VaultCarry.State = ask.state()
}
