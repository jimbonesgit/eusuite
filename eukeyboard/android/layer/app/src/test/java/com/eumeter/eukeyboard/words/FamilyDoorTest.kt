// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import com.eumeter.eukeyboard.words.EuKeyboardFamilyProvider.Companion.list
import com.eumeter.eukeyboard.words.EuKeyboardFamilyProvider.Companion.ours
import com.eumeter.eukeyboard.words.EuKeyboardFamilyProvider.Companion.resolve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** What the family door lets eusync name: a device's file of words, of mistakes or of Japanese choices, each in its folder, and nothing else. */
class FamilyDoorTest {
    @Test fun onlyAWordsFileMayBeWritten() {
        assertTrue(ours("words/a1b2c3d4.jsonl"))
        assertTrue(ours("words/a1b2c3d4.conflict-1.jsonl"))       // an old client's copy folds in like any file
        assertTrue(ours("japanese/a1b2c3d4.jsonl"))                // what Japanese learnt, a device's file of it
        assertTrue(ours("mistakes/a1b2c3d4.jsonl"))                // the mistakes often corrected, a device's file of them
        for (no in listOf(null, "", "a1b2c3d4.jsonl", "words/", "words/a.txt", "words/.hidden.jsonl", "words/sub/a.jsonl",
            "other/a.jsonl", "mistakes/a.txt", "mistakes/sub/a.jsonl", "Mistakes/a.jsonl", "mistakes/.a.jsonl", "mistake/a.jsonl", "here/mistakes/a.jsonl", "habits/a.jsonl", "habits/qwerty-upright.csv", "here/habits/qwerty-upright.csv", "japanese/a.txt", "japanese/sub/a.jsonl", "Japanese/a.jsonl", "mozc/a.jsonl", "words/../a.jsonl", "words/a.jsonl/", "/words/a.jsonl", "words/a b.jsonl", "words/a.jsonl.part",
            "shared_prefs/eu-words.xml", "words/" + "a".repeat(120) + ".jsonl"))
            assertFalse("$no", ours(no))
    }

    @Test fun aPathNeverStepsOutsideTheFolder() {
        val root = Files.createTempDirectory("eudoor").toFile()
        assertNotNull(resolve(root, "words/a.jsonl"))
        for (no in listOf(null, "", "/etc/passwd", "../x", "words/../../x", "words//a.jsonl", "./a", "words/./a.jsonl"))
            assertNull("$no", resolve(root, no))
        root.deleteRecursively()
    }

    @Test fun theListIsTheFilesAndNoWriteInFlight() {
        val root = Files.createTempDirectory("eudoor").toFile()
        File(root, "words").mkdirs()
        File(root, "words/a1b2c3d4.jsonl").writeText("{}\n")
        File(root, "words/.a1b2c3d4.jsonl.part").writeText("half")
        val l = list(root)
        assertEquals(setOf("words/a1b2c3d4.jsonl"), l.keys)
        assertTrue(l.getValue("words/a1b2c3d4.jsonl").startsWith("3:"))
        root.deleteRecursively()
    }
}
