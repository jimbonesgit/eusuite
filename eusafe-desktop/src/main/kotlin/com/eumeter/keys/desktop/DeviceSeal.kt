package com.eumeter.keys.desktop

import com.eumeter.keys.core.DeviceRecord
import com.eumeter.keys.core.LocalSeals
import com.eumeter.keys.core.VaultSession
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File

/**
 * THE TWO THINGS IN THIS COMPUTER'S RECORD THAT DECIDE SOMETHING FOR SAFETY ARE BELIEVED ONLY UNDER EUSAFE'S SEAL
 * (2026-12-25, the fifth read's finding 6; docs/EUSAFE.md §14.49).
 *
 * `device.json` is a plain file any program of the account can write, also while eusafe is locked or not running.
 * It was believed as written: `breachOn: true` made eusafe hand the first five characters of each password's hash
 * out for the public service, though the person never switched the check on (the one thing in eusafe that reaches
 * the network at all); `lockMinutes: 1000000` meant it never locked by itself. Nothing was said.
 *
 * Now:
 *  - HOW LONG UNTIL IT LOCKS is one of the times the page offers, whatever the file says (eusafe-core
 *    [DeviceRecord.LOCK_CHOICES]: anything else reads as five minutes);
 *  - both values are kept a second time in `device-seal.json` beside the record, with the device, a count and a MAC
 *    only the open vault can make, the count's last value inside the vault ([LocalSeals]), exactly as what is kept
 *    about other programs is ([Bridge.trusted]): one rule for every file this computer seals;
 *  - WHETHER THE KNOWN-BREACH CHECK IS ON is never taken from the record alone. Until the vault has been opened in
 *    this run it is off; opened, it is what the seal says; with no seal that fits, off;
 *  - once looked at, what eusafe believes is in memory and the record on disk is read THROUGH it ([guard]): a file
 *    changed under a running eusafe changes nothing. A change eusafe makes itself (the person, in Settings, with the
 *    vault open) comes back through [saved] and is sealed at once;
 *  - A CHANGE FROM OUTSIDE IS SAID, in eusafe's window, and put back. "Nothing was ever sealed here" is what the VAULT
 *    says (its count is 0), never that the file is not there: with `device-seal.json` deleted, the longest lock time
 *    written from outside was believed without a word (2026-12-25, the seventh read's finding 7). Where no seal fits, the
 *    lock time is the shorter of what the file says and a new device's five minutes, and it is said;
 *  - WHILE THE VAULT CANNOT BE WRITTEN no count can rise, and what is written then could not be told from an older file
 *    later: a shorter time or the check off holds for this run and is said not to outlast it; a longer time or the check
 *    on is not made, and said ([Bridge.trusted] does the same, and says why).
 *
 * The rest of the record is not sealed: the wraps of the passphrase and the PIN open nothing without their secret
 * and a changed one simply does not open; the count of wrong tries can be lowered by whoever can write the file,
 * who can as well copy the file away and try it elsewhere (the cost of a try is the stretching, docs/EUSAFE.md §2).
 */
internal class DeviceSeal(private val dir: File) {
    private class Kept(val lock: Int, val breach: Boolean, val n: Long, val seal: String)

    private val recordFile get() = File(dir, "device.json")
    private val file get() = File(dir, "device-seal.json")

    /** Where what an eusafe from before the seal kept is set aside; the running program sets it. */
    @Volatile internal var before: BeforeUpdate? = null

    /** What eusafe believes of the two, once the open vault was asked in this run; null before. */
    @Volatile var believed: Pair<Int, Boolean>? = null; private set
    /** A change of eusafe's own waits to be sealed. */
    @Volatile private var dirty = false
    /** The record on disk said something else than what is believed (seen at a read). */
    @Volatile private var differed = false
    /** Run after a change of eusafe's own, to seal it (the program gives it; off the caller's thread). */
    @Volatile var sealSoon: () -> Unit = {}

    /** What the two files on disk go on saying where what is believed holds for this run only (the vault could not count it); null: the same. */
    @Volatile private var onDisk: Pair<Int, Boolean>? = null

