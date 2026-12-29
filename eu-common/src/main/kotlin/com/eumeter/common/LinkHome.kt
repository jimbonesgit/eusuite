package com.eumeter.common

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.KeyPair

/**
 * WHAT ONE END OF THE DEVICE LINK KEEPS, in a folder of its own (eusync's
 * private files on the phone, `~/.local/share/eusync/link` on the computer):
 *
 *   link.json   the link on/off, the chosen device, each channel's switch
 *               as the person set it (unset: LinkFrames.ON_ONCE_LINKED), this end's
 *               identity key and the pinned key of the other end
 *   out/        files waiting to go: `<id>.bin` (a copy, so what goes is what
 *               was chosen) and `<id>.json` (name, size, checksum)
 *   in/         files arriving: `<id>.part` and `<id>.json`, kept across a
 *               dropped connection so the next one carries on where it stopped
 *
 * One device at the other end (docs/DEVICE_LINK.md §5.3: one computer ↔ one
 * phone until the need shows). `device` and `peer` are single objects so a
 * list can replace them later without moving anything else.
 */
class LinkHome(val dir: File) {
    private val file = File(dir, "link.json")
    val outDir = File(dir, "out")
    val inDir = File(dir, "in")

    @Volatile private var cache: JSONObject? = null

    @Synchronized
    private fun read(): JSONObject = cache ?: (runCatching { JSONObject(file.readText()) }.getOrNull() ?: JSONObject()).also { cache = it }

    @Synchronized
    private fun edit(change: (JSONObject) -> Unit) {
        val o = JSONObject(read().toString())
        change(o)
        SafeFile.write(file, o.toString().toByteArray(), ownerOnly = true)
        cache = o
    }

    /** The link as a whole: off until the person turns it on. */
    var on: Boolean
        get() = read().optBoolean("on", false)
        set(v) = edit { it.put("on", v) }

    /** The paired device the person chose (Bluetooth address and its name); "" = none. */
    val deviceAddr: String get() = read().optJSONObject("device")?.optString("addr").orEmpty()
    val deviceName: String get() = read().optJSONObject("device")?.optString("name").orEmpty()
    fun chooseDevice(addr: String, name: String) = edit {
        if (addr.isBlank()) it.remove("device") else it.put("device", JSONObject().put("addr", addr).put("name", name))
    }

    /**
     * The computer only: whether the phone's sound and calls may play through it. Pairing the two in the system's
     * Bluetooth settings lets the phone use the computer as a speaker and a hands-free set; the link needs neither,
     * so this starts off and eusync's helper closes those connections for this one phone (docs/DEVICE_LINK.md §6).
     */
    var phoneAudio: Boolean
        get() = read().optBoolean("phoneAudio", false)
        set(v) = edit { it.put("phoneAudio", v) }

    /**
     * The computer only: its window came forward for a pairing code already, and the person has done nothing about the
     * link since. A phone that is never paired asks at every return into reach; the window comes for the first alone.
     */
    var codeRaised: Boolean
        get() = read().optBoolean("codeRaised", false)
        set(v) { if (v != codeRaised) edit { if (v) it.put("codeRaised", true) else it.remove("codeRaised") } }

    /** A channel's switch at this end: as the person set it; never touched, it is on once linked for [LinkFrames.ON_ONCE_LINKED]. */
    fun channelOn(ch: String): Boolean = read().optJSONObject("chs")?.takeIf { it.has(ch) }?.optBoolean(ch, false)
        ?: (ch in LinkFrames.ON_ONCE_LINKED && peerPub != null)
    fun setChannel(ch: String, on: Boolean) = edit { o ->
        val chs = o.optJSONObject("chs") ?: JSONObject()
        chs.put(ch, on)
        o.put("chs", chs)
    }
    /** The channels switched on here (only the ones this build carries). */
    fun onChannels(): Set<String> = LinkFrames.CHANNELS.filter { channelOn(it) }.toSet()

