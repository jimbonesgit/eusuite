package com.eumeter.eusync

import android.content.Context
import com.eumeter.common.EuApps
import com.eumeter.common.VaultCarry
import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.FileTree
import com.eumeter.eusync.core.LocalTree
import com.eumeter.eusync.core.VaultAsk
import com.eumeter.seam.EuSeam

/**
 * eusafe's ask over the family's door ([VaultCarry]): carry its vault now, and how that stands. Called on a binder
 * thread. The answer is eusync-core's [VaultAsk], the same rules as the computer's and run by the tests; here is only
 * what this phone gives it: its store, its work queue, and the way to eusafe through the family's door.
 */
object VaultDoor {
    fun answer(ctx: Context, act: String?): VaultCarry.State = ask(ctx).answer(act)

    fun ask(ctx: Context): VaultAsk = VaultAsk(PhoneHost(ctx.applicationContext))

    private class PhoneHost(private val ctx: Context) : VaultAsk.Host {
        private val store = EusyncStore.get(ctx)
        override fun rooms(): List<VaultAsk.Room> = store.rooms().map { VaultAsk.Room(it.key, it.kind == "main", it.mirrored, store.revoked(it.key) != null) }
        override fun eusafe(): LocalTree? = SeamCarryPort.eusafe(ctx)
        override fun eusafeSilent(): Boolean = EuSeam.installed(ctx, EuApps.EUSAFE) && EuSeam.hello(ctx, EuApps.EUSAFE) == null
        override fun vault(): LocalTree? = SeamCarryPort.vault(ctx)
        override fun elsewhere(): LocalTree = FileTree(java.io.File(ctx.filesDir, RoomSync.SUITE_ELSEWHERE_DIR).apply { mkdirs() })
        override fun agreed(stateKey: String): Map<String, FileState> = store.loadSyncState(stateKey)
        override fun forget(stateKey: String) = store.dropSyncState(stateKey)
        override fun forgetVault(recordKey: String) {
            val key = com.eumeter.eusync.core.SuitePass.stateKey(recordKey); val state = store.loadSyncState(key)
            if (com.eumeter.eusync.core.VaultPass.forget(state)) store.saveSyncState(key, state)
            store.setVault(recordKey, 0L, null); store.forgetHistoryPaths(com.eumeter.eusync.core.VaultPass::isVault)
        }
        // A whole run of each such room (the people pass is never part of a pressed quick sync).
        override fun askRooms(keys: List<String>) { for (k in keys) EusyncWorker.syncRoomNow(ctx, k, thorough = true) }
        override fun roomsRunning(): Boolean = store.rooms().any { it.kind != "main" && it.mirrored && EusyncWorker.roomPending(ctx, it.key) }
        override fun askVault(recordKey: String) = EusyncWorker.vaultNow(ctx, recordKey)
        override fun vaultRunning(): Boolean = RoomSync.vaultRunning || EusyncWorker.vaultPending(ctx)
        override fun vaultLine(): String = if (RoomSync.vaultRunning) RoomSync.lastStep else ""
        override fun vaultAt(recordKey: String): Long = store.vaultAt(recordKey)
        override fun vaultWhy(recordKey: String): String? = store.vaultWhy(recordKey)
        override fun offline(): String? = Net.problem(ctx, background = true)
    }
}
