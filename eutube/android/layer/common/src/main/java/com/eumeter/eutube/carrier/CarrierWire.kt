package com.eumeter.eutube.carrier

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * What can be said over the carrier, and nothing else: a CLOSED vocabulary. A remote may ask a
 * screen to play one thing (a YouTube video by id, or a web address that plays as it is, with a
 * title), to queue one, and to pause, resume, seek, step, set the volume, stop; a screen reports
 * what it plays and where it stands. There is no word for an app, a file, a setting, an intent or
 * a command line, and none can be smuggled in: every field of every message is checked by the
 * end that receives it, and a message that fails is the end of the connection.
 */
sealed class CarrierCommand {
    /** Exactly one of [videoId] and [address] is set. */
    data class Play(val videoId: String?, val address: String?, val title: String, val positionMs: Long = 0) : CarrierCommand()
    data class Queue(val videoId: String?, val address: String?, val title: String) : CarrierCommand()
    object Resume : CarrierCommand()
    object Pause : CarrierCommand()
    data class Seek(val positionMs: Long) : CarrierCommand()
    object Next : CarrierCommand()
    object Previous : CarrierCommand()
    data class Volume(val percent: Int) : CarrierCommand()
    object Stop : CarrierCommand()
    /** "Say where you stand." */
    object Ask : CarrierCommand()
}

sealed class CarrierReport {
    /** [state]: 0 nothing, 1 playing, 2 paused, 3 loading. With nothing playing, [videoId] and [address] are both null. */
    data class Now(val videoId: String?, val address: String?, val title: String, val state: Int, val positionMs: Long, val durationMs: Long) : CarrierReport()
    data class Volume(val percent: Int) : CarrierReport()
    /** The screen is ending the session on purpose (switched off, or this remote was turned away). */
    object Bye : CarrierReport()
}

object CarrierWire {
    /** No line on the carrier is longer; a longer one ends the connection unread. */
    const val MAX_LINE = 8192
    const val MAX_ADDRESS = 2048
    const val MAX_TITLE = 300
    const val MAX_NAME = 60
    const val MAX_POSITION_MS = 7L * 24 * 3600 * 1000
    const val PORT = 47216
    const val SERVICE_TYPE = "_eutube._tcp"

    private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{6,20}$")

    fun videoId(text: String?): String? = text?.takeIf { VIDEO_ID.matches(it) }

