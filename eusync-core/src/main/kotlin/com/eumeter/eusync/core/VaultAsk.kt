package com.eumeter.eusync.core

import com.eumeter.common.VaultCarry

/**
 * EUSAFE'S ASK, ANSWERED ([VaultCarry]; docs/EUSAFE.md §14.11, §14.30): carry its vault now, stop carrying it for a
 * trip or carry it again, send what it shares through rooms now, and how all of that stands. One set of rules for the
 * phone (asked over the family's door, eusync `VaultDoor`) and the computer (asked over the family socket, eusync
 * `DeskVault`): each gives its own store, its own way of starting a run and its own way to eusafe's folder as a
 * [Host], and nothing else differs. Plain Kotlin, so the tests run the answer the apps give (docs/EUSAFE.md §14.31).
 */
class VaultAsk(private val host: Host) {
    /** A surface eusync carries on this device. [carried]: it has storage of its own here (a room kept in place has none). */
    class Room(val key: String, val main: Boolean, val carried: Boolean, val revoked: Boolean = false)

    interface Host {
        fun rooms(): List<Room>
        /** eusafe's whole carry folder for what it shares through rooms; null when eusafe is not here, or lets eusync carry nothing of `with/`. May throw. */
        fun eusafe(): LocalTree?
        /** eusafe is on this device and gave no answer just now: neither open nor closed. */
        fun eusafeSilent(): Boolean = false
        /** eusafe's carry folder for its vault, or null when it is not here or not let through. May throw. */
        fun vault(): LocalTree?
        /** eusync's own keeping of the family's files for apps that are not here. */
        fun elsewhere(): LocalTree
        fun agreed(stateKey: String): Map<String, FileState>
        /** Forget a pass's agreements whole, file and all. */
        fun forget(stateKey: String)
        /** Forget what was agreed about the vault ([VaultPass.forget]) in the record's family agreements, when it was last carried ([vaultAt] is 0 again: "cannot say", never "holds none"), and the vault's paths in the history. */
        fun forgetVault(recordKey: String) {}
        /** Start a whole run of each of these rooms, now (the people pass is never part of a quick sync). */
        fun askRooms(keys: List<String>)
        /** A run asked for with [askRooms] has not ended. */
        fun roomsRunning(): Boolean
        /** Start the vault's own pass, now. */
        fun askVault(recordKey: String)
        fun vaultRunning(): Boolean
        /** The step the vault's pass is at, "" when it is not running. */
        fun vaultLine(): String = ""
        fun vaultAt(recordKey: String): Long
        fun vaultWhy(recordKey: String): String?
        /** Why nothing can be carried right now (no connection), in words; null when it can. */
        fun offline(): String? = null
    }

    private fun record() = host.rooms().firstOrNull { it.main && it.carried }

    /** The rooms with a storage of their own: the ones the people pass carries eusafe's collections through. */
    fun peopleRooms(): List<Room> = host.rooms().filter { !it.main && it.carried }

    /**
     * Is something eusafe shares through one of this device's rooms here and not sent? No network: eusafe's folder by
     * names, sizes and times against each room's agreements. False while eusafe lets eusync carry none of it (nothing
     * of it is eusync's to send). An eusafe that does not answer, and a folder that cannot be read, count as waiting.
     * A room this device was removed from counts too: what waits for it can never be sent from here, and eusafe's
     * Travel must say so and ask, never take it off as if it had been sent (2026-12-22).
     */
    fun peopleWaiting(): Boolean = runCatching {
        if (host.eusafeSilent()) return true
        val eusafe = host.eusafe() ?: return false
        val stats = eusafe.statAll()
        peopleRooms().any { PeoplePass.waiting(stats, it.key, host.agreed(PeoplePass.stateKey(it.key)), md5 = eusafe::md5) }
    }.getOrDefault(true)

    /**
     * TRAVEL TOOK WHAT IS SHARED THROUGH ROOMS OFF THIS DEVICE (docs/EUSAFE.md §14.30): this device does not carry the
     * vault ([VaultPass.LEFT]) and eusafe lets eusync carry nothing of `with/` any more. The people agreements of
     * every room said which collection files this device held (their ids, sizes and times): forgotten, file and all.
     * Nothing is lost by it: back from the trip the pass finds nothing here and brings everything from the room.
     * Asked at LEAVE (eusafe asks once more after it removed the folder) and at every run while both are so. An
     * eusafe that does not answer is not "closed": nothing is forgotten then.
     */
    fun forgetPeople() {
        if (!runCatching { VaultPass.left(host.elsewhere()) }.getOrDefault(false)) return
        if (runCatching { host.eusafeSilent() || host.eusafe() != null }.getOrDefault(true)) return
        for (r in host.rooms()) if (!r.main) host.forget(PeoplePass.stateKey(r.key))
    }

    fun answer(act: String?): VaultCarry.State {
        // eusafe's Travel: this device stops carrying the vault and keeps nothing of it, or carries it again (VaultPass.LEFT)
        if (act == VaultCarry.LEAVE) runCatching { VaultPass.leave(host.elsewhere()); record()?.let { host.forgetVault(it.key) }; forgetPeople() }
        // (once more before it is carried again: a pass that was under way at the leave may have said when it ended)
        if (act == VaultCarry.TAKE) runCatching { record()?.let { host.forgetVault(it.key) }; VaultPass.take(host.elsewhere()) }
        if (act == VaultCarry.CARRY || act == VaultCarry.TAKE) record()?.let { host.askVault(it.key) }
        // eusafe's Travel, before it takes what is shared through rooms off this device: send what waits for them, now
        if (act == VaultCarry.PEOPLE) peopleRooms().filter { !it.revoked }.map { it.key }.takeIf { it.isNotEmpty() }?.let { host.askRooms(it) }
        return state()
    }

    fun state(): VaultCarry.State {
        val offline = host.offline()
        val people = peopleWaiting()
        val room = record() ?: return VaultCarry.State(false, host.roomsRunning() && offline == null, null, 0, people = people)
        val agreed = runCatching { host.agreed(SuitePass.stateKey(room.key)) }.getOrNull()
        val at = host.vaultAt(room.key)
        val left = runCatching { VaultPass.left(host.elsewhere()) }.getOrDefault(false)
        return VaultCarry.State(
            carrying = true, running = (host.vaultRunning() || host.roomsRunning()) && offline == null,
            waiting = runCatching { host.vault()?.let { v -> agreed?.let { VaultPass.waiting(v, it) } } }.getOrNull(), at = at,
            why = offline ?: "this device was removed from the record".takeIf { room.revoked } ?: host.vaultWhy(room.key),
            line = host.vaultLine(),
            // (left: what was agreed is forgotten, so this device cannot say)
            stored = agreed?.takeIf { !left }?.let { runCatching { VaultPass.stored(it, at) }.getOrNull() },
            left = runCatching { host.elsewhere().let { VaultPass.left(it) && !VaultPass.keeps(it) } }.getOrDefault(false),
            people = people,
        )
    }
}
