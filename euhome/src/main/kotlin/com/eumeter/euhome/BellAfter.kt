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
 * Everything stays in the bell's history either way; only what is brought back changes.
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
        items.filter { it.at > seenUpTo && resumed[it.pkg].orEmpty().none { t -> t >= it.at } }.sortedBy { it.at }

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
