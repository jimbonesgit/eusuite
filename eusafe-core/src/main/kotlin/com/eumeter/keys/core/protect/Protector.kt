package com.eumeter.keys.core.protect

import com.eumeter.keys.core.toHex
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.Deflater
import java.util.zip.Inflater

/** One version of one app's backup, as its sealed list says. */
class BackupVersion(
    val app: String,
    val device: String,
    val deviceName: String,
    /** The list's file name (versions/<name>). */
    val name: String,
    val created: Long,
    val size: Long,
    val chunks: List<Pair<String, Int>>,
    val mac: String,
    val label: String,
)

/**
 * MAKES, LISTS, RESTORES AND PRUNES sealed backups (docs/EUSAFE_PROTECT.md).
 *
 * A backup is any stream an app hands over (in the family, a tar —
 * com.eumeter.common.EuTar). It is cut by content ([Chunker]); each piece is
 * deflated when that helps, sealed ([Box]) and stored once per destination
 * under its keyed name; then the version's list (the pieces in order, the
 * size, a keyed check of the whole stream) is sealed and written last. A
 * piece already in a destination is not written again, so a day whose
 * record barely changed costs a few pieces and one small list.
 *
 * Several destinations take the same stream in one pass; one failing (a
 * pulled USB stick) stops only itself and says so in its result.
 *
 * Memory: one piece and its sealed copy at a time, whatever the size.
 */
