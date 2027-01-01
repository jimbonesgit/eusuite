package com.eumeter.euhome

/**
 * WHAT IS STILL NEWS when "only in the bell" ends (Jim, 2026-12-21: "the delivery of missed notifs needs work -
 * should be aware of what's been opened etc since so it's not overload of info already seen, and separating notifs
 * would be better to see one by one if only what's unseen is presented").
 *
 * A held notification is SEEN, and so not brought back, when since it came:
 *  - its app was in front (Android's usage access, which euhome already holds for phone use: only which app was
 *    resumed when, never what it showed), or
 *  - the person looked over eumeter's bell after it came ([seenUpTo], told by eumeter when its bell opens), or
 *  - it was opened from the bell (it is gone from the bell then, so it is not among [items]).
 * A message is seen in eumessages too, which shows every app's. What was seen in its app also leaves the bell
 * (T63, 2027-01-01); what was only looked over in the bell stays there.
 *
 * Plain Kotlin, no Android: BellAfterTest.
 */
object BellAfter {
    /** Android shows at most 50 notifications of one app and drops the rest unsaid; two are left for the summary and euhome's own. */
    const val ANDROID_MOST = 48

    /** How many more can be shown beside [standing] ones an earlier time gave back and nobody has looked at. */
    fun room(standing: Int): Int = (ANDROID_MOST - standing).coerceAtLeast(0)

    /** [items] held since then, [seenUpTo] = when eumeter's bell was last looked over, [resumed] = pkg → when it came to the front. Oldest first. */
    fun unseen(items: List<Bell.Item>, seenUpTo: Long, resumed: Map<String, List<Long>>): List<Bell.Item> =
        items.filter { i ->
            i.at > seenUpTo && (resumed[i.pkg].orEmpty() + if (i.message) resumed[EUMESSAGES].orEmpty() else emptyList()).none { t -> t >= i.at }
        }.sortedBy { it.at }

    private val EUMESSAGES = com.eumeter.common.EuApps.EUMESSAGES.androidPackage

    /** Does a notification gone for [reason] (NotificationListenerService's number) say it was read? Opened (1), or withdrawn by its app, alone or with all of them (8, 9). Not a swipe, and not euhome's own taking down (10). */
    fun read(reason: Int): Boolean = reason == 1 || reason == 8 || reason == 9

    /**
     * Since when the bell shows what it keeps (T62): while notifications are sent here, and after it, since they began
     * to be. With a copy kept of all that arrives ("Also keep a copy"), that is the whole history once nothing is sent here.
     */
    fun shownFrom(s: com.eumeter.common.NotifBell.Settings, roomAsks: Boolean, roomSince: Long, alwaysSince: Long): Long = when {
        s.always -> alwaysSince
        roomAsks -> roomSince
        s.keep != com.eumeter.common.NotifBell.KEEP_OFF -> 0L
        else -> maxOf(roomSince, alwaysSince)
    }

    /** The summary's title: how many are new, and where the person was. */
    fun title(unseen: Int, where: String): String =
        (if (unseen == 1) "1 notification you haven't seen" else "$unseen notifications you haven't seen") +
            (if (where.isNotBlank()) " from while you were in $where" else " from while they were held")

    /** The summary's line: what else is in the bell ([seen] already seen, [more] past what Android shows). */
    fun line(seen: Int, more: Int = 0): String = listOfNotNull(
        if (more > 0) "$more more in the bell" else null,
        if (seen > 0) (if (seen == 1) "1 you already saw is in the bell" else "$seen you already saw are in the bell") else null,
    ).joinToString(" · ").ifEmpty { "Each one opens where it came from" }
}
