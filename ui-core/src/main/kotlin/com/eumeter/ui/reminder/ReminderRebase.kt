package com.eumeter.ui.reminder

import com.eumeter.ui.util.ReminderEditItem
import com.eumeter.ui.util.parseReminderEditItems
import com.eumeter.ui.util.remindersToJson
import org.json.JSONObject

// THE MANAGER'S WORKING COPY MUST NEVER OVERWRITE THE RECORD WHOLESALE.
//
// The manager edits a copy of the set and used to write that copy back
// whole. A copy can be older than the record — a row left open while the
// phone synced a reminder in, a half-made row stashed across a tab switch,
// a one-off that fired and stood itself down meanwhile — and writing it
// back deleted whatever the record had gained since (Jim, 2026-09-30:
// "adding a reminder time after it's made … insta deleted it"; replayed in
// ReminderManagerHarnessTest). Reminders carry no ids, so the repair is a
// three-way merge by content: what the copy STARTED from ([base]), what it
// is now ([mine]) and what the record holds now ([theirs]).

/** [rows] as the record hands them back: trimmed, defaults filled in —
 *  what [parseReminderEditItems] returns after [remindersToJson] wrote
 *  them. Rows the serialiser drops (no text) are absent. */
fun reminderItemsAsStored(rows: List<ReminderEditItem>): List<ReminderEditItem> =
    parseReminderEditItems(JSONObject().put("reminders", remindersToJson(rows)).toString())

/** One row as stored, or null when it would not be stored at all. */
private fun stored(row: ReminderEditItem): ReminderEditItem? =
    if (row.text.isBlank()) null else reminderItemsAsStored(listOf(row)).firstOrNull()

/** The same reminder with every switch on — arming is patched into the
 *  record by the engines and the panel, so two rows that differ only in
 *  their switches are one reminder whose switch moved. */
private fun ReminderEditItem.switchesAside(): ReminderEditItem =
    copy(armed = true, mainArmed = true, also = also.map { it.copy(armed = true) })

/**
 * [mine] carried onto [theirs]: every change the working copy made since
 * [base] is kept, and so is everything the record gained or lost meanwhile.
 *
 *  - a row I did not touch follows the record: kept as the record has it
 *    (switches included), gone if the record dropped it;
 *  - a row I added or edited is kept as I have it, blank rows too;
 *  - a row I removed stays removed;
 *  - a row the record gained is kept, placed after its neighbour there.
 *
 * Both sides editing the SAME row leaves both versions — without ids the
 * two cannot be told apart from an add, and a twin is recoverable where a
 * silent loss is not. Order follows [mine].
 */
fun rebaseReminderItems(
    base  : List<ReminderEditItem>,
    mine  : List<ReminderEditItem>,
    theirs: List<ReminderEditItem>,
): List<ReminderEditItem> {
    if (theirs == base) return mine
    val baseLeft = base.toMutableList()
    val used = BooleanArray(theirs.size)
    fun take(match: (ReminderEditItem) -> Boolean): Int? {
        for (i in theirs.indices) if (!used[i] && match(theirs[i])) { used[i] = true; return i }
        return null
    }
    val out = ArrayList<ReminderEditItem>()
    // Which record row each kept row is, for placing the record's new rows.
    val from = ArrayList<Int?>()
    for (row in mine) {
        val asStored = stored(row)
        val bi = if (asStored == null) -1 else baseLeft.indexOf(asStored)
        if (bi >= 0) {
            // Untouched here: the record decides.
            baseLeft.removeAt(bi)
            // The very same row stays the copy's own object (the open
            // editor keeps its caret and its untrimmed spaces); one whose
            // switch moved in the record takes the record's switches.
            val same = take { it == asStored }
            val ti = same ?: take { it.switchesAside() == asStored!!.switchesAside() }
            if (ti != null) { out += if (same != null) row else theirs[ti]; from += ti }
        } else {
            // Mine — new, edited, or still blank. If the record already
            // holds exactly this row (our own write coming back), it is
            // that row and not a second one.
            out += row
            from += if (asStored == null) null else take { it == asStored }
        }
    }
    // What I removed or rewrote must not come back as the record's news.
    for (b in baseLeft) { take { it == b } ?: take { it.switchesAside() == b.switchesAside() } }
    for (i in theirs.indices) {
        if (used[i]) continue
        var at = -1
        for (k in out.indices) { val f = from[k]; if (f != null && f < i && k > at) at = k }
        out.add(at + 1, theirs[i]); from.add(at + 1, i)
    }
    return out
}
