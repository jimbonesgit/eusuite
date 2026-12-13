package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Properties

class EuCommonTest {
    @get:Rule val tmp = TemporaryFolder()

    // ── SafeFile ──

    @Test fun safeWriteReplacesWholeAndLeavesNoTemp() {
        val f = tmp.newFolder("a").resolve("x.json")
        SafeFile.writeText(f, "one")
        SafeFile.writeText(f, "two")
        assertEquals("two", f.readText())
        assertEquals(listOf("x.json"), f.parentFile.list()!!.toList())
    }

    @Test fun safeWriteMakesFolders() {
        val f = tmp.root.resolve("deep/er/x.txt")
        SafeFile.writeText(f, "hi")
        assertEquals("hi", f.readText())
    }

    @Test fun ownerOnlyIsRwOwner() {
        val f = tmp.root.resolve("secret")
        SafeFile.writeText(f, "s", ownerOnly = true)
        val perms = java.nio.file.Files.getPosixFilePermissions(f.toPath())
        assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"), perms)
    }

    @Test fun tempNameIsHiddenPart() {
        val t = SafeFile.tmpFor(tmp.root.resolve("data.json"))
        assertEquals(".data.json.part", t.name)
        assertTrue(SafeFile.isTemp(t.name))
        assertFalse(SafeFile.isTemp("data.json"))
    }

    @Test fun appendRepairsATornTail() {
        val f = tmp.root.resolve("j.log")
        f.writeText("a\nb")             // last line without its newline
        SafeFile.appendLines(f, listOf("c"))
        assertEquals("a\nb\nc\n", f.readText())
        SafeFile.appendLines(f, listOf("d", "e"))
        assertEquals("a\nb\nc\nd\ne\n", f.readText())
    }

    @Test fun propertiesRoundTrip() {
        val f = tmp.root.resolve("p.properties")
        SafeFile.writeProperties(f, Properties().apply { setProperty("folder", "/home/x/eumeter") }, "c")
        assertEquals("/home/x/eumeter", SafeFile.readProperties(f).getProperty("folder"))
        assertTrue(SafeFile.readProperties(tmp.root.resolve("missing")).isEmpty)
    }

    // ── ConflictNames (the patterns of the three old copies) ──

    @Test fun oursMatchesWhatEusyncMatched() {
        assertTrue(ConflictNames.isOurs("note.conflict-1.md"))
        assertTrue(ConflictNames.isOurs("data.conflict-12.json"))
        assertTrue(ConflictNames.isOurs("note.sync-conflict-20260101.md"))
        assertFalse(ConflictNames.isOurs("note.md"))
        assertFalse(ConflictNames.isOurs("my.conflicts.md"))
        assertEquals("notes/a.md", ConflictNames.originalPath("notes/a.conflict-2.md"))
        assertNull(ConflictNames.originalPath("notes/a.md"))
    }

    @Test fun nameForSkipsTakenCaseBlind() {
        assertEquals("data.conflict-1.json", ConflictNames.nameFor("data.json", emptyList()))
        assertEquals("data.conflict-2.json", ConflictNames.nameFor("data.json", listOf("DATA.conflict-1.json")))
        assertEquals("README.conflict-1", ConflictNames.nameFor("README", emptyList()))
        assertTrue(ConflictNames.siblingRegex("data.json").matches("data.conflict-3.json"))
        assertFalse(ConflictNames.siblingRegex("data.json").matches("data.conflict-3.md"))
    }

    @Test fun theirsKnowsTheThreeTools() {
        assertEquals(ConflictNames.Theirs("report.docx", "Dropbox or Nextcloud"),
            ConflictNames.theirs("report (Jim's conflicted copy 2026-11-13).docx"))
        assertEquals("Syncthing", ConflictNames.theirs("report.sync-conflict-20261113-101500-ABCDEFG.docx")?.by)
        assertEquals("Google Drive", ConflictNames.theirs("report (Conflict 2026-11-13).docx")?.by)
        assertNull(ConflictNames.theirs("report.docx"))
    }

    // ── Match (eumeter's cabinet search order) ──

    @Test fun bandsRankExactPrefixContains() {
        assertEquals(Match.EXACT, Match.band("Tax", "tax"))
        assertEquals(Match.PREFIX, Match.band("Tax 2026", "tax"))
        assertEquals(Match.CONTAINS, Match.band("2026 tax return", "tax"))
        assertEquals(Match.CONTAINS, Match.band("2026 tax return", "return 2026"))
        assertNull(Match.band("2026 tax", "tax 2025"))
        assertNull(Match.band("anything", "   "))
    }

    @Test fun snippetFoldsAndCuts() {
        val text = "x".repeat(100) + " needle\nhere " + "y".repeat(100)
        val s = Match.snippet(text, terms = listOf("needle"))
        assertTrue(s.startsWith("…") && s.endsWith("…") && "needle here" in s)
    }

    // ── EuApps ──

