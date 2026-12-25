package com.eumeter.keys

import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.eumeter.keys.fill.FillPlan
import com.eumeter.keys.passkey.PasskeyIntro
import com.eumeter.keys.ui.CodeWords
import com.eumeter.keys.ui.OwnClipboard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What a fifth hostile reader found (2026-12-25, docs/EUSAFE.md §14.47), each as the rule it now is: one clipboard
 * and one selection bar for the whole app; a host never cut from its end; another app's boxes cleaned at the one
 * door they are read at; the app that answered a scan named on the offer. (The wrong tries shared by two screens
 * and the hand-over's asks are the shared model's: eusafe-desktop PhoneFlowTest and HandoverFlowTest. The
 * keep-cleaner and the hosts themselves: eusafe-core ForeignWordsTest.)
 */
class FifthReaderTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "eusafe/src/main/AndroidManifest.xml").isFile }
    private fun phone(path: String) = File(root, "eusafe/src/main/kotlin/com/eumeter/keys/$path")
    private fun sources(vararg dirs: String) = dirs.flatMap { File(root, it).walkTopDown().filter { f -> f.extension == "kt" }.toList() }
    private fun code(f: File) = f.readLines().filterNot { it.trimStart().let { t -> t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") } }.joinToString("\n")

    // ---- 1: one clipboard, one bar --------------------------------------------------------------------------

    @Test fun aCopyBySelectionIsEusafesOwnCopyAndNeverTheSystemsPlainOne() {
        val plain = ArrayList<String>(); val own = ArrayList<String>()
        val system = object : ClipboardManager {
            override fun setText(annotatedString: AnnotatedString) { plain += annotatedString.text }
            override fun getText() = AnnotatedString("pasted")
        }
        val clip = OwnClipboard(system) { own += it }
        clip.setText(AnnotatedString("madeup-s3cret"))
        assertEquals(listOf("madeup-s3cret"), own)
        assertTrue("nothing reaches the clipboard but through eusafe's own copy", plain.isEmpty())
        assertEquals("pasting into eusafe reads the system's clipboard as before", "pasted", clip.getText()?.text)
        assertTrue(clip.hasText())
    }

    @Test fun theSelectionBarHoldsWhatEusafePutThereAndNothingElse() {
        val ran = ArrayList<String>()
        val both = OwnToolbar.offered({ ran += "copy" }, null, null, { ran += "all" })
        assertEquals(listOf(OwnToolbar.COPY, OwnToolbar.ALL), both.keys.toList())
        both.getValue(OwnToolbar.COPY)(); assertEquals(listOf("copy"), ran)
        assertEquals(listOf(OwnToolbar.COPY, OwnToolbar.PASTE, OwnToolbar.CUT, OwnToolbar.ALL), OwnToolbar.offered({}, {}, {}, {}).keys.toList())
        assertTrue(OwnToolbar.offered(null, null, null, null).isEmpty())
        assertEquals("the bar can never hold a fifth thing", 4, OwnToolbar.WORDS.size)
        val bar = code(phone("OwnToolbar.kt"))
        assertTrue("the menu is emptied each time it is shown", Regex("""private fun fill\(menu: Menu\) \{\s*menu\.clear\(\)""").containsMatchIn(bar))
        assertTrue("and filled both when made and when shown again", bar.split("fill(menu)").size == 3)
    }

    @Test fun everyRootAndEveryDialogStandsUnderTheOneClipboardAndBar() {
        for (f in listOf("MainActivity.kt", "fill/FillActivity.kt", "passkey/PasskeyActivity.kt")) {
            val text = code(phone(f))
            assertEquals("$f has one setContent", 2, text.split("setContent {").size)
            val root = text.substringAfter("setContent {")
            assertTrue("$f: the root stands inside OwnTextRoot", "OwnTextRoot({" in root)
            assertTrue("$f: what is copied by selection is taken as a secret", Regex("""OwnTextRoot\(\{ \w+\.copy\(it, sensitive = true\) \}\)""").containsMatchIn(root))
        }
        // a dialog is a window of its own, and Compose gives it the system's clipboard afresh: eusafe's dialogs are
        // all its own AlertDialog (eusafe-ui OwnClipboard.kt), and no other window of its own is opened with text in it
        val all = sources("eusafe/src/main/kotlin", "eusafe-ui/kotlin")
        assertTrue(all.size > 30)
        for (f in all) {
            val text = code(f)
            if (f.name != "OwnClipboard.kt") {
                assertFalse("${f.name} uses Material's dialog, which eusafe's clipboard does not reach", "material3.AlertDialog" in text || "material3.BasicAlertDialog" in text)
                for (window in listOf("Dialog(", "Popup(", "ModalBottomSheet(", "BasicAlertDialog("))
                    assertFalse("${f.name} opens a window of its own ($window): stand its content in OwnTextHere and name it here",
                        Regex("""(?<![A-Za-z.])""" + Regex.escape(window)).containsMatchIn(text))
                assertFalse("${f.name} reaches for a clipboard of its own", "LocalClipboardManager" in text || "LocalClipboard.current" in text || "LocalTextToolbar" in text)
            }
            // nothing in eusafe hands text to another app: no share sheet, no "process text", no web search
            for (out in listOf("ACTION_SEND", "ACTION_PROCESS_TEXT", "ACTION_WEB_SEARCH", "PROCESS_TEXT", "Intent.createChooser"))
                assertFalse("${f.name}: $out", out in text)
        }
        val own = code(File(root, "eusafe-ui/kotlin/com/eumeter/keys/ui/OwnClipboard.kt"))
        for (slot in listOf("confirmButton = { OwnTextHere(confirmButton) }", "title = title?.let { { OwnTextHere(it) } }", "text = text?.let { { OwnTextHere(it) } }"))
            assertTrue(slot, slot in own)
    }

    // ---- 2: a host is never cut from its end ----------------------------------------------------------------

    private val phish = "accounts.tidebank.example.sign-in.secure." + "a".repeat(40) + "." + "b".repeat(39) + ".evil.example"
    private val page = "https://$phish/login"

    @Test fun everySheetNamesTheSiteOfALongAddressWhole() {
        val site = "evil.example"
        assertTrue(FillPlan.place(page, "net.madeup.browser"), FillPlan.place(page, "net.madeup.browser").endsWith("….$site"))
        assertTrue(FillPlan.says(page)!!.endsWith("….$site"))
        assertTrue(FillPlan.around(page)!!.endsWith("….$site"))
        assertEquals("a title is one line and is cut at its end: it names the site alone", "Fill $site", FillPlan.title("anything", page, unproven = false))
        assertEquals("Fill a page in an app", FillPlan.title("a page in an app", page, unproven = true))
        assertEquals("Site: $site", FillPlan.siteLine(page))
        assertEquals("Site: $site", FillPlan.idLine(page, "net.madeup.browser", unproven = false))
        assertEquals("a subdomain's site is said too", "Site: tidebank.example", FillPlan.siteLine("https://accounts.tidebank.example/"))
        assertNull("a site that is the whole host needs no second line", FillPlan.siteLine("https://tidebank.example/"))
        val where = FillPlan.whereWords(page, "net.madeup.browser", "Browser", unproven = false, named = false, claimed = null)
        assertTrue(where, where.endsWith("….$site"))
        val claimed = FillPlan.whereWords(null, "net.madeup.app", "App", unproven = true, named = false, claimed = page)
        assertTrue(claimed, claimed.endsWith("….$site"))
        val prompt = FillPlan.promptWords(page, "net.madeup.browser", "Browser", unproven = false, claimed = null)
        assertTrue(prompt, prompt.lines().first().endsWith("….$site") && prompt.lines().last() == "Site: $site")
        assertTrue(prompt.lines().first().length <= "To fill ".length + 60)
        val said = FillPlan.promptWords(null, "net.madeup.app", "App", unproven = true, claimed = page)
        assertTrue(said, "….$site;" in said)
        // the passkey sheet: the title names the site; the id the passkey is bound to stands whole on its own line
        for (k in PasskeyIntro.Kind.values()) assertTrue(PasskeyIntro.title(k, phish).contains(" $site"))
        assertFalse(PasskeyIntro.title(PasskeyIntro.Kind.SIGN, phish).contains("accounts"))
        assertEquals("Site: $phish", PasskeyIntro.siteLine(phish))
    }

    @Test fun noScreenCutsAHostLikeAName() {
        // Shown.name cuts at the end, which is right for a name and wrong for a host: a host goes through
        // Shown.host / Shown.hostShown / Shown.site, in the phone's sources and the shared screens alike
        val hostThroughName = Regex("""Shown\.name\([^()]*(host|Host|domain|Domain|rpId|hostOf)[^()]*(\([^()]*\))?[^()]*,\s*(Shown\.)?HOST""")
        for (f in sources("eusafe/src/main/kotlin", "eusafe-ui/kotlin")) {
            val text = code(f)
            assertFalse("${f.name} cuts a host from its end", hostThroughName.containsMatchIn(text))
            assertFalse("${f.name} cuts a host from its end", Regex("""[Hh]ost\w*(\(\))?\.take\(\d""").containsMatchIn(text))
        }
        assertFalse(code(File(root, "eusafe-core/src/main/kotlin/com/eumeter/keys/core/Shown.kt")).contains("name(it, HOST)"))
    }

    // ---- 5: the door ----------------------------------------------------------------------------------------

    /**
     * WHAT ANOTHER APP'S BOXES HOLD IS READ AT ONE DOOR, AND CLEANED THERE. The test before this read the screens
     * for a list of field names and so missed every name not on the list (`values`, `read`, `user`); this one
     * reads for the door: only Fields.kt reads a box's value, only in the three functions below, and what leaves
     * them is cleaned (but a password, which is kept as typed and is asked for by a name of its own).
     */
    @Test fun anotherAppsBoxesAreReadAtOneDoorAndCleanedThere() {
        val reads = Regex("""\.(autofillValue|textValue|listValue|autofillOptions)\b""")
        for (f in sources("eusafe/src/main/kotlin")) if (f.name != "Fields.kt")
            assertFalse("${f.name} reads another app's box itself", reads.containsMatchIn(code(f)))
        val fields = code(phone("fill/Fields.kt"))
        fun body(name: String) = fields.substringAfter("fun $name(").substringBefore("\n    }\n")
        val doors = listOf("optionsOf", "valuesOf", "valueOf")
        val inDoors = doors.sumOf { reads.findAll(body(it)).count() }
        assertEquals("every read of a box's value is in one of $doors", reads.findAll(fields).count(), inDoors)
        assertTrue(inDoors >= 5)
        // valuesOf: nothing is put into what it returns but what the cleaner made
        val values = body("valuesOf")
        assertTrue("Shown.kept(text, Forms.MAX_VALUE, lines = true)" in values)
        assertEquals("one way out, the cleaned one", listOf("out[box.name] = kept"), Regex("""out\[[^\]]+\]\s*=\s*\w+""").findAll(values).map { it.value }.toList())
        // valueOf is private; its two callers are the cleaned words and the secret
        assertTrue("private fun valueOf(" in fields)
        val callers = fields.lines().filter { "valueOf(structure, id)" in it && "private fun" !in it }
        assertEquals(2, callers.size)
        assertTrue(callers.any { "fun wordsOf(" in it && "Shown.kept(it, MAX_WORDS)" in it })
        assertTrue(callers.any { "fun secretOf(" in it })
        // the secret is only ever asked for as a password
        for (f in sources("eusafe/src/main/kotlin")) for (line in code(f).lines()) if ("secretOf(" in line && "fun secretOf(" !in line)
            assertTrue("${f.name}: ${line.trim().take(120)}", Regex("""val password\s*=""").containsMatchIn(line))
        // optionsOf gives a list's choices to the matching only; no text is made of them
        val fill = code(phone("fill/FillActivity.kt"))
        assertEquals(1, fill.split("optionsOf(").size - 1)
        assertFalse(Regex("""\$\{?options\b""").containsMatchIn(fill))
        // and what a sheet shows of them loses its line breaks and its length on the way
        assertEquals("a b' c", FillPlan.typed("a\nb\u202E\" c"))
        assertTrue(FillPlan.typed("x".repeat(400)).length <= 80)
        assertTrue("FillPlan.typed(read[n])" in fill && "Text(FillPlan.typed(value)" in fill)
        assertFalse("a typed value raw in a text", Regex("""\$\{read\[|\+ read\[|Text\(value\b|\$\{t\.values\[""").containsMatchIn(fill))
    }

    // ---- 8: who answered the scan ---------------------------------------------------------------------------

    @Test fun theOfferNamesTheAppThatAnsweredTheScan() {
        assertEquals("the scanner app \"Made-up Scanner\" (net.madeup.scan)", CodeDoor.scanner("Made-up Scanner" to "net.madeup.scan"))
        assertEquals("the scanner app \"(no name)\" (net.madeup.scan)", CodeDoor.scanner(null to "net.madeup.scan"))
        val hostile = CodeDoor.scanner("eusafe\u202E\n\"scanner\"" to "net.madeup.evil")
        assertFalse('\n' in hostile); assertFalse('\u202E' in hostile); assertTrue("net.madeup.evil" in hostile)
        assertTrue("several could answer: it is said that Android does not say which", "does not say which" in CodeDoor.scanner(null))
        val said = CodeWords.linked(CodeDoor.scanner("Made-up Scanner" to "net.madeup.scan"))
        assertTrue(said, "did not read this code itself" in said && "by the scanner app \"Made-up Scanner\" (net.madeup.scan)" in said)
        // the scanner's answer is never offered as the person's own scan
        val scan = code(phone("Scan.kt"))
        val answer = scan.lines().single { "getStringExtra(\"SCAN_RESULT\")" in it }
        assertTrue(answer.trim(), "handedOver(it, CodeDoor.scanner(answers))" in answer && "onScanned(" !in answer)
        assertTrue("p.handedOver = { text, from -> m.offerCode(text, from) }" in code(phone("MainActivity.kt")).replace(Regex("\\s+"), " "))
    }
}
