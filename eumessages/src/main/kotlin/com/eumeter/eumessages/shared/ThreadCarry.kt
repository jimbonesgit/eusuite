package com.eumeter.eumessages

import com.eumeter.common.CarryJournal
import com.eumeter.common.SafeFile
import com.eumeter.common.SealedCarry
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.SecureRandom

/**
 * THE PHONE'S MESSAGES CARRIED BY EUSYNC, SEALED (docs/EUSAFE_PROTECT.md, P4; docs/EUSUITE.md rule 6). Compiled by
 * the phone (which writes) and the computer (which reads), one copy of the rules.
 *
 * The phone keeps one append-only journal ([CarryJournal]'s lines, each sealed by [SealedCarry] with the key eusafe
 * handed eumessages) in its carry folder at `threads/<device>.eucl` (then `.2.eucl`, … of at most 256 KiB each).
 * eusync carries that folder to `eusuite/eumessages/` beside the record, never into a room, and to the computer's
 * `~/.local/share/eumessages/carry/`, where eumessages opens it and lands every message in its own store, beside
 * what the Bluetooth link brought (Link.kt), one copy each.
 *
 * Lines (uid → data, inside the seal):
 *  - `m:<epoch>:<row>` — one message: app, conversation key and title, group, address, sender, words, time, side.
 *    `<epoch>` names the phone's store (Store.linkEpoch, the link's own): row numbers start again after "Delete all".
 *  - `l:<app>\u0000<key>` — a conversation on the answer-later list: when, and the person's note.
 *  - a `gone` line for either: deleted on the phone (a message, a conversation, "Delete all"), or taken off the list.
 *
 * Only what is new or changed is written ([Writer]); a reader keeps how far it has read each file and, per uid, the
 * newest time it applied ([Sink.appliedAt]), so an older copy of a file put back (a rollback, a replay) never
 * undoes a newer line, and a deletion is never undone by an old line of the message.
 */
object ThreadCarry {
    const val APP = "eumessages"
    const val KIND = "threads"
    /** The folder inside eumessages' carry folder. */
    const val DIR = "threads"
    /** The most of a message's words that travel (a line then stays well under [SealedCarry.PIECE]). */
    const val MAX_TEXT = 60_000
    /** How many of the last rows carried the writer looks at every time for a number used again. */
    const val TAIL = 64

    /** One message as it travels. */
    data class Msg(
        val pkg: String, val key: String, val title: String, val group: Boolean, val addr: String,
        val sender: String, val text: String, val time: Long, val out: Boolean,
    ) {
        /** (words past [MAX_TEXT] are cut, so a sealed line always fits the family door's 512 KB, which never carries a longer file) */
        fun json(): JSONObject = JSONObject().put("pkg", pkg.take(200)).put("key", key.take(1000)).put("title", title.take(1000)).put("grp", group).put("addr", addr.take(1000))
            .put("sender", sender.take(1000)).put("text", if (text.length > MAX_TEXT) text.take(MAX_TEXT) + " [cut: longer on the phone]" else text).put("time", time).put("out", out)
        /** What a change is told by (the ledger keeps this, never the words). */
        fun hash(): Int = listOf(pkg, key, title, group.toString(), addr, sender, text, time.toString(), out.toString()).joinToString("\u0001").hashCode()

        companion object {
            fun of(o: JSONObject): Msg? = runCatching {
                Msg(o.getString("pkg"), o.getString("key"), o.optString("title"), o.optBoolean("grp"), o.optString("addr"),
                    o.optString("sender"), o.optString("text"), o.getLong("time"), o.optBoolean("out"))
            }.getOrNull()
        }
    }

    /** A conversation on the answer-later list. */
    data class Later(val pkg: String, val key: String, val title: String, val at: Long, val note: String) {
        fun json(): JSONObject = JSONObject().put("pkg", pkg).put("key", key).put("title", title.take(1000)).put("at", at).put("note", note.take(10_000))
        fun hash(): Int = listOf(pkg, key, title, at.toString(), note).joinToString("\u0001").hashCode()
        val uid get() = laterUid(pkg, key)

