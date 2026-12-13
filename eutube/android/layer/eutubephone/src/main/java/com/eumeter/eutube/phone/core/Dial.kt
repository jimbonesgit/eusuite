package com.eumeter.eutube.phone.core

/**
 * A TV found on this network that says it runs YouTube's app: the name it gives itself, where its
 * YouTube app answers ([appUrl], always http at a private address), and the id it announces
 * ([usn]), by which a TV linked before is known again. Being found proves nothing; the link does.
 */
data class FoundTv(val usn: String, val name: String, val appUrl: String)

/**
 * The words of DIAL (dial-multiscreen.org), the way a TV's apps are found and started from a
 * phone on the same network, as the SENDER says them. SmartTube holds the other half
 * (common/misc/DialServer: it answers the search, serves the device's description with its
 * `Application-URL`, serves the YouTube app's state, and takes a launch that carries a pairing
 * code which it registers with the lounge), so what is written here is the mirror of its source.
 * A TV running YouTube's own app answers the same way and, once the app runs, also names its
 * screen in the app's state (`additionalData/screenId`), which is read here too.
 *
 * Pure text in, pure text out: no network here. data/DialFind does the asking, only while the
 * "Play on TV" screen is open. Everything read is checked: an answer can only point at a plain
 * http address on a private network, never at a name, the phone itself or the internet.
 *
 * NEVER RUN against a TV (eutube/docs/remote.md §17).
 */
object Dial {
    const val GROUP = "239.255.255.250"
    const val PORT = 1900
    const val ST = "urn:dial-multiscreen-org:service:dial:1"
    const val APP = "YouTube"
    const val MAX_NAME = 80

    /** The search, sent to [GROUP]:[PORT]. Answers come back to the socket that sent it. */
    fun search(): String = "M-SEARCH * HTTP/1.1\r\nHOST: $GROUP:$PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $ST\r\n\r\n"

    class Answer(val location: String, val usn: String)

    /** One answer to the search; null unless it is a 200 for [ST] whose LOCATION is a checked local address. */
    fun answer(text: String): Answer? {
        val lines = text.split("\r\n", "\n")
        val status = lines.firstOrNull()?.trim().orEmpty()
        if (!status.startsWith("HTTP/1.") || status.split(' ').getOrNull(1) != "200") return null
        val headers = HashMap<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim().lowercase()
            if (name !in headers) headers[name] = line.substring(colon + 1).trim()
        }
        if (headers["st"] != ST) return null
        val location = local(headers["location"]) ?: return null
        val usn = headers["usn"]?.substringBefore("::")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 200 && it.none { c -> c.isISOControl() } } ?: location
        return Answer(location, usn)
    }

    /**
     * [url] when it is plain http at a literal private IPv4 address (10/8, 172.16/12, 192.168/16,
     * 169.254/16), with or without a port and a path; null for anything else: https is not what
     * DIAL speaks, a name would have to be looked up, a user part hides the real host, loopback
     * would be this phone.
     */
    fun local(url: String?): String? {
        val text = url?.trim() ?: return null
        if (text.length > 400 || !text.startsWith("http://", ignoreCase = true) || text.any { it.isWhitespace() || it.isISOControl() }) return null
        val rest = text.substring(7)
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty() || '@' in authority) return null
        val parts = authority.split(':')
        if (parts.size > 2) return null
        if (parts.size == 2 && (parts[1].toIntOrNull()?.takeIf { it in 1..65535 } == null)) return null
        if (parts[0].any { it !in '0'..'9' && it != '.' }) return null
        val n = parts[0].split('.').map { it.toIntOrNull()?.takeIf { v -> v in 0..255 } ?: return null }
        if (n.size != 4) return null
        val private = n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168) || (n[0] == 169 && n[1] == 254)
        return if (private) "http://" + rest else null
    }

    /** The address's host and port: two answers that name the same one are the same device. */
    fun authority(url: String): String = url.substringAfter("://").substringBefore('/')

    /**
     * The device's description (the document at an answer's LOCATION) with the `Application-URL`
     * header it came with: the name to show and where the YouTube app is asked. null when the
     * header is missing or points anywhere but a checked local address.
     */
    fun device(xml: String, applicationUrl: String?): Pair<String, String>? {
        val apps = local(applicationUrl) ?: return null
        val name = Xml.parse(xml)?.below()?.firstOrNull { it.lower == "friendlyname" }?.text.orEmpty()
        return clean(name) to (apps.trimEnd('/') + "/" + APP)
    }

    fun clean(name: String): String = name.filter { !it.isISOControl() }.trim().take(MAX_NAME)

    class App(val running: Boolean, /** The lounge's id for the TV's screen, when the app says it. */ val screenId: String?)

    /** The YouTube app's state at a TV (the document at [FoundTv.appUrl]); null when it is not that. */
    fun app(xml: String): App? {
        val service = Xml.parse(xml)?.takeIf { it.local == "service" } ?: return null
        if (!service.children.firstOrNull { it.local == "name" }?.text.equals(APP, ignoreCase = true)) return null
        val state = service.children.firstOrNull { it.local == "state" }?.text.orEmpty()
        val screen = service.below().firstOrNull { it.local == "screenid" }?.text?.takeIf { screenId(it) }
        return App(state.equals("running", ignoreCase = true), screen)
    }

    /** A lounge screen id as it may be put into a request: letters, digits, `-` and `_` only. */
    fun screenId(text: String): Boolean = text.length in 1..128 && text.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }

    /**
     * The body of the launch (POST to [FoundTv.appUrl]): a code made up by this phone for this one
     * try. The TV registers it with the lounge for its screen (SmartTube: DialServer.onLaunch →
     * LoungeService.registerPairingCode), and the phone then asks the lounge which screen the code
     * belongs to, exactly as for a code typed from the TV.
     */
    fun launchBody(pairingCode: String): String = "pairingCode=" + java.net.URLEncoder.encode(pairingCode, "UTF-8") + "&theme=cl"
}

