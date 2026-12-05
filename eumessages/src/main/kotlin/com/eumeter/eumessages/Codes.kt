package com.eumeter.eumessages

import android.content.Context
import com.eumeter.common.LinkFrames
import com.eumeter.common.OneTimeCode
import com.eumeter.seam.EuNearby
import java.util.concurrent.Executors

/**
 * A ONE-TIME CODE that just arrived, offered to the computer (docs/DEVICE_LINK.md
 * L3, docs/INTEGRATION.md §5.4): eubrowser's login fill there shows it beside
 * eusafe's. Only while eusync's Nearby has "One-time codes" on (at both ends:
 * that switch is the person's opt-in, nothing here adds another), only for a
 * message arriving now (not one the phone already had), once per code and
 * conversation. Nothing is kept; the code goes once over the link and the
 * computer forgets it after a few minutes.
 */
object Codes {
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "eumessages-codes").apply { isDaemon = true } }
    private val sent = object : LinkedHashMap<String, Long>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > 50
    }

    /** [p]'s incoming messages, from [from] (the app's label or the sender), freshly landed in conversation [conv]. */
    fun offer(context: Context, conv: Long, from: String, p: Parsed) {
        val now = System.currentTimeMillis()
        val found = p.messages.filter { !it.out && now - it.time < 3 * 60_000 }
            .mapNotNull { m -> OneTimeCode.find(m.text)?.let { it to m.time } }
            .lastOrNull() ?: return
        val c = context.applicationContext
        work.execute {
            runCatching {
                val key = "$conv:${found.first}"
                synchronized(sent) { if (key in sent) return@runCatching }
                if (!EuNearby.offers(c, LinkFrames.CODE)) return@runCatching
                if (EuNearby.send(c, LinkFrames.CODE, LinkFrames.code(found.first, from, found.second)) == null) synchronized(sent) { sent[key] = now }
            }
        }
    }
}
