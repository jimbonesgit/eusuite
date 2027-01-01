package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionLinkTest {
    @Test fun `an edit of a session's note is an edit to that session`() {
        assertEquals("s1", SessionLink.ofEdit(null, "s1", editedEnded = false, clears = false))   // opened from the log while it runs
        assertEquals("s1", SessionLink.ofEdit(null, "s1", editedEnded = true, clears = true))     // after it ended
        assertNull(SessionLink.ofEdit(null, "s1", editedEnded = true, clears = false))            // a note the room carries on
        assertEquals("s2", SessionLink.ofEdit("s2", "s1", editedEnded = true, clears = true))
        assertNull(SessionLink.ofEdit(null, null, editedEnded = false, clears = true))
    }

    @Test fun `answers that have not arrived yet are remembered by their uid`() {
        val kept = SessionLink.withResponse("""{"startSurveyId":3,"startSurveyResponseId":12}""", null, "r-1")
        assertNull(SessionLink.responseId(kept))
        assertEquals("r-1", SessionLink.responseUid(kept))
        val here = SessionLink.withResponse(kept, 40L, "r-1")
        assertEquals(40L, SessionLink.responseId(here))
        // no uid named and none here: the sender's local id is never taken for ours
        assertNull(SessionLink.responseId(SessionLink.withResponse("""{"startSurveyResponseId":12}""", null, null)))
        assertNull(SessionLink.withResponse(null, null, null))
    }

    @Test fun `a version that lost the answers does not take them from the one that has them`() {
        val held = """{"startSurveyId":3,"startSurveyResponseId":12,"startSurveyResponseUid":"r-1"}"""
        assertEquals("r-1", SessionLink.responseUid(SessionLink.keepingResponse("""{"startSurveyId":3}""", held)))
        assertEquals(12L, SessionLink.responseId(SessionLink.keepingResponse(null, held)))
        val other = """{"startSurveyResponseUid":"r-2"}"""
        assertEquals(other, SessionLink.keepingResponse(other, held))
        assertNull(SessionLink.keepingResponse(null, null))
    }
}
