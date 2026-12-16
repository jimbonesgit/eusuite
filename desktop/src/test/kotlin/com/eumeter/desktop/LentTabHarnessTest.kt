package com.eumeter.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.common.EuLink
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.Prefs
import com.eumeter.desktop.ui.EditorFlush
import com.eumeter.desktop.ui.EumeterTheme
import com.eumeter.desktop.ui.Hotkeys
import com.eumeter.desktop.ui.LentPage
import com.eumeter.desktop.ui.MainScaffold
import com.eumeter.desktop.ui.Shell
import com.eumeter.desktop.ui.WindowKeys
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

/**
 * A TAB OF EUMETER'S IN ANOTHER FAMILY APP (docs/SHARED_TABS.md §31; asked by Jim on six days, 2026-11-23 to
 * 12-02). Both of eumeter's windows as they are drawn: the one with the strip, and the lent tab's own. What a person
 * would lose if this went wrong is what is checked: words typed and not yet saved, the tab itself after a restart,
 * and one note open twice.
 */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class LentTabHarnessTest {
    private val t0 = System.nanoTime()
    private val scenes = mutableListOf<ImageComposeScene>()
    private lateinit var s: DesktopStore
    private lateinit var sh: Shell
    private var note = ""

    private fun settle(ms: Long) {
        val end = System.currentTimeMillis() + ms
        do { scenes.toList().forEach { it.render(System.nanoTime() - t0).close() }; Thread.sleep(4) } while (System.currentTimeMillis() < end)
    }
    private fun shot(scene: ImageComposeScene, name: String) {
        val img = scene.render(System.nanoTime() - t0)
        java.io.File("build/lenttab").apply { mkdirs() }.resolve("$name.png").writeBytes(img.encodeToData()!!.bytes); img.close()
    }
    private fun main(): ImageComposeScene = ImageComposeScene(1200, 900, Density(1f)) { EumeterTheme { MainScaffold(s, onRelink = {}, shell = sh) } }.also { scenes += it }
    private fun away(ws: Int, keys: WindowKeys = WindowKeys()): ImageComposeScene = ImageComposeScene(900, 700, Density(1f)) { LentPage(sh, ws, keys) }.also { scenes += it }
    private fun close(scene: ImageComposeScene) { scenes -= scene; scene.close() }

    private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
    private val comp = java.awt.Canvas()
    private fun type(scene: ImageComposeScene, text: String) {
        fun send(id: Int, code: Int, ch: Char) = scene.sendKeyEvent(KeyEvent(toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, System.currentTimeMillis(), 0, code, ch))!!))
        for (ch in text) {
            val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
            send(java.awt.event.KeyEvent.KEY_PRESSED, code, ch); send(java.awt.event.KeyEvent.KEY_TYPED, 0, ch); send(java.awt.event.KeyEvent.KEY_RELEASED, code, ch)
            scene.render(System.nanoTime() - t0).close()
        }
    }
    private fun click(scene: ImageComposeScene, x: Float, y: Float) {
        val at = Offset(x, y)
        scene.sendPointerEvent(PointerEventType.Move, at)
        scene.sendPointerEvent(PointerEventType.Press, at, buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = true), button = androidx.compose.ui.input.pointer.PointerButton.Primary)
        scene.sendPointerEvent(PointerEventType.Release, at, button = androidx.compose.ui.input.pointer.PointerButton.Primary)
    }
    private fun kept(): List<String> = JSONArray(Prefs.workspacesJson()).let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map { o -> o.getString("tab") + (if (o.optString("note").isNotEmpty()) ":note" else "") + if (o.optBoolean("active")) "*" else "" }
    }
    private fun head(): String = s.entriesOf(note).filter { !it.optBoolean("isReset") && !it.optBoolean("isSummary") }.maxByOrNull { it.optLong("timestamp") }?.optString("valueText").orEmpty()

    private fun seeded(vararg tabs: JSONObject) {
        s = DesktopStore(Files.createTempDirectory("lenttab").toFile(), writerId = "desk-1", deviceName = "desk").also { it.load() }
        s.adoptLayout(JSONObject().put("uid", "seed").put("writerId", "phone-1").put("panels", JSONArray()).put("panelMetrics", JSONArray()))
        val m = Ops.createMetric(s, "Field notes", "NOTE")
        Ops.appendStandingVersion(s, m, (1..8).joinToString("\n") { "Line $it." })
        note = m.optString("uid")
        tabs.filter { it.optString("tab") == "STANDING" }.forEach { it.put("note", note) }
        Prefs.setWorkspacesJson(JSONArray(tabs.toList()).toString()); Prefs.setClosedTabsJson("[]")
        sh = Shell(s)
        FamilyDoor.windowWanted.value = true
    }
    private fun tab(name: String, active: Boolean = false) = JSONObject().put("tab", name).put("active", active)
    private fun noteWs() = sh.all().single { sh.wsNotes[it] == note }

    @org.junit.After fun end() { scenes.toList().forEach(::close); FamilyDoor.windowWanted.value = true }

    @Test fun `a half-written note goes to another app, is written on there, and comes back whole`() {
        seeded(tab("HOME"), tab("STANDING", active = true), tab("LOG"))
        val strip = main(); settle(2_500)
        click(strip, 700f, 420f); settle(200)
        type(strip, " begun here")                                          // not saved yet: the autosave waits for a pause
        val begun = EditorFlush.shown(note)!!
        assertTrue("typing reached the note (the control)", "begun here" in begun)

        val ws = noteWs()
        assertTrue(sh.takeOut(ws))
        val other = away(ws); settle(1_500)
        shot(strip, "strip-after"); shot(other, "away")
        assertEquals("the same words in the other app", begun, EditorFlush.shown(note))
        assertEquals("the strip shows its neighbour, and the lent tab is still written down", listOf("HOME*", "STANDING:note", "LOG"), kept())

        click(other, 500f, 420f); settle(200)
        type(other, " and there")
        val both = EditorFlush.shown(note)!!
        assertTrue("begun here" in both && "and there" in both)

        close(other); settle(50); sh.putBack(ws); settle(1_500)
        shot(strip, "strip-back")
        assertEquals("home again, with every word", both, EditorFlush.shown(note))
        assertEquals("at its old place, in front", listOf("HOME", "STANDING:note*", "LOG"), kept())
        settle(2_500)
        assertEquals("and in the record", both, head())
    }

    @Test fun `home before its other window has gone, it waits its turn`() {
        seeded(tab("HOME"), tab("STANDING", active = true))
        main(); settle(2_000)
        val ws = noteWs()
        sh.takeOut(ws); val other = away(ws); settle(1_000)
        sh.putBack(ws); settle(400)                                          // the app's page still up
        close(other); settle(1_000)
        assertNotNull("the strip's window has the note now", EditorFlush.shown(note))
        assertEquals(1, sh.pages.size)
    }

    @Test fun `one note is never open for writing in two windows`() {
        seeded(tab("HOME", active = true), tab("STANDING"))
        val strip = main(); settle(2_000)
        val ws = noteWs()
        sh.takeOut(ws); val other = away(ws); settle(1_200)
        val link = EuLink.parse(sh.linkOf(ws))!!
        val second = sh.openFor(link)!!
        sh.turnTo(second); settle(1_200)
        shot(strip, "second")
        click(strip, 700f, 600f); type(strip, "lost?"); settle(300)
        assertEquals("nothing is written from the second", (1..8).joinToString("\n") { "Line $it." }, EditorFlush.shown(note))
        close(other); settle(800)
        shot(strip, "second-free")
        assertNotNull("the other gone, this one has it", EditorFlush.shown(note))
    }

    @Test fun `the only tab goes - the window goes out of sight, and the strip is as it was when it comes back`() {
        seeded(tab("STANDING", active = true))
        main(); settle(2_000)
        val ws = noteWs(); val uid = sh.uidOf(ws)
        sh.takeOut(ws); val other = away(ws); settle(1_000)
        assertEquals(false, FamilyDoor.windowWanted.value)
        assertEquals("a restart now finds the one tab, nothing made up beside it", listOf("STANDING:note"), kept())
        assertEquals("the same name in every run: one pinned elsewhere is found", uid, JSONArray(Prefs.workspacesJson()).getJSONObject(0).getString("uid"))
        close(other); sh.putBack(ws); settle(1_000)
        assertEquals(listOf("STANDING:note*"), kept())

        // closed there instead: gone from the strip too, and Ctrl+Shift+T has it
        sh.takeOut(ws); settle(300); sh.closedAway(ws); settle(600)
        assertEquals(0, sh.lent.size)
        assertEquals(1, JSONArray(Prefs.closedTabsJson()).length())
    }

    @Test fun `each window has its own keys`() {
        seeded(tab("HOME"), tab("STANDING", active = true), tab("LOG"))
        main(); settle(2_000)
        val ws = noteWs(); val keys = WindowKeys()
        sh.takeOut(ws); away(ws, keys); settle(1_200)
        fun WindowKeys.ctrl(k: Key) = onKey(KeyEvent(k, KeyEventType.KeyDown, isCtrlPressed = true))
        assertEquals("a new tab is not the lent page's to make", false, keys.ctrl(Key.T))
        assertTrue("find is the note's, in its own window", keys.ctrl(Key.F))
        assertTrue(Hotkeys.ctrl(Key.Tab)); settle(600)
        assertEquals("the strip's keys still turn its tabs", listOf("HOME", "STANDING:note", "LOG*"), kept())
        keys.ctrl(Key.Two); settle(600)                                      // the Log, in the lent page alone
        assertEquals(listOf("HOME", "LOG:note", "LOG*"), kept())
        assertNull("a link names what the tab shows", EuLink.parse(sh.linkOf(ws))!!.id.takeIf { it != "log" })
    }
}