        companion object {
            fun of(o: JSONObject): Later? = runCatching { Later(o.getString("pkg"), o.getString("key"), o.optString("title"), o.getLong("at"), o.optString("note")) }.getOrNull()
        }
    }

    /**
     * What of eumessages' files a backup leaves out (paths under `files/`): the carry is this phone's alone. A backup
     * put back on another phone (or after a reinstall) would otherwise bring this phone's journal name and what it
     * carried, and a key wrapped by a keystore that isn't there: it would carry nothing, wait for no key, or, beside
     * the old phone, write the same file and the same uids (fresh review 2026-12-19). Left out, it starts afresh as a
     * device of its own and is handed the key at eusafe's next unlock; the computer keeps one copy of each message.
     */
    fun keptOutOfBackup(path: String): Boolean =
        path == "carry/" || path.startsWith("carry/") || path == "carry-state/" || path.startsWith("carry-state/") || path == "carry-key.bin"

    fun msgUid(epoch: String, row: Long) = "m:$epoch:$row"
    fun laterUid(pkg: String, key: String) = "l:$pkg\u0000$key"
    /**
     * The uid a line is kept under on the computer: the phone's uid with the writing device inside it
     * (`m:<device>:<epoch>:<row>`, `l:<device>:<pkg>\u0000<key>`), so one device's lines never reach another's
     * (fresh review 2026-12-19). Null for a uid of no known kind.
     */
    fun sinkUid(device: String, uid: String): String? = when {
        uid.startsWith("m:") -> "m:$device:" + uid.removePrefix("m:")
        uid.startsWith("l:") -> "l:$device:" + uid.removePrefix("l:")
        else -> null
    }

    /** The (pkg, key) a later uid names. */
    fun laterOf(uid: String): Pair<String, String>? = uid.takeIf { it.startsWith("l:") && '\u0000' in it }?.removePrefix("l:")?.split('\u0000', limit = 2)?.let { it[0] to it[1] }

    // ── the phone: what is written ──────────────────────────────────────────

    /** The phone's store, as the writer reads it (Store on the phone; a made-up one in tests). */
    interface Source {
        /** Names the store; changes after "Delete all" or a reinstall. */
        val epoch: String
        /** Messages (calls never: they are routed, not carried) after row [row], in row order, at most [max]. */
        fun msgsAfter(row: Long, max: Int): List<Pair<Long, Msg>>
        /** Every message row there is now (no calls). */
        fun msgRows(): Set<Long>
        /** Every message, row by row, for a look at what changed. */
        fun eachMsg(f: (Long, Msg) -> Unit)
        /** The answer-later list now. */
        fun later(): List<Later>
    }

