package com.eumeter.eumessages

/**
 * WHO IS SPEAKING IN A GROUP, BY FACE (Jim, 2026-12-17: "icons for whatsapp contacts in groups"). A group's
 * notification names each message's sender with their own picture (MessagingStyle's person icon); the thread
 * shows it beside the first bubble of each run from them. This is the plain part: which senders a posting gives
 * faces for, what each is filed under, and how many a conversation keeps.
 *
 * Compiled by the phone and the desktop (shared/); plain, tested.
 */
object GroupFaces {
    /** At most this many faces kept per conversation: the ones refreshed longest ago go first. */
    const val PER_CONV = 64
    /** A face is looked at again at most this often (faces change rarely). */
    const val FRESH_MS = 12 * 3600_000L

    /** A sender's name as a file name: the same name (case, spaces, marks of direction aside) is the same file. */
    fun key(sender: String): String {
        val n = sender.replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]"), "").trim().lowercase().replace(Regex("\\s+"), " ")
        return java.security.MessageDigest.getInstance("SHA-1").digest(n.toByteArray()).take(10).joinToString("") { "%02x".format(it) }
    }

    /**
     * The senders whose faces a group's posting carries, newest posting of each first: (name, index of the message
     * carrying it). [senders] = each message's sender name (null for the person themselves); [hasFace] = whether
     * that message's person has a picture.
     */
    fun wanted(senders: List<String?>, hasFace: List<Boolean>): List<Pair<String, Int>> {
        val seen = HashSet<String>()
        val out = ArrayList<Pair<String, Int>>()
        for (i in senders.indices.reversed()) {
            val s = senders[i]?.takeIf { it.isNotBlank() } ?: continue
            if (!hasFace.getOrElse(i) { false }) continue
            if (seen.add(key(s))) out += s to i
        }
        return out
    }

    /** Of a conversation's kept faces (name → when refreshed), the ones to let go so that [PER_CONV] stay. */
    fun overflow(kept: Map<String, Long>, max: Int = PER_CONV): List<String> =
        if (kept.size <= max) emptyList() else kept.entries.sortedBy { it.value }.take(kept.size - max).map { it.key }
}