    /** The record as it is believed: read through what eusafe itself sealed or changed. */
    fun guard(r: DeviceRecord): DeviceRecord {
        val b = believed ?: run { fileSaysOn = r.breachOn; return if (r.breachOn) r.copy(breachOn = false) else r }
        val f = onDisk ?: b
        if (r.lockMinutes != f.first || r.breachOn != f.second) differed = true
        return r.copy(lockMinutes = b.first, breachOn = b.second)
    }

    /** What the record said of the check when last read before the vault was asked: written back as it was ([outgoing]). */
    @Volatile private var fileSaysOn = false

    /**
     * The record as eusafe writes it. Before the vault was asked in this run eusafe reads the check as off whatever
     * the file says ([guard]); a writing of that time (a wrong try counted, the copy mended) must not turn what the
     * file says into "off" by the way, or a check the person had switched on would look changed from outside at the
     * next unlock. So what the file said is written back as it was, to be believed or not when the vault is open.
     */
    fun outgoing(r: DeviceRecord): DeviceRecord = onDisk?.takeIf { r.lockMinutes to r.breachOn == believed }?.let { r.copy(lockMinutes = it.first, breachOn = it.second) }
        ?: if (believed == null && fileSaysOn && !r.breachOn) r.copy(breachOn = true) else r

    /** eusafe writes the record: where one of the two is not what was believed, it is eusafe's own change (every read came through [guard]). */
    fun saved(r: DeviceRecord) {
        val b = believed ?: return
        differed = false
        if (r.lockMinutes == b.first && r.breachOn == b.second) return
        believed = r.lockMinutes to r.breachOn; dirty = true; onDisk = null
        runCatching(sealSoon)
    }

    private fun read(): Kept? = runCatching {
        val o = JSONObject(file.takeIf { it.isFile }?.readText() ?: return null)
        Kept(o.getInt("lockMinutes"), o.get("breachOn") == true, o.getLong("n"), o.getString("seal"))
    }.getOrNull()