    /** This end's identity key, made at first use. */
    val identity: KeyPair
        @Synchronized get() {
            read().optJSONObject("id")?.let { id ->
                runCatching {
                    return LinkCrypto.pair(LinkFrames.unb64(id.getString("pub"))!!, LinkFrames.unb64(id.getString("priv"))!!)
                }
            }
            val pair = LinkCrypto.newPair()
            edit { it.put("id", JSONObject().put("pub", LinkFrames.b64(LinkCrypto.publicBytes(pair))).put("priv", LinkFrames.b64(LinkCrypto.privateBytes(pair)))) }
            return pair
        }

    val fingerprint: String get() = LinkCrypto.fingerprint(LinkCrypto.publicBytes(identity))

    /** The other end's key, kept after the person confirmed the same code on both screens; null = never paired. */
    val peerPub: ByteArray? get() = read().optJSONObject("peer")?.optString("pub")?.let { LinkFrames.unb64(it) }
    val peerName: String get() = read().optJSONObject("peer")?.optString("name").orEmpty()
    val peerFingerprint: String get() = peerPub?.let { LinkCrypto.fingerprint(it) }.orEmpty()

    fun pin(pub: ByteArray, name: String) = edit { it.put("peer", JSONObject().put("pub", LinkFrames.b64(pub)).put("name", name)) }
    fun forgetPeer() = edit { it.remove("peer") }

    // ── files waiting to go ──────────────────────────────────────────────

    class Out(val id: String, val name: String, val size: Long, val sha: String, val mime: String, val file: File)

    class TooBig : Exception("Larger than 50 MB: the link carries files up to 50 MB.")

    /**
     * Copies what [input] holds into the outbox and returns it; refuses past
     * [LinkFrames.FILE_CAP] ([TooBig]) without keeping anything.
     */
    fun queue(input: InputStream, name: String, mime: String): Out {
        outDir.mkdirs()
        val id = LinkFrames.hex(LinkCrypto.randomBytes(8))
        val bin = File(outDir, "$id.bin")
        val md = java.security.MessageDigest.getInstance("SHA-256")
        var size = 0L
        try {
            input.use { inp ->
                bin.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        size += n
                        if (size > LinkFrames.FILE_CAP) throw TooBig()
                        md.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
            }
        } catch (t: Throwable) { bin.delete(); throw t }
        val sha = LinkFrames.hex(md.digest())
        val meta = JSONObject().put("id", id).put("name", LinkFrames.safeName(name)).put("size", size).put("sha", sha).put("mime", mime)
            .put("at", System.currentTimeMillis())
        SafeFile.write(File(outDir, "$id.json"), meta.toString().toByteArray())
        return Out(id, meta.getString("name"), size, sha, mime, bin)
    }

    /** What waits to go, oldest first. */
    fun outbox(): List<Out> = (outDir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
        .mapNotNull { f -> runCatching { JSONObject(f.readText()) }.getOrNull()?.let { o -> o to f } }
        .sortedBy { it.first.optLong("at") }
        .mapNotNull { (o, _) ->
            val id = o.optString("id")
            val bin = File(outDir, "$id.bin")
            if (!bin.isFile) null else Out(id, o.optString("name"), o.optLong("size"), o.optString("sha"), o.optString("mime"), bin)
        }

    /** A file that went (or was refused): out of the outbox. */
    fun done(id: String) {
        File(outDir, "$id.bin").delete()
        File(outDir, "$id.json").delete()
    }

    /** Everything waiting to go is dropped (the person took the link down, or chose another device). */
    fun clearOutbox() { outDir.listFiles()?.forEach { it.delete() } }

    // ── files arriving ───────────────────────────────────────────────────

    fun partFile(id: String) = File(inDir, "${safeId(id)}.part")
    fun partMeta(id: String) = File(inDir, "${safeId(id)}.json")

    private fun safeId(id: String) = id.filter { it.isLetterOrDigit() }.take(32).ifEmpty { "x" }
}
