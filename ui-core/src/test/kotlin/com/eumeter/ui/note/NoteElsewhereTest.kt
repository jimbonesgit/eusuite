package com.eumeter.ui.note

import com.eumeter.ui.note.NoteElsewhere.Decision
import com.eumeter.ui.note.NoteElsewhere.OtherSession
import com.eumeter.ui.note.NoteElsewhere.Touch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "touched elsewhere" decision (docs/SESSIONS_ACROSS_DEVICES.md §3). */
class NoteElsewhereTest {
    private val me = "w-desk"
    private val session = OtherSession("sess-1", startedAt = 1_000L)

    @Test fun noSessionElsewhereJustOpens() {
        assertEquals(Decision.JustOpen, NoteElsewhere.decide("n", listOf(Touch("w-phone", 5_000L)), emptyList(), me))
    }

    @Test fun writtenElsewhereDuringTheSessionAsks() {
        val d = NoteElsewhere.decide("n", listOf(Touch(me, 500L), Touch("w-phone", 4_000L), Touch("w-phone", 3_000L)), listOf(session), me)
        assertEquals(Decision.Ask("sess-1", "w-phone", 4_000L), d)
    }

    @Test fun writtenElsewhereOnlyBeforeTheSessionJustOpens() {
        assertEquals(Decision.JustOpen, NoteElsewhere.decide("n", listOf(Touch("w-phone", 900L)), listOf(session), me))
    }

    @Test fun onlyWrittenHereJustOpens() {
        assertEquals(Decision.JustOpen, NoteElsewhere.decide("n", listOf(Touch(me, 5_000L)), listOf(session), me))
    }

    @Test fun anotherPersonsEditsAreNotThisQuestion() {
        assertEquals(
            Decision.JustOpen,
            NoteElsewhere.decide("n", listOf(Touch("w-anna", 5_000L)), listOf(session), me, foreignWriters = setOf("w-anna")),
        )
    }

    @Test fun askedOncePerNotePerSession() {
        val touches = listOf(Touch("w-phone", 5_000L))
        assertEquals(Decision.JustOpen, NoteElsewhere.decide("n", touches, listOf(session), me, answered = setOf("n" to "sess-1")))
        // another note in the same session still asks
        assertTrue(NoteElsewhere.decide("m", touches, listOf(session), me, answered = setOf("n" to "sess-1")) is Decision.Ask)
    }

    @Test fun sentenceNamesTheDeviceAndTheGap() {
        assertEquals(
            "Also open in a session on Pixel (written 3 min ago) · last synced 5 min ago",
            NoteElsewhere.sentence("Pixel", 0L, 3 * 60_000L, "Last synced 5 min ago"),
        )
        assertEquals("Also open in a session on another device (written just now)", NoteElsewhere.sentence(null, 0L, 10L, null))
    }
}
