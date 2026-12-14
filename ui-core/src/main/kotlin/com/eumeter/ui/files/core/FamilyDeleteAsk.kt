package com.eumeter.ui.files.core

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink

/**
 * ANOTHER FAMILY APP ASKS EUMETER TO DELETE ONE OF ITS THINGS
 * (docs/EUFILES_RECORD_OPS.md §3): eufiles sends
 * `eu://eumeter/<note|room|cabinet>/<uid>?do=delete&…`. eumeter finds the
 * thing by uid, words its OWN confirmation (the link's label is only a
 * fallback), and only on the person's yes deletes it exactly as its own
 * Delete does: tombstones that travel, a room closed properly. The link can
 * come from any app on the phone; the confirmation is what makes that safe,
 * and it is the same on both devices: the phone (MainActivity +
 * FamilyDeletes) and the computer (FamilyDoor + App) word it from here.
 */
object FamilyDeleteAsk {
    enum class Kind { NOTE, ROOM, CABINET }

    /** What was asked, before anything is looked up. */
    data class Request(
        val kind: Kind,
        val uid: String,
        val label: String?,
        /** The room whose record holds a note or cabinet; null = the main record. */
        val room: String? = null,
    )

    /** The confirmation to show for a thing that was found. */
    data class Ask(
        val kind: Kind,
        val uid: String,
        /** The row id the deletion acts on on the phone (metric, room or drawer id); 0 on the computer, which goes by uid. */
        val rowId: Long,
        val title: String,
        val body: String,
        /** The destructive button's words. */
        val confirm: String,
    )

    /** An eu://eumeter link that asks for a deletion, or null for any other link (open it as before). */
    fun request(link: EuLink?): Request? {
        if (link == null || link.app != EuApps.EUMETER.name) return null
        if (link.params[EumeterAsks.PARAM_DO] != EumeterAsks.DO_DELETE) return null
        val kind = when (link.kind) {
            "note" -> Kind.NOTE
            "room" -> Kind.ROOM
            "cabinet", "drawer" -> Kind.CABINET
            else -> return null
        }
        if (link.id.isBlank()) return null
        return Request(kind, link.id, link.label, link.params[EumeterAsks.ARG_ROOM]?.takeIf { it.isNotBlank() && kind != Kind.ROOM })
    }

    /** The computer's form: a socket op and its args ([EumeterAsks]), or null for any other op. */
    fun request(op: String, args: (String) -> String?): Request? {
        val (kind, id) = when (op) {
            EumeterAsks.DELETE_NOTE -> Kind.NOTE to args(EumeterAsks.ARG_NOTE)
            EumeterAsks.DELETE_ROOM -> Kind.ROOM to args(EumeterAsks.ARG_ROOM)
            EumeterAsks.DELETE_CABINET -> Kind.CABINET to args(EumeterAsks.ARG_CABINET)
            else -> return null
        }
        if (id.isNullOrBlank()) return null
        return Request(
            kind, id, args(EumeterAsks.ARG_NAME)?.takeIf { it.isNotBlank() },
            args(EumeterAsks.ARG_ROOM)?.takeIf { it.isNotBlank() && kind != Kind.ROOM },
        )
    }

    /** “Name” in quotes, or a plain noun when there is no name at all. */
    fun quoted(name: String?, fallback: String): String =
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { "“$it”" } ?: fallback

    fun noteAsk(uid: String, rowId: Long, name: String?, todo: Boolean) = Ask(
        Kind.NOTE, uid, rowId,
        title = "Delete ${quoted(name, if (todo) "this to-do" else "this note")}?",
        body = "Another app asked eumeter to delete this ${if (todo) "to-do" else "note"}. " +
            "This permanently deletes it and all its history, on every device it syncs to. This cannot be undone.",
        confirm = "Delete",
    )

    fun roomAsk(uid: String, rowId: Long, name: String?, sharedWithYou: Boolean) = if (sharedWithYou) Ask(
        Kind.ROOM, uid, rowId,
        title = "Leave ${quoted(name, "this room")}?",
        body = "Another app asked eumeter to delete this room. It is shared with you, so it is left, not deleted: " +
            "what you recorded in it stays with the room on this device (eumeter's Deleted rooms brings it back), " +
            "nothing new arrives, and the room lives on for the others.",
        confirm = "Leave room",
    ) else Ask(
        Kind.ROOM, uid, rowId,
        title = "Delete ${quoted(name, "this room")}?",
        body = "Another app asked eumeter to delete this room — its whole record. It goes with everything recorded in it, " +
            "kept together and apart from the rest; eumeter's Deleted rooms brings it back.",
        confirm = "Delete room",
    )

    fun cabinetAsk(uid: String, rowId: Long, name: String?, isCabinet: Boolean, inside: Int): Ask {
        val noun = if (isCabinet) "cabinet" else "drawer"
        return Ask(
            Kind.CABINET, uid, rowId,
            title = "Delete ${quoted(name, "this $noun")}?",
            body = "Another app asked eumeter to delete this $noun. " + when (inside) {
                0 -> "It is empty; it and its doors are removed."
                else -> "Everything inside — $inside thing${if (inside == 1) "" else "s"} — is archived (history kept); " +
                    "the $noun, the drawers in it and its doors are removed."
            },
            confirm = "Delete $noun",
        )
    }
}