    /**
     * Brings [device]'s journal in [carryRoot]`/threads/` up to date with [src]. What it has carried is kept in
     * [stateDir] (the app's private files, never the carry folder): the row it is up to, the newest time it wrote,
     * and a ledger of row → [Msg.hash] so a change or a deletion is told by a line, never by sending all again.
     */
    class Writer(
        private val carryRoot: File,
        private val stateDir: File,
        val device: String,
        private val key: SealedCarry.Key,
        private val clock: () -> Long = System::currentTimeMillis,
        private val random: SecureRandom = SecureRandom(),
        /** How often everything is looked over for changed words (new rows and deletions are looked for every time). */
        private val lookOverMs: Long = 6 * 3_600_000L,
    ) {
        init { require(SealedCarry.isDevice(device)) }

        private val stateFile = File(stateDir, "carry-state.json")
        private val ledgerFile = File(stateDir, "carry-ledger.txt")
        private val dir get() = File(carryRoot, DIR)
        private val scope get() = SealedCarry.scope(APP, KIND, device)

        class Done(val written: Int, val carried: Int)

        @Synchronized
        fun bringUpToDate(src: Source, lookOver: Boolean? = null): Done {
            val st = runCatching { JSONObject(stateFile.readText()) }.getOrElse { JSONObject() }
            var epoch = st.optString("epoch")
            var told = st.optLong("told")
            var lastAt = st.optLong("lastAt")
            val ledger = readLedger()
            val later = st.optJSONObject("later")?.let { o -> o.keys().asSequence().associateWith { o.getInt(it) } }?.toMutableMap() ?: HashMap()
            // a new key (eusafe recovered with other words, the switch turned off and on): all carried again under it
            if (st.optString("keyId").let { it.isNotEmpty() && it != key.id }) { ledger.clear(); later.clear(); told = 0 }
            val out = ArrayList<String>()
            fun at(): Long { lastAt = maxOf(clock(), lastAt + 1); return lastAt }
            fun put(uid: String, data: JSONObject?) { out += SealedCarry.seal(key, scope, CarryJournal.line(uid, at(), device, data), random) }

            // a store started again ("Delete all", a reinstall): everything carried from the old one is gone
            if (epoch != src.epoch) {
                if (epoch.isNotEmpty()) for (row in ledger.keys.sorted()) put(msgUid(epoch, row), null)
                ledger.clear(); told = 0; epoch = src.epoch
            }
            // new rows
            while (true) {
                val rows = src.msgsAfter(told, 500)
                if (rows.isEmpty()) break
                for ((row, m) in rows) { put(msgUid(epoch, row), m.json()); ledger[row] = m.hash(); told = maxOf(told, row) }
            }
            // a row's number used again (the phone's msg has no AUTOINCREMENT: the newest message deleted, the next one
            // takes its number): the last rows carried are looked at every time, so the change is told now, not hours on
            if (told > 0) for ((row, m) in src.msgsAfter(maxOf(0L, told - TAIL), TAIL + 1)) {
                if (row <= told && ledger[row] != m.hash()) { put(msgUid(epoch, row), m.json()); ledger[row] = m.hash() }
            }
            // deletions: rows carried that are no longer there
            val now = src.msgRows()
            for (row in ledger.keys.filter { it !in now }.sorted()) { put(msgUid(epoch, row), null); ledger.remove(row) }
            // changed words (an edit, a page's reading putting a time right), now and then
            val look = lookOver ?: (clock() - st.optLong("lookedAt") >= lookOverMs)
            if (look) src.eachMsg { row, m ->
                if (row <= told && ledger[row] != m.hash()) { put(msgUid(epoch, row), m.json()); ledger[row] = m.hash() }
            }
            // the answer-later list, every time (it is short)
            val laters = src.later().associateBy { it.uid }
            for ((uid, l) in laters) if (later[uid] != l.hash()) { put(uid, l.json()); later[uid] = l.hash() }
            for (uid in later.keys.filter { it !in laters }) { put(uid, null); later.remove(uid) }

            // the journal first, then what it carried: a crash between writes a line again, never loses one
            SealedCarry.append(dir, device, out)
            if (out.isNotEmpty() || look || !stateFile.isFile || st.optString("keyId") != key.id) {
                writeLedger(ledger)
                SafeFile.writeText(stateFile, JSONObject().put("keyId", key.id).put("epoch", epoch).put("told", told).put("lastAt", lastAt)
                    .put("lookedAt", if (look) clock() else st.optLong("lookedAt")).put("later", JSONObject(later as Map<*, *>)).put("carried", ledger.size).toString(), ownerOnly = true)
            }
            return Done(out.size, ledger.size)
        }

        /** How many messages the journal holds now (for Settings), from what was kept. */
        fun carried(): Int = runCatching { JSONObject(stateFile.readText()).optInt("carried") }.getOrDefault(0)

        private fun readLedger(): MutableMap<Long, Int> {
            val m = HashMap<Long, Int>()
            if (ledgerFile.isFile) ledgerFile.forEachLine { l ->
                val i = l.indexOf(' '); if (i > 0) l.substring(0, i).toLongOrNull()?.let { r -> l.substring(i + 1).toIntOrNull()?.let { m[r] = it } }
            }
            return m
        }

        private fun writeLedger(m: Map<Long, Int>) {
            val sb = StringBuilder(m.size * 16)
            for ((r, h) in m) sb.append(r).append(' ').append(h).append('\n')
            SafeFile.writeText(ledgerFile, sb.toString(), ownerOnly = true)
        }
    }

