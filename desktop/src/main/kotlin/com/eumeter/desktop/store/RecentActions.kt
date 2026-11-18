package com.eumeter.desktop.store

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * WHAT YOU JUST DID, and the way back out of it.
 *
 * The phone answers "did that work?" with an undo chip: a line that appears
 * the moment something is recorded, says what it was, and offers Undo for a
 * few seconds. On the desktop a capture simply vanished into the record —
 * the sheet closed and nothing acknowledged it, so the only way to check was
 * to go and look in the Log.
 *
 * A chip that fades after four seconds is a PHONE answer, though. A desktop
 * window is large, usually visible, and often left alone for minutes at a
 * time; something that disappears while you are looking elsewhere is worse
 * than useless. So this keeps a short standing list instead: the last several
 * things recorded, on the home screen, each still undoable. Same information
 * and the same escape hatch, in the shape a desktop wants.
 *
 * UNDO IS A TOMBSTONE, not a hard delete — the same act the Log's delete
 * performs. A row removed any other way would come back on the next sync
 * from whichever device still had it.
 */
class RecentActions {

    /** One thing that happened, and how to take it back. */
    data class Entry(
        val id: Long,
        /** What it was, in the user's words: "Pulse 72", "Quick note". */
        val label: String,
        /** The table and rows, so undo knows what to tombstone. Several
         *  uids when rapid same-metric captures coalesced into one line —
         *  the phone's chip rule, and the whole point: ONE Undo takes back
         *  the burst, so a first accidental tap cannot outlive it. */
        val table: String,
        val uids: List<String>,
        /**
         * The store this was recorded INTO — a room capture belongs to the
         * room's folder, which is a different record from the main one.
         * Carried with the entry rather than assumed from wherever the list
         * happens to be shown, or leaving a room would aim its undo at the
         * wrong record entirely.
         */
        val store: DesktopStore,
        val at: Long,
        /** Set once undone, so the row can say so rather than vanishing. */
        val undone: Boolean = false,
        /** Same-key captures within the merge window join this line. */
        val coalesceKey: String? = null,
        /**
         * The time the line SHOWS: the row's recorded time. Starts as [at];
         * an Edit that moves the recorded time moves this too (Jim,
         * 2026-11-18: after editing a time through the list it "still only
         * shows the old time, doesn't look like it saved"). [at] stays the
         * moment of capture, which is what the merge window measures.
         */
        val shownAt: Long = at,
    ) {
        /** The LATEST row — what Edit opens, like the phone's ✎. */
        val uid: String get() = uids.last()
    }

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    private var nextId = 1L

    /**
     * Record that something happened. Newest first, capped — this is a
     * glance at the last few minutes, not a second Log.
     */
    @Synchronized
    fun add(
        label: String,
        table: String,
        uid: String,
        store: DesktopStore,
        at: Long = System.currentTimeMillis(),
        /** Non-null (e.g. "m:<metricUid>") lets same-metric captures within
         *  [MERGE_WINDOW_MS] join one line — the phone's chip coalescing. */
        coalesceKey: String? = null,
    ) {
        if (uid.isBlank()) return
        if (coalesceKey != null) {
            val idx = _entries.value.indexOfFirst {
                it.coalesceKey == coalesceKey && it.store === store &&
                    !it.undone && at - it.at < MERGE_WINDOW_MS
            }
            if (idx >= 0) {
                val merged = _entries.value[idx]
                    .let { it.copy(label = label, uids = it.uids + uid, at = at, shownAt = at) }
                _entries.value =
                    listOf(merged) + _entries.value.filterIndexed { i, _ -> i != idx }
                return
            }
        }
        _entries.value = (
            listOf(Entry(nextId++, label, table, listOf(uid), store, at, coalesceKey = coalesceKey)) +
                _entries.value
            ).take(MAX)
    }

    /**
     * The line's row was edited: show its new recorded time (and, when the
     * edit changed what the line says, its new label). The line keeps its
     * place, so nothing reshuffles under the cursor.
     */
    @Synchronized
    fun edited(id: Long, recordedAt: Long? = null, label: String? = null) {
        _entries.value = _entries.value.map { e ->
            if (e.id != id) e
            else e.copy(
                shownAt = recordedAt?.takeIf { it > 0L } ?: e.shownAt,
                label = label?.takeIf { it.isNotBlank() } ?: e.label,
            )
        }
    }

    /**
     * Take one back. Tombstones the row and marks the line undone rather
     * than removing it, so the screen does not silently reshuffle under the
     * cursor mid-click — and so "did I just undo that?" has an answer.
     *
     * BRIEFLY. An undone capture no longer exists, so its line must not
     * stand in the list like a recorded one (Jim: undone lines lingered
     * "forever"). It stays just long enough to be that answer, then leaves.
     */
    @Synchronized
    fun undo(id: Long) {
        val e = _entries.value.firstOrNull { it.id == id } ?: return
        if (e.undone) return
        // ALL of them — a coalesced line undoes the whole burst at once.
        e.uids.forEach { u -> e.store.tombstone(e.table, u) }
        markGone(id)
    }

    /** The line's row was deleted elsewhere (its Edit dialog's Delete): say
     *  so the way an undo does, rather than standing as "recorded". */
    @Synchronized
    fun deleted(id: Long) {
        if (_entries.value.none { it.id == id && !it.undone }) return
        markGone(id)
    }

    private fun markGone(id: Long) {
        _entries.value = _entries.value.map { if (it.id == id) it.copy(undone = true) else it }
        reaper.schedule(
            object : java.util.TimerTask() {
                override fun run() = dismiss(id)
            },
            UNDONE_LINGER_MS,
        )
    }

    /** Drop an undone line once its acknowledgement has been seen. */
    @Synchronized
    private fun dismiss(id: Long) {
        _entries.value = _entries.value.filterNot { it.id == id && it.undone }
    }

    /** Clear the list — the user has seen it and wants the space back. */
    @Synchronized
    fun clear() {
        _entries.value = emptyList()
    }

    private companion object {
        /** Enough to cover a burst of captures, few enough to stay a glance. */
        const val MAX = 8

        /** The phone chip's lifetime: captures closer together than this
         *  read as one act, and share one Undo. */
        const val MERGE_WINDOW_MS = 4_000L

        /** How long an undone line stays as acknowledgement before leaving. */
        const val UNDONE_LINGER_MS = 5_000L

        /** Removes undone lines after their linger. Daemon: never holds exit. */
        val reaper = java.util.Timer("recent-undone-reaper", true)
    }
}