    @Test fun familyKnowsEveryApp() {
        assertTrue(EuApps.isFamily("com.eumeter.eumessages"))
        assertTrue(EuApps.isFamily("/usr/bin/eubrowser"))
        assertTrue(EuApps.isFamily("eusafe.desktop"))
        assertFalse(EuApps.isFamily("org.mozilla.firefox"))
        assertEquals(EuApps.EUHOME, EuApps.byPackage("com.eumeter.eulock"))
        assertEquals(EuApps.EUSAFE, EuApps.byPackage("com.eumeter.keys"))
        assertEquals(16, EuApps.ALL.map { it.name }.toSet().size)
    }

    /** eulock → eusafe, euclock → eutime (2026-11-22): what was written under the old names still means the app. */
    @Test fun aFormerNameIsTheRenamedApp() {
        assertEquals(EuApps.EUSAFE, EuApps.byName("eulock"))
        assertEquals(EuApps.EUTIME, EuApps.byName("euclock"))
        assertEquals(EuApps.EUTIME, EuApps.byName("EuClock"))
        assertEquals(EuApps.EUSAFE, EuApps.byName("eusafe"))
        assertEquals(EuApps.EUTIME, EuApps.byProgram("euclock"))
        assertEquals("eutime", EuApps.current("euclock"))
        assertEquals("eumaps", EuApps.current("eumaps"))
        assertEquals("nobody", EuApps.current("nobody"))
        assertEquals(listOf("eutime", "euclock"), EuApps.everNamed("eutime"))
        assertEquals(listOf("eusafe", "eulock"), EuApps.everNamed("eulock"))
        assertEquals(listOf("eufiles"), EuApps.everNamed("eufiles"))
        assertTrue(EuApps.isFamily("euclock.desktop"))
        assertTrue(EuApps.isFamily("/opt/eulock/bin/eulock"))
        // no app is CALLED by a former name, and none is a current one's
        assertTrue(EuApps.ALL.none { it.name in EuApps.FORMER_NAMES.keys })
        assertTrue(EuApps.FORMER_NAMES.values.all { v -> EuApps.ALL.any { it.name == v } })
        // the ids Android knows them by did not move
        assertEquals("com.eumeter.keys", EuApps.EUSAFE.androidPackage)
        assertEquals("com.eumeter.euclock", EuApps.EUTIME.androidPackage)
        assertEquals(EuApps.EUTIME, EuApps.byPackage("com.eumeter.euclock"))
        // euhome's id is the word "eulock" too, and it is still euhome
        assertEquals(EuApps.EUHOME, EuApps.byPackage("com.eumeter.eulock"))
        // what eusync carries stays where it was first carried
        assertEquals("eulock", EuApps.EUSAFE.carryName)
        assertEquals("euclock", EuApps.EUTIME.carryName)
        assertEquals("euweather", EuApps.EUWEATHER.carryName)
    }

    @Test fun aLinkWrittenBeforeTheRenameOpensTheRenamedApp() {
        val old = EuLink.parse("eu://euclock/item/abc?label=Morning")!!
        assertEquals("eutime", old.app)
        assertEquals(EuApps.EUTIME, old.target)
        assertEquals("abc", old.id)
        assertEquals("Morning", old.label)
        // written again, it carries the name of today
        assertEquals("eu://eutime/item/abc?label=Morning", old.format())
        assertEquals(EuApps.EUSAFE, EuLink.parse("eu://eulock/entry/1")!!.target)
        assertEquals(EuApps.EUTIME, EuLink.parse("eu://eutime/run/7")!!.target)
    }

    // ── EuLink ──

    @Test fun linkRoundTrips() {
        val l = EuLink("eumessages", "thread", "wa:+44 7700/9", label = "Anna & co — ü", params = mapOf("from" to "home"))
        val text = l.format()
        assertTrue(text.startsWith("eu://eumessages/thread/"))
        assertEquals(l, EuLink.parse(text))
    }

    @Test fun linkIdMayHoldSlashes() {
        val l = EuLink.parse("eu://eufiles/folder/dev1/uid2/Photos/2026?label=Photos")!!
        assertEquals("eufiles", l.app)
        assertEquals("folder", l.kind)
        assertEquals("dev1/uid2/Photos/2026", l.id)
        assertEquals("Photos", l.title())
        assertEquals(EuApps.EUFILES, l.target)
    }

    @Test fun linkRejectsWhatIsNotOne() {
        assertNull(EuLink.parse("https://example.com/x"))
        assertNull(EuLink.parse("eu://"))
        assertNull(EuLink.parse("eu://eumaps"))
        assertNull(EuLink.parse("eu://eu maps/place/1"))
        assertNull(EuLink.parse(null))
        assertEquals("place in eumaps", EuLink.parse("EU://eumaps/place/123")!!.title())
    }

    @Test fun linkDecodingIsForgiving() {
        assertEquals("100% sure", EuLink.dec("100% sure"))
        assertEquals("a+b", EuLink.dec("a+b"))
        assertEquals("ü", EuLink.dec("%C3%BC"))
    }
}
