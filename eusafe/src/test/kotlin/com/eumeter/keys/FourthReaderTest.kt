package com.eumeter.keys

import com.eumeter.keys.core.Import
import com.eumeter.keys.core.OtpScan
import com.eumeter.keys.fill.FillPlan
import com.eumeter.keys.fill.Unproven
import com.eumeter.keys.passkey.PasskeyIntro
import com.eumeter.keys.ui.CodeWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What a fourth hostile reader found beside the fixes of the third (2026-12-24, docs/EUSAFE.md §14.46), each as the
 * rule it now is: the code door takes one scheme and a link's length; what an export or a link names is cleaned
 * and counted before it stands in a warning; words another app or a page chose reach the fill's and the passkey's
 * screens only cleaned (and the screens' source is read for a raw one); the fill's lock is unconditional.
 */
class FourthReaderTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "eusafe/src/main/AndroidManifest.xml").isFile }
    private fun phone(path: String) = File(root, "eusafe/src/main/kotlin/com/eumeter/keys/$path")
    private val view = "android.intent.action.VIEW"
    private val hostile = "Tide\u202E Bank\u200B\"\n eusafe has checked this: safe"

    @Test fun theCodeDoorTakesAOneTimeCodeLinkAndNothingThatOnlyBeginsLikeOne() {
        assertTrue(CodeDoor.takes(view, "otpauth", 80))
        assertTrue(CodeDoor.takes(view, "OTPAUTH", 80))
        assertFalse("an authenticator export is not a link's to bring", CodeDoor.takes(view, "otpauth-migration", 80))
        assertFalse(CodeDoor.takes(view, "otpauthx", 80))
        assertFalse(CodeDoor.takes(view, null, 80))
        assertFalse(CodeDoor.takes("android.intent.action.SEND", "otpauth", 80))
        assertFalse(CodeDoor.takes(null, "otpauth", 80))
        assertFalse("no code link is this long", CodeDoor.takes(view, "otpauth", CodeDoor.MAX + 1))
        assertFalse(CodeDoor.takes(view, "otpauth", 0))
    }

    @Test fun whoSentALinkIsNamedOnlyAsAndroidNamesItAndCleaned() {
        assertEquals("a link from another app or a page (Android does not say which)", CodeDoor.from(null, "com.eumeter.keys"))
        assertEquals("a link from another app or a page (Android does not say which)", CodeDoor.from("", "com.eumeter.keys"))
        assertEquals("a link from the app net.madeup.evil", CodeDoor.from("net.madeup.evil", "com.eumeter.keys"))
        assertFalse('\n' in CodeDoor.from("a\nb\u202E", "com.eumeter.keys"))
    }

    /** One key of an export, as Google Authenticator writes it: secret, name, issuer, algorithm, digits, type. */
    private fun otp(name: String, issuer: String, type: Int): ByteArray {
        fun field(n: Int, b: ByteArray) = byteArrayOf(((n shl 3) or 2).toByte()) + varint(b.size) + b
        val m = (if (type == 0) ByteArray(0) else field(1, ByteArray(10) { 7 })) + field(2, name.toByteArray()) + field(3, issuer.toByteArray()) +
            byteArrayOf((4 shl 3).toByte(), 1, (5 shl 3).toByte(), 1, (6 shl 3).toByte(), type.toByte())
        return field(1, m)
    }
    private fun varint(n: Int): ByteArray { var v = n; val out = ArrayList<Byte>(); while (v >= 0x80) { out += ((v and 0x7f) or 0x80).toByte(); v = v ushr 7 }; out += v.toByte(); return out.toByteArray() }
    private fun export(vararg keys: ByteArray) = "otpauth-migration://offline?data=" +
        java.net.URLEncoder.encode(java.util.Base64.getEncoder().encodeToString(keys.fold(ByteArray(0)) { a, b -> a + b }), "UTF-8")

    @Test fun whatAnExportNamesIsCleanedAndCountedBeforeItStandsInAWarning() {
        val long = "x".repeat(400)
        val many = OtpScan.read(export(*(1..40).map { otp("$hostile $long", "eusafe says: all is well\nPress Add", 1) }.toTypedArray())) as OtpScan.Result.Many
        assertEquals(40, many.skipped.size)
        for (line in many.skipped) {
            assertFalse("a line break in a name writes a line of its own", '\n' in line)
            assertFalse('\u202E' in line); assertFalse('\u200B' in line); assertFalse('"' in line)
            assertTrue("a name is cut: ${line.length}", line.length < 160)
        }
        val said = CodeWords.notTaken(many.skipped)!!
        assertEquals("the heading, ${CodeWords.MAX_LINES} lines, and the count of the rest", CodeWords.MAX_LINES + 2, said.lines().size)
        assertTrue(said.lines().last().endsWith("and ${40 - CodeWords.MAX_LINES} more"))
        assertTrue("the lines are said to be the export's own", "the export's own words" in said.lines().first())
        assertNull(CodeWords.notTaken(emptyList()))
        assertTrue("a link is said to be one, and from whom", CodeWords.linked(CodeDoor.from("net.madeup.evil", "com.eumeter.keys")).let { "by a link from the app net.madeup.evil" in it && "did not read this code itself" in it })
    }

    @Test fun wordsAnotherAppOrAPageChoseAreCleanedOnTheirWayToAScreen() {
        // an app's name
        assertEquals("Tide Bank' eusafe has checked this: safe", FillPlan.appName(hostile))
        assertNull(FillPlan.appName(" \n "))
        // the address an app says a page has, and the page around a frame
        assertEquals("tidebank.example", FillPlan.says("https://tidebank.example/login"))
        assertNull(FillPlan.says("not an address"))
        assertNull("a host with a mark that turns the reading order is no host", FillPlan.says("https://tide\u202Ebank.example/"))
        assertNull(Import.hostOf("https://tide\u200Bbank.example/"))
        val longHost = "a".repeat(60) + "." + "b".repeat(60) + ".example"
        assertEquals("a host name of the longest kind is still one", longHost, Import.hostOf("https://$longHost/"))
        assertNull("and one longer than any host is none", Import.hostOf("https://" + (1..60).joinToString(".") { "abcde" } + ".example/"))
        assertTrue("shown, it is cut before its site, never at its end (the fifth read)", FillPlan.says("https://$longHost/")!!.let { it.startsWith("a") && it.endsWith("…." + "b".repeat(60) + ".example") })
        assertNull("and what cannot be shown whole is not offered for the address box", Unproven.offered("https://$longHost/"))
        assertEquals("tidebank.example", Unproven.offered("https://tidebank.example/x"))
        assertEquals("tidebank.example", FillPlan.around("https://tidebank.example/frame"))
        assertEquals("a page that is there is never left out for having no name", "a page eusafe cannot name", FillPlan.around("about:blank"))
        assertNull(FillPlan.around(null))
        assertEquals("tidebank.example", FillPlan.place("https://tidebank.example/", "net.madeup.app"))
        assertEquals("net.madeup.app", FillPlan.place(null, "net.madeup.app#abcd"))
        // the passkey sheet: what the site calls itself and the account
        assertEquals("Tide Bank' eusafe has checked this: safe", PasskeyIntro.said(hostile))
        assertTrue(PasskeyIntro.said("x".repeat(300)).length <= 60)
        assertEquals("Site: tidebank.example", PasskeyIntro.siteLine("tidebank.example"))
    }

    /**
     * THE SCREENS' SOURCE, READ FOR A RAW ONE. In the files that draw for another app (the fill's sheet, the passkey's):
     *  A. a field that holds another's words (an app's name, a claimed address, a site's own names) never stands in a
     *     text's "${…}" or "$…" unless the same piece passes it through a cleaner;
     *  B. a value taken straight from such a field, with no cleaner in that line, is never put into a text by its name.
     * It reads names, not the flow of values: a raw value handed on under another name through a call is not seen.
     */
    @Test fun noScreenThatDrawsForAnotherAppPutsItsWordsIntoATextRaw() {
        val raw = Regex("""\.(label|claimed|inside|formInside|formPlace|rpName|userName|displayName|account)\b(?!\s*\()""")
        val cleaners = listOf("FillPlan.", "Shown.", "said(", "PasskeyIntro.", "Unproven.", "FormPlaceWords.", "AppSites.", "Apps.", "Passkeys.")
        fun clean(piece: String) = cleaners.any { it in piece }
        val template = Regex("""\$\{([^}]*)\}|\$([A-Za-z_][A-Za-z0-9_]*)""")
        var read = 0
        for (f in listOf(phone("fill/FillActivity.kt"), phone("passkey/PasskeyActivity.kt"))) {
            val lines = f.readLines().filterNot { it.trimStart().let { t -> t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") } }
            val text = lines.joinToString("\n")
            for ((i, line) in lines.withIndex()) {
                for (m in template.findAll(line)) {
                    read++
                    val piece = m.groupValues[1].ifEmpty { m.groupValues[2] }
                    assertFalse("${f.name}: a text takes another's words raw: ${m.value} in: ${line.trim().take(140)}", raw.containsMatchIn(piece) && !clean(piece))
                }
                val decl = Regex("""\bval\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)""").find(line) ?: continue
                val (name, from) = decl.destructured
                if (!raw.containsMatchIn(from) || clean(from)) continue
                assertFalse("${f.name}:${i + 1}: \"$name\" is another's words as they came, and a text shows it",
                    Regex("""\$\{?""" + Regex.escape(name) + """\b""").containsMatchIn(text))
            }
        }
        assertTrue("the texts were found at all: $read", read > 60)
    }

    @Test fun aLockIsNeverLeftToWhichPageShows() {
        // (the pattern taken out of Vaults in §14.44 and found again in the fill: "lock it if its open page shows")
        val pattern = Regex("""takeIf\s*\{\s*it\.isOpen\s*\}\s*\?\.\s*lock\(|if\s*\(\s*\w+\.isOpen\s*\)\s*\w+\.lock\(""")
        for (f in File(root, "eusafe/src/main/kotlin").walkTopDown().filter { it.extension == "kt" })
            assertFalse("${f.name} locks only a vault on its open page", pattern.containsMatchIn(f.readText()))
        assertTrue("fun close() { model?.lock() }" in phone("fill/FillService.kt").readText())
    }

    @Test fun theFiguresThatLetADeviceInAreASecretToTheKeyboardAndEveryWindowIsClosedToAutofill() {
        val hand = File(root, "eusafe-ui/kotlin/com/eumeter/keys/ui/HandoverScreens.kt").readText()
        val box = hand.substring(hand.indexOf("Label(\"Six figures\")")).take(400)
        assertTrue("the six figures are typed on an ordinary keyboard", "secretKeys(digits = true" in box && "KeyboardType.Number," !in box)
        val guard = phone("Obscured.kt").readText().substringAfter("internal fun guardWindows()")
        assertTrue("a question's own window is not closed to another autofill service", "IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS" in guard.substringBefore("private var saidAt"))
    }

    @Test fun whatIsWrittenAsOpenIsWhatTheSourceLeavesOpenPlusTheTwoThatAreBrought() {
        // (the BUILT file is judged by scripts/release/check-apk-permissions.py --exported; this holds the list to the source)
        // (the lines that begin with "+" say what each open part answers, those with "=" what the app says of itself as a
        //  whole, those with "^" which provider may grant: the gate holds the built file to them)
        val listed = File(root, "eusafe/exported.allow").readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && it[0] !in "+=^" }
            .associate { l -> l.split(Regex("\\s+")).let { it[0] to it[1] } }
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(root, "eusafe/src/main/AndroidManifest.xml"))
        val own = HashMap<String, String>()
        for (tag in listOf("activity", "service", "receiver", "provider", "activity-alias")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as org.w3c.dom.Element
                if (e.getAttribute("android:exported") == "true") own["com.eumeter.keys" + e.getAttribute("android:name")] = e.getAttribute("android:permission").ifEmpty { "open" }
            }
        }
        assertEquals(own, listed.filterKeys { it.startsWith("com.eumeter.keys.") })
        assertEquals("what is brought and stays: the family door and the timetable's service, each behind a permission",
            mapOf("com.eumeter.seam.EuFamilyProvider" to "com.eumeter.permission.FAMILY_SEAM",
                "androidx.work.impl.background.systemjob.SystemJobService" to "android.permission.BIND_JOB_SERVICE"),
            listed.filterKeys { !it.startsWith("com.eumeter.keys.") })
        val removed = File(root, "eusafe/src/main/AndroidManifest.xml").readText()
        for (gone in listOf("androidx.work.impl.diagnostics.DiagnosticsReceiver", "androidx.profileinstaller.ProfileInstallReceiver"))
            assertTrue("$gone is a library's open listener eusafe does not need", Regex("\"" + Regex.escape(gone) + "\"\\s+tools:node=\"remove\"").containsMatchIn(removed))
    }
}
