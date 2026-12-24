package com.eumeter.keys.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.Choice
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Health
import com.eumeter.keys.core.Kinds
import com.eumeter.keys.core.Made
import com.eumeter.keys.core.Marks
import com.eumeter.keys.core.Matching
import com.eumeter.keys.core.SiteMemory
import com.eumeter.keys.core.WifiQr
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The kinds of entry, organising, password health and the per-site page
 * (2026-12-14), on a stand-in phone and through the screens both apps share:
 * one entry of every kind made, edited, found, starred, tagged, archived and
 * put back; the pages drawn off screen (kept as pictures with
 * -Peusafe.shots=<dir>); a scanned Wi-Fi code through the real editor and its
 * Save; the join code on an entry's page read back by a scanner.
 */
class KindsFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) {
            check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }
            Thread.sleep(20)
        }
    }

    private val pin = "271828"

    /** An open vault on a stand-in phone (a PIN, no fingerprint: showing a secret needs no prompt). */
    private fun opened(name: String): LockModel {
        val p = PhoneFlowTest.FakePhone(tmp.newFolder("$name-config"), tmp.newFolder("$name-data")).also { it.hasFinger = false }
        val m = LockModel(p, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        m.startVault((m.screen as LockModel.Screen.Start).phrase, pin.toCharArray(), finger = false)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        m.wordsWritten(m.wordsOf(kotlinx.coroutines.runBlocking { m.fresh(pin.toCharArray()) }!!))
        waitFor("words") { m.record!!.wordsKept }
        return m
    }

    /** As its editor saves it ([Kinds.finished]); returns the uid. */
    private fun save(m: LockModel, uid: String?, d: EntryDraft): String = runBlocking { m.saveNow(uid, Kinds.finished(d)) }!!

    /** An entry of [k] as a person would fill it. */
    private fun sample(k: Kinds.Kind): EntryDraft {
        fun fields(vararg p: Pair<String, String>) = p.map { (n, v) -> EntryVersion.Field(n, v, k.field(n)!!.hidden) }
        return when (k.id) {
            "login" -> EntryDraft(title = "Example mail", user = "me@example.org", password = "kT7\$wq9ZpLm2#xVb", urls = listOf("https://mail.example.org"))
            "note" -> EntryDraft(kind = "note", title = "Locker", notes = "code 4815")
            Kinds.WIFI -> EntryDraft(kind = k.id, title = "Home", password = "attic;stairs:42", fields = fields("Network name" to "Attic 5G", "Security" to WifiQr.WPA))
            Kinds.CARD -> EntryDraft(kind = k.id, title = "", notes = "Daily limit 2000", fields = fields("Cardholder" to "A N Example", "Card number" to "4111111111111111",
                "Expires" to "01/27", "Security code" to "737", "PIN" to "4815", "Issuer" to "Example Bank Visa"))
            Kinds.BANK -> EntryDraft(kind = k.id, title = "Current account", fields = fields("Bank" to "Example Bank", "Account holder" to "A N Example",
                "IBAN or account number" to "DE89370400440532013000", "BIC or sort code" to "COBADEFFXXX", "PIN" to "2468"))
            Kinds.IDENTITY -> EntryDraft(kind = k.id, title = "Me", fields = fields("First names" to "Anna Nora", "Last name" to "Example", "Birthday" to "1990-05-17",
                "Address line 1" to "12 Long Lane", "City" to "Exampleton", "Postcode" to "EX1 2MP", "Country" to "Ireland", "Phone" to "+353 1 555 0100", "Email" to "anna@example.org"))
            Kinds.DOCUMENT -> EntryDraft(kind = k.id, title = "", fields = fields("Document" to "Passport", "Number" to "PA1234567", "Name on it" to "ANNA NORA EXAMPLE",
                "Issuing country" to "Ireland", "Issuing authority" to "Passport Service", "Issued" to "2017-01-10", "Expires" to "2026-11-30"))
            Kinds.SERVER -> EntryDraft(kind = k.id, title = "", user = "deploy", password = "pL9#vq2RzKw7!mXc", fields = fields("Host" to "box.example.net", "Port" to "2222",
                "Private key" to "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAA\n-----END OPENSSH PRIVATE KEY-----"))
            Kinds.LICENCE -> EntryDraft(kind = k.id, title = "", fields = fields("Product" to "Example Editor 5", "Licence key" to "EE5-AAAA-BBBB-CCCC", "Registered to" to "A N Example", "Bought" to "2025-03-02"))
            Kinds.MEMBERSHIP -> EntryDraft(kind = k.id, title = "", fields = fields("Organisation" to "City Library", "Member number" to "L-004711", "PIN" to "1357", "Expires" to "2027-12-31"))
            Kinds.PASSWORD -> EntryDraft(kind = k.id, title = "Bike lock", password = "s3cret")
            else -> error(k.id)
        }
    }

    private val dir = System.getProperty("eusafe.shots")?.let(::File)?.also { it.mkdirs() }

    /** One page, drawn; [taps] in dp are pressed first. Returns the PNG. */
    private fun draw(name: String?, taps: List<Offset> = emptyList(), w: Int = 720, h: Int = 1560, content: @Composable () -> Unit): ByteArray {
        val scene = ImageComposeScene(w, h, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme {
                androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() }
            }
        }
        try {
            var t = 0L
            scene.render(t); t += 100_000_000; scene.render(t)
            for (tap in taps) {
                val at = Offset(tap.x * 2, tap.y * 2)
                scene.sendPointerEvent(PointerEventType.Press, at)
                scene.sendPointerEvent(PointerEventType.Release, at)
                repeat(6) { t += 100_000_000; scene.render(t) }
            }
            t += 100_000_000
            val bytes = scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes
            if (dir != null && name != null) File(dir, "kinds-$name.png").writeBytes(bytes)
            return bytes
        } finally { scene.close() }
    }

    /** The text of the QR code in a drawn page, as a phone's scanner reads it; null when there is none. */
    private fun scan(png: ByteArray): String? {
        val img = javax.imageio.ImageIO.read(ByteArrayInputStream(png))
        val px = img.getRGB(0, 0, img.width, img.height, null, 0, img.width)
        val source = com.google.zxing.RGBLuminanceSource(img.width, img.height, px)
        // two ways of telling dark from light, as the phone's own reader tries them (eusafe's QrPicture)
        for (bits in listOf(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source)), com.google.zxing.BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(source)))) {
            try {
                return com.google.zxing.qrcode.QRCodeReader().decode(bits, mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true, com.google.zxing.DecodeHintType.CHARACTER_SET to "UTF-8")).text
            } catch (_: Exception) { /* not found this way */ }
        }
        return null
    }

    @Test fun oneEntryOfEveryKindIsMadeEditedFoundStarredTaggedArchivedAndPutBack() {
        val m = opened("kinds")
        fun find(q: String) = m.vault.kept.filter { Kinds.matches(it.current, q.lowercase()) }.map { it.uid }
        for (k in Kinds.ALL) {
            // made: its new editor draws, and its Save's own call writes it
            draw(null) { com.eumeter.keys.ui.EditScreen(m, null, k.id) {} }
            val uid = save(m, null, sample(k))
            val made = m.vault.entry(uid)!!.current
            assertEquals(k.id, made.kind)
            assertTrue("${k.id}: a name, typed or taken from its naming field", made.title.isNotBlank())
            for (f in made.fields) assertEquals("${k.id}/${f.name}: hidden as the table says", k.field(f.name)!!.hidden, f.hidden)
            assertEquals(k.id, Kinds.groupOf(made))
            draw(null) { com.eumeter.keys.ui.EntryScreen(m, uid, {}, {}) }

            // edited: a note added and one more field of the person's own; everything else stands
            val before = EntryDraft.of(made)
            save(m, uid, before.copy(notes = before.notes + (if (k.id == "note") " (edited)" else "edited ${k.id}"), fields = before.fields + EntryVersion.Field("Mine", "extra ${k.id}", false)))
            val edited = m.vault.entry(uid)!!
            assertEquals(2, edited.versions.size)
            for (f in k.fields.filter { it.slot != Kinds.Slot.NOTES }) assertEquals("${k.id}/${f.name}", Kinds.value(made, f), Kinds.value(edited.current, f))
            assertEquals(listOf("Mine"), Kinds.extras(edited.current).map { it.name })
            draw(null) { com.eumeter.keys.ui.EditScreen(m, uid, k.id) {} }

            // found: by its name, by its kind's name, by its own field
            assertTrue(uid in find(edited.current.title))
            assertTrue("${k.id} by kind", uid in find(k.one))
            // (every word typed must be somewhere in the entry, 2026-12-23: others may hold both words apart; the one that holds them together
            // stands before those, behind only an entry whose NAME holds a word)
            assertTrue(uid in find("extra ${k.id}"))
            assertTrue(com.eumeter.keys.core.Search.rank(m.vault.entry(uid)!!.current, com.eumeter.keys.core.Search.words("extra ${k.id}"))!! <= com.eumeter.keys.core.Search.ELSEWHERE)

            // starred and tagged
            m.mark(uid) { Marks(favourite = true, tags = listOf("paper", k.id)) }
            waitFor("marks") { m.vault.entry(uid)!!.current.favourite }
            assertEquals(listOf(uid), find(k.id).filter { m.vault.entry(it)!!.current.tags.contains(k.id) })
            assertEquals("the content is as it was", EntryDraft.of(edited.current), EntryDraft.of(m.vault.entry(uid)!!.current))

            // archived: out of what is kept and of every search of it, never deleted; then put back, whole
            m.archive(uid, true)
            waitFor("archived") { m.vault.entry(uid)!!.current.archived }
            assertFalse(uid in m.vault.kept.map { it.uid }); assertFalse(uid in find(""))
            assertTrue(uid in m.vault.archived.map { it.uid }); assertTrue(m.vault.bin.isEmpty())
            draw(null) { com.eumeter.keys.ui.EntryScreen(m, uid, {}, {}) }
            m.archive(uid, false)
            waitFor("back") { !m.vault.entry(uid)!!.current.archived }
            assertTrue(uid in m.vault.kept.map { it.uid })
            assertEquals(Marks(true, listOf("paper", k.id), false), m.vault.entry(uid)!!.current.marks)
            assertEquals(EntryDraft.of(edited.current), EntryDraft.of(m.vault.entry(uid)!!.current))
            m.notice = null
        }
        assertEquals(Kinds.ALL.size, m.vault.kept.size)
        assertEquals("the tag on all of them first", "paper", m.tagsInUse().first())
        // of all these, only the login is ever offered at a login box, even when asked from the login's own site
        assertEquals(listOf("login"), m.vault.logins.map { it.current.kind })
        assertEquals(1, Matching.split(m.vault, "https://mail.example.org/", null).let { it.first.size + it.second.size })
        // home, the list of kinds and the settings draw with all of it
        draw(null) { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        draw(null) { com.eumeter.keys.ui.AddPage(m, {}, {}) }
        draw(null) { com.eumeter.keys.ui.SettingsScreen(m, {}) }
    }

    @Test fun theHealthPageSaysWhatIsReusedAndWeakAndWhy() {
        val m = opened("health")
        val a = save(m, null, EntryDraft(title = "Mail", user = "me@example.org", password = "same-Password-77!"))
        val b = save(m, null, EntryDraft(title = "Shop", user = "me@example.org", password = "same-Password-77!"))
        val w = save(m, null, sample(Kinds.of(Kinds.WIFI)!!).copy(password = "same-Password-77!"))
        val weak = save(m, null, EntryDraft(title = "Forum", user = "me", password = "qwerty123"))
        val lock = save(m, null, sample(Kinds.of(Kinds.PASSWORD)!!))
        save(m, null, sample(Kinds.of(Kinds.SERVER)!!))                                     // strong, alone: in no list
        runBlocking { m.changeNow { s -> Made.hold(s, "https://new.example.com/join", null, "made-Here-0001") } }

        val r = Health.report(m.vault, System.currentTimeMillis(), m.record!!.healthOldYears)
        assertEquals(6, r.checked)
        assertEquals(listOf(setOf(a, b, w)), r.reused.map { g -> g.map { it.uid }.toSet() })
        assertEquals(listOf(weak, lock), r.weak.map { it.entry.uid })
        assertTrue(r.weak.first().verdict.let { it.common && it.counted == 2 })
        assertEquals("6 characters from lowercase + digits (a set of 36): at most 31 bits, under the 60 eusafe asks for.", r.weak.last().verdict.why)
        assertEquals(0, m.record!!.healthOldYears); assertTrue("age is off until chosen", r.old.isEmpty())
        assertEquals(1, r.made)
        assertEquals("3 reused · 2 weak", r.line)

        // the page and home draw with it; the choice of years is kept on this device
        draw("20-health") { com.eumeter.keys.ui.HealthPage(m, {}, {}) }
        draw("21-home-health") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        m.setHealthOldYears(2)
        waitFor("years") { m.record!!.healthOldYears == 2 }
        assertEquals(2, com.eumeter.keys.core.DeviceRecord.parse(m.record!!.toJson())!!.healthOldYears)
        draw("22-health-years") { com.eumeter.keys.ui.HealthPage(m, {}, {}) }
        // nothing of the report is in the vault: no version was written for looking
        val versions = m.vault.versionCount
        Health.report(m.vault, System.currentTimeMillis(), 2)
        assertEquals(versions, m.vault.versionCount)
    }

    @Test fun whatIsRememberedPerSiteIsListedAndForgottenAndPutBack() {
        val m = opened("sites")
        save(m, null, sample(Kinds.of("login")!!))
        runBlocking {
            m.changeNow { s ->
                SiteMemory.remember(s, "https://shop.example.com/signup", null, Choice(14, symbols = false))
                SiteMemory.remember(s, "https://forum.example.org/register", null, Choice(32))
                SiteMemory.remember(s, null, "com.example.app", Choice(20, upper = false, digits = true, symbols = true))
            }
        }
        assertEquals(3, m.vault.sites.size)
        // never among what is kept, the logins, the archive or what home shows as deleted
        assertEquals(listOf("login"), m.vault.kept.map { it.current.kind })
        assertTrue(m.vault.logins.none { it.current.kind == EntryVersion.KIND_SITE })
        assertEquals("14 characters, with capitals and digits; no symbols", com.eumeter.keys.ui.choiceWords(Choice(14, symbols = false)))
        assertEquals("32 characters, with capitals, digits and symbols", com.eumeter.keys.ui.choiceWords(Choice(32)))
        draw("30-sites") { com.eumeter.keys.ui.SitesPage(m) {} }

        val shop = SiteMemory.entry(m.vault, "https://shop.example.com", null)!!.uid
        m.delete(shop)                                             // Forget
        waitFor("forgotten") { m.vault.sites.size == 2 }
        assertNull(SiteMemory.choice(m.vault, "https://shop.example.com/signup", null))
        assertTrue("a forgotten site is not in home's Deleted", m.vault.binShown.isEmpty())
        draw("31-sites-forgotten") { com.eumeter.keys.ui.SitesPage(m) {} }
        draw(null) { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        m.undelete(shop)                                           // Remember again
        waitFor("back") { m.vault.sites.size == 3 }
        assertEquals(14, SiteMemory.choice(m.vault, "https://shop.example.com/signup", null)!!.length)
    }

    /** The whole open vault on a scene that stays: pressed, drawn again, read. */
    private class Stage(val m: LockModel, w: Int = 720, h: Int = 1560) {
        val scene = ImageComposeScene(w, h, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme {
                androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { com.eumeter.keys.ui.OpenVault(m) }
            }
        }
        private var t = 0L
        fun frames(n: Int = 6): ByteArray { var img: ByteArray? = null; repeat(n) { t += 100_000_000; img = scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes }; return img!! }
        fun tap(x: Float, y: Float): ByteArray {
            scene.sendPointerEvent(PointerEventType.Press, Offset(x * 2, y * 2)); scene.sendPointerEvent(PointerEventType.Release, Offset(x * 2, y * 2))
            return frames()
        }
    }

    @Test fun aScannedWifiCodeBecomesAnEntryThroughTheRealEditorAndItsJoinCodeScans() {
        val m = opened("wifi")
        save(m, null, sample(Kinds.of("login")!!))
        val code = """WIFI:T:WPA;S:Attic\; 5G \"top\";P:st\:airs\\42\,é;H:true;;"""
        val stage = Stage(m)
        try {
            stage.frames()
            // the same door a one-time code comes in by
            m.offerCode(code)
            assertNull(m.scannedCode); assertNull(m.notice)
            stage.frames()
            assertNull("taken by the editor", m.scannedWifi)
            assertEquals("scanning saved nothing", 1, m.vault.live.size)
            val shown = stage.frames()
            if (dir != null) File(dir, "kinds-40-wifi-scanned-editor.png").writeBytes(shown)

            // Save, in the bar at the top right: the real editor's own
            stage.tap(322f, 26f)
            waitFor("saved") { m.vault.kept.any { it.current.kind == Kinds.WIFI } }
            val v = m.vault.kept.single { it.current.kind == Kinds.WIFI }.current
            assertEquals("Attic; 5G \"top\"", v.title)
            assertEquals("Attic; 5G \"top\"", v.field(Kinds.WIFI_NETWORK))
            assertEquals("st:airs\\42,é", v.password)
            assertEquals(WifiQr.WPA, v.field(Kinds.WIFI_SECURITY)); assertEquals("yes", v.field(Kinds.WIFI_HIDDEN))
            assertEquals(code, WifiQr.text(v))

            // its page: no code on it until asked for; then the code a phone reads is exactly the network's
            val page = stage.frames()
            assertNull("no code is shown unasked", scan(page))
            var read: String? = null
            var y = 90f
            while (read == null && y < 700f) { read = scan(stage.tap(100f, y)); y += 14f }   // the first thing to press down the left is its button
            if (dir != null) File(dir, "kinds-41-wifi-join.png").writeBytes(stage.frames(1))
            assertEquals(code, read)
        } finally { stage.scene.close() }

        // a code scanned while an editor is open never takes the editor's place, and is said: what is being typed stays
        val busy = Stage(m)
        try {
            busy.frames()
            m.offerCode("WIFI:T:WPA;S:First;P:first-password;;")
            busy.frames()                                                                   // its editor is open, unsaved
            m.offerCode("WIFI:T:WPA;S:Second;P:second-password;;")
            busy.frames()
            assertNull(m.scannedWifi)
            assertTrue(m.notice, m.notice!!.contains("Wi-Fi") && m.notice!!.contains("Second") && m.noticeStays)
            busy.tap(322f, 26f)                                                             // Save: the editor that was open, with what it held
            waitFor("saved") { m.vault.kept.count { it.current.kind == Kinds.WIFI } == 2 }
            assertTrue(m.vault.kept.any { it.current.title == "First" }); assertFalse(m.vault.kept.any { it.current.title == "Second" })
        } finally { busy.scene.close() }
    }

    @Test fun theJoinCodeIsDrawnSoThatAScannerReadsItBack() {
        for (text in listOf(
            WifiQr.text("Attic 5G", "correct horse battery staple", WifiQr.WPA, false),
            WifiQr.text("Zoë's café ☕", "pä\$\$;wörd:\"x\"", WifiQr.WPA3, true),
            WifiQr.text("Cafe", "", WifiQr.OPEN, false),
            WifiQr.text("x".repeat(32), "y".repeat(63), WifiQr.WPA, false),             // the longest a network allows
        )) {
            assertNotNull(com.eumeter.keys.ui.qrMatrix(text))
            for ((w, h) in listOf(720 to 600, 1800 to 1300)) assertEquals(text, scan(draw(null, w = w, h = h) { com.eumeter.keys.ui.QrCode(text, "code") }))
        }
    }

    /** The kinds' pages as pictures (-Peusafe.shots=<dir>), to be looked at: phone-sized, and home and a card at a desktop window's size. */
    @Test fun picturesOfTheKinds() {
        if (dir == null) return
        val empty = opened("empty")
        draw("01-home-empty") { com.eumeter.keys.ui.HomeScreen(empty, {}, {}, {}) }
        draw("02-add") { com.eumeter.keys.ui.AddPage(empty, {}, {}) }
        for (k in Kinds.ALL.filter { Kinds.isTabled(it.id) }) draw("03-new-${k.id}") { com.eumeter.keys.ui.EditScreen(empty, null, k.id) {} }

        val m = opened("shots")
        val ids = Kinds.ALL.associate { k -> k.id to save(m, null, sample(k)) }
        for (i in 1..8) save(m, null, EntryDraft(title = "Shop $i", user = "me@example.org", password = "kT7\$wq9ZpLm2#x$i"))
        m.mark(ids.getValue(Kinds.WIFI)) { Marks(true, listOf("home")) }
        m.mark(ids.getValue(Kinds.CARD)) { Marks(true, listOf("travel", "money")) }
        m.mark(ids.getValue(Kinds.BANK)) { Marks(false, listOf("money")) }
        m.mark(ids.getValue(Kinds.MEMBERSHIP)) { it.copy(archived = true) }
        runBlocking { m.changeNow { s -> Made.hold(s, "https://new.example.com/join", null, "made-Here-0001") } }
        waitFor("marks") { m.vault.archived.size == 1 && m.vault.entry(ids.getValue(Kinds.BANK))!!.current.tags.isNotEmpty() }
        m.notice = null
        draw("04-home") { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        draw("04w-home-desktop", w = 1800, h = 1300) { com.eumeter.keys.ui.HomeScreen(m, {}, {}, {}) }
        for (k in Kinds.ALL) draw("05-entry-${k.id}") { com.eumeter.keys.ui.EntryScreen(m, ids.getValue(k.id), {}, {}) }
        draw("05w-entry-card-desktop", w = 1800, h = 1300) { com.eumeter.keys.ui.EntryScreen(m, ids.getValue(Kinds.CARD), {}, {}) }
        for (k in Kinds.ALL.filter { Kinds.isTabled(it.id) }) draw("06-edit-${k.id}") { com.eumeter.keys.ui.EditScreen(m, ids.getValue(k.id), k.id) {} }
        draw("07-settings") { com.eumeter.keys.ui.SettingsScreen(m, {}) }
        draw("08-export") { com.eumeter.keys.ui.ExportPage(m) {} }
    }
}