    // ── the computer: what is read ──────────────────────────────────────────

    /** Where opened lines land (the computer's Store; a made-up one in tests). */
    interface Sink {
        /** The newest time applied for [uid], or [Long.MIN_VALUE] when none was. */
        fun appliedAt(uid: String): Long
        fun msg(uid: String, at: Long, m: Msg)
        fun msgGone(uid: String, at: Long)
        fun later(uid: String, at: Long, l: Later)
        fun laterGone(uid: String, at: Long, pkg: String, key: String)
    }

    /** What one reading did. [otherKey]: lines sealed under other words; [refused]: lines that failed their check. */
    data class Read(val applied: Int, val stale: Int, val refused: Int, val otherKey: Int, val devices: Int)

    /**
     * Opens every device's journal under [carryRoot]`/threads/` with [key] and applies what is new to [sink].
     * [offsets] (file name → bytes already read) is read and updated: a file that grew is read from where it was
     * left; one that shrank (an older copy put back) is read again from its start, and its lines then change nothing
     * ([Sink.appliedAt]). Only whole lines are read; a line cut off waits for the rest.
     */
    fun read(carryRoot: File, key: SealedCarry.Key, sink: Sink, offsets: MutableMap<String, Long>): Read {
        var applied = 0; var stale = 0; var refused = 0; var otherKey = 0
        val pieces = SealedCarry.pieces(File(carryRoot, DIR))
        for ((device, files) in pieces) {
            val scope = SealedCarry.scope(APP, KIND, device)
            for (f in files) {
                val size = f.length()
                // no file the phone wrote is longer than its door hands: a longer one is not the phone's, and is not read into memory
                if (size > SealedCarry.DOOR) { refused++; continue }
                var from = offsets[f.name] ?: 0L
                if (from > size) from = 0L
                if (from == size) continue
                val bytes = RandomAccessFile(f, "r").use { r -> r.seek(from); ByteArray((size - from).toInt()).also { r.readFully(it) } }
                val whole = bytes.lastIndexOf('\n'.code.toByte()) + 1
                if (whole == 0) continue
                for (line in String(bytes, 0, whole, Charsets.UTF_8).lineSequence()) {
                    if (line.isBlank()) continue
                    when (val o = SealedCarry.open(key, scope, line)) {
                        is SealedCarry.Opened.Ok -> {
                            val l = CarryJournal.parse(o.plain).singleOrNull()
                            // a line must say it was written by the device whose file it is in
                            if (l == null || l.by != device) { refused++; continue }
                            // each device's lines speak only for that device's uids ([sinkUid]): another key holder (a
                            // second phone, one stood down in eusync) can't delete, change or freeze this phone's messages
                            val uid = sinkUid(device, l.uid) ?: run { refused++; null } ?: continue
                            // one line that can't be landed never stops the lines after it
                            val ok = try {
                                if (sink.appliedAt(uid) >= l.at) { stale++; continue }
                                when {
                                    l.uid.startsWith("m:") -> if (l.gone) { sink.msgGone(uid, l.at); true } else Msg.of(l.data!!)?.let { sink.msg(uid, l.at, it); true } ?: false
                                    l.uid.startsWith("l:") -> {
                                        val pk = laterOf(l.uid)
                                        if (pk == null) false
                                        else if (l.gone) { sink.laterGone(uid, l.at, pk.first, pk.second); true }
                                        else Later.of(l.data!!)?.takeIf { it.pkg == pk.first && it.key == pk.second }?.let { sink.later(uid, l.at, it); true } ?: false
                                    }
                                    else -> false
                                }
                            } catch (e: Exception) { false }
                            if (ok) applied++ else refused++
                        }
                        is SealedCarry.Opened.OtherKey -> otherKey++
                        else -> refused++
                    }
                }
                offsets[f.name] = from + whole
            }
        }
        return Read(applied, stale, refused, otherKey, pieces.size)
    }
}
