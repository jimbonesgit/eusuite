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
 *  - A CHANGE FROM OUTSIDE IS SAID, in eusafe's window, and put back.
 *
 * The rest of the record is not sealed: the wraps of the passphrase and the PIN open nothing without their secret
 * and a changed one simply does not open; the count of wrong tries can be lowered by whoever can write the file,
 * who can as well copy the file away and try it elsewhere (the cost of a try is the stretching, docs/EUSAFE.md §2).
 */
internal class DeviceSeal(private val dir: File) {
    private class Kept(val lock: Int, val breach: Boolean, val n: Long, val seal: String)

    private val recordFile get() = File(dir, "device.json")
    private val file get() = File(dir, "device-seal.json")

    /** What eusafe believes of the two, once the open vault was asked in this run; null before. */
    @Volatile var believed: Pair<Int, Boolean>? = null; private set
    /** A change of eusafe's own waits to be sealed. */
    @Volatile private var dirty = false
    /** The record on disk said something else than what is believed (seen at a read). */
    @Volatile private var differed = false
    /** Run after a change of eusafe's own, to seal it (the program gives it; off the caller's thread). */
    @Volatile var sealSoon: () -> Unit = {}

    /** The record as it is believed: read through what eusafe itself sealed or changed. */
    fun guard(r: DeviceRecord): DeviceRecord {
        val b = believed ?: run { fileSaysOn = r.breachOn; return if (r.breachOn) r.copy(breachOn = false) else r }
        if (r.lockMinutes != b.first || r.breachOn != b.second) differed = true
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
    fun outgoing(r: DeviceRecord): DeviceRecord = if (believed == null && fileSaysOn && !r.breachOn) r.copy(breachOn = true) else r

    /** eusafe writes the record: where one of the two is not what was believed, it is eusafe's own change (every read came through [guard]). */
    fun saved(r: DeviceRecord) {
        val b = believed ?: return
        differed = false
        if (r.lockMinutes == b.first && r.breachOn == b.second) return
        believed = r.lockMinutes to r.breachOn; dirty = true
        runCatching(sealSoon)
    }

    private fun read(): Kept? = runCatching {
        val o = JSONObject(file.takeIf { it.isFile }?.readText() ?: return null)
        Kept(o.getInt("lockMinutes"), o.get("breachOn") == true, o.getLong("n"), o.getString("seal"))
    }.getOrNull()

    private fun text(device: String, n: Long, lock: Int, breach: Boolean) = "v1|device=$device|n=$n|lockMinutes=$lock|breachOn=$breach"
    private fun mac(s: VaultSession, n: Long, lock: Int, breach: Boolean): String =
        s.localMac(LABEL, text(s.deviceId, n, lock, breach).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun write(s: VaultSession, v: Pair<Int, Boolean>, last: Long, was: Kept?) {
        val n = maxOf(last, was?.n ?: 0) + 1
        dir.mkdirs()
        com.eumeter.common.SafeFile.writeText(file, JSONObject().put("lockMinutes", v.first).put("breachOn", v.second).put("n", n).put("seal", mac(s, n, v.first, v.second)).toString(2) + "\n", ownerOnly = true)
        runCatching { LocalSeals.raise(s, LABEL, n) }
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
            val fits = kept != null && kept.n >= last && kept.seal == mac(s, kept.n, kept.lock, kept.breach)
            synchronized(this@DeviceSeal) {
                val b = believed
                when {
                    // eusafe's own change of this run, or its seal file gone or changed under it: sealed (again) now
                    b != null -> {
                        if (dirty || !fits || kept?.lock != b.first || kept.breach != b.second) { write(s, b, last, kept); if (!dirty) say = CHANGED }
                        dirty = false
                        if (differed) { differed = false; say = CHANGED }
                    }
                    fits && kept != null -> {
                        believed = kept.lock to kept.breach; runCatching { LocalSeals.raise(s, LABEL, kept.n) }
                        if (raw.lockMinutes != kept.lock || raw.breachOn != kept.breach) say = CHANGED
                    }
                    // nothing was ever sealed here and the check is off: a new eusafe, or one from before the seal with nothing to believe
                    kept == null && !raw.breachOn -> { believed = raw.lockMinutes to false; write(s, raw.lockMinutes to false, last, null) }
                    // no seal that fits: the lock time as the file says it (it is one of the page's own), the check off
                    else -> {
                        believed = raw.lockMinutes to false; write(s, raw.lockMinutes to false, last, kept)
                        say = if (raw.breachOn) NOT_OWN_ON else NOT_OWN
                    }
                }
            }
        } } }.getOrNull() ?: return
        val b = believed ?: return
        // what the file says is put back to what is believed (the model writes only what IT changed, and it reads the
        // record through [guard]: left alone, the file would say the outside's words until something else was saved)
        runCatching {
            val cur = DeviceRecord.parse(recordFile.readText())
            if (cur != null && (cur.lockMinutes != b.first || cur.breachOn != b.second))
                com.eumeter.common.SafeFile.writeText(recordFile, cur.copy(lockMinutes = b.first, breachOn = b.second).toJson(), ownerOnly = true)
        }
        later {
            model.record?.let { r -> if (r.lockMinutes != b.first) model.setLockMinutes(b.first); if (r.breachOn != b.second) model.setBreachOn(b.second) }
            say?.let(model::fail)
        }
    }

    companion object {
        /** The seal's name for these two ([com.eumeter.keys.core.VaultKeys.localMac], [LocalSeals]). */
        const val LABEL = "device.json"
        const val CHANGED = "How long until eusafe locks, or whether the known-breach check is on, was changed in this computer's files from outside eusafe. " +
            "eusafe did not follow it: both are as you last set them here. Settings shows them."
        const val NOT_OWN = "How long until eusafe locks and whether the known-breach check is on did not carry eusafe's own seal as it stood last " +
            "(changed from outside eusafe, or put back from an older copy). The known-breach check is off. Look at both in Settings."
        const val NOT_OWN_ON = "The known-breach check was marked as switched on in this computer's files, without eusafe's own seal: by a program other than eusafe, " +
            "or by an eusafe from before this was sealed. It is off now, and nothing was asked of the public service on that file's word. If you had switched it on, switch it on again in Settings."
    }
}
