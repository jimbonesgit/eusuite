package com.eumeter.ui.files.core

import com.eumeter.ui.files.core.RecordParts.Delete
import com.eumeter.ui.files.core.RecordParts.Part
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RecordPartsTest {
    private fun part(rel: String, dir: Boolean = false) = RecordParts.classify(rel, dir).part
    private fun del(rel: String, dir: Boolean = false) = RecordParts.classify(rel, dir).delete

    @Test fun `the record and its machinery are never deleted as files`() {
        assertEquals(Part.FOLDER_ITSELF, part("", true))
        for (r in listOf("data.json", "data.json.tmp", "data.conflict-phone.json", "revoked.json", ".eusync-state")) assertEquals(r, Delete.NEVER, del(r))
        assertEquals(Part.RECORD, part("journal", true))
        assertEquals(Part.RECORD, part("journal/abc123.jsonl"))
        assertEquals(Part.RECORD, part("journal/archive/abc-1.jsonl"))
        assertEquals(Part.RECORD, part("cabinets/.manifest"))
        assertEquals(Part.EUFILES, part("eufiles/backup/dev/f1/a.jpg"))
        assertEquals(Part.RECORDINGS, part("audio/2026-11-01 call.m4a"))
        assertEquals(Part.COPIES, part("quick-notes/_all-quick-notes.md"))
        assertEquals(Part.COPIES, part("exports/steps.csv"))
        assertEquals(Part.FAMILY, part("phone-use/w1/2026-11-01.csv"))
        assertEquals(Part.FAMILY, part("eusuite/eumaps/places.json"))
    }

    @Test fun `rooms - the folder is asked of eumeter, its insides are eumeter's`() {
        assertEquals(Part.ROOMS, part("rooms", true))
        assertEquals(Delete.NEVER, del("rooms", true))
        val room = RecordParts.classify("rooms/Band", true)
        assertEquals(Part.ROOM, room.part); assertEquals("Band", room.room); assertEquals(Delete.ASK_EUMETER, room.delete)
        assertEquals(Part.RECORD, part("rooms/Band/data.json"))
        assertEquals(Part.RECORD, part("rooms/Band/journal/w.jsonl"))
        assertEquals(Part.ROOM_PART, part("rooms/Band/quick-notes/x.md"))
        assertEquals(Part.NOTE_COPY, part("rooms/Band/cabinets/Songs/riff.md"))
        assertEquals("cabinets/Songs/riff.md", RecordParts.classify("rooms/Band/cabinets/Songs/riff.md", false).inScope)
    }

    @Test fun `cabinets - notes and cabinets asked, the person's files deleted with words`() {
        assertEquals(Part.CABINETS, part("cabinets", true))
        assertEquals(Delete.ASK_EUMETER, del("cabinets/Work", true))
        assertEquals(Delete.ASK_EUMETER, del("cabinets/Work/plan.md"))
        assertEquals(Delete.ASK_EUMETER, del("cabinets/home note.md"))
        val f = RecordParts.classify("cabinets/Work/scan.pdf", false)
        assertEquals(Part.CABINET_FILE, f.part); assertEquals(Delete.RAW, f.delete); assertTrue(f.canRenameOrMove)
        assertTrue(RecordParts.rawDeleteWords(f, "Work").contains("“Work”"))
    }

    /** The disk mirrors home (2026-11-20): home notes and every cabinet under home/; the folder itself never deleted. */
    @Test fun `home - the notes filed at home and the cabinets, as on home`() {
        assertEquals(Part.HOME, part("home", true))
        assertEquals(Delete.NEVER, del("home", true))
        assertEquals(Part.NOTE_COPY, part("home/groceries.md"))
        assertEquals(Delete.ASK_EUMETER, del("home/groceries.md"))
        assertEquals(Part.NOTE_COPY, part("rooms/Band/home/setlist.md"))
        assertEquals(Part.HOME, part("rooms/Band/home", true))
        assertEquals(Part.CABINET, part("home/Work", true))
        assertEquals(Delete.ASK_EUMETER, del("home/Unsorted", true))
        assertEquals(Part.NOTE_COPY, part("home/Work/Tax 2026/receipts.md"))
        assertEquals(Part.CABINET_FILE, part("home/Work/scan.pdf"))
        assertEquals(Delete.RAW, del("home/Work/scan.pdf"))
        assertTrue(RecordParts.whyNot(RecordParts.classify("home", true)).isNotEmpty())
    }

    @Test fun `the person's own things in eumeter's folder are theirs`() {
        val w = RecordParts.classify("holiday plans/flights.pdf", false)
        assertEquals(Part.USER, w.part); assertEquals(Delete.RAW, w.delete)
        assertTrue(RecordParts.rawDeleteWords(w, null).contains("eusync"))
        // without eusync installed, nothing claims eusync carries anything
        assertFalse(RecordParts.rawDeleteWords(w, null, eusync = false).contains("eusync"))
        assertFalse(RecordParts.rawDeleteWords(RecordParts.classify("home/Work/scan.pdf", false), "Work", eusync = false).contains("eusync"))
        assertFalse(RecordParts.whyNot(RecordParts.classify("data.json", false), eusync = false).contains("eusync"))
        assertFalse(RecordParts.classify("data.json", false).canRenameOrMove)
        assertTrue(RecordParts.whyNot(RecordParts.classify("data.json", false)).isNotEmpty())
    }

    // ── from files to uids ──

    private fun access(root: File) = object : RecordAccess {
        override fun open(rel: String) = File(root, rel).takeIf { it.isFile }?.inputStream()
        override fun list(rel: String) = File(root, rel).listFiles()?.map { RecordAccess.Child(it.name, it.isDirectory, it.length(), it.lastModified()) }
    }

    @Test fun `a note's copy names its note, a folder its cabinet, a room folder its room`() {
        val root = Files.createTempDirectory("rec").toFile()
        File(root, "data.json").writeText("""{"drawers":[
            {"uid":"cab1","name":"Work","parentUid":null},
            {"uid":"d1","name":"Tax: 2026","parentUid":"cab1"}],
            "metrics":[
            {"uid":"n1","name":"Plan","inputType":"NOTE","drawerUid":"cab1","isArchived":false,"deletedAt":null},
            {"uid":"n2abcdefgh","name":"Plan","inputType":"NOTE","drawerUid":"cab1","isArchived":false,"deletedAt":null},
            {"uid":"n3","name":"receipts","inputType":"TODO","drawerUid":"d1","isArchived":false,"deletedAt":null},
            {"uid":"n4","name":"Loose","inputType":"NOTE","drawerUid":null,"isArchived":false,"deletedAt":null},
            {"uid":"n5","name":"Old","inputType":"NOTE","drawerUid":"cab1","isArchived":true,"deletedAt":null},
            {"uid":"m1","name":"Steps","inputType":"NUMBER","drawerUid":"cab1","isArchived":false,"deletedAt":null}]}""")
        File(root, "cabinets/Work/Tax 2026").mkdirs()
        File(root, "cabinets/Work/Plan.md").writeText("p")
        File(root, "cabinets/Work/Plan-n2abcdef.md").writeText("p2")
        File(root, "cabinets/Work/Old.md").writeText("o")
        File(root, "cabinets/Work/Tax 2026/receipts.md").writeText("r")
        File(root, "cabinets/Loose.md").writeText("l")
        File(root, "home/Work/Tax 2026").mkdirs()
        File(root, "home/Loose.md").writeText("l")                 // mid-migration: in both places
        File(root, "home/Work/Plan.md").writeText("p")
        File(root, "home/Work/Plan-n2abcdef.md").writeText("p2")   // the clash, settled as at the old root
        File(root, "rooms/Band/cabinets/Songs").mkdirs()
        File(root, "rooms/Band/data.json").writeText("""{"rooms":[{"uid":"room-1","name":"Band","deletedAt":null}],
            "drawers":[{"uid":"s1","name":"Songs","parentUid":null}],
            "metrics":[{"uid":"r1","name":"riff","inputType":"NOTE","drawerUid":"s1","isArchived":false,"deletedAt":null}]}""")
        File(root, "rooms/Band/cabinets/Songs/riff.md").writeText("x")

        val a = access(root)
        val scopes = RecordView.scopes(a)
        assertEquals("n1", RecordRefs.noteAt(a, scopes, "cabinets/Work/Plan.md")?.uid)
        assertEquals("n2abcdefgh", RecordRefs.noteAt(a, scopes, "cabinets/Work/Plan-n2abcdef.md")?.uid)
        assertEquals("n3", RecordRefs.noteAt(a, scopes, "cabinets/Work/Tax 2026/receipts.md")?.uid)
        assertEquals("n4", RecordRefs.noteAt(a, scopes, "cabinets/Loose.md")?.uid)
        assertEquals("a home note's copy in home/ is the same note", "n4", RecordRefs.noteAt(a, scopes, "home/Loose.md")?.uid)
        assertEquals(mapOf("Loose.md" to "n4"), RecordRefs.notesIn(a, scopes, "home", listOf("Loose.md")).mapValues { it.value.uid })
        assertNull("a cabinet's note is never taken for a home one", RecordRefs.noteAt(a, scopes, "home/receipts.md"))
        assertEquals("cabinets under home are drawers", "n1", RecordRefs.noteAt(a, scopes, "home/Work/Plan.md")?.uid)
        assertEquals("d1", RecordRefs.cabinetAt(a, scopes, "home/Work/Tax 2026")?.uid)
        assertEquals("Work", RecordRefs.cabinetOfFile(scopes, "home/Work/scan.pdf"))
        assertEquals(mapOf("Plan.md" to "n1", "Plan-n2abcdef.md" to "n2abcdefgh"),
            RecordRefs.notesIn(a, scopes, "home/Work", listOf("Plan.md", "Plan-n2abcdef.md")).mapValues { it.value.uid })
        assertNull("archived notes aren't projected — not a live note", RecordRefs.noteAt(a, scopes, "cabinets/Work/Old.md"))
        val riff = RecordRefs.noteAt(a, scopes, "rooms/Band/cabinets/Songs/riff.md")
        assertEquals("r1", riff?.uid); assertEquals("room-1", riff?.roomUid); assertEquals("Band", riff?.room)
        assertEquals(mapOf("Plan.md" to "n1", "Plan-n2abcdef.md" to "n2abcdefgh"),
            RecordRefs.notesIn(a, scopes, "cabinets/Work", listOf("Plan.md", "Plan-n2abcdef.md", "Old.md")).mapValues { it.value.uid })

        assertEquals("d1", RecordRefs.cabinetAt(a, scopes, "cabinets/Work/Tax 2026")?.uid)
        assertEquals("Tax: 2026", RecordRefs.cabinetAt(a, scopes, "cabinets/Work/Tax 2026")?.name)
        assertNull(RecordRefs.cabinetAt(a, scopes, "cabinets/Not a drawer"))
        assertEquals("Work", RecordRefs.cabinetOfFile(scopes, "cabinets/Work/scan.pdf"))
        assertEquals("room-1", RecordRefs.roomUid(a, "Band"))
        assertNull(RecordRefs.roomUid(a, ""))
    }

    @Test fun `two notes that could own one name - no answer, never a guess`() {
        val notes = listOf(RecordRefs.NoteRow("aaaa1111", "A/B", "d", false), RecordRefs.NoteRow("bbbb2222", "A B", "d", false))
        // both sanitise to "A B": with neither suffixed copy present, the plain one can't be told
        assertNull(RecordRefs.noteFor("A B.md", "d", notes, setOf("A B.md")))
        // with one's suffixed copy beside it, the plain one is the other's
        assertEquals("bbbb2222", RecordRefs.noteFor("A B.md", "d", notes, setOf("A B.md", "A B-aaaa1111.md"))?.uid)
        assertNull(RecordRefs.noteFor("scan.pdf", "d", notes, emptySet()))
    }

    @Test fun `the phone's ask is a view of eumeter's thing with do=delete`() {
        val l = EumeterAsks.askLink(EumeterAsks.DELETE_NOTE, mapOf(EumeterAsks.ARG_NOTE to "n1", EumeterAsks.ARG_ROOM to "room-1", EumeterAsks.ARG_NAME to "Plan"))!!
        assertEquals("eu://eumeter/note/n1?label=Plan&do=delete&from=eufiles&room=room-1", l.format())
        val r = EumeterAsks.askLink(EumeterAsks.DELETE_ROOM, mapOf(EumeterAsks.ARG_ROOM to "room-1"))!!
        assertEquals("room", r.kind); assertEquals("room-1", r.id); assertEquals(null, r.params["room"])
        assertNull(EumeterAsks.askLink(EumeterAsks.DELETE_CABINET, emptyMap()))
        assertNull(EumeterAsks.askLink("format-disk", mapOf("x" to "y")))
    }
}
