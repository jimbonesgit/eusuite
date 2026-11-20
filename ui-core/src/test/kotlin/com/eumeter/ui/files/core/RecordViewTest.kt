package com.eumeter.ui.files.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RecordViewTest {
    @Test fun scanPullsOneArrayAndSkipsTheRest() {
        val json = """{ "metrics": [{"name":"a ] tricky \" [ {","x":[1,2,{"y":"}"}]}], "n": 12.5, "ok": true, "nil": null,
            "obj": {"drawers": "not this one"}, "drawers": [{"uid":"c1","name":"Work"}], "after": [] }"""
        assertEquals("""[{"uid":"c1","name":"Work"}]""", JsonScan.topLevelArray(json.reader(), "drawers"))
        assertNull(JsonScan.topLevelArray("""{"a":1}""".reader(), "drawers"))
        assertNull(JsonScan.topLevelArray("[1,2]".reader(), "drawers"))
    }

    private fun access(root: File) = object : RecordAccess {
        override fun open(rel: String) = File(root, rel).takeIf { it.isFile }?.inputStream()
        override fun list(rel: String) = File(root, rel).listFiles()?.map { RecordAccess.Child(it.name, it.isDirectory, it.length(), it.lastModified()) }
    }

    @Test fun cabinetsRoomsNotesAndLinks() {
        val root = Files.createTempDirectory("rec").toFile()
        File(root, "data.json").writeText("""{"settings":[],"drawers":[
            {"uid":"cab1","name":"Work","parentUid":null,"folderLink":"{\"deviceId\":\"ph\",\"folderUid\":\"f1\",\"name\":\"Camera\"}"},
            {"uid":"d1","name":"Tax: 2026","parentUid":"cab1"},
            {"uid":"cab2","name":"Empty","parentUid":null},
            {"uid":"gone","name":"Old","parentUid":null,"deletedAt":5}]}""")
        File(root, "cabinets/Work/Tax 2026").mkdirs()
        File(root, "cabinets/Work/plan.md").writeText("p")
        File(root, "cabinets/Work/Tax 2026/receipts.md").writeText("r")
        File(root, "rooms/Band/cabinets/Songs").mkdirs()
        File(root, "rooms/Band/data.json").writeText("""{"drawers":[{"uid":"s1","name":"Songs","parentUid":null}]}""")
        File(root, "rooms/Band/cabinets/Songs/riff.md").writeText("x")

        val a = access(root)
        val scopes = RecordView.scopes(a)
        assertEquals(listOf("", "Band"), scopes.map { it.key })
        val main = scopes[0]
        assertEquals(listOf("cab1", "cab2"), main.children(null).map { it.uid })          // deleted cabinet left out; empty one kept
        assertEquals(FolderLink("ph", "f1", "Camera"), main.byUid("cab1")!!.folderLink)
        assertEquals("cabinets/Work/Tax 2026", RecordView.projectionDir(a, main, "d1"))   // ':' sanitised like eumeter does
        assertEquals(listOf("plan.md"), RecordView.notes(a, main, "cab1").map { it.name })
        assertEquals(listOf("receipts.md"), RecordView.notes(a, main, "d1").map { it.name })
        assertTrue(RecordView.notes(a, main, "cab2").isEmpty())
        assertEquals(listOf("riff.md"), RecordView.notes(a, scopes[1], "s1").map { it.name })
        assertEquals(FolderLink("ph", "f1", "Camera"), FolderLink.parse(FolderLink("ph", "f1", "Camera").toJson()))
    }

    @Test fun notesFiledAtHomeAreHomesNotACabinets() {
        val root = Files.createTempDirectory("rec").toFile()
        File(root, "data.json").writeText("""{"drawers":[{"uid":"cab1","name":"Work","parentUid":null}]}""")
        File(root, "cabinets/Work").mkdirs()
        File(root, "cabinets/Work/plan.md").writeText("p")
        File(root, "cabinets/groceries.md").writeText("g")      // filed at home: on disk at the top of cabinets/
        File(root, "cabinets/.hidden.md").writeText("h")
        val a = access(root)
        val main = RecordView.scopes(a)[0]
        assertEquals("eumeter", main.name)                       // the record's top holds Home and the cabinets
        assertEquals(listOf("groceries.md"), RecordView.homeNotes(a, main).map { it.name })
        assertEquals("cabinets/groceries.md", RecordView.homeNotes(a, main).single().path)   // not moved yet: the old place
        // moved: home/ first, the same note never twice, one not yet moved still shown
        File(root, "home").mkdirs()
        File(root, "home/groceries.md").writeText("g")
        File(root, "home/list.md").writeText("l")
        File(root, "cabinets/kept original.md").writeText("k")
        assertEquals(listOf("home/groceries.md", "home/list.md", "cabinets/kept original.md"), RecordView.homeNotes(a, main).map { it.path })
        // the disk mirrors home: a cabinet's folder under home/ is read first; what is only at the old root still shows
        File(root, "home/Work").mkdirs()
        File(root, "home/Work/plan.md").writeText("p")
        File(root, "home/Work/new.md").writeText("n")
        assertEquals("home/Work", RecordView.projectionDir(a, main, "cab1"))
        assertEquals(listOf("home/Work", "cabinets/Work"), RecordView.projectionDirs(a, main, "cab1"))
        assertEquals(listOf("home/Work/new.md", "home/Work/plan.md"), RecordView.notes(a, main, "cab1").map { it.path }.sorted())
        assertEquals("a cabinet folder under home/ is no home note", listOf("groceries.md", "list.md", "kept original.md"),
            RecordView.homeNotes(a, main).map { it.name })
        assertEquals(listOf("new.md", "plan.md"), RecordView.notes(a, main, "cab1").map { it.name }.sorted())   // never a home note inside a cabinet
        assertTrue(RecordView.isHome(RecordView.HOME_PATH))
        assertNull(main.byUid(RecordView.HOME_PATH))             // no drawer can be mistaken for it
    }
}
