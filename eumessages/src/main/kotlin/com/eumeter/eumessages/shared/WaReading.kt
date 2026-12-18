package com.eumeter.eumessages.web

import com.eumeter.eumessages.WaPage
import org.json.JSONObject
import java.time.ZoneId

/**
 * One reading of a chat on WhatsApp's page (the phone: assets/waweb.js `read`; the computer: eubrowser's layer, EumessagesWebChild `read`), as eumessages takes it: the chat's unread count
 * in WhatsApp, whether the chat was opened, and its messages as [WaPage.Seen] with each picture's bytes. Plain (no
 * Android), so it is tested on the JVM.
 *
 * A message the page draws with several pictures (an album) becomes as many messages, one picture each, as the
 * notifications bring them: "wid", "wid#1", "wid#2"… so each matches its own notification row.
 */
object WaReading {
    class Reading(val unread: Int, val opened: Boolean, val seen: List<WaPage.Seen>, val pictures: Map<Int, ByteArray>)

    fun parse(json: String, dayFirst: Boolean, zone: ZoneId): Reading? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val seen = ArrayList<WaPage.Seen>()
        val pictures = HashMap<Int, ByteArray>()
        val msgs = o.optJSONArray("msgs")
        for (i in 0 until (msgs?.length() ?: 0)) {
            val m = msgs!!.optJSONObject(i) ?: continue
            val wid = m.optString("id").takeIf { it.isNotBlank() } ?: continue
            val out = m.optBoolean("out")
            val pre = WaPage.pre(m.optString("pre"), dayFirst, zone)
            val reacts = m.optJSONArray("reacts")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optString("e") to it.optInt("n", 1) } }.orEmpty()
            val data = m.optJSONArray("data")?.let { a -> (0 until a.length()).map { bytes(a.optString(it)) } }.orEmpty()
            val n = maxOf(m.optInt("pictures"), 0)
            val text = m.optString("text").trim()
            val base = WaPage.Seen(
                wid, out, if (out) "" else pre?.second.orEmpty(), pre?.first ?: -1, text,
                pictures = minOf(n, 1), ticks = WaPage.ticks(m.optString("ticks")), reacts = WaPage.reacts(reacts),
            )
            if (n <= 1) {
                data.firstOrNull()?.let { pictures[seen.size] = it }
                seen += base
            } else for (k in 0 until n) {
                data.getOrNull(k)?.let { pictures[seen.size] = it }
                // the caption and the reactions stand on the album's first picture
                seen += if (k == 0) base else base.copy(wid = "$wid#$k", text = "", reacts = "")
            }
        }
        return Reading(o.optInt("unread", -1), o.optBoolean("opened"), seen, pictures)
    }

    private fun bytes(dataUrl: String): ByteArray? {
        if (!dataUrl.startsWith("data:image/")) return null
        return runCatching { java.util.Base64.getDecoder().decode(dataUrl.substringAfter("base64,")) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }
}
