package com.eumeter.keys.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.EuTar
import com.eumeter.common.TarOut
import com.eumeter.desk.DeskBackup
import com.eumeter.keys.core.Phrase
import com.eumeter.keys.core.protect.ProtectKeys
import com.eumeter.keys.ui.ProtectRunner
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * eulock › Protect on the desktop, end to end with stand-in apps answering
 * as eumeter's and eumessages' doors do (DeskBackup): back up while locked,
 * carried folder, failure said, restore into a new folder / through the door.
 */
class ProtectFlowTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun protectRestoreAndSayFailures() {
        val record = tmp.newFolder("eumeter")
        File(record, "data.json").writeText("{\"rows\":[" + (1..20_000).joinToString(",") { "{\"n\":$it}" } + "]}")
        File(record, "journal").mkdirs(); File(record, "journal/w1.jsonl").writeText("a\nb\n")
        val msgHome = tmp.newFolder("eumessages"); File(msgHome, "messages.db").writeText("db")
        val work = tmp.newFolder("work")
        var eumeterRunning = true
        val ask = { app: EuApps.App, req: JSONObject, _: Long ->
            when {
                app == EuApps.EUMETER && !eumeterRunning -> null
                req.optString("op") == "hello" -> JSONObject().put("ok", true).put("offers", org.json.JSONArray(
                    if (app == EuApps.EUMETER) listOf("backup") else listOf("backup", "restore")))
                req.optString("op") == DeskBackup.BACKUP -> DeskBackup.answerBackup(req, work) { out ->
                    TarOut(out).apply { EuTar.writeTree(if (app == EuApps.EUMETER) record else msgHome, this, if (app == EuApps.EUMETER) "" else "data/"); finish() }
                }
                req.optString("op") == DeskBackup.RESTORE -> DeskBackup.answerRestore(req, work) { DeskBackup.stage(msgHome, it, "eumessages") }
                else -> null
            }
        }
        val platform = DesktopProtect(tmp.newFolder("data"), ask, isInstalled = { it == EuApps.EUMETER || it == EuApps.EUMESSAGES }, workRoot = work)
        val phrase = Phrase(ByteArray(32) { 3 })
        var now = 1_763_450_000_000L
        val runner = ProtectRunner(platform, clock = { now })
        runner.deviceId = "abcd1234"

        assertEquals(listOf(EuApps.EUMETER, EuApps.EUMESSAGES), platform.installed())
        assertEquals(setOf("backup"), platform.offers(EuApps.EUMETER))

        // switched on, no keys yet: said plainly
        runner.update { it.with("eumeter") { a -> a.copy(on = true) }.with("eumessages") { a -> a.copy(on = true) }.copy(carry = true) }
        assertEquals(setOf("eumeter", "eumessages"), runner.runDue().toSet())
        assertTrue(runner.state.app("eumeter").lastError.contains("unlocked"))

        // keys kept on the device: backups run while the vault is locked
        platform.saveKeys(ProtectKeys.of(phrase).export())
        val usb = tmp.newFolder("usb")
        runner.update { it.copy(folderRef = usb.path, folderLabel = "usb") }
        assertEquals(emptyList<String>(), runner.runDue())
        val a = runner.state.app("eumeter")
        assertEquals(now, a.lastOk); assertEquals("", a.lastError); assertEquals("usb and eusync", a.lastWhere)
        assertTrue(File(usb, "backups/eumeter/abcd1234/versions").list()!!.size == 1)
        assertTrue(File(tmp.root, "data/carry/backups/eumessages/abcd1234/versions").list()!!.size == 1)
        assertEquals("the work files are gone", 0, work.listFiles()!!.size)
        assertEquals("not due again today", emptyList<String>(), runner.runDue())

        // the next day eumeter isn't running: the failure is kept for the row and the next opening
        now += 86_400_000L
        eumeterRunning = false
        assertEquals(listOf("eumeter"), runner.runDue())
        assertEquals("eumeter wasn't running", runner.state.app("eumeter").lastError)

        // restore eumeter into a new, empty folder; a non-empty one is refused
        val keys = ProtectKeys.of(phrase)
        val store = runner.sources().first()
        val v = runner.versions(keys, store, "eumeter").versions.single()
        assertNull(platform.emptyFolder(record.path))
        val into = tmp.newFolder("restored")
        val said = runner.restore(keys, store, v, platform.emptyFolder(into.path))
        assertTrue(said, said.contains("2 files restored"))
        assertEquals(File(record, "data.json").readText(), File(into, "data.json").readText())
        assertEquals("a\nb\n", File(into, "journal/w1.jsonl").readText())

        // eumessages: handed over through its door, used at its next start
        File(msgHome, "messages.db").writeText("newer")
        val mv = runner.versions(keys, store, "eumessages").versions.first()
        assertTrue(runner.restore(keys, store, mv, null).contains("next time"))
        DeskBackup.applyPending(msgHome)
        assertEquals("db", File(msgHome, "messages.db").readText())

        // a picked folder that is eumeter's record is refused as a destination
        assertNull(platform.folderStore(record.path))
    }
}
