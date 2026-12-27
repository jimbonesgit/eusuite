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
 * Kept as one entry per device (uid "seals-<device>"), never listed, exported or shared: one field per sealed file
 * ([label] to its count). It holds nothing of the person's. ITS KIND IS THE BREACH CHECK'S (2026-12-26, the eighth read's
 * finding 4): the released eusafe passes over that kind everywhere, and took a kind of its own ("seals", written for a
 * day and never released) for an entry a newer eusafe made, and showed it among the person's. What it is, is said by
 * its id, which only the vault can write ([Sharing.reserved]).
 */
object LocalSeals {
    /** The kind first written, still read. */
    const val KIND = "seals"
    private const val PREFIX = "seals-"
    fun uid(deviceId: String) = "$PREFIX$deviceId"
    fun isOne(uid: String) = uid.startsWith(PREFIX)


    private fun labels(state: VaultState, deviceId: String): List<String> = state.own(uid(deviceId))?.versions.orEmpty().flatMap { it.fields }.map { it.name }.distinct()
    private fun count(v: EntryVersion, label: String): Long = v.field(label).takeIf { it.length in 1..18 && it.all(Char::isDigit) }?.toLongOrNull() ?: 0L

    /**
     * The last count kept for [label] on [deviceId]; 0 where none ever was. THE HIGHEST ANY VERSION SAYS, not what the
     * newest says (2026-12-26, the ninth read's finding 2): two eusafes on one computer each wrote every count from what it
     * had read itself, the later put the other's back to what it was, and an older sealed file was believed again.
     */
    fun last(state: VaultState, deviceId: String, label: String): Long =
        state.own(uid(deviceId))?.versions.orEmpty().filter { it.kind == KIND || it.kind == Breach.KIND }.maxOfOrNull { count(it, label) } ?: 0L

    /**
     * Whether ANY device of this vault ever counted [label]: a file sealed before there was a count is believed once
     * per vault, not once per device (2026-12-25, the seventh read's finding 7: a computer set up again from the 24
     * words is a new device, and believed a kept old file once more).
     */
    fun ever(state: VaultState, label: String): Boolean =
        state.entries.any { it.share == null && isOne(it.uid) && it.versions.any { v -> v.field(label).isNotEmpty() } }

    /**
     * The vault's count for [label] is [n] now: raised where it was lower. False: the vault could not be written, or it
     * has counted past [n] already. Nothing thrown: "could not" is an answer its callers act on.
     */
    fun reached(s: VaultSession, label: String, n: Long): Boolean =
        runCatching { raise(s, label, n); last(s.state, s.deviceId, label) == n }.getOrDefault(false)

    /**
     * What this device had counted, taken over into the vault as it is cut down for a trip ([VaultSession.travel] takes
     * everything off the device but what was chosen, this entry of eusafe's own with it): without it the vault on the
     * trip has never counted, and every older sealed file passes for a new one (2026-12-25). It says nothing of the
     * person's: a count a file, of this device alone.
     */
    fun carry(from: VaultState, to: VaultSession) {
        for (l in labels(from, to.deviceId)) last(from, to.deviceId, l).takeIf { it > 0 }?.let { reached(to, l, it) }
    }

    /** Keeps [n] for [label] where it is higher than what is kept; true when it was written. Never lowers a count. */
    fun raise(s: VaultSession, label: String, n: Long): Boolean {
        if (n <= last(s.state, s.deviceId, label)) return false
        val names = labels(s.state, s.deviceId).filter { it != label }
        val before = names.map { EntryVersion.Field(it, last(s.state, s.deviceId, it).toString(), false) }
        s.save(uid(s.deviceId), EntryDraft(kind = Breach.KIND, title = "What this device seals", fields = before + EntryVersion.Field(label, n.toString(), false)))
        return true
    }
}
