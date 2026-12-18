package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.web.WaReading
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * WHAT WHATSAPP'S OWN PAGE SHOWS OF AN OPEN CHAT, ON THE COMPUTER (2026-12-18; Jim: "do the eumessages desktop
 * reading" — the phone's reading, here). Where eumessages' unseen WhatsApp page is signed in ([Web.browserReady]), a
 * WhatsApp conversation open in the window is read there at most every [EVERY] ms ([Web.read], eubrowser's layer) and
 * what it shows is landed by the shared rules ([Store.mergePage], WaPage): the person's own messages written in
 * WhatsApp itself, messages that came while nothing listened, the reactions drawn under each, and the ticks under the
 * person's own ("Arrived", "Read"; nothing when not known).
 *
 * A chat still unread in WhatsApp is not opened there (that would show the other side it was read): only its count is
 * learnt ([unreadThere]) until it is read in WhatsApp or on the phone. Read in WhatsApp (count 0) = read here too.
 */
class PageRead(private val store: Store, private val web: Web, private val now: () -> Long = System::currentTimeMillis) {
    private val readAt = ConcurrentHashMap<Long, Long>()
    /** What the page last said of each conversation's unread count in WhatsApp; absent = not known. */
    val unreadThere = ConcurrentHashMap<Long, Int>()

    fun wanted(c: Conv): Boolean = c.pkg == Sources.WHATSAPP && c.title.isNotBlank() && web.browserReady(c.pkg)

    /** Reads [c] on the page unless it was read in the last [EVERY] ms. */
    fun read(c: Conv) {
        if (!wanted(c)) return
        val t = now()
        if ((readAt[c.id] ?: Long.MIN_VALUE / 2) > t - EVERY) return
        readAt[c.id] = t
        web.read(c, mayOpen = false) { json -> if (json.isNotBlank()) land(c.id, json) }
    }

    /** One reading, landed. Public for the tests. */
    fun land(conv: Long, json: String, dayFirst: Boolean = dayFirst(), zone: ZoneId = ZoneId.systemDefault()) {
        val r = WaReading.parse(json, dayFirst, zone) ?: return
        if (r.unread >= 0) unreadThere[conv] = r.unread
        if (r.opened && r.seen.isNotEmpty()) store.mergePage(conv, r.seen, r.pictures)
        // read in WhatsApp: read here too (the rule "reading at the source comes back here")
        if (r.unread == 0 && (store.conv(conv)?.unread ?: 0) > 0) store.markRead(conv)
        store.bump()
    }

    companion object {
        const val EVERY = 20_000L

        /** This computer's own order of day and month, which the page (in the browser's language) writes its dates in. */
        fun dayFirst(): Boolean = runCatching {
            val p = (java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT) as java.text.SimpleDateFormat).toPattern()
            p.indexOf('d') < p.indexOf('M')
        }.getOrDefault(true)
    }
}
