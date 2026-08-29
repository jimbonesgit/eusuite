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
        /** The table and row, so undo knows what to tombstone. */
        val table: String,
        val uid: String,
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
    )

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
    ) {
        if (uid.isBlank()) return
        _entries.value = (
            listOf(Entry(nextId++, label, table, uid, store, at)) + _entries.value
            ).take(MAX)
    }

    /**
     * Take one back. Tombstones the row and marks the line undone rather
     * than removing it, so the screen does not silently reshuffle under the
     * cursor mid-click — and so "did I just undo that?" has an answer.
     */
    @Synchronized
    fun undo(id: Long) {
        val e = _entries.value.firstOrNull { it.id == id } ?: return
        if (e.undone) return
        e.store.tombstone(e.table, e.uid)
        _entries.value = _entries.value.map { if (it.id == id) it.copy(undone = true) else it }
    }

    /** Clear the list — the user has seen it and wants the space back. */
    @Synchronized
    fun clear() {
        _entries.value = emptyList()
    }

    private companion object {
        /** Enough to cover a burst of captures, few enough to stay a glance. */
        const val MAX = 8
    }
}
