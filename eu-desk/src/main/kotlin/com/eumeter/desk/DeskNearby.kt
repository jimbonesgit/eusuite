package com.eumeter.desk

import com.eumeter.common.EuApps
import com.eumeter.common.LinkFamily
import com.eumeter.common.LinkFrames
import org.json.JSONArray
import org.json.JSONObject

/**
 * THE DEVICE LINK, FROM ANY FAMILY APP ON THE COMPUTER (docs/DEVICE_LINK.md):
 * eusync owns it; everyone else asks eusync's family socket
 * ([LinkFamily] has the words). eusync not running, or its Nearby off: every
 * ask answers "no" quietly, and an app shows "Open on phone" / "Send to
 * phone" only when [offers] says so. Blocking (a socket ask): off the UI thread.
 */
object DeskNearby {
    /** Whether eusync's Nearby has [ch] switched on here. */
    fun offers(ch: String): Boolean =
        FamilySocket.ask(EuApps.EUSYNC, JSONObject().put("op", "hello"), 800)?.optJSONArray("offers")
            ?.let { a -> (0 until a.length()).any { a.optString(it) == LinkFamily.offer(ch) } } == true

    fun status(): JSONObject? = FamilySocket.ask(EuApps.EUSYNC, JSONObject().put("op", LinkFamily.STATUS))

    /** Sends [frame] on [ch]; null when it went, else why not. */
    fun send(ch: String, frame: JSONObject): String? {
        val r = FamilySocket.ask(EuApps.EUSYNC, JSONObject().put("op", LinkFamily.SEND).put("ch", ch).put("frame", frame), 4_000)
            ?: return "eusync isn't running. Nearby lives in eusync › Settings › Nearby."
        return if (r.optBoolean("ok")) null else r.optString("why").ifBlank { "It could not be sent." }
    }

    /** "Open on phone": a web address or a family link. */
    fun openOnPhone(url: String, title: String = ""): String? =
        if (!LinkFrames.openable(url)) "Only web addresses and eu links can be opened on the phone."
        else send(LinkFrames.OPEN, LinkFrames.open(url, title))

    fun clipToPhone(text: String): String? = send(LinkFrames.CLIP, LinkFrames.clip(text))

    /** Files to the phone (paths on this computer); null when eusync took them (they go one after another). */
    fun sendFiles(paths: List<String>): String? {
        val r = FamilySocket.ask(EuApps.EUSYNC, JSONObject().put("op", LinkFamily.FILE).put("paths", JSONArray(paths)), 30_000)
            ?: return "eusync isn't running. Nearby lives in eusync › Settings › Nearby."
        return if (r.optBoolean("ok")) null else r.optString("why").ifBlank { "It could not be sent." }
    }

    /** The newest one-time code from the phone, while fresh: (code, from), else null. */
    fun code(): Pair<String, String>? = FamilySocket.ask(EuApps.EUSYNC, JSONObject().put("op", LinkFamily.CODE), 1_000)
        ?.takeIf { it.optBoolean("ok") && it.optString("code").isNotBlank() }
        ?.let { it.optString("code") to it.optString("from") }
}
