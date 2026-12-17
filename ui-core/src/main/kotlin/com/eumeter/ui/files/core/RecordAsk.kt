package com.eumeter.ui.files.core

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import org.json.JSONArray
import org.json.JSONObject

/**
 * WHAT EUFILES' RECORD NAVIGATOR ASKS EUMETER TO DO (docs/EUFILES_RECORD_OPS.md
 * §5) — rename, move (housing), archive, unarchive, delete and restore, for one thing
 * or many at once. Shared by both sides: eufiles builds the ask, eumeter
 * parses it, vets it, words its OWN confirmation from what it finds (the
 * names here are only fallbacks), and on yes does it with its own use
 * cases. eufiles never changes the record itself.
 *
 * Carried as:
 *  - computer: a family-socket op with args `items` (JSON) and `to`;
 *  - phone: `eu://eumeter/ask/<op>?items=<json>&to=<…>&from=eufiles`, a VIEW
 *    sent to eumeter's package (eufiles is in front, so eumeter may come
 *    forward). Any app could send it — eumeter's confirmation is what makes
 *    that safe, and it is never skipped.
 */
object RecordAsk {
    const val RENAME = "rename"
    const val MOVE = "move"
    const val ARCHIVE = "archive"
    const val UNARCHIVE = "unarchive"
    /**
     * Out of the way: eumeter's ONE prompt offers the gentle way first (a thing is archived, a cabinet's contents too, a room
     * goes to Deleted rooms) and deleting things for good beside it, a choice of its own (Jim, 2026-12-17: "ask if users
     * want true delete or like archiving tombstone style"). eufiles asks nothing before it: one press, one question.
     */
    const val DELETE = "delete"
    /** A deleted room back from eumeter's Deleted rooms. */
    const val RESTORE = "restore"
    val OPS = listOf(RENAME, MOVE, ARCHIVE, UNARCHIVE, DELETE, RESTORE)

    const val ARG_ITEMS = "items"
    const val ARG_TO = "to"
    /** [ARG_TO] for a move: filed at the record's home (no cabinet). */
    const val TO_HOME = "home"
    /** [ARG_TO] for a move: the record's Unsorted cabinet (eumeter mints it if it isn't there yet). */
    const val TO_UNSORTED = "unsorted"
    /** The link kind on the phone. */
    const val LINK_KIND = "ask"
    /** More than this in one ask is refused: one confirmation must stay readable and checkable. */
    const val MAX_ITEMS = 500

    enum class Kind { THING, CABINET, ROOM }

    /** One thing named in an ask. [room]: the uid of the room whose record holds it (null = the main record; for a ROOM, null). */
    data class Item(val kind: Kind, val uid: String, val room: String? = null, val name: String = "")

    data class Request(val op: String, val items: List<Item>, val to: String? = null)

    // ── carrying it ──

    fun itemsJson(items: List<Item>): String = JSONArray().apply {
        items.forEach { i ->
            put(JSONObject().put("k", i.kind.name.lowercase()).put("u", i.uid).put("r", if (i.kind == Kind.ROOM) "" else i.room.orEmpty()).put("n", i.name))
        }
    }.toString()

    fun parseItems(text: String?): List<Item>? {
        val a = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return null
        return (0 until a.length()).map { idx ->
            val o = a.optJSONObject(idx) ?: return null
            val kind = runCatching { Kind.valueOf(o.optString("k").uppercase()) }.getOrNull() ?: return null
            val uid = o.optString("u").takeIf { it.isNotBlank() } ?: return null
            Item(kind, uid, o.optString("r").takeIf { it.isNotBlank() && kind != Kind.ROOM }, o.optString("n"))
        }
    }

    /** The socket's args (besides `op` and `from`). */
    fun args(r: Request): Map<String, String> = buildMap {
        put(ARG_ITEMS, itemsJson(r.items))
        r.to?.let { put(ARG_TO, it) }
    }

    /** The phone's form. */
    fun link(r: Request): EuLink {
        val params = linkedMapOf(ARG_ITEMS to itemsJson(r.items), EumeterAsks.ARG_FROM to EuApps.EUFILES.name)
        r.to?.let { params[ARG_TO] = it }
        return EuLink(EuApps.EUMETER.name, LINK_KIND, r.op, params = params)
    }

    /** From the socket: [op] and its args; null for anything that isn't a well-formed ask. */
    fun request(op: String, args: (String) -> String?): Request? {
        if (op !in OPS) return null
        val items = parseItems(args(ARG_ITEMS)) ?: return null
        return Request(op, items, args(ARG_TO)?.takeIf { it.isNotEmpty() }).takeIf { vet(it) == null }
    }

    /** From a link: null for any other link (an open, a delete-note ask…). */
    fun request(link: EuLink?): Request? {
        if (link == null || link.app != EuApps.EUMETER.name || link.kind != LINK_KIND) return null
        return request(link.id) { link.params[it] }
    }

