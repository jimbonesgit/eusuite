package com.eumeter.ui.files.core

import com.eumeter.common.EuApps
import com.eumeter.common.EuLink

/**
 * ANOTHER FAMILY APP ASKS EUMETER TO DELETE ONE OF ITS THINGS
 * (docs/EUFILES_RECORD_OPS.md §3): eufiles sends
 * `eu://eumeter/<note|room|cabinet>/<uid>?do=delete&…`. eumeter finds the
 * thing by uid, words its OWN confirmation (the link's label is only a
 * fallback), and only on the person's yes does anything. The link can
 * come from any app on the phone; the confirmation is what makes that safe.
 * These single asks are the older form: both devices turn one into the
 * record navigator's ([asRecordAsk]), whose one prompt they share.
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

    /** The same ask as the record navigator's, so eumeter has one prompt for a delete whichever way it was asked ([RecordAsk.DELETE]). */
    fun Request.asRecordAsk() = RecordAsk.Request(RecordAsk.DELETE, listOf(RecordAsk.Item(
        when (kind) { Kind.NOTE -> RecordAsk.Kind.THING; Kind.ROOM -> RecordAsk.Kind.ROOM; Kind.CABINET -> RecordAsk.Kind.CABINET }, uid, room, label.orEmpty())))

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
}
