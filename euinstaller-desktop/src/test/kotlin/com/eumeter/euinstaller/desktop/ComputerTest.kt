package com.eumeter.euinstaller.desktop

import com.eumeter.desk.FamilyQuit
import com.eumeter.desk.FamilySocket
import com.eumeter.euinstaller.core.Family
import com.eumeter.euinstaller.core.Kind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/** The computer's side on a throwaway folder: a list signed with the test's own key, a stand-in for the helper, no internet, no password. */
class ComputerTest {
    private val t = Files.createTempDirectory("euinstaller").toFile()
    @After fun clear() { FamilyQuit.way = null; FamilyQuit.seen = null; t.deleteRecursively() }
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val pem = "-----BEGIN PUBLIC KEY-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.public.encoded) + "\n-----END PUBLIC KEY-----"
    private val deb = "the list's eufiles".toByteArray()
    private fun entry(p: String, sum: String = "a".repeat(64), size: Int = 10, arch: String = "amd64") =
        """{"app":"$p","package":"$p","file":"${p}_1_$arch.deb","size":$size,"sha256":"$sum","built":"2026-12-19T12:00:00Z","version":"1","arch":"$arch"}"""
    private var list = """{"format":1,"published":"2026-12-20T00:00:00Z","release":"r","base":"https://example.invalid/","commit":"abc1234","phone":[],"computer":[
        ${entry("eufiles", Family.sha256(deb), deb.size)},${entry("euview")},${entry("eustudio")},${entry("eubrowser", arch = "all")},${entry("eusafe")},${entry("euruntimeabc")},${entry("eucalendar", arch = "arm64")}]}""".toByteArray()
    private val built = 1_797_681_600_000   // 2026-12-19 12:00 UTC
    private var packages = "eufiles installed 1\neuview installed 0.9\neusafe installed 1\n"