    /**
     * Is this ask well-formed? Null when it is; otherwise why not. Applied by
     * both sides (eufiles before sending, eumeter on receipt); what it can't
     * know — whether the things exist, whether a destination is in the same
     * record — eumeter settles against its own rows.
     */
    fun vet(r: Request): String? {
        if (r.op !in OPS) return "unknown-op"
        if (r.items.isEmpty()) return "nothing-named"
        if (r.items.size > MAX_ITEMS) return "too-many"
        if (r.items.map { it.kind to it.uid }.toSet().size != r.items.size) return "named-twice"
        return when (r.op) {
            RENAME -> when {
                r.items.size != 1 -> "rename-one"
                r.to.isNullOrBlank() -> "no-name"
                r.to.length > 200 -> "name-too-long"
                else -> null
            }
            MOVE -> when {
                r.to.isNullOrBlank() -> "no-destination"
                r.items.any { it.kind == Kind.ROOM } -> "rooms-dont-move"
                r.items.map { it.room }.toSet().size != 1 -> "one-record"
                r.items.any { it.kind == Kind.CABINET } && r.to == TO_HOME -> "cabinet-home"
                r.items.any { it.kind == Kind.CABINET && it.uid == r.to } -> "into-itself"
                else -> null
            }
            ARCHIVE, UNARCHIVE -> if (r.items.any { it.kind != Kind.THING }) "things-only" else null
            RESTORE -> if (r.items.any { it.kind != Kind.ROOM }) "rooms-only" else null
            else -> null
        }
    }

    // ── eumeter's words ──

    /** A thing eumeter found for an ask, named as eumeter knows it. */
    data class Found(
        val item: Item,
        /** "note", "to-do list", "cabinet", "drawer", "room"… */
        val noun: String,
        /** What goes with it, for a delete: "312 entries", "4 things inside". */
        val detail: String? = null,
        /** A room someone else shares with you: deleting it is leaving it. */
        val sharedWithYou: Boolean = false,
        /** In the archive already: all that is left to do to it is delete it for good. */
        val archived: Boolean = false,
    )

    /**
     * The confirmation eumeter shows. [forGood]: the words of a second choice beside [confirm] that can't be taken back
     * (null: there is none). When [confirm] itself is that choice ([destructive] with things), [wipes] says so.
     */
    data class Ask(val title: String, val body: String, val confirm: String, val destructive: Boolean, val forGood: String? = null, val wipes: Boolean = false)

    const val FOR_GOOD = "Delete for good"

    private fun q(s: String) = "“${s.trim().ifEmpty { "Untitled" }}”"

    private fun listed(found: List<Found>): String {
        val shown = found.take(12).joinToString("\n") { f ->
            "• " + q(f.item.name) + " — " + f.noun + (f.detail?.let { " · $it" } ?: "") + if (f.sharedWithYou) " · shared with you: you leave it" else ""
        }
        return if (found.size > 12) "$shown\n• and ${found.size - 12} more" else shown
    }

    private fun some(found: List<Found>) =
        if (found.size == 1) q(found[0].item.name) else "${found.size} things"

