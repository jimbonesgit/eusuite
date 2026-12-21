package com.eumeter.eusync

import android.content.Context
import com.eumeter.common.VaultCarry
import com.eumeter.eusync.core.SuitePass
import com.eumeter.eusync.core.VaultPass

/** eusafe's ask over the family's door ([VaultCarry]): carry its vault now, and how that stands. Called on a binder thread. */
object VaultDoor {
    fun answer(ctx: Context, act: String?): VaultCarry.State {
        val store = EusyncStore.get(ctx)
        val room = store.rooms().firstOrNull { it.kind == "main" && it.mirrored } ?: return VaultCarry.State(false, false, null, 0)
        if (act == VaultCarry.CARRY) EusyncWorker.vaultNow(ctx.applicationContext, room.key)
        val waiting = runCatching { SeamCarryPort.vault(ctx)?.let { VaultPass.waiting(it, store.loadSyncState(SuitePass.stateKey(room.key))) } }.getOrNull()
        val running = RoomSync.vaultRunning || EusyncWorker.vaultPending(ctx)
        val offline = Net.problem(ctx, background = true)
        return VaultCarry.State(
            carrying = true, running = running && offline == null, waiting = waiting, at = store.vaultAt(room.key),
            why = offline ?: store.revoked(room.key)?.let { "this device was removed from the record" } ?: store.vaultWhy(room.key),
            line = if (RoomSync.vaultRunning) RoomSync.currentOp.substringAfter(" \u2014 ", "") else "",
            stored = runCatching { VaultPass.stored(store.loadSyncState(SuitePass.stateKey(room.key)), store.vaultAt(room.key)) }.getOrNull(),
        )
    }
}
