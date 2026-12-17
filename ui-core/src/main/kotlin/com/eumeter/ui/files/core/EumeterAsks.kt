package com.eumeter.ui.files.core

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink

/**
 * WHAT EUFILES ASKS EUMETER TO DO — the names both sides use
 * (docs/EUFILES_RECORD_OPS.md). Here, in ui-core, because ui-core is
 * compiled into eumeter too: eumeter answers with the very same constants.
 *
 * eumeter always confirms in its own window and does the deletion its own
 * way; eufiles only names the thing. An eumeter that doesn't list an op in
 * its `hello` offers is never asked it (older eumeters keep working: the
 * actions just aren't offered).
 */
object EumeterAsks {
    /** Delete a standing note (or to-do). Args: [ARG_NOTE] uid, [ARG_ROOM] room uid ("" = main record), [ARG_NAME]. */
    const val DELETE_NOTE = "delete-note"
    /** Delete (or, for a room someone else shares with you, leave) a room. Args: [ARG_ROOM] uid, [ARG_NAME]. */
    const val DELETE_ROOM = "delete-room"
    /** Delete a cabinet or drawer (eumeter's own rule for what it held). Args: [ARG_CABINET] uid, [ARG_ROOM], [ARG_NAME]. */
    const val DELETE_CABINET = "delete-cabinet"
    /** Already in eumeter: open an eu://eumeter/… link (a note in its editor). */
    const val OPEN = "open"

    /** What an ask comes back with when eumeter has no such live thing (the socket's own word). */
    const val NOT_FOUND = "not-found"

    const val ARG_NOTE = "note"
    const val ARG_ROOM = "room"
    const val ARG_CABINET = "cabinet"
    const val ARG_NAME = "name"
    const val ARG_FROM = "from"

    /** The link param that turns a VIEW of eumeter's thing into "ask to delete it" on the phone. */
    const val PARAM_DO = "do"
    const val DO_DELETE = "delete"

    /** The family link for a note, to edit it in eumeter (eu://eumeter/note/<uid>). */
    fun noteLink(uid: String, name: String?) = EuLink(EuApps.EUMETER.name, "note", uid, label = name)

    /**
     * The phone's form of an ask: a VIEW of eumeter's thing with do=delete,
     * sent to eumeter's package (eu://eumeter/<kind>/<uid>?do=delete&room=…&from=eufiles).
     * eumeter's activity takes it and shows its own confirmation.
     */
    fun askLink(op: String, args: Map<String, String>): EuLink? {
        // the record navigator's asks (rename, move, archive, unarchive, delete — RecordAsk)
        if (op in RecordAsk.OPS) return RecordAsk.request(op) { args[it] }?.let(RecordAsk::link)
        val (kind, id) = when (op) {
            DELETE_NOTE -> "note" to args[ARG_NOTE]
            DELETE_ROOM -> "room" to args[ARG_ROOM]
            DELETE_CABINET -> "cabinet" to args[ARG_CABINET]
            else -> return null
        }
        if (id.isNullOrBlank()) return null
        val params = linkedMapOf(PARAM_DO to DO_DELETE, ARG_FROM to EuApps.EUFILES.name)
        if (op != DELETE_ROOM) args[ARG_ROOM]?.takeIf { it.isNotBlank() }?.let { params[ARG_ROOM] = it }
        return EuLink(EuApps.EUMETER.name, kind, id, label = args[ARG_NAME], params = params)
    }
}
