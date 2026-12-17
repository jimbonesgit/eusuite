package com.eumeter.ui.files.core

import com.eumeter.common.EuLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** eufiles' asks to delete (docs/EUFILES_RECORD_OPS.md): which links are asks, and what eumeter says. */
class FamilyDeleteAskTest {
    private fun parse(s: String) = EuLink.parse(s)

    @Test fun `the links eufiles sends are asks, by kind and uid`() {
        for ((op, kind) in listOf(
            EumeterAsks.DELETE_NOTE to FamilyDeleteAsk.Kind.NOTE,
            EumeterAsks.DELETE_ROOM to FamilyDeleteAsk.Kind.ROOM,
            EumeterAsks.DELETE_CABINET to FamilyDeleteAsk.Kind.CABINET,
        )) {
            val arg = mapOf(EumeterAsks.DELETE_NOTE to "note", EumeterAsks.DELETE_ROOM to "room", EumeterAsks.DELETE_CABINET to "cabinet")[op]!!
            val args = if (op == EumeterAsks.DELETE_ROOM) mapOf(arg to "u-123", EumeterAsks.ARG_NAME to "Band")
            else mapOf(arg to "u-123", EumeterAsks.ARG_NAME to "Band", EumeterAsks.ARG_ROOM to "r-1")
            val link = EumeterAsks.askLink(op, args)!!
            // Through text and back, as the intent carries it.
            val r = FamilyDeleteAsk.request(parse(link.format()))!!
            assertEquals(kind, r.kind)
            assertEquals("u-123", r.uid)
            assertEquals("Band", r.label)
            assertEquals(if (op == EumeterAsks.DELETE_ROOM) null else "r-1", r.room)
        }
    }

    @Test fun `a plain link is an open, never an ask`() {
        assertNull(FamilyDeleteAsk.request(parse("eu://eumeter/note/u-1")))
        assertNull(FamilyDeleteAsk.request(parse("eu://eumeter/note/u-1?do=open")))
        assertNull(FamilyDeleteAsk.request(parse("eu://eufiles/note/u-1?do=delete")))
        assertNull(FamilyDeleteAsk.request(parse("eu://eumeter/metric/u-1?do=delete")))
        assertNull(FamilyDeleteAsk.request(parse("eu://eumeter/note?do=delete")))
        assertNull(FamilyDeleteAsk.request(null))
    }

    /** The older asks are the same ask (one prompt, archive first): nothing of eumeter's is worded or wiped another way. */
    @Test fun `the older asks become the navigator's own delete`() {
        val r = with(FamilyDeleteAsk) { request(EumeterAsks.askLink(EumeterAsks.DELETE_NOTE, mapOf(EumeterAsks.ARG_NOTE to "n-1", EumeterAsks.ARG_NAME to "Shopping", EumeterAsks.ARG_ROOM to "r-1")))!!.asRecordAsk() }
        assertEquals(RecordAsk.DELETE, r.op)
        assertEquals(listOf(RecordAsk.Item(RecordAsk.Kind.THING, "n-1", "r-1", "Shopping")), r.items)
    }

    @Test fun `the computer's socket ops read the same`() {
        val req = mapOf("op" to "delete-room", "room" to "r-9", "name" to "Band", "from" to "eufiles")
        val r = FamilyDeleteAsk.request(EumeterAsks.DELETE_ROOM) { req[it] }!!
        assertEquals(FamilyDeleteAsk.Kind.ROOM, r.kind)
        assertEquals("r-9", r.uid)
        assertNull(FamilyDeleteAsk.request(EumeterAsks.DELETE_NOTE) { req[it] })
        assertNull(FamilyDeleteAsk.request("open") { req[it] })
    }
}
