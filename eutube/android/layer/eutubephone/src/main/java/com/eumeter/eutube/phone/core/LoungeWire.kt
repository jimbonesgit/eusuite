package com.eumeter.eutube.phone.core

import com.eumeter.eutube.json.Json
import java.net.URLEncoder

/**
 * The words of YouTube's "lounge", the protocol a YouTube app on a phone uses to control one on a
 * TV, as the REMOTE says them. SmartTube holds the other half: its receiver
 * (MediaServiceCore …/lounge/LoungeService, CommandItem, CommandParams, and common's
 * RemoteController) listens for exactly the commands written here and reports with exactly the
 * events read here, so those names and fields are taken from its source. What is NOT in its
 * source, because a screen never does it, is how a remote joins: asking which screen a code
 * belongs to ([PAIR_URL]) and binding as a remote ([bindQuery]). Those two are written from how
 * the protocol is commonly described and have never been tried against the service
 * (eutube/docs/remote.md §2).
 *
 * Pure text in, pure text out: no network here. data/LoungeRemote does the asking.
 */
object LoungeWire {
    const val PAIR_URL = "https://www.youtube.com/api/lounge/pairing/get_screen"
    /** SmartTube's InfoManager.getTokenInfo asks the same address for its own screen. */
    const val TOKEN_URL = "https://www.youtube.com/api/lounge/pairing/get_lounge_token_batch"
    /** SmartTube's BindParams.BASE_BIND_URL, without its query. */
    const val BIND_URL = "https://www.youtube.com/api/lounge/bc/bind"

    class Screen(val device: RemoteDevice, val token: String)

    fun pairForm(code: String): Map<String, String> = mapOf("pairing_code" to code)

    /** The answer to [PAIR_URL]: {"screen": {"screenId": …, "loungeToken": …, "name": …}}. */
    fun parseScreen(json: String): Screen? {
        val screen = Json.obj(Json.obj(Json.parseOrNull(json))?.get("screen")) ?: return null
        val id = Json.text(screen["screenId"])?.takeIf { it.isNotEmpty() } ?: return null
        val token = Json.text(screen["loungeToken"])?.takeIf { it.isNotEmpty() } ?: return null
        return Screen(RemoteDevice(id, Json.text(screen["name"]).orEmpty().ifEmpty { id }), token)
    }

    fun tokenForm(screenId: String): Map<String, String> = mapOf("screen_ids" to screenId)

    /** The answer to [TOKEN_URL]: {"screens": [{"screenId": …, "loungeToken": …}]} (SmartTube's TokenInfoList). */
    fun parseToken(json: String, screenId: String): String? {
        val screens = Json.list(Json.obj(Json.parseOrNull(json))?.get("screens")) ?: return null
        val mine = screens.mapNotNull { Json.obj(it) }.let { all -> all.firstOrNull { Json.text(it["screenId"]) == screenId } ?: all.singleOrNull() }
        return Json.text(mine?.get("loungeToken"))?.takeIf { it.isNotEmpty() }
    }

    /** The address part of the request that opens a session; what it says is in its body, [openFields], as remotes that are known to work send it. */
    fun openQuery(rid: Int): Map<String, String> = linkedMapOf("RID" to rid.toString(), "VER" to "8", "CVER" to "1", "auth_failure_option" to "send_error")

    fun openFields(remoteId: String, remoteName: String, token: String): Map<String, String> = linkedMapOf(
        "app" to "web", "mdx-version" to "3", "name" to remoteName, "id" to remoteId, "device" to "REMOTE_CONTROL",
        "capabilities" to "que,dsdtr,atp,vsp", "ui" to "false", "theme" to "cl", "loungeIdToken" to token, "count" to "0")

    /**
     * The query of every request to [BIND_URL] on a session that is open. With [listen]: the long request the screen's events arrive
     * on. With one and not [listen]: a command (POST, body = [fields]).
     */
    fun bindQuery(remoteId: String, remoteName: String, token: String, rid: Int, sid: String? = null, gsession: String? = null, listen: Boolean = false, lastIndex: Int = -1): Map<String, String> {
        val q = LinkedHashMap<String, String>()
        q["device"] = "REMOTE_CONTROL"
        q["id"] = remoteId
        q["name"] = remoteName
        q["app"] = "youtube-desktop"
        q["mdxVersion"] = "3"
        q["loungeIdToken"] = token
        q["VER"] = "8"
        q["v"] = "2"
        q["CVER"] = "1"
        if (sid != null) q["SID"] = sid
        if (gsession != null) q["gsessionid"] = gsession
        if (listen) {
            q["RID"] = "rpc"; q["CI"] = "0"; q["TYPE"] = "xmlhttp"
            q["AID"] = lastIndex.coerceAtLeast(0).toString()
        } else {
            q["RID"] = rid.toString()
            if (sid != null && lastIndex >= 0) q["AID"] = lastIndex.toString()
        }
        return q
    }