    private fun text(device: String, n: Long, lock: Int, breach: Boolean) = "v1|device=$device|n=$n|lockMinutes=$lock|breachOn=$breach"
    private fun mac(s: VaultSession, n: Long, lock: Int, breach: Boolean): String =
        s.localMac(LABEL, text(s.deviceId, n, lock, breach).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** [v] sealed with the next count, the file first and then the vault. False: the vault did not take the count, and the file is as it was. */
    private fun write(s: VaultSession, v: Pair<Int, Boolean>, last: Long, was: Kept?): Boolean {
        if (s.readOnly) return false
        val before = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull()
        val n = maxOf(last, was?.n ?: 0) + 1
        val ok = runCatching {
            dir.mkdirs()
            com.eumeter.common.SafeFile.writeText(file, JSONObject().put("lockMinutes", v.first).put("breachOn", v.second).put("n", n).put("seal", mac(s, n, v.first, v.second)).toString(2) + "\n", ownerOnly = true)
            LocalSeals.reached(s, LABEL, n)
        }.getOrDefault(false)
        if (!ok) runCatching { if (before != null) com.eumeter.common.SafeFile.writeText(file, before, ownerOnly = true) else file.delete() }
        return ok
    }

    /**
     * With the vault open: what is believed, sealed where it was not; what to say where something was not eusafe's
     * own (null: nothing). Then [model] is brought to what is believed, on the window's thread ([later]). Blocking;
     * never on the window's thread. Locked: nothing is done.
     */
    fun look(model: LockModel, later: (() -> Unit) -> Unit = { javax.swing.SwingUtilities.invokeLater(it) }) {
        val raw = runCatching { DeviceRecord.parse(recordFile.takeIf { it.isFile }?.readText()) }.getOrNull() ?: return
        val kept = read()
        var say: String? = null
        runCatching { runBlocking { model.changeNow { s ->
            val last = LocalSeals.last(s.state, s.deviceId, LABEL)
            // (one ahead of the vault's count, a stop between the two writings, is taken only where the vault then counts it)
            val fits = kept != null && kept.n >= last && kept.seal == mac(s, kept.n, kept.lock, kept.breach) && LocalSeals.reached(s, LABEL, kept.n)
            synchronized(this@DeviceSeal) {
                val b = believed
                when {
                    // eusafe's own change of this run, or its seal file gone or changed under it: sealed (again) now
                    b != null -> {
                        if (dirty || !fits || kept?.lock != b.first || kept.breach != b.second) when {
                            write(s, b, last, kept) -> { if (!dirty && onDisk == null) say = CHANGED; onDisk = null }
                            // (its seal file went or was changed under it and cannot be made again just now: what is believed stands)
                            !fits -> if (!dirty) say = CHANGED
                            b.first <= kept.lock && (!b.second || kept.breach) -> { if (onDisk == null || dirty) say = FOR_NOW; onDisk = kept.lock to kept.breach }
                            else -> { believed = kept.lock to kept.breach; onDisk = null; say = NOT_KEPT }
                        } else onDisk = null
                        dirty = false
                        if (differed) { differed = false; say = CHANGED }
                    }
                    fits -> {
                        believed = kept.lock to kept.breach
                        if (raw.lockMinutes != kept.lock || raw.breachOn != kept.breach) say = CHANGED
                    }
                    // THE VAULT NEVER COUNTED FOR THIS COMPUTER and the check is off: a new eusafe, or one from before the seal
                    // with nothing to believe. (By the vault's count, not by the file being absent: a file can be deleted.)
                    // (the check marked on by an eusafe from before the seal: off, set aside, and asked about once, [BeforeUpdate])
                    last == 0L && (!raw.breachOn || before?.keepBreach(s) == true) && write(s, raw.lockMinutes to false, last, kept) -> believed = raw.lockMinutes to false
                    // no seal that fits: the check off, and a lock time no longer than a new device has
                    else -> {
                        val v = minOf(raw.lockMinutes, UNKNOWN_LOCK) to false
                        believed = v; write(s, v, last, kept)
                        say = if (raw.breachOn) NOT_OWN_ON else NOT_OWN
                    }
                }
            }
        } } }.getOrNull() ?: return
        val now = believed ?: return
        val b = onDisk ?: now
        // what the file says is put back to what is believed (the model writes only what IT changed, and it reads the
        // record through [guard]: left alone, the file would say the outside's words until something else was saved)
        runCatching {
            val cur = DeviceRecord.parse(recordFile.readText())
            if (cur != null && (cur.lockMinutes != b.first || cur.breachOn != b.second))
                com.eumeter.common.SafeFile.writeText(recordFile, cur.copy(lockMinutes = b.first, breachOn = b.second).toJson(), ownerOnly = true)
        }
        later {
            model.record?.let { r -> if (r.lockMinutes != now.first) model.setLockMinutes(now.first); if (r.breachOn != now.second) model.setBreachOn(now.second) }
            say?.let(model::fail)
        }
    }

    companion object {
        /** The seal's name for these two ([com.eumeter.keys.core.VaultKeys.localMac], [LocalSeals]). */
        const val LABEL = "device.json"
        /** The longest lock time taken from a record that nothing vouches for, in minutes: a new device's own. */
        const val UNKNOWN_LOCK = 5
        const val NOT_KEPT = "Not changed: your vault can only be read just now (it was written by a newer eusafe, or this computer's disk refuses to write), so eusafe could not note a longer time until it locks, " +
            "or the known-breach check switched on, where no other program can undo it. Both are as they were. Update eusafe, or make room on the disk, and set it again."
        const val FOR_NOW = "Changed for now, until eusafe is quit: your vault can only be read just now (it was written by a newer eusafe, or this computer's disk refuses to write), so eusafe cannot keep this change. " +
            "The next start has it as it was before."
        const val CHANGED = "How long until eusafe locks, or whether the known-breach check is on, was changed in this computer's files from outside eusafe. " +
            "eusafe did not follow it: both are as you last set them here. Settings shows them."
        const val NOT_OWN = "How long until eusafe locks and whether the known-breach check is on did not carry eusafe's own seal as it stood last " +
            "(changed or deleted from outside eusafe, or put back from an older copy). eusafe locks after five minutes at most, and the known-breach check is off. Look at both in Settings."
        const val NOT_OWN_ON = "The known-breach check was marked as switched on in this computer's files, without eusafe's own seal: by a program other than eusafe, " +
            "or by an eusafe from before this was sealed. It is off now, and nothing was asked of the public service on that file's word. If you had switched it on, switch it on again in Settings."
    }
}
