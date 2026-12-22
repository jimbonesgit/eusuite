package com.eumeter.eusync.desktop

import com.eumeter.common.VaultCarry
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.XdgPaths
import com.eumeter.eusync.core.SuitePass
import com.eumeter.eusync.core.VaultPass
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** eusafe's ask over the family socket ([VaultCarry]): carry its vault now, and how that stands. */
object DeskVault {
    /** Asked, and not started yet: said as "running" so the one who asked never sees a gap. */
    @Volatile var asked = 0L
    @Volatile var running = false
    @Volatile var why: String? = null
    @Volatile var line = ""
    /** The same for what eusafe shares through rooms ([VaultCarry.PEOPLE]): asked and not started, and being carried. */
    @Volatile var peopleAsked = 0L
    @Volatile var peopleRunning = false

    private fun elsewhere() = com.eumeter.eusync.core.FileTree(DeskSuite.elsewhereDir(XdgPaths.data).apply { mkdirs() })

    fun answer(req: JSONObject): JSONObject {
        // eusafe's Travel: this computer stops carrying the vault and keeps nothing of it, or carries it again (VaultPass.LEFT)
        val act = req.optString("act")
        if (act == VaultCarry.LEAVE) runCatching { VaultPass.leave(elsewhere()); forgetPeople() }
        if (act == VaultCarry.TAKE) runCatching { VaultPass.take(elsewhere()) }
        if ((act == VaultCarry.CARRY || act == VaultCarry.TAKE) && main() != null) { asked = System.currentTimeMillis(); why = null; vaultRequests.update { it + 1 } }
        // eusafe's Travel, before it takes what is shared through rooms off this computer: send what waits for them, now
        if (act == VaultCarry.PEOPLE && peopleRooms().isNotEmpty()) { peopleAsked = System.currentTimeMillis(); peopleRequests.update { it + 1 } }
        return FamilySocket.ok().put("state", state().toJson())
    }

    /**
     * TRAVEL TOOK WHAT IS SHARED THROUGH ROOMS OFF THIS COMPUTER (docs/EUSAFE.md §14.30): this computer does not carry
     * the vault ([VaultPass.LEFT]) and eusafe lets eusync carry nothing of `with/` any more. The people agreements of
     * every room said which collection files this computer held (their ids, sizes and times): forgotten, file and all.
     * Nothing is lost by it: back from the trip the pass finds nothing here and brings everything from the room.
     * Asked at LEAVE (eusafe asks once more after it removed the folder) and at every run while both are so.
     */
    fun forgetPeople() {
        if (DeskSuite.eusafe(XdgPaths.data) != null || !runCatching { VaultPass.left(elsewhere()) }.getOrDefault(false)) return
        for (r in DeskPrefs.rooms()) if (r.kind != "main") DeskPrefs.dropSyncState(com.eumeter.eusync.core.PeoplePass.stateKey(r.key))
    }

    /** The rooms with a storage of their own: the ones the people pass carries eusafe's collections through. */
    internal fun peopleRooms() = DeskPrefs.rooms().filter { it.kind != "main" && it.localDir.isNotBlank() }

    /**
     * Is something eusafe shares through one of this computer's rooms here and not sent? No network: eusafe's folder by
     * names, sizes and times against each room's agreements. False while eusafe lets eusync carry none of it (nothing of
     * it is eusync's to send). A folder that cannot be read counts as waiting.
     */
    fun peopleWaiting(): Boolean = runCatching {
        val eusafe = DeskSuite.eusafe(XdgPaths.data) ?: return false
        val stats = eusafe.statAll()
        peopleRooms().any { com.eumeter.eusync.core.PeoplePass.waiting(stats, it.key, DeskPrefs.loadSyncState(com.eumeter.eusync.core.PeoplePass.stateKey(it.key))) }
    }.getOrDefault(true)

    private fun main() = DeskPrefs.rooms().firstOrNull { it.kind == "main" && it.localDir.isNotBlank() }

    fun state(): VaultCarry.State {
        val busyPeople = peopleRunning || peopleAsked > 0
        val room = main() ?: return VaultCarry.State(false, busyPeople, null, 0, people = peopleWaiting())
        val waiting = DeskSuite.vault(XdgPaths.data)?.let { VaultPass.waiting(it, DeskPrefs.loadSyncState(SuitePass.stateKey(room.key))) }
        val stored = runCatching { VaultPass.stored(DeskPrefs.loadSyncState(SuitePass.stateKey(room.key)), DeskPrefs.vaultAt(room.key)) }.getOrNull()
        val left = runCatching { elsewhere().let { VaultPass.left(it) && !VaultPass.keeps(it) } }.getOrDefault(false)
        return VaultCarry.State(true, running || asked > 0 || busyPeople, waiting, DeskPrefs.vaultAt(room.key), why, line, stored, left, people = peopleWaiting())
    }
}
