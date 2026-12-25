package com.eumeter.app.domain.usecase

import com.eumeter.app.data.audio.OwnRecordings
import com.eumeter.app.data.local.entity.SyncRowCodec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/** An audio row that came from outside names no file of this phone but a recording of its own (OwnRecordings; docs/EUSYNC_SPEC.md §17). Made-up folders. */
class OwnRecordingsTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun row(k: String, v: String) = JSONObject().put("durationMs", 1).put("timestamp", 1_700_000_000_000L).put(k, v).put("uid", "u").put("updatedAt", 1).put("writerId", "w")
    private fun path(k: String, v: String) = SyncRowCodec.audio(row(k, v), null, null, "u").filePath

    @Test fun `a carried row's path reaches the entity word for word, and only a recording's place is believed`() {
        val home = tmp.newFolder("external", "files"); val private = tmp.newFolder("private"); val secret = File(private, "prefs.xml").apply { writeText("made up") }
        val own = File(home, "audio_1700000000000.m4a").apply { writeText("sound") }; File(home, "diagnostics").mkdirs(); File(home, "diagnostics/log.txt").writeText("x")
        Files.createSymbolicLink(File(home, "link.m4a").toPath(), secret.toPath())
        for (k in listOf("legacyFilePath", "audioFile")) {
            for (bad in listOf(secret.path, "${home.path}/../../private/prefs.xml", "${home.path}/link.m4a", "${home.path}/diagnostics/log.txt", home.path, "/data/data/com.eumeter.app/databases/eumeter.db", "audio/x.m4a", "../x")) {
                val p = path(k, bad); assertEquals("the row keeps what it said", bad, p)
                assertNull("$k $bad", OwnRecordings.file(listOf(home), p))
            }
            // the old recordings on real phones: every version's place and names
            assertEquals(own, OwnRecordings.file(listOf(home), path(k, own.path)))
            assertEquals("not there just now is no refusal", File(home, "2026-01-02_030405.m4a"), OwnRecordings.file(listOf(home), path(k, "${home.path}/2026-01-02_030405.m4a")))
        }
        // the same folder by another way to it (/sdcard and /storage/emulated/0)
        val other = File(tmp.root, "sdcard"); Files.createSymbolicLink(other.toPath(), File(tmp.root, "external").toPath())
        assertEquals(File(other, "files/audio_1700000000000.m4a"), OwnRecordings.file(listOf(home), "${other.path}/files/audio_1700000000000.m4a"))
    }

    @Test fun `of two rows that name one recording only the one that was here first may have it moved`() {
        val d = "content://com.android.externalstorage.documents/tree/primary%3Aeumeter/document/primary%3Aeumeter%2Faudio%2Fa.m4a"
        val same = "content://com.android.externalstorage.documents/document/primary%3Aeumeter/audio/../audio/a.m4a"; val byOtherTree = d.replace("tree/primary%3Aeumeter/", "tree/primary%3A/")
        assertEquals(setOf(3L, 5L, 9L), OwnRecordings.owners(listOf(7L to d, 3L to d, 8L to byOtherTree, 5L to "/a/b.m4a", 6L to "/a/x/../b.m4a", 9L to "audio/x.m4a")))
        assertFalse(OwnRecordings.document(same, setOf("com.android.externalstorage.documents")))
    }

    @Test fun `a document is a recording's only in an audio folder of a provider a folder was chosen from`() {
        val local = "com.android.externalstorage.documents"; val g = setOf(local, "org.made.up.cloud")
        fun tree(id: String) = "content://$local/tree/primary%3Aeumeter/document/${id.replace(":", "%3A").replace("/", "%2F").replace(" ", "%20")}"
        for (ok in listOf("primary:eumeter/audio/2026-01-02_030405.m4a", "primary:eumeter/rooms/My gym/audio/a.m4a", "primary:old place/eumeter/audio (1)/audio_17.m4a", "primary:audio/a.m4a")) assertTrue(ok, OwnRecordings.document(tree(ok), g))
        for (bad in listOf("primary:eumeter/data.json", "primary:eumeter/journal/w.jsonl", "primary:eumeter/audio/../data.json", "primary:eumeter", "primary:")) assertFalse(bad, OwnRecordings.document(tree(bad), g))
        assertTrue("a cloud's ids say nothing", OwnRecordings.document("content://org.made.up.cloud/tree/12/document/98", g))
        for (bad in listOf("content://com.android.providers.media.documents/document/image%3A12", "content://com.eumeter.app.provider/x/audio/y", "/data/x", "", "content://")) assertFalse(bad, OwnRecordings.document(bad, g))
        assertFalse("nothing was chosen on this phone", OwnRecordings.document(tree("primary:eumeter/audio/a.m4a"), emptySet()))
    }
}
