package com.eumeter.ui.files.core

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import org.json.JSONArray
import org.json.JSONObject

/**
 * WHAT EUFILES' RECORD NAVIGATOR ASKS EUMETER TO DO (docs/EUFILES_RECORD_OPS.md
 * §5) — rename, move (housing), archive, unarchive and delete, for one thing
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
    const val DELETE = "delete"
    val OPS = listOf(RENAME, MOVE, ARCHIVE, UNARCHIVE, DELETE)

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
    )

    /** The confirmation eumeter shows. */
    data class Ask(val title: String, val body: String, val confirm: String, val destructive: Boolean)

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
            else -> {
                val leaving = found.isNotEmpty() && found.all { it.sharedWithYou }
                Ask(
                    if (leaving) "Leave ${some(found)}?" else "Delete ${some(found)}?",
                    "${asked}delete ${if (found.size == 1) "this" else "these"}. This permanently deletes " +
                        (if (found.size == 1) "it" else "them") + " on every device the record syncs to — a thing with all its history, " +
                        "a cabinet with its drawers (what was inside is archived), a room with its record " +
                        "(a room shared with you is left, not deleted). This cannot be undone.\n\n" + listed(found) + gone,
                    if (leaving) "Leave" else if (found.size == 1) "Delete" else "Delete ${found.size}",
                    destructive = true,
                )
            }
        }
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
