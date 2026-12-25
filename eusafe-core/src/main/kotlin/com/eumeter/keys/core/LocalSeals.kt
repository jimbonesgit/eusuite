package com.eumeter.keys.core

/**
 * HOW FAR EACH FILE A DEVICE SEALS HAS COUNTED, KEPT INSIDE THE VAULT (2026-12-25, the fifth read's finding 5;
 * docs/EUSAFE.md §14.49).
 *
 * A computer keeps a few things outside the vault and in clear, which any program of the account can write: which
 * browsers may fill, the switches of the SSH agent and the terminal command, how long until it locks, whether the
 * known-breach check is on. Each is sealed with a MAC only the open vault can make ([VaultKeys.localMac]). The seal
 * alone said "eusafe wrote this once": an OLDER file with its own good seal, put back, was believed, and brought
 * back a browser the person had removed and switches they had turned off.
 *
 * So each sealed text carries the device it was written on and a count that goes up by one with every writing, and
 * the last count is kept here, inside the vault, where a program that only writes files cannot change it: a file
 * whose count is lower than the vault's is an older one and is not believed, and a file sealed on another device is
 * not this device's. (Whoever can put back BOTH an old file and the vault's own files of the same day puts back the
 * whole of an earlier eusafe; nothing kept on the same disk can tell that from the truth.)
 *
 * Kept as one entry per device, of a kind of eusafe's own like a site's settings ("seals", uid "seals-<device>"),
 * never listed, exported or shared: one field per sealed file ([label] to its count). It holds nothing of the
 * person's.
 */
object LocalSeals {
    const val KIND = "seals"
    fun uid(deviceId: String) = "seals-$deviceId"

    private fun entry(state: VaultState, deviceId: String): EntryVersion? =
        state.own(uid(deviceId))?.takeIf { !it.deleted }?.current?.takeIf { it.kind == KIND }

    /** The last count kept for [label] on [deviceId]; 0 where none ever was. */
    fun last(state: VaultState, deviceId: String, label: String): Long =
        entry(state, deviceId)?.field(label)?.takeIf { it.length in 1..18 && it.all(Char::isDigit) }?.toLongOrNull() ?: 0L

    /** Keeps [n] for [label] where it is higher than what is kept; true when it was written. Never lowers a count. */
    fun raise(s: VaultSession, label: String, n: Long): Boolean {
        if (n <= last(s.state, s.deviceId, label)) return false
        val before = entry(s.state, s.deviceId)?.fields.orEmpty().filter { it.name != label }
        s.save(uid(s.deviceId), EntryDraft(kind = KIND, title = "What this device seals", fields = before + EntryVersion.Field(label, n.toString(), false)))
        return true
    }
}
