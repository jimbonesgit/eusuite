package com.eumeter.eusync.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * COOPERATIVE REVOCATION — "you have been removed from this record".
 *
 * The folder is already a channel every device reads, so it can carry more
 * than data: one small file lists the devices that are no longer welcome,
 * and each eusync checks whether it is named there before it syncs. A
 * revoked device stops on its own, says so plainly, and (if asked) removes
 * its local copy.
 *
 * WHAT THIS IS AND IS NOT. This is not access control — the endpoint still
 * grants that, and a device that ignores this file, or is modified not to
 * read it, keeps working. It is the honest-device case, which is the one
 * that actually happens: a phone you sold, a laptop you no longer use, a
 * friend who left the room. For those, this does the whole job — you press
 * a button here and that device stops, wherever it is, next time it syncs.
 *
 * For the hostile case, this file is not the answer and must never be
 * presented as one: revoke the folder's real permissions (Drive share,
 * WebDAV password) or the device simply carries on.
 *
 * Pure Kotlin — the phone and the desktop must agree exactly on who is
 * revoked, so the rule lives once, here.
 */
object Revocations {

    /** Lives at the root of the record, beside data.json. */
    const val FILE_NAME = "revoked.json"

    const val KIND = "eumeter-revocations"

    /** One revoked device. */
    data class Entry(
        val writerId: String,
        /** When the revocation was issued (wall clock of the issuer). */
        val at: Long,
        /** Who issued it, so a device can say who removed it. */
        val byWriterId: String = "",
        val byName: String = "",
        /** True when the issuer asked the device to clear its local copy.
         *  Advisory: only an honest device will act on it. */
        val wipeLocal: Boolean = false,
        /** Set once the revoked device has seen this and stood down — the
         *  issuer can then show "it stopped" rather than "we asked". */
        val acknowledgedAt: Long = 0L,
    )

    fun parse(text: String?): List<Entry> {
        if (text.isNullOrBlank()) return emptyList()
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyList()
        val arr = root.optJSONArray("revoked") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("writerId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Entry(
                writerId = id,
                at = o.optLong("at"),
                byWriterId = o.optString("byWriterId"),
                byName = o.optString("byName"),
                wipeLocal = o.optBoolean("wipeLocal"),
                acknowledgedAt = o.optLong("acknowledgedAt"),
            )
        }
    }

    fun render(entries: List<Entry>): String = JSONObject()
        .put("kind", KIND)
        .put("version", 1)
        .put(
            "revoked",
            JSONArray().also { arr ->
                entries.sortedBy { it.writerId }.forEach { e ->
                    arr.put(
                        JSONObject()
                            .put("writerId", e.writerId)
                            .put("at", e.at)
                            .put("byWriterId", e.byWriterId)
                            .put("byName", e.byName)
                            .put("wipeLocal", e.wipeLocal)
                            .put("acknowledgedAt", e.acknowledgedAt),
                    )
                }
            },
        )
        .toString()

    /**
     * Combine two versions of the list.
     *
     * Like the journals, this is append-mostly and must never lose an
     * entry: two devices revoking different people at once would otherwise
     * clobber each other, and a dropped revocation is a device that
     * silently keeps syncing. Per writer the RICHER record wins — the
     * higher `at`, and an acknowledgement once it exists, because an ack
     * only ever adds information.
     */
    fun merge(a: List<Entry>, b: List<Entry>): List<Entry> {
        val out = LinkedHashMap<String, Entry>()
        for (e in a + b) {
            val cur = out[e.writerId]
            out[e.writerId] = when {
                cur == null -> e
                else -> Entry(
                    writerId = e.writerId,
                    at = maxOf(cur.at, e.at),
                    byWriterId = if (e.at >= cur.at) e.byWriterId.ifBlank { cur.byWriterId }
                    else cur.byWriterId.ifBlank { e.byWriterId },
                    byName = if (e.at >= cur.at) e.byName.ifBlank { cur.byName }
                    else cur.byName.ifBlank { e.byName },
                    // Either side asking for a wipe is enough.
                    wipeLocal = cur.wipeLocal || e.wipeLocal,
                    // An acknowledgement is information; keep the first one.
                    acknowledgedAt = listOf(cur.acknowledgedAt, e.acknowledgedAt)
                        .filter { it > 0 }.minOrNull() ?: 0L,
                )
            }
        }
        return out.values.toList()
    }

    /** The entry revoking [writerId], or null when it is still welcome. */
    fun entryFor(entries: List<Entry>, writerId: String?): Entry? =
        writerId?.takeIf { it.isNotBlank() }?.let { id -> entries.firstOrNull { it.writerId == id } }

    /**
     * A device must never be able to revoke itself out of its own record by
     * accident, nor un-revoke itself by issuing a list without its own
     * entry. Both are guarded at the call site, but the rule is stated here
     * so it is testable: you cannot revoke yourself.
     */
    fun canRevoke(selfWriterId: String?, targetWriterId: String): Boolean =
        targetWriterId.isNotBlank() && targetWriterId != selfWriterId
}
