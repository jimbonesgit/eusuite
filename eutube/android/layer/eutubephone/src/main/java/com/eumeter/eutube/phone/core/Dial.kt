package com.eumeter.eutube.phone.core

/**
 * A TV found on this network that says it runs YouTube's app: the name it gives itself, where its
 * YouTube app answers ([appUrl], always http at a private address), and the id it announces
 * ([usn]), by which a TV linked before is known again. Being found proves nothing; the link does.
 */
data class FoundTv(
    val usn: String, val name: String, val appUrl: String,
    /**
     * The same TV's other YouTube apps, asked after [appUrl] when that one does not link. An Android
     * TV with SmartTube or eutube on it answers the search twice: once for the app, once for the TV
     * itself (its built-in cast receiver), and the second takes a launch without ever saying which
     * screen it is. Both are one TV and one row ([Dial.oneEach]).
     */
    val also: List<String> = emptyList(),
    /** What answers is SmartTube or eutube, or names its screen already: its link is the quick and sure one. */
    val sure: Boolean = false,
)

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
    /** What SmartTube's DIAL server, and so eutube's on a TV, writes as its maker. */
    const val OURS = "SmartTube"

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

    /** Who made what answers, as its description says ("SmartTube" for SmartTube and for eutube on a TV). */
    fun maker(xml: String): String = clean(Xml.parse(xml)?.below()?.firstOrNull { it.lower == "manufacturer" }?.text.orEmpty())

    /**
     * One row a TV. What answered at the same address is the same television, however many of its
     * programs answered: the one whose link is sure goes first and gives the row its name and id,
     * the others are kept to be tried after it ([FoundTv.also]). The order found is kept otherwise.
     */
    fun oneEach(found: Collection<FoundTv>): List<FoundTv> = found.groupBy { authority(it.appUrl).substringBefore(':') }.values.map { same ->
        val first = same.firstOrNull { it.sure } ?: same.first()
        first.copy(also = (same.filter { it !== first }.flatMap { listOf(it.appUrl) + it.also } + first.also).distinct().filter { it != first.appUrl })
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

    /** [url] with its host replaced by [host], the port and the path kept; null when the result is not a checked local address. */
    fun at(url: String, host: String): String? {
        val authority = authority(url)
        return local("http://" + host + (if (':' in authority) ":" + authority.substringAfter(':') else "") + url.substringAfter("://").removePrefix(authority))
    }

    /**
     * Asks the device that answered from the address [from] what it is. A TV on two networks at
     * once (a cable and Wi-Fi, or a leftover address) writes ONE of its addresses into its answer,
     * not always one this phone can reach; the address the answer came from is one it can. So each
     * thing is asked at the address given and, when nothing answers there, at [from]. null when it
     * has no YouTube app, or nothing answers at either.
     */
    fun describe(ask: LocalAsk, answer: Answer, from: String?): FoundTv? {
        fun first(url: String, at: String?): Pair<LocalAsk.Reply, String>? {
            for (one in listOfNotNull(url, at?.let { at(url, it) }).distinct())
                try { return ask.get(one) to one } catch (e: Exception) { /* the next address */ }
            return null
        }
        val (description, reached) = first(answer.location, from) ?: return null
        val (name, app) = (if (description.code in 200..299) device(description.body, description.applicationUrl) else null) ?: return null
        val (state, appUrl) = first(app, authority(reached).substringBefore(':')) ?: return null
        val youtube = (if (state.code in 200..299) app(state.body) else null) ?: return null
        return FoundTv(answer.usn, name.ifEmpty { authority(appUrl).substringBefore(':') }, appUrl, sure = youtube.screenId != null || maker(description.body).equals(OURS, ignoreCase = true))
    }

    /**
     * The other addresses of a small home network (256 addresses or fewer), to be asked one by one
     * when nothing answers the question put to all: many Wi-Fi routers do not pass such a question
     * from one device to another. Nothing for a larger network: that is an office or a school, and
     * asking round there is not ours to do.
     */
    fun neighbours(ip: String, prefix: Int): List<String> {
        if (prefix !in 24..30 || local("http://$ip") == null) return emptyList()
        val n = ip.split('.').map { it.toInt() }
        val size = 1 shl (32 - prefix)
        val base = n[3] and (size - 1).inv()
        return (base + 1 until base + size - 1).filter { it != n[3] }.map { "${n[0]}.${n[1]}.${n[2]}.$it" }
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

/** Sending the question and hearing answers: a real socket in data/DialFind, a fake one in the tests. */
interface DialAir {
    /** To one address ([Dial.GROUP]: to all). A packet that cannot be sent is a packet lost. */
    fun send(text: String, to: String)
    /** The next packet within [ms] milliseconds, with the address it came from; null when none came. */
    fun hear(ms: Int): Pair<String, String>?
}

/**
 * One look for TVs: the question put to all five times over three seconds (a packet of this kind
 * is easily lost, and a TV whose Wi-Fi sleeps misses the first); when [sweep] is not empty and
 * half the look has brought no TV, the same question to each of those addresses once, a few at a
 * time. Runs on the caller's thread; [answered] hears each device once, with where it answered from.
 */
class DialLook(private val air: DialAir, private val now: () -> Long, private val sweep: List<String>, private val going: () -> Boolean, private val anyTv: () -> Boolean, private val answered: (Dial.Answer, String) -> Unit) {
    fun run() {
        val question = Dial.search()
        val start = now()
        val asked = HashSet<String>()
        var sent = 0
        var swept = 0
        var end = LOOK_MS
        while (going()) {
            val at = now() - start
            if (at >= end) break
            if (sent < SENDS.size && at >= SENDS[sent]) { air.send(question, Dial.GROUP); sent++ }
            val sweeping = at >= SWEEP_AFTER_MS && swept < sweep.size && (swept > 0 || !anyTv())
            if (sweeping) {
                for (to in sweep.subList(swept, minOf(swept + SWEEP_STEP, sweep.size))) air.send(question, to)
                swept = minOf(swept + SWEEP_STEP, sweep.size)
                end = at + AFTER_SWEEP_MS
            }
            val (text, from) = air.hear(if (sweeping) 30 else 250) ?: continue
            val answer = Dial.answer(text) ?: continue
            // A device is asked once per look, however often it answers.
            if (asked.size < MAX_DEVICES && asked.add(from + " " + Dial.authority(answer.location))) answered(answer, from)
        }
    }

    companion object {
        val SENDS = longArrayOf(0, 300, 1_000, 2_000, 3_000)
        const val LOOK_MS = 5_000L
        const val SWEEP_AFTER_MS = 2_500L
        const val SWEEP_STEP = 16
        const val AFTER_SWEEP_MS = 2_500L
        const val MAX_DEVICES = 32
    }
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
    /** [said]: the last thing YouTube answered, so a link that fails can be told apart from another. */
    class Failed(val why: Why, val said: String = "") : Exception(why.name)
    /** In the order of how far the link got: the further, the more it tells. */
    enum class Why { NO_ANSWER, NOT_YOUTUBE, NOT_STARTED, NO_YOUTUBE, NOT_LINKED }

    /**
     * The TV's YouTube apps one after the other ([FoundTv.also]): the first is given a short while
     * when another waits behind it (an app that registers a code does so within seconds), the last
     * the whole wait. What is thrown is the last one's failure, or the one that got furthest.
     */
    fun screen(found: FoundTv): RemoteDevice {
        val apps = (listOf(found.appUrl) + found.also).mapNotNull { Dial.local(it) }.distinct()
        if (apps.isEmpty()) throw Failed(Why.NO_ANSWER)
        var worst: Failed? = null
        apps.forEachIndexed { i, appUrl ->
            try { return RemoteDevice(screen(appUrl, if (i < apps.lastIndex) QUICK_TRIES else TRIES), found.name) } catch (e: Failed) {
                if (cancelled()) throw e
                if (worst == null || e.why.ordinal >= worst!!.why.ordinal) worst = e
            }
        }
        throw worst!!
    }

    private fun screen(appUrl: String, tries: Int): String {
        val code = newCode()
        named(appUrl) { running ->
            // Its screen is known but the app is not on screen: asked to come forward, whatever it answers.
            if (!running) try { tv.post(appUrl, Dial.launchBody(code)) } catch (e: Exception) { }
        }?.let { return it }
        val launched = try { tv.post(appUrl, Dial.launchBody(code)) } catch (e: Exception) { throw Failed(Why.NO_ANSWER) }
        if (launched.code !in 200..299) throw Failed(Why.NOT_STARTED)
        var said = ""
        var answered = false
        for (attempt in 0 until tries) {
            if (cancelled()) throw Failed(Why.NOT_LINKED)
            pause(if (attempt == 0) FIRST_PAUSE_MS else PAUSE_MS)
            if (cancelled()) throw Failed(Why.NOT_LINKED)
            // Half way the same code is handed over once more: the TV tells YouTube of it once, and says nothing when that went wrong.
            if (attempt == AGAIN_AT) try { tv.post(appUrl, Dial.launchBody(code)) } catch (e: Exception) { /* it is still asked below */ }
            val screen = try {
                val body = lounge(LoungeWire.PAIR_URL, LoungeWire.pairForm(code))
                answered = true
                LoungeWire.parseScreen(body).also { if (it == null) said = "no screen in the answer" }
            } catch (e: Exception) {
                said = e.message ?: e.javaClass.simpleName
                if (said.startsWith("HTTP ")) answered = true
                null
            }
            if (screen != null) return screen.device.id
            try { named(appUrl)?.let { return it } } catch (e: Failed) { /* the lounge is asked again */ }
        }
        throw Failed(if (answered) Why.NOT_LINKED else Why.NO_YOUTUBE, said)
    }

    /** The screen the TV's app names, once the lounge agrees it exists; null when it names none. */
    private fun named(appUrl: String, taken: (running: Boolean) -> Unit = { }): String? {
        val reply = try { tv.get(appUrl) } catch (e: Exception) { throw Failed(Why.NO_ANSWER) }
        if (reply.code == 404) throw Failed(Why.NOT_YOUTUBE)
        if (reply.code !in 200..299) throw Failed(Why.NO_ANSWER)
        val app = Dial.app(reply.body) ?: throw Failed(Why.NOT_YOUTUBE)
        val id = app.screenId ?: return null
        val token = try { LoungeWire.parseToken(lounge(LoungeWire.TOKEN_URL, LoungeWire.tokenForm(id)), id) } catch (e: Exception) { null }
        if (token == null) return null
        taken(app.running)
        return id
    }

    companion object {
        /** About 40 seconds: a TV that has to start YouTube first often needs more than ten (2026-12-20: 11 s were too few). */
        const val TRIES = 21
        /** About 11 seconds, for an app with another behind it. */
        const val QUICK_TRIES = 6
        const val AGAIN_AT = 7
        const val FIRST_PAUSE_MS = 800L
        const val PAUSE_MS = 2_000L
    }
}
