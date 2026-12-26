package com.eumeter.eusync.nearby

/**
 * WHEN THE PHONE SAYS SOMETHING ABOUT THE LINK, and what. Jim, 2026-12-25: "when Bluetooth connection out of range
 * don't need permanent notif, once that its gone is enough then until reconnected don't need notif, only the changes
 * not the state."
 *
 *  - GONE once, when a link that was up has been away for a short grace; nothing more until it is back.
 *  - BACK once, and only if GONE was said.
 *  - A link that flaps says nothing inside the grace. A link that keeps going (GONE said within [OFTEN_MS]) gets the
 *    longer grace, so the edge of the room is not a stream of notices.
 *  - What the person did (Bluetooth off, the permission taken back, the pairing removed) is not news to them: the
 *    departure ends unsaid. Nearby switched off, another computer chosen, the key forgotten: [NearbyNews] starts over.
 *
 * Plain Kotlin, no Android and no clock of its own, so every case is a unit test (NearbyNewsTest). Kept as one short
 * line ([text]) across the end of the process, a restart of the phone and an update of eusync: a link that was up when
 * the process ended counts as lost from the first look after it.
 */
data class NearbyNews(
    /** The link was up when last looked. */
    val linked: Boolean = false,
    /** Since when a link that was up is away, while its grace runs; 0 = no departure is open. */
    val lostAt: Long = 0,
    /** GONE was said and BACK has not been. */
    val goneSaid: Boolean = false,
    /** When GONE was last said; 0 = never. */
    val goneAt: Long = 0,
) {
    enum class Say { GONE, BACK }
    data class Step(val next: NearbyNews, val say: Say? = null)

    /** The grace a departure gets that is open at [now]. */
    fun grace(now: Long): Long = if (goneAt > 0 && now - goneAt in 0..OFTEN_MS) LONG_GRACE_MS else GRACE_MS

    /** A departure is open: the link is still being waited for, and nothing has been said. */
    val waiting: Boolean get() = lostAt > 0

    /**
     * One look at the link. [up]: it is linked now. [could]: it could be, as far as this phone goes (Bluetooth on,
     * allowed, the computer still paired); when not, that was the person's own doing.
     */
    fun look(now: Long, up: Boolean, could: Boolean): Step {
        if (up) return Step(NearbyNews(linked = true, goneAt = goneAt), if (goneSaid) Say.BACK else null)
        val n = if (linked) copy(linked = false, lostAt = now) else this
        if (!n.waiting) return Step(n)
        if (!could) return Step(n.copy(lostAt = 0))
        // the phone's clock was set back: the grace begins again
        if (now < n.lostAt) return Step(n.copy(lostAt = now))
        if (now - n.lostAt < n.grace(now)) return Step(n)
        return Step(n.copy(lostAt = 0, goneSaid = true, goneAt = now), Say.GONE)
    }

    fun text(): String = "$linked $lostAt $goneSaid $goneAt"

    companion object {
        const val GRACE_MS = 60_000L
        const val LONG_GRACE_MS = 5 * 60_000L
        const val OFTEN_MS = 30 * 60_000L

        /** [text] read back; anything else is a fresh start. */
        fun parse(s: String?): NearbyNews {
            val p = s?.split(" ")?.takeIf { it.size == 4 } ?: return NearbyNews()
            return NearbyNews(p[0].toBoolean(), p[1].toLongOrNull() ?: 0, p[2].toBoolean(), p[3].toLongOrNull() ?: 0)
        }
    }
}
