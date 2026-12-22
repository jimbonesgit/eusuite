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

    private fun elsewhere() = com.eumeter.eusync.core.FileTree(DeskSuite.elsewhereDir(XdgPaths.data).apply { mkdirs() })

    fun answer(req: JSONObject): JSONObject {
        // eusafe's Travel: this computer stops carrying the vault and keeps nothing of it, or carries it again (VaultPass.LEFT)
        val act = req.optString("act")
        if (act == VaultCarry.LEAVE) runCatching { VaultPass.leave(elsewhere()) }
        if (act == VaultCarry.TAKE) runCatching { VaultPass.take(elsewhere()) }
        if ((act == VaultCarry.CARRY || act == VaultCarry.TAKE) && main() != null) { asked = System.currentTimeMillis(); why = null; vaultRequests.update { it + 1 } }
        return FamilySocket.ok().put("state", state().toJson())
    }

    private fun main() = DeskPrefs.rooms().firstOrNull { it.kind == "main" && it.localDir.isNotBlank() }

    fun state(): VaultCarry.State {
        val room = main() ?: return VaultCarry.State(false, false, null, 0)
        val waiting = DeskSuite.vault(XdgPaths.data)?.let { VaultPass.waiting(it, DeskPrefs.loadSyncState(SuitePass.stateKey(room.key))) }
        val stored = runCatching { VaultPass.stored(DeskPrefs.loadSyncState(SuitePass.stateKey(room.key)), DeskPrefs.vaultAt(room.key)) }.getOrNull()
        val left = runCatching { elsewhere().let { VaultPass.left(it) && !VaultPass.keeps(it) } }.getOrDefault(false)
        return VaultCarry.State(true, running || asked > 0, waiting, DeskPrefs.vaultAt(room.key), why, line, stored, left)
    }
}
