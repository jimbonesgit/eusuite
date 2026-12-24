package com.eumeter.keys.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.Imports
import com.eumeter.keys.core.VaultSession
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.jetbrains.skia.EncodedImageFormat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * AN IMPORT SAYS BY NAME WHAT IT DID NOT BRING, AND CAN BE LOOKED AT AFTERWARDS (2026-12-23, Jim, after his own
 * 1Password export: "dont see the github entry"). Through the model and the real page, with a made-up .1pux: an
 * entry of the file that cannot be read is named before the yes and after it, with why; the rest comes in; what
 * arrives archived or in Deleted is named with where that is; after the import every entry it brought is listed
 * with where it stands now, and still is after a lock and an unlock; the same file again brings nothing twice.
 */
class ImportReviewFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun waitFor(what: String, cond: () -> Boolean) { val end = System.currentTimeMillis() + 30_000; while (!cond()) { check(System.currentTimeMillis() < end) { stuck("never: $what") }; Thread.sleep(20) } }

    private fun item(uuid: String, title: String, state: String = "active", totp: Boolean = false) = JSONObject().put("uuid", uuid).put("favIndex", 0).put("createdAt", 1_700_000_000)
        .put("updatedAt", 1_760_000_000).put("state", state).put("categoryUuid", "001")
        .put("overview", JSONObject().put("title", title).put("url", "https://${title.lowercase().replace(' ', '-')}.example.org").put("tags", JSONArray()))
        .put("details", JSONObject().put("notesPlain", "")
            .put("loginFields", JSONArray().put(JSONObject().put("value", "jim-made-up").put("name", "username").put("fieldType", "T").put("designation", "username"))
                .put(JSONObject().put("value", "made-up-pw-$title").put("name", "password").put("fieldType", "P").put("designation", "password")))
            .put("sections", if (!totp) JSONArray() else JSONArray().put(JSONObject().put("title", "").put("fields", JSONArray().put(
                JSONObject().put("title", "one-time password").put("id", "TOTP_made_up").put("value", JSONObject().put("totp", "JBSWY3DPEHPK3PXP")))))))
    private fun pux(vararg items: Any): ByteArray = ByteArrayOutputStream().also { b -> ZipOutputStream(b).use { z ->
        z.putNextEntry(ZipEntry("export.data"))
        z.write(JSONObject().put("accounts", JSONArray().put(JSONObject().put("attrs", JSONObject().put("accountName", "Made-up account"))
            .put("vaults", JSONArray().put(JSONObject().put("attrs", JSONObject().put("uuid", "V1").put("name", "Personal")).put("items", JSONArray(items.toList())))))).toString().toByteArray())
        z.closeEntry() } }.toByteArray()

    private val dir = System.getProperty("eusafe.shots")?.let(::File)?.also { it.mkdirs() }
    private fun draw(name: String, m: LockModel, taps: List<Offset> = emptyList()) {
        val scene = ImageComposeScene(720, 2600, Density(2f)) {
            com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { com.eumeter.keys.ui.ImportPage(m, back = {}) } }
        }
        try {
            var t = 0L; scene.render(t); t += 100_000_000; scene.render(t)
            for (tap in taps) { val at = Offset(tap.x * 2, tap.y * 2); scene.sendPointerEvent(PointerEventType.Press, at); scene.sendPointerEvent(PointerEventType.Release, at); repeat(6) { t += 100_000_000; scene.render(t) } }
            val png = scene.render(t + 100_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes
            if (dir != null) File(dir, "review-$name.png").writeBytes(png)
        } finally { scene.close() }
    }

    @Test fun whatDidNotComeInIsNamedBeforeAndAfterAndWhatDidIsListedWithWhereItIs() {
        val phone = PhoneFlowTest.FakePhone(tmp.newFolder("config"), tmp.newFolder("data")).also { it.hasFinger = false }
        val m = LockModel(phone, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null); m.startVault((m.screen as LockModel.Screen.Start).phrase, "271828".toCharArray(), finger = false)
        waitFor("open") { m.screen == LockModel.Screen.Open }
        try {
            val file = pux(item("G1", "GitHub", totp = true), item("M1", "Made-up Mail"), "an entry that is no item", item("A1", "Old forum", state = "archived"),
                item("T1", "Closed shop").put("trashed", true))
            m.readImport("Made-up export.1pux") { file.inputStream() }
            waitFor("read") { !m.busy && m.importPreview != null }
            // THE LOOK: four items, and the fifth entry named as not coming, with why
            val look = m.importPreview!!
            assertEquals(listOf("GitHub", "Made-up Mail", "Old forum", "Closed shop"), look.items.map { it.draft.title })
            assertEquals(listOf("Entry 3"), look.missed.map { it.name })
            draw("1-look", m)
            m.runImport()
            waitFor("in") { !m.busy && m.lastImport != null }
            // THE RESULT: the same said again, to stay; GitHub is among the logins with its code
            val done = m.lastImport!!
            assertEquals(listOf("Entry 3"), done.missed.map { it.name })
            assertTrue("what was not brought in is said so that it stays", m.notice!!.contains("NOT"))
            assertTrue("and names nothing itself: a notice can outlast the lock, the page cannot", !m.notice!!.contains("Entry 3"))
            val github = m.vault.logins.single { it.current.title == "GitHub" }
            assertTrue(github.current.totp.isNotBlank())
            assertEquals(setOf("GitHub", "Made-up Mail"), m.vault.logins.map { it.current.title }.toSet())
            // LOOKED AT AFTERWARDS: every entry it brought, with where it is now
            val id = done.report.id!!
            fun brought() = Imports.brought(m.vault, id).associate { it.title to it.stands }
            assertEquals(mapOf("GitHub" to Imports.Stands.HERE, "Made-up Mail" to Imports.Stands.HERE, "Old forum" to Imports.Stands.ARCHIVED, "Closed shop" to Imports.Stands.DELETED), brought())
            draw("2-done", m)
            // …also after the page is left, a lock and an unlock: it is read from the entries, not kept beside them
            m.cancelImport(); m.lock(); waitFor("locked") { m.screen == LockModel.Screen.Locked && !m.busy }
            assertEquals("a lock forgets the page's own list", null, m.lastImport)
            m.unlockTyped("271828".toCharArray()); waitFor("open again") { m.screen == LockModel.Screen.Open && m.vault.entries.isNotEmpty() }
            assertEquals(4, brought().size)
            draw("3-earlier", m)
            // THE SAME FILE AGAIN: nothing twice, each item said as already here, and the unread one still named
            m.readImport("again") { file.inputStream() }
            waitFor("read again") { !m.busy && m.importPreview != null }
            assertTrue(m.importPlan.all { it.doing == VaultSession.Doing.SAME })
            assertEquals(listOf("Entry 3"), m.importPreview!!.missed.map { it.name })
            draw("4-again", m)
            assertEquals(4, m.vault.entries.size)
            // nothing the import page keeps holds anything but names
            assertFalse((done.skipped + done.missed.map { it.name + it.why }).any { it.contains("made-up-pw") || it.contains("JBSWY3") })
        } finally { m.closeNow() }
    }
}
