package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Edits
import com.eumeter.keys.core.Totp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** QUICK FIND (docs/EUSAFE.md §14.20): what it finds and copies, and what its key's set-up writes into the desktop's settings. */
class QuickFindTest {
    private var n = 0L
    private fun entry(d: EntryDraft): EntryHistory { n++; return EntryHistory("u$n", listOf(EntryVersion(Edits.next(null, "u$n", "dev", n, 1_800_000_000_000 + n, d, false), "t"))) }
    private val bank = entry(EntryDraft(title = "My bank", user = "jim", password = "BANK", totp = "JBSWY3DPEHPK3PXP"))
    private val mail = entry(EntryDraft(title = "Mail", user = "jim@example.org", password = "MAIL"))
    private val wifi = entry(EntryDraft(kind = "wifi", title = "Home network", fields = listOf(EntryVersion.Field("Note", "open", false), EntryVersion.Field("Key", "WIFI", true))))
    private val note = entry(EntryDraft(kind = "note", title = "Bank holiday list", notes = "nothing secret"))
    private val all = listOf(mail, note, bank, wifi)   // as home orders them: most recently used first

    @Test fun rowsAreByUseThenByHowTheNameFits() {
        assertEquals("nothing typed: the most recently used, in that order", all, QuickFinder.hits(all, ""))
        assertEquals("a name that begins with it before one that holds it", listOf(note, bank), QuickFinder.hits(all, "bank"))
        assertEquals(listOf(mail), QuickFinder.hits(all, "example.org"))
        assertTrue(QuickFinder.hits(all, "zzz").isEmpty())
        assertEquals(2, QuickFinder.hits(all, "", max = 2).size)
    }

    @Test fun whatEnterCopiesAndWhatTheKeysSay() {
        assertEquals("BANK", QuickFinder.secretOf(bank.current))
        assertEquals("a kind without a password: its first hidden value, never an open one", "WIFI", QuickFinder.secretOf(wifi.current))
        assertNull(QuickFinder.secretOf(note.current))
        assertEquals(Totp.code(Totp.parse("JBSWY3DPEHPK3PXP")!!, 1_700_000_000), QuickFinder.codeOf(bank.current, 1_700_000_000))
        assertNull(QuickFinder.codeOf(mail.current, 1_700_000_000))
        assertEquals("Enter: password  ·  Ctrl+B: user name  ·  Ctrl+T: code  ·  Ctrl+O: open in eusafe", QuickFinder.keysOf(bank.current))
        assertEquals("only what the row has", "Ctrl+O: open in eusafe", QuickFinder.keysOf(note.current))
    }

    /** The panel at the tray begins with the ways to go (Jim, 2026-12-30): what the vault has, in home's order. */
    @Test fun theWaysAreWhatTheVaultHasInHomesOrder() {
        val star = entry(EntryDraft(title = "Choir", user = "jim", password = "CHOIR")).let { h -> EntryHistory(h.uid, listOf(EntryVersion(Edits.next(null, h.uid, "dev", 90, 1_800_000_000_090, EntryDraft(title = "Choir", user = "jim", password = "CHOIR"), false, com.eumeter.keys.core.Marks(favourite = true)), "t"))) }
        val card = entry(EntryDraft(kind = "card", title = "A card")); val more = listOf(card, star) + all
        assertEquals(listOf("Recently used", "Favourites", "All logins", "One-time codes", "Wi-Fi", "Payment cards", "Other things kept safe", "Generate a password"), QuickFinder.ways(more, listOf(bank.uid)).map { it.title })
        assertEquals("only what is there", listOf("All logins", "Generate a password"), QuickFinder.ways(listOf(mail), emptyList()).map { it.title })
        assertEquals(listOf("Generate a password"), QuickFinder.ways(emptyList(), listOf("gone")).map { it.title })
        fun inside(p: Place) = QuickFinder.inside(more, p, listOf(bank.uid, note.uid))
        assertEquals(listOf(note, bank), inside(Place.Recent)); assertEquals(listOf(star), inside(Place.Favourites)); assertEquals(listOf(bank), inside(Place.Codes))
        assertEquals(listOf(star, mail, bank), inside(QuickFinder.ways(more, emptyList()).first { it.title == "All logins" })); assertEquals(listOf(card), inside(Place.Kind("card", "")))
        assertTrue(QuickFinder.keysOf(bank.current, code = true).startsWith("Enter: code"))
    }

    /** A stand-in for the desktop's settings: what `gsettings` would hold. */
    private class Desk(var list: String = "@as []") {
        val item = HashMap<String, String>(); val ran = ArrayList<List<String>>()
        fun run(cmd: List<String>): String? {
            ran += cmd
            return when {
                cmd == listOf("gsettings", "--version") -> "2.80"
                cmd.take(2) == listOf("gsettings", "get") && cmd[3] == "custom-keybindings" -> list
                cmd.take(2) == listOf("gsettings", "get") -> "'" + item[cmd[3]].orEmpty() + "'"
                cmd.take(2) == listOf("gsettings", "set") && cmd[3] == "custom-keybindings" -> { list = cmd[4]; "" }
                cmd.take(2) == listOf("gsettings", "set") -> { item[cmd[3]] = cmd[4]; "" }
                cmd.take(2) == listOf("gsettings", "reset") -> { item.remove(cmd[3]); "" }
                else -> null
            }
        }
    }

    @Test fun theKeyIsSetBesideThePersonsOwnShortcutsAndTakenAwayAlone() {
        val other = "/org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/custom0/"
        val d = Desk("['$other']")
        val s = FindShortcut(d::run, "ubuntu:GNOME")
        assertTrue(s.gnome); assertNull(s.bound())
        assertTrue(s.set("/opt/eusafe/bin/eusafe --find"))
        assertEquals("['$other', '${FindShortcut.PATH}']", d.list)
        assertEquals("/opt/eusafe/bin/eusafe --find", d.item["command"])
        assertEquals(FindShortcut.BINDING, s.bound())
        assertTrue("set again: not listed twice", s.set("/opt/eusafe/bin/eusafe --find")); assertEquals("['$other', '${FindShortcut.PATH}']", d.list)
        assertTrue(s.remove())
        assertEquals("['$other']", d.list); assertNull(s.bound()); assertTrue(d.item.isEmpty())
        // nothing run ever names anything but gsettings, eusafe's own path and its own words
        assertTrue(d.ran.all { it[0] == "gsettings" })
        // a desktop that is not GNOME, or has no gsettings: the button is not offered
        assertFalse(FindShortcut(d::run, "KDE").gnome)
        assertFalse(FindShortcut({ null }, "GNOME").gnome)
        assertFalse("a desktop that refuses changes nothing", FindShortcut({ null }, "GNOME").set())
        assertTrue(FindShortcut.command().endsWith(" --find"))
    }
}