    /**
     * A command as the form fields SmartTube's receiver reads back as a CommandItem: "setPlaylist"
     * (videoId, currentTime in seconds, currentIndex), "addVideo", "play", "pause", "seekTo"
     * (newTime in seconds), "setVolume" (volume), "next", "previous", "stopVideo". [ofs] counts
     * the commands sent on the session, from zero.
     */
    fun fields(command: RemoteCommand, ofs: Int): Map<String, String> {
        val f = LinkedHashMap<String, String>()
        f["count"] = "1"
        f["ofs"] = ofs.toString()
        fun name(value: String) { f["req0__sc"] = value }
        when (command) {
            is RemoteCommand.PlayNow -> {
                name("setPlaylist")
                f["req0_videoId"] = command.videoId
                f["req0_currentTime"] = seconds(command.positionMs)
                f["req0_currentIndex"] = "0"
                f["req0_videoIds"] = command.videoId
            }
            is RemoteCommand.AddToQueue -> { name("addVideo"); f["req0_videoId"] = command.videoId }
            RemoteCommand.Play -> name("play")
            RemoteCommand.Pause -> name("pause")
            is RemoteCommand.SeekTo -> { name("seekTo"); f["req0_newTime"] = seconds(command.positionMs) }
            RemoteCommand.Next -> name("next")
            RemoteCommand.Previous -> name("previous")
            is RemoteCommand.SetVolume -> { name("setVolume"); f["req0_volume"] = command.percent.coerceIn(0, 100).toString() }
            RemoteCommand.Stop -> name("stopVideo")
        }
        return f
    }

    private fun seconds(ms: Long): String = (ms.coerceAtLeast(0) / 1000).toString()

    /** key=value&… with both sides escaped: a query or a form body. */
    fun form(fields: Map<String, String>): String = fields.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }

    private fun enc(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    /** One thing said on the session: its running number, its name, its fields. */
    class Message(val index: Int, val name: String, val params: Map<String, Any?>, val args: List<Any?>)

    /**
     * The session's stream cut into messages. It arrives as a count, a line end, then a JSON list
     * of [number, [name, …]] (the shape of SmartTube's own test record,
     * MediaServiceCore …/test/resources/lounge/bind.txt), over and over, in pieces of any size.
     * The lists are found by their brackets, so the count is never trusted.
     */
    class Chunks {
        private val held = StringBuilder()

        fun feed(text: String): List<Message> {
            held.append(text)
            val out = ArrayList<Message>()
            while (true) {
                val from = held.indexOf("[")
                if (from < 0) { held.setLength(0); break }
                val to = endOfList(held, from)
                if (to < 0) { if (from > 0) held.delete(0, from); break }
                val list = Json.list(Json.parseOrNull(held.substring(from, to + 1)))
                held.delete(0, to + 1)
                list?.forEach { raw -> message(raw)?.let { out += it } }
            }
            return out
        }

        /** Where the list opening at [from] closes; -1 while it has not all arrived. */
        private fun endOfList(text: CharSequence, from: Int): Int {
            var depth = 0; var inString = false; var i = from
            while (i < text.length) {
                val c = text[i]
                if (inString) { if (c == '\\') i++ else if (c == '"') inString = false }
                else when (c) { '"' -> inString = true; '[' -> depth++; ']' -> { depth--; if (depth == 0) return i } }
                i++
            }
            return -1
        }
    }

    fun message(raw: Any?): Message? {
        val pair = Json.list(raw) ?: return null
        val index = Json.number(pair.getOrNull(0))?.toInt() ?: return null
        val body = Json.list(pair.getOrNull(1)) ?: return null
        val name = body.getOrNull(0) as? String ?: return null
        return Message(index, name, Json.obj(body.getOrNull(1)).orEmpty(), body.drop(1))
    }

    /** The session's two names, said first on a new session: ["c", SID, …] and ["S", gsessionid]. */
    fun sessionId(message: Message): String? = if (message.name == "c") message.args.getOrNull(0) as? String else null
    fun gsessionId(message: Message): String? = if (message.name == "S") message.args.getOrNull(0) as? String else null

    /**
     * What a message means to the remote; null for the ones that mean nothing to it ("noop", the
     * session's names, "loungeStatus", other remotes coming and going). The three reports are the
     * ones SmartTube's CommandParams writes: "nowPlaying", "onStateChange", "onVolumeChanged".
     */
    fun event(message: Message): RemoteEvent? {
        val p = message.params
        return when (message.name) {
            "nowPlaying" -> RemoteEvent.NowPlaying(Json.text(p["videoId"])?.takeIf { it.isNotEmpty() }, phase(p["state"]), millis(p["currentTime"]), millis(p["duration"]))
            "onStateChange" -> RemoteEvent.StateChanged(phase(p["state"]), millis(p["currentTime"]), millis(p["duration"]))
            "onVolumeChanged" -> Json.number(p["volume"])?.let { RemoteEvent.Volume(it.toInt().coerceIn(0, 100)) }
            "loungeScreenDisconnected" -> RemoteEvent.ScreenGone
            else -> null
        }
    }

    /** SmartTube's CommandParams: 1 playing, 2 paused, 3 what a phone shows as a spinner; anything else, nothing playing. */
    private fun phase(state: Any?): TvPhase = when (Json.number(state)?.toInt()) {
        1 -> TvPhase.PLAYING
        2 -> TvPhase.PAUSED
        3 -> TvPhase.BUFFERING
        else -> TvPhase.IDLE
    }

    /** Seconds as the screen writes them ("12.5") to milliseconds; 0 when absent. */
    private fun millis(seconds: Any?): Long = Json.number(seconds)?.let { (it * 1000).toLong() }?.coerceAtLeast(0) ?: 0
}
