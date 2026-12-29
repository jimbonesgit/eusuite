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
    /** On by themselves once two devices are linked; switched off by hand they stay off. The others wait for the person's switch. */
    val ON_ONCE_LINKED = setOf(OPEN, CLIP, FILE)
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

    /**
     * How a channel is USED, said at its switch (Jim, 2026-12-23: "explain to users at the switches how one
     * would use them not just these vague descriptions"): where to press on which device, and what then
     * happens on the other. Only ways in that exist (docs/DEVICE_LINK.md §6); one line per direction.
     */
    fun about(ch: String, phone: Boolean): String = when (ch) {
        MSG ->
            if (phone) "Needs eumessages on both. Messages arriving on this phone show in eumessages on the computer, and a reply typed there is sent from this phone."
            else "Needs eumessages on both. Messages arriving on the phone show in eumessages here, and a reply typed here is sent from the phone."
        OPEN ->
            if (phone) "To the computer: on a page in any browser or app, Share › Send to computer. It asks first, with the address in full: " +
                "Open on the computer, and the page opens in the computer's browser. " +
                "euweather (a place's menu) and eumaps (a place's card) have Open on computer too.\n" +
                "From the computer: in eubrowser, the ≡ menu › Open on phone. A notification arrives here, and a tap on it opens the page."
            else "To the phone: in eubrowser, the ≡ menu › Open on phone. A notification arrives on the phone, and a tap on it opens the page.\n" +
                "From the phone: on a page in any browser or app, Share › Send to computer, then Open in the question the phone asks. It opens here in your browser."
        CLIP ->
            if (phone) "To the computer: select text in any app, then To computer in the menu beside Copy (behind its three dots when there is no room). Or copy it and tap the quick-settings tile " +
                "Send clipboard to computer (add it once: pull the quick settings down, Edit, drag the tile in). Then paste on the computer.\n" +
                "From the computer: eusync's tray icon › Send clipboard to phone. Then paste here.\n" +
                "Only text you send. The clipboard is never read on its own."
            else "To the phone: copy text, then eusync's tray icon › Send clipboard to phone, or Send clipboard below once linked. Then paste on the phone.\n" +
                "From the phone: select text, then To computer in the menu beside Copy, or the quick-settings tile Send clipboard to computer. Then paste here.\n" +
                "Only text you send. The clipboard is never read on its own."
        FILE ->
            if (phone) "To the computer: on a photo or file in Gallery or any app, Share › Send to computer (among the apps it stands as eusync, " +
                "with eusync's icon and Send to computer small under it: slide the row along or press More when it is not among the first. " +
                "Above the apps, Android may also offer the computer by its name). Or eufiles › a file's menu › Send to computer. " +
                "It lands in the computer's Downloads › From phone.\n" +
                "From the computer: eusync's tray icon › Send a file to phone…, or eufiles › a file's menu › Send to phone. " +
                "It lands here in Download › From computer.\n" +
                "Up to 50 MB each."
            else "To the phone: eusync's tray icon › Send a file to phone…, Send a file… below once linked, or eufiles › a file's menu › Send to phone. " +
                "It lands in the phone's Download › From computer.\n" +
                "From the phone: on a photo or file in Gallery or any app, Share › Send to computer, or eufiles › a file's menu › Send to computer. " +
                "It lands here in Downloads › From phone.\n" +
                "Up to 50 MB each."
        CODE ->
            if (phone) "Needs eumessages here and eubrowser on the computer. When a sign-in code arrives in a message on this phone, " +
                "click the site's code box in eubrowser on the computer: Code from your phone is offered under it, for 5 minutes."
            else "Needs eumessages on the phone and eubrowser here. When a sign-in code arrives in a message on the phone, " +
                "click the site's code box in eubrowser: Code from your phone is offered under it, for 5 minutes."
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
    fun openable(url: String): Boolean = openTarget(url) != null

    /**
     * THE ONE GATE OF THE `open` CHANNEL, asked by the end that sends and again by the end that receives (the
     * receiver trusts nothing the other end says: docs/DEVICE_LINK.md "What an app on the phone can make the
     * computer do"). The address as it may be opened, or null. Only:
     *  - a web address, http or https, with a host, and nothing before the host that could pass for one
     *    (`https://bank.example@elsewhere.example` is refused: what stands before the @ is not where it goes);
     *  - a well-formed family link to an app of the family (`eu://<app>/<kind>/…`).
     * Never file:, javascript:, data:, intent:, content: or any other scheme; never a control character, a space
     * or a line break inside; never over 8000 characters. What comes back is [url] trimmed, so nothing opened
     * differs from what was checked.
     */
    fun openTarget(url: String?): String? {
        val u = url?.trim() ?: return null
        if (u.isEmpty() || u.length > 8_000) return null
        if (u.any { it.isWhitespace() || it.isISOControl() || it == '\u2028' || it == '\u2029' || it == '\\' }) return null
        if (EuLink.looksLike(u)) return u.takeIf { EuLink.parse(u)?.target != null }   // an app of the family, by name
        val rest = when {
            u.startsWith("https://", true) -> u.substring(8)
            u.startsWith("http://", true) -> u.substring(7)
            else -> return null
        }
        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        if ('@' in authority) return null
        val host = if (authority.startsWith("[")) authority.substringBefore(']', "").drop(1) else if (':' in authority) authority.substringBeforeLast(':') else authority
        val port = if (authority.startsWith("[")) authority.substringAfter(']', "").removePrefix(":") else if (':' in authority) authority.substringAfterLast(':') else ""
        if (host.isEmpty() || host.startsWith(".") || port.any { !it.isDigit() }) return null
        // a host is letters, digits, dots and hyphens (other alphabets as letters), or an address in brackets
        if (!authority.startsWith("[") && host.any { !(it.isLetterOrDigit() || it == '.' || it == '-') }) return null
        return u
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