    /**
     * eumeter's confirmation for [op] over what it found. [missing]: how many
     * named things it could not find (already gone) — said, never hidden.
     * [toLabel]: where a move goes, as eumeter names it.
     */
    fun ask(op: String, found: List<Found>, missing: Int = 0, to: String? = null, toLabel: String? = null): Ask {
        val gone = if (missing > 0) "\n\n$missing named ${if (missing == 1) "thing isn't" else "things aren't"} here any more and ${if (missing == 1) "is" else "are"} left out." else ""
        val asked = "eufiles asked eumeter to "
        return when (op) {
            RENAME -> Ask("Rename ${q(found.single().item.name)}?",
                "${asked}rename this ${found.single().noun} to ${q(to.orEmpty())}. The new name reaches every device it syncs to.$gone",
                "Rename", destructive = false)
            MOVE -> Ask("Move ${some(found)} to ${toLabel ?: "there"}?",
                "${asked}move ${if (found.size == 1) "this" else "these"} into ${toLabel ?: "another place"} in the same record. " +
                    "Its tile goes with it; other windows of it stay where they are.\n\n" + listed(found) + gone,
                "Move", destructive = false)
            ARCHIVE -> Ask("Archive ${some(found)}?",
                "${asked}archive ${if (found.size == 1) "this" else "these"}. Their tiles come off every surface; history is kept, " +
                    "and Settings › Manage › Archived brings them back.\n\n" + listed(found) + gone,
                "Archive", destructive = false)
            UNARCHIVE -> Ask("Bring back ${some(found)}?",
                "${asked}take ${if (found.size == 1) "this" else "these"} out of the archive. Each gets a tile where it is housed.\n\n" + listed(found) + gone,
                "Bring back", destructive = false)
            RESTORE -> Ask("Restore ${some(found)}?",
                "${asked}bring ${if (found.size == 1) "this room" else "these rooms"} back from Deleted rooms, with everything recorded in ${if (found.size == 1) "it" else "them"}.\n\n" +
                    listed(found) + gone, "Restore", destructive = false)
            else -> {
                val things = found.filter { it.item.kind == Kind.THING }
                val cabinets = found.filter { it.item.kind == Kind.CABINET }
                val rooms = found.filter { it.item.kind == Kind.ROOM }
                val leaving = rooms.isNotEmpty() && rooms.size == found.size && rooms.all { it.sharedWithYou }
                val fresh = things.filter { !it.archived }
                val wipes = things.isNotEmpty() && fresh.isEmpty()
                val n = things.size
                val says = buildList {
                    if (fresh.isNotEmpty()) add("Archive keeps ${if (n == 1) "it" else "every thing"} with all its history: " +
                        "its tiles come off, and Archived brings it back. ${FOR_GOOD} removes ${if (n == 1) "it" else "each thing"} and its history on every device, and nothing brings it back.")
                    if (wipes) add((if (n == 1) "It is" else "They are") + " in the archive already. " + FOR_GOOD + " removes " + (if (n == 1) "it and its history" else "them and their history") +
                        " on every device, and nothing brings " + (if (n == 1) "it" else "them") + " back.")
                    if (cabinets.isNotEmpty()) add((if (cabinets.size == 1) "The ${cabinets[0].noun} goes" else "The cabinets go") +
                        ", with the drawers and doors. What is inside is archived, not deleted.")
                    if (rooms.any { !it.sharedWithYou }) add("A room goes with everything recorded in it, kept together, and Deleted rooms brings it back.")
                    if (rooms.any { it.sharedWithYou }) add("A room shared with you is left, not deleted: what you recorded stays with it on this device, and it lives on for the others.")
                }
                Ask(
                    if (leaving) "Leave ${some(found)}?" else "Delete ${some(found)}?",
                    "eufiles asked for this. " + says.joinToString(" ") + "\n\n" + listed(found) + gone,
                    when {
                        leaving -> "Leave"
                        wipes -> FOR_GOOD
                        things.size == found.size -> "Archive"
                        things.isNotEmpty() -> "Archive"
                        cabinets.size == 1 && rooms.isEmpty() -> "Delete " + cabinets[0].noun
                        rooms.size == 1 && cabinets.isEmpty() -> "Delete room"
                        else -> "Delete ${found.size}"
                    },
                    destructive = fresh.isEmpty(),
                    forGood = FOR_GOOD.takeIf { fresh.isNotEmpty() },
                    wipes = wipes,
                )
            }
        }
    }

    /** The one line said once it is done; with an Undo beside it wherever eumeter can take it back ([undoable]). */
    fun done(op: String, found: List<Found>, wiped: Boolean): String {
        val only = found.singleOrNull()
        fun said(verb: String) = verb + " " + some(found)
        return when (op) {
            DELETE -> when {
                wiped && found.all { it.item.kind == Kind.THING } -> said("Deleted") + " for good"
                only?.sharedWithYou == true -> said("Left")
                only?.item?.kind == Kind.ROOM -> said("Moved") + " to Deleted rooms"
                only?.item?.kind == Kind.CABINET -> said("Deleted") + (if (only.detail == "empty") "" else ", what was in it is archived")
                found.all { it.item.kind == Kind.THING } -> said("Archived")
                else -> "Put away ${found.size} things"
            }
            ARCHIVE -> said("Archived"); UNARCHIVE -> said("Brought back"); RESTORE -> said("Restored")
            MOVE -> said("Moved"); else -> "Renamed"
        }
    }

    /** Can eumeter take [op] on [found] back, whole? Archiving and deleting a room can be; a cabinet's delete and a wipe can't. */
    fun undoable(op: String, found: List<Found>, wiped: Boolean): Boolean = when (op) {
        ARCHIVE -> true
        DELETE -> !wiped && found.none { it.item.kind == Kind.CABINET || it.sharedWithYou }
        else -> false
    }

    /** The noun eumeter uses for a metric's kind (its stored inputType). */
    fun noun(inputType: String?): String = when (inputType?.uppercase()) {
        "NOTE" -> "note"
        "TODO" -> "to-do list"
        "BOOLEAN" -> "yes / no"
        "NUMERIC", "INTEGER" -> "number"
        "STRING" -> "text entry"
        "MULTIPLE_CHOICE" -> "multiple choice"
        "SURVEY" -> "survey"
        "DURATION" -> "duration"
        "ALARM" -> "alarm"
        "TIMER" -> "timer"
        "REMINDER" -> "reminder"
        "WIDGET" -> "app"
        "SPACER" -> "spacer"
        else -> "metric"
    }
}