class Protector(
    private val keys: ProtectKeys,
    private val random: SecureRandom = SecureRandom(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    class StoreResult(val store: BackupStore, val error: String?, val newPieces: Int, val version: String?, val pruned: Int) {
        val ok get() = error == null
    }

    class Outcome(val size: Long, val pieces: Int, val results: List<StoreResult>) {
        val anyOk get() = results.any { it.ok }
        val allOk get() = results.isNotEmpty() && results.all { it.ok }
    }

    private class Dest(val store: BackupStore, val known: MutableSet<String>) { var error: String? = null; var fresh = 0 }

    /**
     * Reads [input] to its end into every store in [stores]. A store that can't
     * be listed or written is reported, not fatal. A fault in [input] itself
     * (the app's export failed or was cut off) throws: no version is written
     * anywhere, and the pieces already stored are removed by the next prune.
     */
    fun backup(app: String, device: String, deviceName: String, input: InputStream, stores: List<BackupStore>,
               keep: Keep = Keep(), zone: ZoneId = ZoneId.systemDefault(), label: String = ""): Outcome {
        val dests = stores.map { s ->
            val d = Dest(s, HashSet())
            try {
                if (s.read(BackupLayout.README) == null) s.write(BackupLayout.README, BackupLayout.README_TEXT.toByteArray())
                s.list(BackupLayout.chunks(app, device)).mapNotNullTo(d.known, BackupLayout::idOf)
            } catch (e: Exception) { d.error = why(e) }
            d
        }
        val chunker = Chunker(input, keys.chunkerSeed)
        val whole = keys.streamMac()
        val list = JSONArray()
        var size = 0L
        var pieces = 0
        while (true) {
            val p = chunker.next() ?: break
            whole.update(p.bytes, 0, p.length)
            size += p.length; pieces++
            val id = keys.chunkId(p.bytes, 0, p.length)
            list.put(JSONArray().put(id).put(p.length))
            val needing = dests.filter { it.error == null && id !in it.known }
            if (needing.isEmpty()) continue
            val sealed = Box.seal(keys, "chunk $id", pack(p.bytes, p.length), random)
            for (d in needing) {
                try { d.store.write("${BackupLayout.chunks(app, device)}/${BackupLayout.chunkFile(id)}", sealed); d.known += id; d.fresh++ }
                catch (e: Exception) { d.error = why(e) }
            }
        }
        val created = clock()
        val name = stamp(created) + "-" + ByteArray(3).also { random.nextBytes(it) }.toHex() + BackupLayout.VERSION_EXT
        val manifest = JSONObject()
            .put("kind", "eulock-backup").put("format", 1)
            .put("app", app).put("device", device).put("deviceName", deviceName)
            .put("created", created).put("size", size).put("label", label)
            .put("mac", whole.doFinal().toHex()).put("chunks", list)
        val sealedList = Box.seal(keys, "version", manifest.toString().toByteArray(Charsets.UTF_8), random)
        val results = dests.map { d ->
            if (d.error != null) return@map StoreResult(d.store, d.error, d.fresh, null, 0)
            try {
                d.store.write("${BackupLayout.versions(app, device)}/$name", sealedList)
                val pruned = runCatching { prune(d.store, app, device, keep, zone) }.getOrDefault(0)
                StoreResult(d.store, null, d.fresh, name, pruned)
            } catch (e: Exception) { StoreResult(d.store, why(e), d.fresh, null, 0) }
        }
        return Outcome(size, pieces, results)
    }

    class Listing(val versions: List<BackupVersion>, val problems: List<String>)

    /** Every version of [app] in [store], every device, newest first. */
    fun versions(store: BackupStore, app: String): Listing {
        val out = ArrayList<BackupVersion>(); val problems = ArrayList<String>()
        for (device in store.dirs(app)) {
            // (whoever holds the store can put any number of lists there: the newest by name are looked at, the rest said)
            val names = store.list(BackupLayout.versions(app, device)).filter { it.endsWith(BackupLayout.VERSION_EXT) }
            if (names.size > MAX_LISTS) problems += "$app/$device: ${names.size} backup lists, more than eusafe looks at ($MAX_LISTS): the ${names.size - MAX_LISTS} oldest by name were not read"
            for (n in names.sorted().takeLast(MAX_LISTS)) {
                when (val v = openVersion(store, app, device, n)) {
                    is Opened.Ok -> out += v.version
                    is Opened.Bad -> problems += "$app/$device/$n: ${v.why}"
                }
            }
        }
        return Listing(out.sortedByDescending { it.created }, problems)
    }

    /** The apps [store] holds backups of. */
    fun apps(store: BackupStore): List<String> = store.dirs("")

    private sealed interface Opened { class Ok(val version: BackupVersion) : Opened; class Bad(val why: String) : Opened }

    private fun openVersion(store: BackupStore, app: String, device: String, name: String): Opened {
        // (a list names its pieces, about 80 bytes each: one past the ceiling is no list, and is not read into memory)
        if (runCatching { store.size("${BackupLayout.versions(app, device)}/$name") }.getOrDefault(-1) > MAX_LIST_BYTES) return Opened.Bad("larger than a backup list ever is (${MAX_LIST_BYTES / (1024 * 1024)} MB): not read")
        val bytes = try { store.read("${BackupLayout.versions(app, device)}/$name") } catch (e: Exception) { return Opened.Bad(why(e)) }
            ?: return Opened.Bad("missing")
        val plain = when (val o = Box.open(keys, "version", bytes)) {
            is Box.Opened.Ok -> o.plain
            Box.Opened.Foreign -> return Opened.Bad("not an eusafe backup list, or from a newer eusafe")
            Box.Opened.Damaged -> return Opened.Bad("damaged, or sealed with another recovery phrase")
        }
        return try {
            val j = JSONObject(String(plain, Charsets.UTF_8))
            if (j.optString("kind") != "eulock-backup") return Opened.Bad("not a backup list")
            if (j.optInt("format") > 1) return Opened.Bad("from a newer eusafe")
            if (j.optString("app") != app || j.optString("device") != device) return Opened.Bad("filed under the wrong app or device")
            val a = j.getJSONArray("chunks")
            Opened.Ok(BackupVersion(app, device, j.optString("deviceName"), name, j.getLong("created"), j.getLong("size"),
                List(a.length()) { a.getJSONArray(it).let { c -> c.getString(0) to c.getInt(1) } }, j.getString("mac"), j.optString("label")))
        } catch (e: Exception) { Opened.Bad("unreadable inside") }
    }

    /**
     * Writes [v] to [out], checking every piece (its seal, its name, its size)
     * and the whole stream's check at the end. Throws, saying which piece, on
     * anything missing or altered — nothing that fails a check is ever passed
     * on as if whole (the caller discards what was written).
     */
    fun restore(store: BackupStore, v: BackupVersion, out: OutputStream) {
        val dir = BackupLayout.chunks(v.app, v.device)
        val whole = keys.streamMac()
        var names: List<String>? = null
        for ((i, c) in v.chunks.withIndex()) {
            val (id, len) = c
            if (runCatching { store.size("$dir/${BackupLayout.chunkFile(id)}") }.getOrDefault(-1) > MAX_PIECE_BYTES) throw IOException("piece ${i + 1} of ${v.chunks.size} is larger than a piece ever is: it has been altered")
            val sealed = store.read("$dir/${BackupLayout.chunkFile(id)}")
                ?: (names ?: store.list(dir).also { names = it }).firstOrNull { BackupLayout.idOf(it) == id }?.let { store.read("$dir/$it") }
                ?: throw IOException("piece ${i + 1} of ${v.chunks.size} is missing from ${store.label}")
            val plain = when (val o = Box.open(keys, "chunk $id", sealed)) {
                is Box.Opened.Ok -> unpack(o.plain)
                else -> throw IOException("piece ${i + 1} of ${v.chunks.size} is damaged or has been altered")
            }
            if (plain.size != len || keys.chunkId(plain) != id) throw IOException("piece ${i + 1} of ${v.chunks.size} doesn't match its name")
            whole.update(plain)
            out.write(plain)
        }
        if (!MessageDigest.isEqual(whole.doFinal().toHex().toByteArray(), v.mac.toByteArray())) throw IOException("the restored backup doesn't match its check")
        out.flush()
    }

    /**
     * Applies [keep] to this device's versions of [app] in [store]: lists not
     * kept are removed, then pieces no kept list needs. If any list there
     * can't be opened, NO piece is removed (it may be that list's). Returns
     * the number of files removed.
     */
    fun prune(store: BackupStore, app: String, device: String, keep: Keep, zone: ZoneId = ZoneId.systemDefault()): Int {
        val names = store.list(BackupLayout.versions(app, device)).filter { it.endsWith(BackupLayout.VERSION_EXT) }
        val opened = names.associateWith { openVersion(store, app, device, it) }
        val ok = opened.mapNotNull { (n, o) -> (o as? Opened.Ok)?.let { n to it.version } }.toMap()
        val keptTimes = keep.kept(ok.values.map { it.created }, zone)
        var removed = 0
        for ((n, v) in ok) if (v.created !in keptTimes && store.delete("${BackupLayout.versions(app, device)}/$n")) removed++
        if (opened.values.any { it is Opened.Bad }) return removed
        val needed = ok.values.filter { it.created in keptTimes }.flatMapTo(HashSet()) { v -> v.chunks.map { it.first } }
        val dir = BackupLayout.chunks(app, device)
        for (f in store.list(dir)) {
            val id = BackupLayout.idOf(f) ?: continue
            if (id !in needed && store.delete("$dir/$f")) removed++
        }
        return removed
    }

    private fun pack(b: ByteArray, len: Int): ByteArray {
        val d = Deflater(Deflater.BEST_SPEED)
        d.setInput(b, 0, len); d.finish()
        val out = ByteArrayOutputStream(len / 2 + 64)
        out.write(1)
        val buf = ByteArray(16 * 1024)
        while (!d.finished()) { val n = d.deflate(buf); out.write(buf, 0, n) }
        d.end()
        return if (out.size() < len + 1) out.toByteArray() else ByteArray(len + 1).also { it[0] = 0; System.arraycopy(b, 0, it, 1, len) }
    }

    private fun unpack(p: ByteArray): ByteArray {
        if (p.isEmpty()) throw IOException("an empty piece")
        return when (p[0].toInt()) {
            0 -> p.copyOfRange(1, p.size)
            1 -> {
                val inf = Inflater(); inf.setInput(p, 1, p.size - 1)
                val out = ByteArrayOutputStream(p.size * 3); val buf = ByteArray(16 * 1024)
                while (!inf.finished()) {
                    val n = inf.inflate(buf)
                    if (n == 0 && (inf.needsInput() || inf.needsDictionary())) throw IOException("a piece that won't unpack")
                    out.write(buf, 0, n)
                    if (out.size() > Chunker.MAX) throw IOException("a piece larger than any eusafe writes")
                }
                inf.end(); out.toByteArray()
            }
            else -> throw IOException("a piece from a newer eusafe")
        }
    }

    private fun why(e: Exception) = e.message ?: e.javaClass.simpleName

    companion object {
        /**
         * CEILINGS ON WHAT A STORE MAY HAND OVER (2026-12-25, docs/EUSAFE.md §14.48): the holder of the storage
         * chose how much was read. A list names its pieces at about 80 bytes each (16 MB is a backup of some
         * 25 GB); a piece is at most [Chunker.MAX] before it is sealed; a device keeps a few dozen lists ([Keep]).
         */
        const val MAX_LISTS = 2000
        const val MAX_LIST_BYTES = 16L * 1024 * 1024
        const val MAX_PIECE_BYTES = 4L * 1024 * 1024

        fun stamp(t: Long): String = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))
    }
}