    /** A web address a player may be handed: http or https, with a host, of a sane length, nothing else. */
    fun address(text: String?): String? {
        if (text == null || text.length > MAX_ADDRESS || text.any { it.isWhitespace() || it.code < 0x20 }) return null
        return try {
            val uri = URI(text)
            val scheme = uri.scheme?.lowercase()
            if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrEmpty()) text else null
        } catch (e: Exception) { null }
    }

    /** Words shown on a screen: one line, no control characters, cut to [max]. */
    fun words(text: String?, max: Int): String = text.orEmpty().filter { it.code >= 0x20 && it.code != 0x7F }.trim().take(max)

    private fun position(text: String?): Long? = text?.toLongOrNull()?.takeIf { it in 0..MAX_POSITION_MS }

    fun encode(command: CarrierCommand): String = form(when (command) {
        is CarrierCommand.Play -> item("play", command.videoId, command.address, command.title) + ("pos" to command.positionMs.toString())
        is CarrierCommand.Queue -> item("queue", command.videoId, command.address, command.title)
        CarrierCommand.Resume -> mapOf("t" to "resume")
        CarrierCommand.Pause -> mapOf("t" to "pause")
        is CarrierCommand.Seek -> mapOf("t" to "seek", "pos" to command.positionMs.toString())
        CarrierCommand.Next -> mapOf("t" to "next")
        CarrierCommand.Previous -> mapOf("t" to "prev")
        is CarrierCommand.Volume -> mapOf("t" to "vol", "v" to command.percent.toString())
        CarrierCommand.Stop -> mapOf("t" to "stop")
        CarrierCommand.Ask -> mapOf("t" to "ask")
    })

    private fun item(t: String, videoId: String?, address: String?, title: String): Map<String, String> =
        linkedMapOf("t" to t).apply { if (videoId != null) put("id", videoId) else put("url", address.orEmpty()); put("title", title) }

    /** Null for anything outside the vocabulary or with a field out of bounds. */
    fun command(text: String): CarrierCommand? {
        val f = fields(text) ?: return null
        fun only(vararg names: String) = f.keys.all { it == "t" || it in names }
        return when (f["t"]) {
            "play", "queue" -> {
                if (!only("id", "url", "title", "pos")) return null
                val id = f["id"]; val url = f["url"]
                if ((id == null) == (url == null)) return null
                val videoId = if (id != null) videoId(id) ?: return null else null
                val address = if (url != null) address(url) ?: return null else null
                val title = words(f["title"], MAX_TITLE)
                if (f["t"] == "play") CarrierCommand.Play(videoId, address, title, if ("pos" in f) position(f["pos"]) ?: return null else 0)
                else if ("pos" in f) null else CarrierCommand.Queue(videoId, address, title)
            }
            "resume" -> CarrierCommand.Resume.takeIf { only() }
            "pause" -> CarrierCommand.Pause.takeIf { only() }
            "seek" -> if (only("pos")) position(f["pos"])?.let { CarrierCommand.Seek(it) } else null
            "next" -> CarrierCommand.Next.takeIf { only() }
            "prev" -> CarrierCommand.Previous.takeIf { only() }
            "vol" -> if (only("v")) f["v"]?.toIntOrNull()?.takeIf { it in 0..100 }?.let { CarrierCommand.Volume(it) } else null
            "stop" -> CarrierCommand.Stop.takeIf { only() }
            "ask" -> CarrierCommand.Ask.takeIf { only() }
            else -> null
        }
    }

    fun encode(report: CarrierReport): String = form(when (report) {
        is CarrierReport.Now -> linkedMapOf("t" to "now", "state" to report.state.toString(), "pos" to report.positionMs.toString(), "dur" to report.durationMs.toString(), "title" to report.title).apply {
            if (report.videoId != null) put("id", report.videoId) else if (report.address != null) put("url", report.address)
        }
        is CarrierReport.Volume -> mapOf("t" to "vol", "v" to report.percent.toString())
        CarrierReport.Bye -> mapOf("t" to "bye")
    })

    fun report(text: String): CarrierReport? {
        val f = fields(text) ?: return null
        return when (f["t"]) {
            "now" -> {
                val state = f["state"]?.toIntOrNull()?.takeIf { it in 0..3 } ?: return null
                val id = f["id"]; val url = f["url"]
                if (id != null && url != null) return null
                CarrierReport.Now(if (id != null) videoId(id) ?: return null else null, if (url != null) address(url) ?: return null else null,
                    words(f["title"], MAX_TITLE), state, position(f["pos"]) ?: return null, position(f["dur"]) ?: return null)
            }
            "vol" -> f["v"]?.toIntOrNull()?.takeIf { it in 0..100 }?.let { CarrierReport.Volume(it) }
            "bye" -> CarrierReport.Bye
            else -> null
        }
    }

    /** key=value&…, both sides escaped. */
    fun form(fields: Map<String, String>): String = fields.entries.joinToString("&") { enc(it.key) + "=" + enc(it.value) }

    /** Null when it is not such text, or a name comes twice. */
    fun fields(text: String): Map<String, String>? {
        if (text.isEmpty() || text.length > MAX_LINE) return null
        val out = LinkedHashMap<String, String>()
        for (pair in text.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) return null
            val key = dec(pair.substring(0, eq)) ?: return null
            val value = dec(pair.substring(eq + 1)) ?: return null
            if (out.put(key, value) != null) return null
        }
        return out
    }

    fun enc(text: String): String = URLEncoder.encode(text, "UTF-8")
    fun dec(text: String): String? = try { URLDecoder.decode(text, "UTF-8") } catch (e: Exception) { null }
}
