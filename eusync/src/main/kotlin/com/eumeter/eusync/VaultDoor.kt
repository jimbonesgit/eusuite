package com.eumeter.eusync

import android.content.Context
import com.eumeter.common.VaultCarry
import com.eumeter.eusync.core.SuitePass
import com.eumeter.eusync.core.VaultPass

/** eusafe's ask over the family's door ([VaultCarry]): carry its vault now, and how that stands. Called on a binder thread. */
object VaultDoor {
    fun answer(ctx: Context, act: String?): VaultCarry.State {
        val store = EusyncStore.get(ctx)
        // eusafe's Travel, before it takes what is shared through rooms off this phone: send what waits for them, now.
        // A whole run of each such room (the people pass is never part of a pressed quick sync).
        val rooms = store.rooms().filter { it.kind != "main" && it.mirrored && store.revoked(it.key) == null }
        if (act == VaultCarry.PEOPLE) for (r in rooms) EusyncWorker.syncRoomNow(ctx.applicationContext, r.key, thorough = true)
        // Is something eusafe shares through a room here and not sent? eusafe's door closed: nothing of it is eusync's to
        // send. An eusafe that does not answer counts as waiting.
        val people = runCatching {
            val eusafe = SeamCarryPort.eusafe(ctx) ?: return@runCatching false
            val stats = eusafe.statAll()
            rooms.any { com.eumeter.eusync.core.PeoplePass.waiting(stats, it.key, store.loadSyncState(com.eumeter.eusync.core.PeoplePass.stateKey(it.key))) }
        }.getOrDefault(true)
        val peopleRunning = rooms.any { EusyncWorker.roomPending(ctx, it.key) }
        val room = store.rooms().firstOrNull { it.kind == "main" && it.mirrored } ?: return VaultCarry.State(false, peopleRunning && Net.problem(ctx, background = true) == null, null, 0, people = people)
        // eusafe's Travel: this phone stops carrying the vault and keeps nothing of it, or carries it again (VaultPass.LEFT)
        val elsewhere = com.eumeter.eusync.core.FileTree(java.io.File(ctx.filesDir, RoomSync.SUITE_ELSEWHERE_DIR).apply { mkdirs() })
        if (act == VaultCarry.LEAVE) runCatching { VaultPass.leave(elsewhere); RoomSync.forgetPeople(ctx.applicationContext) }
        if (act == VaultCarry.TAKE) runCatching { VaultPass.take(elsewhere) }
        if (act == VaultCarry.CARRY || act == VaultCarry.TAKE) EusyncWorker.vaultNow(ctx.applicationContext, room.key)
        val waiting = runCatching { SeamCarryPort.vault(ctx)?.let { VaultPass.waiting(it, store.loadSyncState(SuitePass.stateKey(room.key))) } }.getOrNull()
        val running = RoomSync.vaultRunning || EusyncWorker.vaultPending(ctx)
        val offline = Net.problem(ctx, background = true)
        return VaultCarry.State(
            carrying = true, running = (running || peopleRunning) && offline == null, waiting = waiting, at = store.vaultAt(room.key),
            why = offline ?: store.revoked(room.key)?.let { "this device was removed from the record" } ?: store.vaultWhy(room.key),
            line = if (RoomSync.vaultRunning) RoomSync.lastStep else "",
            stored = runCatching { VaultPass.stored(store.loadSyncState(SuitePass.stateKey(room.key)), store.vaultAt(room.key)) }.getOrNull(),
            left = runCatching { VaultPass.left(elsewhere) && !VaultPass.keeps(elsewhere) }.getOrDefault(false),
            people = people,
        )
    }
}
