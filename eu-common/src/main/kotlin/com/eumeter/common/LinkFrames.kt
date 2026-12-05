package com.eumeter.common

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64

/**
 * THE DEVICE LINK'S WORDS (docs/DEVICE_LINK.md §3): one JSON object per line
 * between the person's phone and their computer, over Bluetooth (RFCOMM,
 * service [SERVICE_UUID]). Plain code, shared by both ends (eusync on the
 * phone and on the computer) and by their tests.
 *
 * A line without `"ch"` is a `msg` line: exactly what eumessages' own link
 * (v1) has always sent, so an older eumessages at the other end goes on
 * working, messages only. Every other channel names itself:
 *
 *   ch link  t hi    {v, name, e, n, id, peer}   plain; the phone speaks first
 *   ch link  t p1..p4                            pairing (a short code shown on both screens)
 *   ch link  t on    {chs, name}                 inside the box: the channels switched on at this end
 *   ch open  {url, title}                        open this on the other device
 *   ch clip  {text, from}                        put this text on the other device's clipboard
 *   ch code  {code, from, at}                    a one-time code (phone → computer only)
 *   ch file  t offer {id, name, size, sha, mime} / want {id, from} / part {id, at, b} /
 *            end {id} / got {id, ok, why} / no {id, why}
 *
 * Once both ends hold each other's key ([LinkCrypto]), every line after the
 * two `hi`s is sealed: `{"x": "<base64>"}` carrying one of the lines above.
 */
object LinkFrames {
    /** The Bluetooth service both ends name (eumessages' v1 link named it first, and keeps it). */
    const val SERVICE_UUID = "9ae33b5c-bde3-405e-bcb5-b32ecbf2c245"
    const val VERSION = 2

    const val LINK = "link"
    const val MSG = "msg"
    const val OPEN = "open"
    const val CLIP = "clip"
    const val FILE = "file"
    const val CODE = "code"
    /** Reserved: wait for eusafe's identity proof (docs/DEVICE_LINK.md L4, L5). Never carried yet. */
    const val UNLOCK = "unlock"
    const val SYNC = "sync"

    /** The channels this build carries, in the order settings list them. */
    val CHANNELS = listOf(MSG, OPEN, CLIP, FILE, CODE)
    /** Named so the wire and the settings know them; refused until their proof exists. */
    val LATER = listOf(UNLOCK, SYNC)

    /** The largest file the link carries; anything bigger goes by eusync's carrier. */
    const val FILE_CAP = 50L * 1024 * 1024
    /** One file part: small, so a message never waits behind a file for long. */
    const val CHUNK = 12 * 1024
    /** The longest text the clipboard channel carries. */
    const val CLIP_CAP = 200_000
    /** The longest line either end reads; anything longer is dropped with the connection. */
    const val MAX_LINE = 1 shl 20

    /** What a channel is called in settings. */
    fun label(ch: String): String = when (ch) {
        MSG -> "Messages"
        OPEN -> "Open on the other device"
        CLIP -> "Clipboard"
        FILE -> "Files"
        CODE -> "One-time codes"
        UNLOCK -> "Unlock eusafe"
        SYNC -> "Sync with no server"
        else -> ch
    }

    /** One line saying what a channel does, for its switch. */
    fun about(ch: String, phone: Boolean): String = when (ch) {
        MSG -> "eumessages on both: messages show on the computer, replies typed there are sent from the phone."
        OPEN -> if (phone) "A link or a page you send opens on the computer, and the computer's open here." else "A link or a page you send opens on the phone, and the phone's open here."
        CLIP -> "Only text you choose to send: a tray item, a quick-settings tile, the share sheet. Never read on its own."
        FILE -> "One file at a time, up to 50 MB, into a plain folder (Downloads › From phone, Download › From computer)."
        CODE -> if (phone) "Codes eumessages sees arriving are offered to eubrowser's login fill on the computer." else "Codes arriving on the phone are offered to eubrowser's login fill here."
        else -> ""
    }

    /** Whether this end may SEND on [ch] (`code` goes phone → computer only). */
    fun sends(ch: String, phone: Boolean): Boolean = ch != CODE || phone

    /** The channel a line belongs to: its `ch`, or `msg` for a line without one (v1). */
    fun channelOf(o: JSONObject): String = o.optString("ch").ifEmpty { MSG }

    fun frame(ch: String): JSONObject = JSONObject().put("ch", ch)
    fun linkFrame(t: String): JSONObject = JSONObject().put("ch", LINK).put("t", t)

    fun open(url: String, title: String = ""): JSONObject = frame(OPEN).put("url", url).put("title", title)
    fun clip(text: String, from: String = ""): JSONObject = frame(CLIP).put("text", text.take(CLIP_CAP)).put("from", from)
    fun code(code: String, from: String, at: Long): JSONObject = frame(CODE).put("code", code).put("from", from).put("at", at)

    /** Whether [url] is something the `open` channel carries: a web address or a family link. */
    fun openable(url: String): Boolean {
        val u = url.trim()
        if (u.isEmpty() || u.length > 8_000 || u.any { it == '\n' || it == '\r' }) return false
        return EuLink.looksLike(u) || u.startsWith("https://", true) || u.startsWith("http://", true)
    }

    /** The first line of [text], at most [max] characters, for a quiet notification. */
    fun firstLine(text: String, max: Int = 80): String {
        val line = text.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return if (line.length <= max) line else line.take(max - 1) + "…"
    }

    /** A file name safe to land in a folder: no path, no control characters, never empty. */
    fun safeName(name: String): String {
        val base = name.substringAfterLast('/').substringAfterLast('\\')
            .filter { it >= ' ' && it != '\u007f' }.trim().trimStart('.')
        return base.take(180).ifEmpty { "file" }
    }

    /** [dir]/[name], or "name (2).ext" … when that is taken. */
    fun freeFile(dir: File, name: String): File {
        val n = safeName(name)
        var f = File(dir, n)
        if (!f.exists()) return f
        val dot = n.lastIndexOf('.').takeIf { it > 0 } ?: n.length
        var i = 2
        while (f.exists()) { f = File(dir, n.substring(0, dot) + " ($i)" + n.substring(dot)); i++ }
        return f
    }

    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    fun unb64(s: String): ByteArray? = runCatching { Base64.getDecoder().decode(s) }.getOrNull()

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    fun sha256Hex(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        input.use { while (true) { val n = it.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return hex(md.digest())
    }

    fun sha256Hex(file: File): String = sha256Hex(file.inputStream())

    /**
     * Reads [input] a line at a time into [onLine] until it ends. A line
     * longer than [MAX_LINE] ends the reading (a stuck or hostile peer can't
     * fill this end's memory). Bytes are UTF-8.
     */
    fun readLines(input: InputStream, onLine: (String) -> Unit) {
        val buf = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            var start = 0
            for (i in 0 until n) {
                if (chunk[i] == '\n'.code.toByte()) {
                    buf.write(chunk, start, i - start)
                    val line = buf.toString(Charsets.UTF_8.name()).trimEnd('\r')
                    buf.reset()
                    if (line.isNotEmpty()) onLine(line)
                    start = i + 1
                }
            }
            buf.write(chunk, start, n - start)
            if (buf.size() > MAX_LINE) throw java.io.IOException("line too long")
        }
    }
}
