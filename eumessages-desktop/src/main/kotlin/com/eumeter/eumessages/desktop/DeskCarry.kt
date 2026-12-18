package com.eumeter.eumessages.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.SafeFile
import com.eumeter.common.SealedCarry
import com.eumeter.eumessages.ThreadCarry
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.Properties
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Settings › Phone › "Through eusync" (docs/EUSAFE_PROTECT.md, P4): the phone's messages, which its eumessages seals
 * and eusync carries, opened here and landed in this computer's store beside what the Bluetooth link brings, one
 * copy each, so the phone's whole history is shown and searched here. OFF until switched on: until then this
 * program makes no carry folder (eusync keeps what it carried in its own folder) and opens nothing.
 *
 *  - The folder: `<home>/carry/` (`~/.local/share/eumessages/carry`), the one eusync-desktop carries as
 *    `eusuite/eumessages/` (DeskSuite). This program only reads it; it writes nothing there.
 *  - The key: eumessages' own, the same as the phone's, handed by eusafe on this computer while it is unlocked
 *    ([SealedCarry.KEY_IN] on this program's socket, offered for while [wanted]); kept in `<home>/carry.key`, a file
 *    only the person reads (the folder is 0700). Never in the carry folder, never to eusync.
 *  - How far each file was read: `<home>/carry-read.properties`. What each carried message became: the store's
 *    `carried` table (Store.carrySink).
 */
class DeskCarry(
    private val store: Store,
    private val askEusafe: (JSONObject) -> JSONObject? = { com.eumeter.desk.FamilySocket.ask(EuApps.EUSAFE, it) },
    /** Read at once in the background after switching on or taking the key (tests read by hand: false). */
    private val readSoon: Boolean = true,
) {
    val carryRoot = File(store.home, "carry")
    private val keyFile = File(store.home, "carry.key")
    private val offsetsFile = File(store.home, "carry-read.properties")
    private val clock = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "eumessages-carry").apply { isDaemon = true } }

    val on: Boolean get() = store.pref("carry.on") == "1"
    val hasKey: Boolean get() = keyFile.isFile

    /** The last reading: what it did, and when. */
    @Volatile var last: ThreadCarry.Read? = null; private set
    @Volatile var lastAt = 0L; private set

    /** Switched on: the folder is made (eusync then hands over what it kept), eusafe is asked for the key, and it is read. Off: the key is forgotten. */
    fun setOn(v: Boolean) {
        store.setPref("carry.on", if (v) "1" else "0")
        if (v) {
            File(carryRoot, ThreadCarry.DIR).mkdirs()
            clock.execute { runCatching { if (!hasKey) ask(); if (readSoon) readNow() } }
        } else {
            keyFile.delete(); last = null
        }
        store.bump()
    }

    /** What this program adds to its hello: a key wanted, while on without one. */
    fun offers(): List<String> = if (on && !hasKey) listOf(SealedCarry.WANTED) else emptyList()

    /** eusafe asked to hand the key again; true when it is open and said it would. */
    fun ask(): Boolean = askEusafe(JSONObject().put("op", SealedCarry.ASK))?.optBoolean("ok") == true

    /**
     * eusafe handing the key (this program's socket). Taken only while switched on and wanting one (a key once taken
     * is never replaced by whoever writes to the socket: switching off forgets it, and on asks again), only of the right size.
     */
    fun keyIn(req: JSONObject): JSONObject {
        if (!on) return com.eumeter.desk.FamilySocket.err("off")
        if (hasKey) return com.eumeter.desk.FamilySocket.err("has-key")
        val raw = runCatching { Base64.getDecoder().decode(req.optString("key")) }.getOrNull()
        SealedCarry.Key.of(raw)?.wipe() ?: return com.eumeter.desk.FamilySocket.err("not-a-key")
        SafeFile.write(keyFile, raw!!, ownerOnly = true)
        raw.fill(0)
        // what was read under another key (before an off and on) is read again from the start
        offsetsFile.delete()
        if (readSoon) clock.execute { runCatching { readNow() } }
        store.bump()
        return com.eumeter.desk.FamilySocket.ok()
    }

    /** Reads every minute while on; asks eusafe for the key now and then while there is none. */
    fun start(periodMs: Long = 60_000) {
        var n = 0
        clock.scheduleWithFixedDelay({
            runCatching {
                if (!on) return@runCatching
                if (!hasKey && n++ % 10 == 0) ask()
                readNow()
            }
        }, 2_000, periodMs, TimeUnit.MILLISECONDS)
    }

    /** Opens what is new and lands it. Nothing while off or without a key. */
    @Synchronized
    fun readNow(): ThreadCarry.Read? {
        if (!on) return null
        val key = SealedCarry.Key.of(runCatching { keyFile.readBytes() }.getOrNull()) ?: return null
        try {
            val props = Properties().apply { runCatching { offsetsFile.inputStream().use { load(it) } } }
            val offsets = HashMap<String, Long>().apply { for (k in props.stringPropertyNames()) props.getProperty(k).toLongOrNull()?.let { put(k, it) } }
            val r = ThreadCarry.read(carryRoot, key, store.carrySink, offsets)
            val out = Properties().apply { for ((k, v) in offsets) setProperty(k, v.toString()) }
            val bytes = java.io.ByteArrayOutputStream().also { out.store(it, null) }.toByteArray()
            SafeFile.write(offsetsFile, bytes, ownerOnly = true)
            last = r; lastAt = System.currentTimeMillis()
            if (r.applied > 0) store.bump()
            return r
        } finally { key.wipe() }
    }

    /** Where it stands, in words for Settings. */
    fun status(): String {
        if (!on) return "Off. Your phone's messages, sealed by eumessages there and carried by eusync, can be shown and searched here beside the rest. Switch Carry with eusync on in the phone app (Settings › Computer) too."
        if (!hasKey) return "Waiting for eusafe: unlock eusafe on this computer while eumessages is running. It gives eumessages the key the phone's messages are sealed with; eusync never has it."
        val r = last ?: return "Looking for what eusync brought."
        val n = store.carriedCount()
        return buildString {
            append(if (r.devices == 0) "Nothing from the phone yet: eusync brings it after the phone has sealed it and both have synced." else "$n messages from the phone, through eusync.")
            if (r.otherKey > 0) append(" ${r.otherKey} lines were sealed under other recovery words, so they can't be opened here: unlock eusafe with the words the phone's eusafe uses, then switch this off and on.")
            if (r.refused > 0) append(" ${r.refused} lines failed their check (damaged, or changed by someone without the key) and were left out.")
        }
    }
}