/** Asking a device on the local network, by plain http. The real one is data/LocalHttp; the tests answer from a fake TV. */
interface LocalAsk {
    class Reply(val code: Int, val body: String, /** The `Application-URL` header, when there was one. */ val applicationUrl: String? = null)
    fun get(url: String): Reply
    fun post(url: String, body: String): Reply
}

/**
 * Which screen of the lounge a found TV is: the steps YouTube's own sender takes, as blocking
 * calls for a worker thread, with every piece of network behind a parameter so that the whole
 * path runs in the JVM tests against a fake TV and a fake lounge.
 *
 * 1. Ask the TV's YouTube app for its state. If it names its screen, ask the lounge for that
 *    screen's token ([LoungeWire.TOKEN_URL]) and that is all.
 * 2. Otherwise launch the app with a pairing code made up here, and ask the lounge which screen
 *    that code belongs to ([LoungeWire.PAIR_URL]) until it knows, a few times with a pause
 *    between (the TV needs a moment to register the code). Meanwhile the app's state is read
 *    again: a TV that now names its screen is taken at its word.
 */
class DialLink(
    private val tv: LocalAsk,
    /** POST to the lounge; returns the body, or throws. */
    private val lounge: (url: String, form: Map<String, String>) -> String,
    private val newCode: () -> String,
    private val pause: (ms: Long) -> Unit,
    private val cancelled: () -> Boolean = { false },
) {
    class Failed(val why: Why) : Exception(why.name)
    enum class Why { NO_ANSWER, NOT_YOUTUBE, NOT_STARTED, NOT_LINKED }

    fun screen(found: FoundTv): RemoteDevice {
        val appUrl = Dial.local(found.appUrl) ?: throw Failed(Why.NO_ANSWER)
        named(appUrl)?.let { return RemoteDevice(it, found.name) }
        val code = newCode()
        val launched = try { tv.post(appUrl, Dial.launchBody(code)) } catch (e: Exception) { throw Failed(Why.NO_ANSWER) }
        if (launched.code !in 200..299) throw Failed(Why.NOT_STARTED)
        for (attempt in 0 until TRIES) {
            if (cancelled()) throw Failed(Why.NOT_LINKED)
            pause(if (attempt == 0) FIRST_PAUSE_MS else PAUSE_MS)
            if (cancelled()) throw Failed(Why.NOT_LINKED)
            val screen = try { LoungeWire.parseScreen(lounge(LoungeWire.PAIR_URL, LoungeWire.pairForm(code))) } catch (e: Exception) { null }
            if (screen != null) return RemoteDevice(screen.device.id, found.name)
            try { named(appUrl)?.let { return RemoteDevice(it, found.name) } } catch (e: Failed) { /* the lounge is asked again */ }
        }
        throw Failed(Why.NOT_LINKED)
    }

    /** The screen the TV's app names, once the lounge agrees it exists; null when it names none. */
    private fun named(appUrl: String): String? {
        val reply = try { tv.get(appUrl) } catch (e: Exception) { throw Failed(Why.NO_ANSWER) }
        if (reply.code == 404) throw Failed(Why.NOT_YOUTUBE)
        if (reply.code !in 200..299) throw Failed(Why.NO_ANSWER)
        val app = Dial.app(reply.body) ?: throw Failed(Why.NOT_YOUTUBE)
        val id = app.screenId ?: return null
        val token = try { LoungeWire.parseToken(lounge(LoungeWire.TOKEN_URL, LoungeWire.tokenForm(id)), id) } catch (e: Exception) { null }
        return if (token != null) id else null
    }

    companion object {
        const val TRIES = 8
        const val FIRST_PAUSE_MS = 800L
        const val PAUSE_MS = 1_500L
    }
}
