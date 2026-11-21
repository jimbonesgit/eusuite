package com.eumeter.eumessages

import org.json.JSONArray
import org.json.JSONObject

/**
 * MARK ALL READ, HELD FOR THE CHIP'S LIFE (Jim, 2026-11-21: "then just do
 * it on a 5 second delay so the undo can work before its sent"). A Mark all
 * read is read in eumessages at once; what it tells the world outside — a
 * Signal read receipt and read sync, another app's "mark as read", the
 * phone's SMS store, eumail's mail, the computer link, a desktop
 * notification closing — waits [HOLD_MS] as one batch. Undo inside that time
 * takes the batch back and nothing ever left; otherwise it goes.
 *
 * The batches are written down (phone: prefs, desktop: the store's prefs)
 * the moment they are made, so a batch whose time came while the app was
 * gone goes on the next start: never dropped, never sent after an Undo
 * (the one who takes a batch out of the list — the sender or the Undo — is
 * the only one who acts on it; [take] under one lock).
 *
 * Compiled by the phone and the desktop (shared/); plain, tested without either.
 */
class HeldReads(private val load: () -> String?, private val save: (String) -> Unit) {

    /** One Mark all read: each conversation's id and the unread count it had; eumail's threads by their ids. */
    data class Batch(val id: Long, val due: Long, val counts: Map<Long, Int>, val mail: List<String>) {
        val snapshot get() = ReadSnapshot(counts)
    }

    private val lock = Any()

    fun all(): List<Batch> = synchronized(lock) { decode(load()) }

    /** Holds a new batch until [now] + [HOLD_MS]; written down before this returns. */
    fun hold(counts: Map<Long, Int>, mail: List<String>, now: Long): Batch = synchronized(lock) {
        val list = decode(load())
        val b = Batch(maxOf(now, (list.maxOfOrNull { it.id } ?: 0) + 1), now + HOLD_MS, counts, mail)
        save(encode(list + b))
        b
    }

    /** Takes batch [id] out of the list: the caller now owns it (sends it, or undoes it). Null = already taken. */
    fun take(id: Long): Batch? = synchronized(lock) {
        val list = decode(load())
        val b = list.firstOrNull { it.id == id } ?: return null
        save(encode(list - b))
        b
    }

    /** Every held conversation id (a count from elsewhere must not turn them unread while they wait). */
    fun heldConvs(): Set<Long> = all().flatMap { it.counts.keys }.toSet()

    /** Every held mail thread id (shown read here while they wait). */
    fun heldMail(): Set<String> = all().flatMap { it.mail }.toSet()

    companion object {
        /** How long a Mark all read waits for its Undo: the chip's life. */
        const val HOLD_MS = 5_000L

        fun encode(list: List<Batch>): String = JSONArray().apply {
            for (b in list) put(JSONObject().put("id", b.id).put("due", b.due)
                .put("counts", JSONObject().apply { for ((k, v) in b.counts) put(k.toString(), v) })
                .put("mail", JSONArray(b.mail)))
        }.toString()

        fun decode(text: String?): List<Batch> = runCatching {
            val a = JSONArray(text ?: return emptyList())
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                val c = o.optJSONObject("counts") ?: JSONObject()
                val m = o.optJSONArray("mail") ?: JSONArray()
                Batch(o.getLong("id"), o.getLong("due"),
                    c.keys().asSequence().associate { it.toLong() to c.getInt(it) },
                    (0 until m.length()).map { m.getString(it) })
            }
        }.getOrDefault(emptyList())
    }
}
