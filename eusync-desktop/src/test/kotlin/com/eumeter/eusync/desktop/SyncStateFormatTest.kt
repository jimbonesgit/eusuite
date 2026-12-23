package com.eumeter.eusync.desktop

import com.eumeter.eusync.core.FileState
import com.eumeter.eusync.core.StatTrust
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The saved agreements keep the moment of each look (eusync-core StatTrust), and a file of agreements saved before
 * that existed still reads: every agreement in it is "from before the rule" (StatTrust.BEFORE).
 * The test's own home (docs/TESTS.md); a made-up key.
 */
class SyncStateFormatTest {

    @Test fun theMomentOfTheLookIsKeptAndAnOlderFileStillReads() {
        val key = "stat-trust-format-test"
        try {
            val at = 1_780_000_060_000L
            DeskPrefs.saveSyncState(key, mapOf("a.txt" to FileState("ref", "sig", "md5", "3:1780000000123", statAt = at)))
            val back = DeskPrefs.loadSyncState(key)
            assertEquals(FileState("ref", "sig", "md5", "3:1780000000123", statAt = at), back["a.txt"])
            assertTrue(StatTrust.trusted(back["a.txt"], "3:1780000000123", at + 1, "a.txt"))

            // the same file as an eusync of before wrote it: no "statAt"
            val file = File(System.getenv("XDG_CONFIG_HOME"), "eusync/sync-state-${key.hashCode()}.json")
            val o = JSONObject(file.readText())
            o.getJSONObject("a.txt").remove("statAt")
            file.writeText(o.toString())
            val old = DeskPrefs.loadSyncState(key)
            assertEquals(FileState("ref", "sig", "md5", "3:1780000000123", statAt = StatTrust.BEFORE), old["a.txt"])
            assertFalse("a small file that is rewritten in place: read once more", StatTrust.trusted(old["a.txt"], "3:1780000000123", at + 1, "a.txt"))
            assertTrue("a journal only grows: believed as it was", StatTrust.trusted(old["a.txt"], "3:1780000000123", at + 1, "journal/w.jsonl"))
        } finally {
            DeskPrefs.dropSyncState(key)
        }
    }
}