    /** What euinstaller was asked to undo of an app's own writing into the desktop's settings, and what the stand-in says could not be. */
    private val undone = ArrayList<String>(); private var stays = emptyList<String>()
    /** What euinstaller asked to be cleared; the app of which a frozen copy is left; its own closing. */
    private val cleared = java.util.concurrent.CopyOnWriteArrayList<String>(); private var left = ""; private var reopens = 0; private var quits = 0
    private fun computer(helper: String = "exit 0", sock: File? = null) = run {
        val f = File(t, "helper").apply { writeText("#!/bin/sh\necho \"\$@\" >> '$t/asked'\n$helper\n"); setExecutable(true) }
        Computer(Places(state = File(t, "state"), config = File(t, "config"), cache = File(t, "cache"), key = pem, asRoot = listOf(f.path), home = File(t, "home"),
            packages = { packages }, since = { if (it == "eusafe") built + 1000 else built - 1000 }, arch = "amd64",
            get = { url, _ -> if (url.endsWith(".sig")) Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(list); sign() } else list },
            // a made-up app on a socket of the test's own; with none, nothing is running
            running = { if (sock == null) null else FamilyQuit.running(it, sock) }, quit = { if (sock == null) FamilyQuit.Asked.NOT_RUNNING else FamilyQuit.ask(it, sock, 5_000) },
            clear = { cleared += it; if (it == left) { File(t, "state/pending/$it.deb").delete(); 1 } else 0 }, reopen = { reopens++; true }, quitSelf = { quits++ },
            followMs = 50, leaves = { undone += it; stays }))
    }
    private fun put(path: String, b: ByteArray) = File(t, "state/$path").apply { parentFile.mkdirs(); writeBytes(b) }

    @Test fun whatThisComputerHasIsSaid() {
        put("current/eufiles.deb", deb); put("public/eufiles", "x".toByteArray())
        File(t, "home/.local/bin").mkdirs(); File(t, "home/.local/bin/eubrowser").writeText("")
        val c = computer(); c.check(); val u = c.ui.value
        assertNull(u.trouble)
        assertEquals(Kind.UP_TO_DATE, u.item("eufiles")!!.kind)
        assertEquals("built after it was put on", Kind.UPDATE, u.item("euview")!!.kind)
        assertEquals(Kind.GET, u.item("eustudio")!!.kind)
        assertEquals("a build of its own, newer than the list's", Kind.NEWER_HERE, u.item("eusafe")!!.kind)
        assertTrue("a copy from the source is updated like any other", u.item("eubrowser")!!.run { installed && kind == Kind.UPDATE && !canRemove })
        assertNull("another kind of computer's", u.item("eucalendar")); assertNull("the shared Java is no app", u.item("euruntimeabc"))
        put("pending/euview.deb", deb); c.look(); assertTrue(c.ui.value.item("euview")!!.whenClosed); assertEquals("only the copy from the source is left to press", listOf("eubrowser"), c.ui.value.updates.map { it.app })
    }

    @Test fun aListThatIsNotSignedChangesNothing() {
        val c = computer(); c.check(); val before = c.ui.value.items
        val good = list
        list = String(good).replace("\"r\"", "\"q\"").toByteArray()   // (signed below by another key)
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val c2 = Computer(Places(state = File(t, "state"), config = File(t, "config2"), cache = File(t, "cache2"), key = pem, home = t, packages = { "" }, since = { 0 }, arch = "amd64",
            get = { url, _ -> if (url.endsWith(".sig")) Signature.getInstance("SHA256withECDSA").run { initSign(other.private); update(list); sign() } else list }))
        c2.check(); assertTrue(c2.ui.value.trouble!!.contains("signature")); assertEquals(0, c2.ui.value.items.size); assertTrue(before.isNotEmpty())
    }

    @Test fun itOpensOnWhatItKnewBefore() {
        val first = computer(); first.known(); assertEquals("nothing known yet", 0, first.ui.value.items.size)
        first.check(); val said = first.ui.value.items
        val again = computer(); again.known()
        assertTrue(said.isNotEmpty()); assertEquals(said, again.ui.value.items); assertFalse(again.ui.value.checking)
        File(t, "config/list.json").appendText(" ")   // (not what was signed)
        val spoilt = computer(); spoilt.known(); assertEquals(0, spoilt.ui.value.items.size)
    }

    @Test fun theHelperIsAskedOnceForAllOfThem() {
        val c = computer("echo 'eu-updates: euview: downloading (1 MB)'; echo 'eu-updates: eustudio: downloading (1 MB)'; echo 'eu-updates: installing…'")
        c.check(); c.install(listOf("euview", "eustudio"))
        assertEquals("get euview eustudio", File(t, "asked").readText().trim()); assertNull(c.ui.value.trouble); assertNull(c.ui.value.now)
    }

    @Test fun whatWentWrongIsSaidInItsWords() {
        var c = computer("exit 126"); c.check(); c.install(listOf("euview")); assertTrue(c.ui.value.trouble!!.contains("password was not given")); assertTrue(c.ui.value.quiet)
        c = computer("echo 'eu-updates: hello'; echo '  euview: NOT INSTALLED. Why: /x'; exit 1"); c.check(); c.install(listOf("euview"))
        assertEquals("euview: NOT INSTALLED. Why: /x", c.ui.value.trouble)
    }

    @Test fun aCopyFromTheSourceIsHandedToThePackage() {
        File(t, "home/.local/bin").mkdirs(); File(t, "home/.local/bin/eubrowser").writeText("")
        val c = computer(); c.check(); c.install(listOf("eubrowser"))
        assertEquals("source", File(t, "home/.local/share/eubrowser/.eusuite-package").readText().trim())
    }

    @Test fun onlyAnInstalledPackageIsTakenOff() {
        val c = computer(); c.check(); c.remove("eustudio"); c.remove("eubrowser"); assertFalse(File(t, "asked").exists())
        c.remove("euview"); assertEquals("remove euview", File(t, "asked").readText().trim())
    }

    /**
     * 2026-12-24 (eu-desk Leaves): what an app wrote into the desktop's own settings (a keyboard shortcut, a start at
     * login) is taken out when the app is taken off here, and only once the package IS off: a person who does not
     * give the password keeps the app whole.
     */
    @Test fun whatAnAppWroteIntoTheDesktopsSettingsGoesOnlyOnceThePackageIsOff() {
        var c = computer("exit 126"); c.check(); c.remove("euview")
        assertTrue(c.ui.value.trouble!!.contains("password was not given")); assertEquals("nothing was undone", emptyList<String>(), undone)
        c = computer("exit 1"); c.check(); c.remove("euview"); assertEquals("the helper failed: nothing was undone", emptyList<String>(), undone)
        c = computer(); c.check(); c.remove("euview")
        assertEquals(listOf("euview"), undone); assertNull(c.ui.value.trouble)
        // what could not be taken out is said, with where it is
        stays = listOf("a keyboard shortcut of euview's is still in this computer's Settings, Keyboard, Custom Shortcuts: remove it there")
        c = computer(); c.check(); c.remove("euview")
        c.ui.value.trouble!!.let { assertTrue(it, "is off this computer" in it && "Custom Shortcuts: remove it there" in it) }
    }

    // ---- an update that waits for its app to be closed (Jim, 2026-12-23: nothing on screen to close) ----

    @Test fun anUpdateThatWaitsNamesWhatIsStillRunningAndAsksItToQuit() {
        put("pending/euview.deb", deb)
        val sock = File(t, "euview.sock")
        val app = FamilySocket("euview", file = sock) { _, _ -> null }
        assertTrue(app.start())
        // the made-up app runs with no window and no tray icon, as eumessages did
        FamilyQuit.seen = { FamilyQuit.Seen(window = false, tray = false) }
        var quits = 0
        // its own Quit: it leaves, and (as the helper does two seconds later) its update is on
        FamilyQuit.way = { quits++; app.stop(); File(t, "state/pending/euview.deb").delete() }
        val c = computer(sock = sock); c.check()
        val row = c.ui.value.item("euview")!!
        assertTrue(row.whenClosed); assertTrue(row.canClose)
        assertEquals("euview is still running, with no window", row.running)
        assertEquals("the row says it", row.running, com.eumeter.euinstaller.shared.state(row))
        c.close("euview")
        assertEquals("asked once, by its own Quit", 1, quits)
        assertTrue(c.ui.value.said!!.startsWith("euview has quit, and its update goes on now by itself."))
        assertTrue("nothing is started again: said", "Start it again from the apps menu" in c.ui.value.said!!)
        assertNull(c.ui.value.asking); assertFalse(c.ui.value.item("euview")!!.whenClosed)
        assertFalse("the helper is not asked, and nothing is killed", File(t, "asked").exists())
    }

    @Test fun anAppFromBeforeIsNamedAndThePersonIsToldHowToEndIt() {
        put("pending/euview.deb", deb)
        val sock = File(t, "euview.sock")
        val app = FamilySocket("euview", file = sock) { _, _ -> null }   // knows neither the word nor what shows of it
        assertTrue(app.start())
        try {
            val c = computer(sock = sock); c.check()
            val row = c.ui.value.item("euview")!!
            assertFalse(row.canClose)
            assertEquals("euview is still running. Open it, then quit it from its own menu", row.running)
            c.close("euview")
            assertTrue(c.ui.value.said!!.startsWith("This version of euview cannot be asked to quit from here"))
            assertTrue(c.ui.value.item("euview")!!.whenClosed)
        } finally { app.stop() }
    }

    @Test fun nothingAnsweringKeepsThePlainWords() {
        put("pending/euview.deb", deb)
        val c = computer(); c.check()
        val row = c.ui.value.item("euview")!!
        assertEquals("", row.running); assertFalse(row.canClose)
        assertEquals("Goes on when you close euview", com.eumeter.euinstaller.shared.state(row))
    }

    @Test fun whatAClosedCopyLeftBehindIsClearedAndTheUpdateGoesOn() {
        put("pending/euview.deb", deb); left = "euview"
        val c = computer(); c.check()
        val until = System.currentTimeMillis() + 10_000
        while (c.ui.value.item("euview")!!.whenClosed && System.currentTimeMillis() < until) Thread.sleep(20)
        assertFalse(c.ui.value.item("euview")!!.whenClosed); assertEquals("euview", cleared.first())
    }

    @Test fun itsOwnUpdateIsOnePress() {
        list = String(list).replace("${'"'}computer${'"'}:[", "${'"'}computer${'"'}:[${entry("euinstaller")},").toByteArray()
        packages += "euinstaller installed 0.9\n"; put("pending/euinstaller.deb", deb)
        val c = computer(); c.check()
        val row = c.ui.value.item("euinstaller")!!
        assertTrue(row.whenClosed); assertTrue("without asking its own socket", row.canClose)
        assertEquals("euinstaller's own update is ready. It needs euinstaller closed for a moment", com.eumeter.euinstaller.shared.state(row))
        assertEquals("Update and open again", row.closeWord)
        c.close("euinstaller")
        assertEquals(1, reopens); assertEquals(1, quits); assertFalse("euinstaller" in cleared)
    }

    @Test fun itOpensAgainOnlyOnceTheUpdateIsOn() {
        val opened = File(t, "opened"); val program = File(t, "bin").apply { writeText("#!/bin/sh\necho x >> '$opened'\n"); setExecutable(true) }
        put("pending/euinstaller.deb", deb); put("status/euinstaller", "waiting 1 0 running\n".toByteArray())
        val old = ProcessBuilder("sleep", "60").start()
        assertTrue(Computer.reopenAfter(File(t, "state"), program, old.pid()))
        Thread.sleep(700); assertFalse("the old one is still there", opened.exists())
        old.destroyForcibly().waitFor(); Thread.sleep(700); assertFalse("the update is not on yet", opened.exists())
        File(t, "state/pending/euinstaller.deb").delete(); put("status/euinstaller", "applying 1 0\n".toByteArray()); Thread.sleep(700); assertFalse(opened.exists())
        put("status/euinstaller", "installed 1 0\n".toByteArray())
        val until = System.currentTimeMillis() + 5_000; while (!opened.exists() && System.currentTimeMillis() < until) Thread.sleep(50)
        assertTrue(opened.exists())
        // no update came (the helper is off): opened all the same, in the end
        opened.delete(); put("status/euinstaller", "waiting 1 0\n".toByteArray())
        assertTrue(Computer.reopenAfter(File(t, "state"), program, old.pid(), most = 5)); Thread.sleep(2_500); assertTrue(opened.exists())
    }

    @Test fun theWordsForEachCase() {
        assertEquals("eumessages is still running, in the tray", Computer.runningWords("eumessages", FamilyQuit.Running(window = false, tray = true, canQuit = true)))
        assertEquals("eumessages is open", Computer.runningWords("eumessages", FamilyQuit.Running(window = true, tray = false, canQuit = true)))
        assertTrue("to have it back there" in Computer.closedWords("eumessages", FamilyQuit.Asked.ENDED, wasInTray = true))
        assertTrue("may be asking you something" in Computer.closedWords("euview", FamilyQuit.Asked.STILL_THERE, wasInTray = false))
        for (a in FamilyQuit.Asked.entries) assertFalse('—' in Computer.closedWords("euview", a, false))
    }
}
