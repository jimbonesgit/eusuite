package com.eumeter.keys.desktop

import com.eumeter.desk.DbusMenu
import com.eumeter.desk.FamilySocket
import com.eumeter.desk.FamilyTray
import com.eumeter.desk.StayTray
import com.eumeter.desk.TrayMark
import com.eumeter.desk.Watcher
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.DeviceUse
import com.eumeter.keys.ui.asking
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * EUSAFE IN THE TRAY, LOCKED OR UNLOCKED (docs/EUSAFE.md §14.35): the state is the model's own (is the key in
 * memory), the picture, the words and the menu come from that one state, the tray and the key's command can lock
 * and can make eusafe ask but can never unlock, and the icon follows every lock there is: the menu's, a wrong
 * passphrase's nothing, a lock in the middle of an unlock, and the two ways of locking by itself with no window.
 * A real vault of made-up data in temporary folders; a bus and a tray of the test's own, never the session's.
 */
class SafeTrayTest {
    @get:Rule val tmp = TemporaryFolder()
    private var daemon: Process? = null
    private val opened = ArrayList<AutoCloseable>()
    private val scopes = ArrayList<CoroutineScope>()
    @Volatile private var applying = true

    @After fun end() {
        applying = false
        scopes.forEach { runCatching { it.cancel() } }
        opened.reversed().forEach { runCatching { it.close() } }
        daemon?.destroy(); daemon?.waitFor(5, TimeUnit.SECONDS); daemon?.destroyForcibly()
    }

    private fun waitFor(what: String, ms: Long = 30_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(10) }
    }

    private val quiet = CoroutineExceptionHandler { _, _ -> }
    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.Default + quiet).also { scopes += it }

    /** A vault of made-up data, open, with [PASS] as this computer's passphrase and one entry in it. */
    private fun opened(platform: DesktopPlatform, clock: () -> Long = System::currentTimeMillis): LockModel {
        val m = LockModel(platform, scope(), clock).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val p = (m.screen as LockModel.Screen.Start).phrase
        m.establish(p, "", "")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(p, PASS.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
        waitFor("saved") { runBlocking { m.saveNow(null, EntryDraft(title = "Made-up Bank", user = "made.up@example.org", password = "made-up-s3cret")) } != null && m.vault.live.size == 1 }
        return m
    }

    private fun platform(name: String = "a") = DesktopPlatform(tmp.newFolder("$name-config"), tmp.newFolder("$name-data"))
    private fun locked(m: LockModel) { m.lock(); waitFor("locked") { m.screen == LockModel.Screen.Locked && !m.keyHeld && !m.busy } }
    private fun state(m: LockModel) = SafeTray.state(m.screen, m.keyHeld)

    // ── the state and what is made of it ─────────────────────────────────────

    @Test fun theStateIsWhetherTheKeyIsInMemoryAndNeverThePageAlone() {
        // the key in memory is "unlocked" whatever the page says: a lock's page comes before its wipe
        for (sc in listOf<LockModel.Screen>(LockModel.Screen.Locked, LockModel.Screen.Open, LockModel.Screen.Loading, LockModel.Screen.Welcome, LockModel.Screen.Damaged, LockModel.Screen.Recover)) assertEquals("$sc with the key held", SafeState.UNLOCKED, SafeTray.state(sc, true))
        // no key: never "unlocked", whatever the page says
        assertEquals(SafeState.LOCKED, SafeTray.state(LockModel.Screen.Locked, false))
        assertEquals("an open page whose key is already wiped (eusafe is closing)", SafeState.LOCKED, SafeTray.state(LockModel.Screen.Open, false))
        assertEquals(SafeState.STARTING, SafeTray.state(LockModel.Screen.Loading, false))
        for (sc in listOf<LockModel.Screen>(LockModel.Screen.Welcome, LockModel.Screen.Recover)) assertEquals(SafeState.NO_VAULT, SafeTray.state(sc, false))
        // a record that cannot be read is not "no vault yet": a state and words of its own
        assertEquals(SafeState.DAMAGED, SafeTray.state(LockModel.Screen.Damaged, false))
        assertEquals("eusafe cannot read its record on this computer", SafeTray.words(SafeState.DAMAGED))
        assertEquals(SafeTray.Toggle.OPEN, SafeTray.toggle(SafeState.DAMAGED)); assertFalse(SafeTray.asksInBox(SafeState.DAMAGED, hasPassphrase = true))
        assertEquals(1, SafeTray.lines(SafeState.DAMAGED, {}, {}).size)
    }

    @Test fun theMenuSaysTheStateFirstAndOffersOnlyThatStatesAct() {
        var unlocks = 0; var locks = 0
        fun texts(s: SafeState) = SafeTray.lines(s, { unlocks++ }, { locks++ })
        texts(SafeState.LOCKED).let {
            assertEquals("eusafe is locked", (it[0] as FamilyTray.Item.Line).text)
            assertEquals(listOf("Unlock…"), it.filterIsInstance<FamilyTray.Item.Action>().filter { a -> a.enabled }.map { a -> a.text })
            (it[2] as FamilyTray.Item.Action).run()
        }
        texts(SafeState.UNLOCKED).let {
            assertEquals("eusafe is unlocked", (it[0] as FamilyTray.Item.Line).text)
            assertEquals(listOf("Find a login…", "Lock now"), it.filterIsInstance<FamilyTray.Item.Action>().map { a -> a.text })
            (it[2] as FamilyTray.Item.Action).run()
        }
        assertEquals(1 to 1, unlocks to locks)
        // nothing to lock or unlock: said, and no act; while starting, nothing at all
        assertEquals(listOf("eusafe has no vault on this computer yet"), texts(SafeState.NO_VAULT).map { (it as FamilyTray.Item.Line).text })
        assertTrue(texts(SafeState.STARTING).isEmpty())
        // the words are one state's: the tooltip never says another than the menu
        assertEquals("eusafe: locked", SafeTray.tooltip(SafeState.LOCKED)); assertEquals("eusafe: unlocked", SafeTray.tooltip(SafeState.UNLOCKED))
        for (s in SafeState.values()) for (w in listOfNotNull(SafeTray.words(s), SafeTray.tooltip(s))) { assertFalse('—' in w); assertFalse("nothing of what is kept: no figure in \"$w\"", w.any(Char::isDigit)) }
    }

    /** A menu left open while eusafe locks or unlocks: a line pressed by its number is still that line, or the other half of the same act. */
    @Test fun lockedAndUnlockedHaveTheSameLineNumbers() {
        for (rest in listOf(null, "eubrowser may ask again at 12:00")) {
            fun lines(s: SafeState) = SafeTray.lines(s, {}, {}, rest).map { (it as? FamilyTray.Item.Action)?.text ?: "" }
            assertEquals("Open and Quit stand under as many lines", lines(SafeState.LOCKED).size, lines(SafeState.UNLOCKED).size)
            assertEquals(lines(SafeState.LOCKED).indexOf("Find a login…"), lines(SafeState.UNLOCKED).indexOf("Find a login…"))
        }
    }

    /** Pressed by a program that is not the desktop's tray, no line that brings something up does what the person's press does. */
    @Test fun everyLineThatBringsThePanelIsAnotherThingFromOutside() {
        for (s in listOf(SafeState.LOCKED, SafeState.UNLOCKED)) {
            var person = 0; var outside = 0
            for (a in SafeTray.lines(s, { person++ }, {}, null, { person++ }, { outside++ }).filterIsInstance<FamilyTray.Item.Action>().filter { it.text != "Lock now" }) {
                assertTrue("${a.text}, $s", a.outside != null); a.outside!!()
            }
            assertEquals("$s", 0, person); assertEquals("$s", if (s == SafeState.LOCKED) 2 else 1, outside)
        }
        // what it does is an ask like any program's, never the person's own click, which alone leaves the finding open
        val main = java.io.File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        val outside = main.substringAfter("val panelOutside = ").substringBefore("\n")
        assertTrue(outside, "unlockUp()" in outside && "askedFor(" in outside); assertFalse(outside, "trayPanel" in outside || Regex("\\bown\\b") in outside)
        assertEquals("one place says that the person opened it", 1, Regex("\\bown = true").findAll(main).count())
    }

    /** With the 24 words just typed and a new passphrase being chosen there is nothing to unlock: the icon brings eusafe's window. */
    @Test fun theIconBringsTheWindowWhileANewPassphraseIsChosen() {
        val m = LockModel(platform("quick"), scope()).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        fun click() = SafeTray.click(m.screen, m.keyHeld, asking = false, canType = m.hasTyped)
        assertEquals("no vault", SafeTray.Click.WINDOW, click())
        m.begin(null); val p = (m.screen as LockModel.Screen.Start).phrase; m.establish(p, "", "")
        waitFor("quick") { m.screen is LockModel.Screen.Quick && !m.busy }
        for (had in listOf(true, false)) assertEquals("a passphrase kept from before: $had", SafeTray.Click.WINDOW, SafeTray.click(m.screen, m.keyHeld, asking = false, canType = had))
        assertEquals("a question is a question", SafeTray.Click.QUESTION, SafeTray.click(m.screen, m.keyHeld, asking = true, canType = true))
        m.enrolQuick(p, PASS.toCharArray()); waitFor("open") { m.screen == LockModel.Screen.Open && !m.busy }
        assertEquals("open", SafeTray.Click.PANEL, click()); locked(m); assertEquals("locked", SafeTray.Click.PANEL, click())
        assertEquals("locked with no passphrase here", SafeTray.Click.WINDOW, SafeTray.click(m.screen, m.keyHeld, asking = false, canType = false))
    }

    @Test fun theKeyDoesOneThingInEachState() {
        assertEquals(SafeTray.Toggle.LOCK, SafeTray.toggle(SafeState.UNLOCKED))
        assertEquals(SafeTray.Toggle.ASK, SafeTray.toggle(SafeState.LOCKED))
        assertEquals(SafeTray.Toggle.OPEN, SafeTray.toggle(SafeState.NO_VAULT))
        // the panel for a locked vault with a passphrase, whether or not the window is up; else the window's own page asks
        assertTrue(SafeTray.asksInBox(SafeState.LOCKED, hasPassphrase = true))
        assertFalse(SafeTray.asksInBox(SafeState.LOCKED, hasPassphrase = false))
        assertFalse(SafeTray.asksInBox(SafeState.UNLOCKED, hasPassphrase = true))
        assertFalse(SafeTray.asksInBox(SafeState.NO_VAULT, hasPassphrase = true))
    }

    // ── the picture ──────────────────────────────────────────────────────────

    private fun mark(): BufferedImage = TrayMark.resource("/eusafe-icon.png", SafeStay::class.java)!!
    private fun pixels(i: BufferedImage) = IntArray(i.width * i.height) { i.getRGB(it % i.width, it / i.width) }

    /**
     * Locked is the mark as it is; unlocked is the same mark with its arc of dots swung open about its right foot
     * (Jim, 2026-12-23). Nothing added, nothing but the tone.
     */
    @Test fun lockedIsTheMarkAndUnlockedIsTheMarkWithItsArcSwungOpen() {
        val m = mark()
        // THE SWING, on the mark's own pixels: the body is where it was, pixel for pixel; the arc is its own mirror image
        // about the right foot's centre, so it has the same number of pixels, the same height, and its right foot's dot is where it was
        val a = SafeTray.arc(m)!!
        val open = SafeTray.swung(m)
        fun ink(i: BufferedImage, x: Int, y: Int) = x in 0 until i.width && y in 0 until i.height && TrayMark.inMark(i.getRGB(x, y))
        for (y in a.split until m.height) for (x in 0 until open.width) assertEquals("the body at $x,$y", ink(m, x, y), ink(open, x, y))
        val span = a.right + 1 - a.left
        var was = 0; var now = 0
        for (y in 0 until a.split) { for (x in 0 until m.width) if (ink(m, x, y)) was++; for (x in 0 until open.width) if (ink(open, x, y)) now++ }
        assertEquals("the arc keeps every pixel", was, now)
        val foot = a.right + 1 - span / 12      // (about the middle of the right foot's dot)
        assertTrue("the right foot stays over the body", (0 until a.split).any { ink(open, foot, it) } && (0 until a.split).any { ink(m, foot, it) })
        assertTrue("nothing of the arc is left of that foot", (0 until a.split).none { y -> (0 until a.right + 1 - span / 5).any { x -> ink(open, x, y) } })
        assertTrue("and it stands out past the body's edge by nearly its whole width", (0 until a.split).any { y -> ink(open, a.right + span * 4 / 5, y) })
        for (white in listOf(true, false)) for (size in TrayMark.SIZES) {
            val plain = pixels(TrayMark.bitone(m, size, white))
            val tone = if (white) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
            val locked = pixels(SafeTray.picture(m, SafeState.LOCKED, size, white))
            val unlocked = pixels(SafeTray.picture(m, SafeState.UNLOCKED, size, white))
            // bitone, like every family tray icon: the tone or nothing
            for (p in locked + unlocked) assertTrue("$size: only the tone or nothing", p == tone || p == 0)
            // locked is the tray icon eusafe had before there were states; no vault and starting look no different
            assertTrue(plain.contentEquals(locked))
            assertTrue(plain.contentEquals(pixels(SafeTray.picture(m, SafeState.NO_VAULT, size, white))))
            assertTrue(plain.contentEquals(pixels(SafeTray.picture(m, SafeState.STARTING, size, white))))
            // unlocked: told apart at a glance; the whole open padlock is inside the square (ink at its left and its right edge);
            // the arc is in the upper right, with nothing above the body's left half
            assertTrue("$size: seen at a glance", locked.indices.count { locked[it] != unlocked[it] } >= size * size / 8)
            fun at(x: Int, y: Int) = unlocked[y * size + x] != 0
            assertTrue("$size: the body reaches the left edge", (0 until size).any { at(0, it) } || (0 until size).any { at(1, it) })
            assertTrue("$size: the arc reaches the right edge", (0 until size).any { at(size - 1, it) } || (0 until size).any { at(size - 2, it) })
            assertTrue("$size: the arc is up on the right", (0 until size / 2).any { y -> (size * 6 / 10 until size).any { x -> at(x, y) } })
            assertTrue("$size: and gone from over the body's left", (0 until size * 4 / 10).none { y -> (0 until size * 4 / 10).any { x -> at(x, y) } })
        }
        // the dots are thickened only where they would be less than a good pixel: most at a bar's 16 points, a little at 22, not from 32 up
        assertTrue(SafeTray.growFor(m, 16) > SafeTray.growFor(m, 22)); assertTrue(SafeTray.growFor(m, 22) > 0)
        for (size in listOf(32, 48, 64)) assertEquals("$size", 0, SafeTray.growFor(m, size))
        assertEquals(TrayMark.SIZES.size, SafeTray.pixmaps(m, SafeState.UNLOCKED, white = true).size)
    }

    /**
     * The sheet for Jim, drawn by the code that draws the icon (so what he sees is what ships): locked and unlocked
     * at a bar's sizes on a dark and a light panel, enlarged, and in a bar beside the family's other tray icons.
     * Written into the build folder; docs/marks/eusafe-tray-states.png is a copy.
     */
    /**
     * EUBROWSER'S BUTTON SHOWS THE TRAY'S OWN TWO PICTURES (Jim, 2026-12-30): each file of its layer is [SafeTray.picture] at that
     * size, pixel for pixel, as shapes the toolbar gives its own tone. EUSAFE_BUTTON_WRITE=1 writes them anew.
     */
    @Test fun eubrowsersButtonHasTheTraysPictures() {
        val m = mark(); val dir = File("../eubrowser/desktop/layer/eulock")
        for (s in listOf(SafeState.LOCKED, SafeState.UNLOCKED)) for (size in listOf(16, 32)) {
            val p = SafeTray.picture(m, s, size, true); val d = StringBuilder()
            for (y in 0 until size) { var x = 0; while (x < size) { if (p.getRGB(x, y) ushr 24 == 0) { x++; continue }; val x0 = x; while (x < size && p.getRGB(x, y) ushr 24 != 0) x++; d.append("M$x0 ${y}h${x - x0}v1h-${x - x0}z") } }
            val svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"16\" height=\"16\" viewBox=\"0 0 $size $size\"><path shape-rendering=\"crispEdges\" fill=\"context-fill\" fill-opacity=\"context-fill-opacity\" d=\"$d\"/></svg>\n"
            val f = File(dir, "eusafe-${s.name.lowercase()}-$size.svg")
            if (System.getenv("EUSAFE_BUTTON_WRITE") != null) f.writeText(svg)
            assertEquals(f.name, svg, f.readText())
        }
    }

    @Test fun theStatesSheet() {
        val m = mark()
        val out = File("build/eu-play").apply { mkdirs() }
        val sheet = BufferedImage(1180, 640, BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = java.awt.Color(0x0D0A08); g.fillRect(0, 0, sheet.width, sheet.height)
        val ink = java.awt.Color(0xEDE6DF); val soft = java.awt.Color(0xA89F96)
        val dark = java.awt.Color(0x131313); val light = java.awt.Color(0xECECEC)
        g.color = ink; g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 22)
        g.drawString("eusafe in the tray: locked, and unlocked with the arc of dots swung open (2026-12-23)", 30, 44)
        g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 14); g.color = soft
        g.drawString("Locked is the tray icon as it was. Unlocked is the same mark with its arc of dots mirrored about its right foot, as a padlock's shackle swings round on its long leg.", 30, 72)
        g.drawString("Nothing is added. The open padlock is wider, so it is drawn a little smaller to fit the same square. Drawn by the code that draws the icon (SafeTrayTest.theStatesSheet).", 30, 92)
        fun paste(img: BufferedImage, x: Int, y: Int, k: Int = 1) { for (yy in 0 until img.height) for (xx in 0 until img.width) { val p = img.getRGB(xx, yy); if (p ushr 24 != 0) { g.color = java.awt.Color(p, true); g.fillRect(x + xx * k, y + yy * k, k, k) } } }
        for ((col, st) in listOf(SafeState.LOCKED, SafeState.UNLOCKED).withIndex()) {
            val x = 30 + col * 575; val y = 120
            g.color = ink; g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 17); g.drawString(if (st == SafeState.LOCKED) "locked" else "unlocked", x, y + 16)
            g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 13); g.color = soft
            g.drawString("16, 22, 24 and 32 points, as a bar shows them", x, y + 40)
            for ((p, white) in listOf(true, false).withIndex()) {
                val by = y + 50 + p * 46
                g.color = if (white) dark else light; g.fillRect(x, by, 190, 40)
                var bx = x + 12
                for (size in listOf(16, 22, 24, 32)) { paste(SafeTray.picture(m, st, size, white), bx, by + (40 - size) / 2); bx += size + 16 }
            }
            g.color = soft; g.drawString("16 points, enlarged 8 times", x, y + 166); g.drawString("22 points, enlarged 6 times", x + 290, y + 166)
            g.color = dark; g.fillRect(x, y + 176, 144, 144); paste(SafeTray.picture(m, st, 16, true), x + 8, y + 184, 8)
            g.color = light; g.fillRect(x + 152, y + 176, 144, 144); paste(SafeTray.picture(m, st, 16, false), x + 160, y + 184, 8)
            g.color = dark; g.fillRect(x + 304, y + 176, 144, 144); paste(SafeTray.picture(m, st, 22, true), x + 310, y + 182, 6)
            g.color = soft; g.drawString("64 points", x + 460, y + 166)
            g.color = dark; g.fillRect(x + 456, y + 176, 80, 80); paste(SafeTray.picture(m, st, 64, true), x + 464, y + 184)
        }
        // beside the family's other tray icons, as a bar shows them (22 points, then 16): eusafe unlocked, locked, then the others
        for ((row, size) in listOf(22, 16).withIndex()) {
            val y = 480 + row * 76
            g.color = soft; g.font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 14)
            g.drawString("In a bar at $size points, dark and light: eusafe unlocked, eusafe locked, eumessages, euweather, eusync at rest.", 30, y + 14)
            for ((p, white) in listOf(true, false).withIndex()) {
                val x0 = 30 + p * 300
                g.color = if (white) dark else light; g.fillRect(x0, y + 24, 280, 38)
                var bx = x0 + 16; val top = y + 24 + (38 - size) / 2
                paste(SafeTray.picture(m, SafeState.UNLOCKED, size, white), bx, top); bx += 40
                paste(SafeTray.picture(m, SafeState.LOCKED, size, white), bx, top); bx += 40
                for (other in listOf("../eumessages-desktop/src/main/resources/eumessages-icon.png", "../euweather-desktop/src/main/resources/euweather-icon.png")) {
                    runCatching { javax.imageio.ImageIO.read(File(other)) }.getOrNull()?.let { paste(TrayMark.bitone(it, size, white), bx, top); bx += 40 }
                }
                runCatching { javax.imageio.ImageIO.read(File("../eusync-desktop/src/main/resources/tray-idle.png")) }.getOrNull()?.let { paste(TrayMark.bitone(it, size, white, trim = false), bx, top) }
            }
        }
        g.dispose()
        javax.imageio.ImageIO.write(sheet, "png", File(out, "eusafe-tray-states.png"))
        assertTrue(File(out, "eusafe-tray-states.png").length() > 5_000)
    }

    // ── the icon and its menu against a real vault ───────────────────────────

    private fun bus(): String {
        val p = runCatching { ProcessBuilder("dbus-daemon", "--session", "--print-address", "--nofork").redirectError(ProcessBuilder.Redirect.DISCARD).start() }.getOrNull()
        assumeTrue("no dbus-daemon here", p != null)
        daemon = p
        return p!!.inputStream.bufferedReader().readLine().trim()
    }

    private fun connect(addr: String): DBusConnection = DBusConnectionBuilder.forAddress(addr).withShared(false).build().also { opened += it }

    private class FakeWatcher : Watcher, Properties {
        val got = CopyOnWriteArrayList<String>()
        override fun getObjectPath() = FamilyTray.WATCHER_PATH
        override fun RegisterStatusNotifierItem(service: String) { got += service }
        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, name: String): A = Variant(got.toList(), "as") as A
        override fun <A : Any?> Set(iface: String, name: String, value: A) = Unit
        override fun GetAll(iface: String): Map<String, Variant<*>> = mapOf("RegisteredStatusNotifierItems" to Variant(got.toList(), "as"))
    }

    /** eusafe's tray as the program wires it (SafeTray.follow), on a bus and under a watcher of the test's own. */
    private inner class Tray(val model: LockModel) {
        val unlockAsked = AtomicInteger(); val outsideAsked = AtomicInteger()
        val said = CopyOnWriteArrayList<SafeState>()
        private val addr = bus()
        private val watcher = FakeWatcher().also { w -> connect(addr).let { it.exportObject(FamilyTray.WATCHER_PATH, w); it.requestBusName(FamilyTray.WATCHER) } }
        val stay = StayTray("eusafe", mark = ::mark, onOpen = {}, onQuit = {}, hidden = { false }, locked = { false }, address = addr).also { opened += it }
        private val c = connect(addr)
        init {
            // (the window's own runtime tells what changed as it goes; a test has to)
            Thread({ while (applying) { androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications(); Thread.sleep(15) } }, "test-snapshots").apply { isDaemon = true }.start()
            scope().launch { SafeTray.follow(model, stay, mark(), onUnlock = { unlockAsked.incrementAndGet() }, onLock = { model.lock() }, said = { said += it }, onOutside = { outsideAsked.incrementAndGet() }) }
            waitFor("in the tray") { stay.up && watcher.got.size == 1 }
        }
        private val menu get() = c.getRemoteObject(watcher.got[0], FamilyTray.MENU_PATH, DbusMenu::class.java)
        /** The menu as the desktop is told it: every line's words, top to bottom ("-" a separator). */
        fun words(): List<String> = (1..menu.GetLayout(0, -1, emptyList()).b.children.size).map { i ->
            if (menu.GetProperty(i, "type").value == "separator") "-" else menu.GetProperty(i, "label").value.toString() }
        fun enabled(i: Int): Boolean = menu.GetProperty(i, "enabled").value == true
        fun click(line: String) { menu.Event(words().indexOf(line) + 1, "clicked", Variant(0), UInt32(0)) }
        /** The picture the desktop holds for the icon, at its first size. */
        fun icon(): ByteArray {
            val p = c.getRemoteObject(watcher.got[0], FamilyTray.ITEM_PATH, Properties::class.java).GetAll(FamilyTray.SNI)["IconPixmap"]!!.value as List<*>
            return bytes(p[0].let { if (it is Array<*>) it[2] else (it as com.eumeter.desk.Pixmap).argb })
        }
        fun tooltip(): String = c.getRemoteObject(watcher.got[0], FamilyTray.ITEM_PATH, Properties::class.java).GetAll(FamilyTray.SNI)["ToolTip"]!!.value.let { t ->
            if (t is Array<*>) t[3].toString() else (t as com.eumeter.desk.ToolTip).text }
        fun shows(s: SafeState, why: String) {
            val want = when (s) { SafeState.LOCKED -> listOf("eusafe is locked", "Find a login…", "Unlock…"); SafeState.UNLOCKED -> listOf("eusafe is unlocked", "Find a login…", "Lock now"); else -> error("") } + listOf("-", "Open eusafe", "Quit eusafe")
            waitFor("$why: the menu says $s") { words() == want }
            assertFalse("$why: the state's line cannot be pressed", enabled(1))
            // one state, one source: the icon and the tooltip are that same state's
            waitFor("$why: the icon is $s's") { icon().contentEquals(SafeTray.pixmaps(mark(), s)[0].argb) }
            assertEquals(SafeTray.tooltip(s), tooltip())
            assertEquals("$why: and it is the vault's own state", s, state(model))
        }
    }

    /** A picture's bytes, however the bus's library hands them back. */
    private fun bytes(v: Any?): ByteArray = when (v) {
        is ByteArray -> v
        is List<*> -> ByteArray(v.size) { (v[it] as Number).toByte() }
        is Array<*> -> ByteArray(v.size) { (v[it] as Number).toByte() }
        else -> error("not bytes: ${v?.javaClass}")
    }

    @Test fun theIconFollowsTheVaultAndTheTrayCanLockButNeverUnlock() {
        val p = platform(); val m = opened(p); val t = Tray(m)
        t.shows(SafeState.UNLOCKED, "open")
        val agent = SshAgent(m)
        // LOCK NOW: the model's own lock, at once
        val locksBefore = m.locks
        t.click("Lock now")
        waitFor("locked from the tray") { m.screen == LockModel.Screen.Locked && !m.keyHeld }
        t.shows(SafeState.LOCKED, "after Lock now")
        assertNull("nothing of the vault is open", m.openState()); assertTrue(m.vault.live.isEmpty())
        assertTrue("what was allowed until eusafe locks is void", m.locks > locksBefore)
        assertTrue("the agent has no keys to offer", agent.keys().isEmpty())
        assertNull("nothing is written after it", runBlocking { m.saveNow(null, EntryDraft(title = "after the lock")) })
        // UNLOCK…: it asks, and that is all it can do. No passphrase was given, so nothing opened.
        t.click("Unlock…")
        waitFor("the box was asked for") { t.outsideAsked.get() == 1 }
        assertEquals("pressed by this test and not by the desktop's tray: not the person's own press", 0, t.unlockAsked.get())
        Thread.sleep(400)
        assertEquals("the tray's Unlock opens nothing by itself", LockModel.Screen.Locked, m.screen); assertFalse(m.keyHeld)
        t.shows(SafeState.LOCKED, "after Unlock… with nothing typed")
        // A WRONG PASSPHRASE in the box: the model's own check, counted as every wrong try is; still locked
        m.unlockTyped("not the passphrase".toCharArray())
        waitFor("the wrong try to be said") { m.notice != null && !m.busy }
        assertTrue(m.notice!!.contains("didn't open it")); assertEquals(1, m.record!!.fails)
        assertFalse(m.keyHeld); t.shows(SafeState.LOCKED, "after a wrong passphrase")
        // THE RIGHT ONE, typed into the box: open, with no window anywhere, for whatever is switched on
        m.notice = null; m.unlockTyped(PASS.toCharArray())
        waitFor("open again") { m.screen == LockModel.Screen.Open && m.keyHeld && !m.busy }
        t.shows(SafeState.UNLOCKED, "after the passphrase")
        assertNotNull(m.openState()); assertEquals(0, m.record!!.fails)
        assertFalse("the icon was never said unlocked between the lock and the right passphrase",
            t.said.dropWhile { it != SafeState.LOCKED }.dropLast(1).contains(SafeState.UNLOCKED))
    }

    @Test fun aLockInTheMiddleOfAnUnlockEndsLockedAndTheIconSaysSo() {
        val m = opened(platform()); val t = Tray(m)
        locked(m); t.shows(SafeState.LOCKED, "locked")
        repeat(4) { round ->
            // the unlock is deriving the key (about a second) when the lock is asked: tray, key or window, it is the same lock
            m.unlockTyped(PASS.toCharArray())
            Thread.sleep(40L * round)
            m.lock()
            waitFor("round $round: settled") { !m.busy && !m.keyHeld && m.screen == LockModel.Screen.Locked }
            Thread.sleep(300)
            assertFalse("round $round: no key is left behind", m.keyHeld); assertNull(m.openState())
            t.shows(SafeState.LOCKED, "round $round, a lock during the unlock")
        }
        // and it still opens afterwards
        m.notice = null; m.unlockTyped(PASS.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open && m.keyHeld }
        t.shows(SafeState.UNLOCKED, "opened after all that")
    }

    @Test fun itLocksByItselfWithNoWindowAndTheIconFollows() {
        val now = AtomicLong(1_000_000)
        val p = platform(); var use: DeviceUse? = DeviceUse(0); p.use = { use }
        val m = opened(p, now::get); val t = Tray(m)
        t.shows(SafeState.UNLOCKED, "open, no window")
        // THE IDLE TIME, counted by the program's own tick (Main.kt runs it every five seconds, window or none)
        m.tick(); assertTrue(m.keyHeld)
        now.addAndGet((m.record!!.lockMinutes + 1) * 60_000L); use = DeviceUse((m.record!!.lockMinutes + 1) * 60_000L)
        m.tick()
        waitFor("locked by the idle time") { m.screen == LockModel.Screen.Locked && !m.keyHeld }
        t.shows(SafeState.LOCKED, "after the idle time")
        assertTrue(m.lockedWhy!!.contains("not used"))
        // THE COMPUTER'S SCREEN LOCKS
        use = DeviceUse(0); m.notice = null; m.unlockTyped(PASS.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open && m.keyHeld }; t.shows(SafeState.UNLOCKED, "open again")
        m.tick(); use = DeviceUse(0, screenLocked = true); m.tick()
        waitFor("locked with the screen") { m.screen == LockModel.Screen.Locked && !m.keyHeld }
        t.shows(SafeState.LOCKED, "with the computer's screen")
        // THE COMPUTER SLEEPS
        use = DeviceUse(0); m.notice = null; m.unlockTyped(PASS.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open && m.keyHeld }
        m.tick(); now.addAndGet(5_000); use = DeviceUse(0, sleptAt = now.get()); m.tick()
        waitFor("locked by the sleep") { m.screen == LockModel.Screen.Locked && !m.keyHeld }
        t.shows(SafeState.LOCKED, "after the computer slept")
    }

    // ── the key's command, over a socket of the test's own ───────────────────

    /** A vault just made, on the page that offers an easier way in: the 24 words in the page, the vault unlocked behind it. */
    private fun atTheOffer(platform: DesktopPlatform, clock: () -> Long): Pair<LockModel, com.eumeter.keys.core.Phrase> {
        val m = LockModel(platform, scope(), clock).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val p = (m.screen as LockModel.Screen.Start).phrase
        m.establish(p, "", "")
        waitFor("the offer") { m.screen is LockModel.Screen.Quick && m.keyHeld && !m.busy }
        return m to p
    }

    /**
     * The hostile read of 2026-12-24: on the page that offers an easier way in the key is in memory, and with the
     * window closed nothing ever locked it (the idle time, the screen lock and sleep were counted for the open page
     * only); whoever opened the window again could set a passphrase of their own. And a lock there left the words.
     */
    @Test fun thePageThatOffersAnEasierWayInLocksByItselfAndItsWordsAreWiped() {
        fun gone(m: LockModel, p: com.eumeter.keys.core.Phrase, how: String) {
            waitFor("locked $how") { m.screen == LockModel.Screen.Locked && !m.keyHeld }
            assertTrue("the words wiped $how", p.entropy().all { it == 0.toByte() })
            assertEquals(SafeState.LOCKED, state(m))
        }
        // the idle time
        run {
            val now = AtomicLong(1_000_000); val pl = platform("idle"); var use: DeviceUse? = DeviceUse(0); pl.use = { use }
            val (m, p) = atTheOffer(pl, now::get)
            assertEquals("the icon says the key is here", SafeState.UNLOCKED, state(m))
            m.tick(); assertTrue(m.keyHeld)
            now.addAndGet(8 * 3_600_000L); use = DeviceUse(8 * 3_600_000L); m.tick()
            gone(m, p, "by the idle time")
        }
        // the computer's screen locks
        run {
            val now = AtomicLong(1_000_000); val pl = platform("screen"); var use: DeviceUse? = DeviceUse(0); pl.use = { use }
            val (m, p) = atTheOffer(pl, now::get)
            m.tick(); use = DeviceUse(0, screenLocked = true); m.tick()
            gone(m, p, "with the screen")
        }
        // the computer sleeps
        run {
            val now = AtomicLong(1_000_000); val pl = platform("sleep"); var use: DeviceUse? = DeviceUse(0); pl.use = { use }
            val (m, p) = atTheOffer(pl, now::get)
            m.tick(); now.addAndGet(5_000); use = DeviceUse(0, sleptAt = now.get()); m.tick()
            gone(m, p, "by the sleep")
        }
        // Lock now, from the tray
        run {
            val (m, p) = atTheOffer(platform("lock"), System::currentTimeMillis)
            m.lock(); gone(m, p, "by Lock now")
        }
        // a passphrase pressed just as the lock came: the wiped words are not made into a way in
        run {
            val (m, p) = atTheOffer(platform("late"), System::currentTimeMillis)
            m.lock(); m.enrolQuick(p, "a made-up late one".toCharArray()); gone(m, p, "by Lock now")
            waitFor("the work") { !m.busy }
            assertFalse("no passphrase was set from wiped words", m.hasTyped)
        }
        // the window closed: the page does not wait in the tray
        run {
            val (m, p) = atTheOffer(platform("close"), System::currentTimeMillis)
            assertTrue(SafeStay.leavesWords(m.screen)); m.windowGone(); gone(m, p, "with its window")
            assertFalse(SafeStay.leavesWords(LockModel.Screen.Open)); assertFalse(SafeStay.leavesWords(LockModel.Screen.Locked))
            val w = LockModel(platform("start"), scope()).also { it.start() }
            waitFor("welcome") { w.screen == LockModel.Screen.Welcome }
            w.begin(null); val first = (w.screen as LockModel.Screen.Start).phrase
            assertTrue(SafeStay.leavesWords(w.screen)); w.windowGone()
            assertEquals(LockModel.Screen.Welcome, w.screen); assertTrue(first.entropy().all { it == 0.toByte() })
        }
    }

    @Test fun theKeysCommandLocksOrAsksAndCarriesNothing() {
        val m = opened(platform())
        val asks = AtomicInteger()
        val file = File(tmp.newFolder("run"), "eusafe.sock")
        // (as Main.kt answers it: whatever else is in the request is not even handed to what answers)
        val socket = FamilySocket("eusafe", offers = listOf(SafeTray.OP), file = file) { op, _ ->
            if (op == SafeTray.OP) SafeTray.asked(m, lock = { m.lock() }, ask = { asks.incrementAndGet() }) else null }
        assertTrue(socket.start())
        try {
            assertTrue(SafeTray.OP in FamilySocket.ask(file, JSONObject().put("op", "hello"))!!.getJSONArray("offers").map { it.toString() })
            // unlocked: it locks
            var a = FamilySocket.ask(file, JSONObject().put("op", SafeTray.OP))!!
            assertEquals("locked", a.getString("did")); assertEquals(setOf("ok", "did"), a.keySet())
            assertFalse("the answer \"locked\" is given once the key is out of memory, not before", m.keyHeld)
            waitFor("locked by the command") { m.screen == LockModel.Screen.Locked && !m.keyHeld && !m.busy }
            // locked: it asks, and whatever a caller sends with it (a passphrase, the right one) opens nothing
            for (extra in listOf(JSONObject(), JSONObject().put("passphrase", PASS).put("secret", PASS).put("unlock", true).put("act", "unlock"))) {
                a = FamilySocket.ask(file, extra.put("op", SafeTray.OP))!!
                assertEquals("asks for the passphrase", a.getString("did")); assertEquals(setOf("ok", "did"), a.keySet())
                Thread.sleep(300)
                assertEquals(LockModel.Screen.Locked, m.screen); assertFalse("no word on the socket unlocks", m.keyHeld)
            }
            assertEquals(2, asks.get())
            // there is no word on it that unlocks
            for (op in listOf("unlock", "open-vault", "toggle-unlock")) assertNull(FamilySocket.ask(file, JSONObject().put("op", op).put("passphrase", PASS)))
            assertFalse(m.keyHeld)
            // nothing of the vault in any answer
            assertFalse(a.toString().contains("Made-up")); assertFalse(a.toString().any(Char::isDigit))
        } finally { socket.stop() }
        assertEquals("--toggle-lock", SafeTray.ARG); assertTrue(LockShortcut.command().endsWith(" --toggle-lock"))
    }

    /** The hostile read of 2026-12-24, the smaller points that are plain rules. */
    @Test fun theBoxKeepsWhatIsTypedAndAQuestionsYesWaitsAMoment() {
        // asked for again while it is up: brought forward, not shown again (shown again it starts empty)
        assertEquals(1 to 0, SafeTray.boxAsked(up = false, shown = 0, raised = 0))
        assertEquals(1 to 1, SafeTray.boxAsked(up = true, shown = 1, raised = 0))
        assertEquals(1 to 2, SafeTray.boxAsked(up = true, shown = 1, raised = 1))
        assertEquals(2 to 2, SafeTray.boxAsked(up = false, shown = 1, raised = 2))
        // an Enter that arrives as the box takes the keyboard is not a try
        assertFalse(SafeTray.enterCounts(0)); assertFalse(SafeTray.enterCounts(SafeTray.ENTER_MS - 1)); assertTrue(SafeTray.enterCounts(SafeTray.ENTER_MS))
        // a question's giving answers are dead for a moment after it came in front, and again each time it is brought forward
        val m = LockModel(platform("arm"), scope())
        m.askFront(10_000)
        assertFalse(m.askArmed(10_000)); assertFalse(m.askArmed(10_000 + LockModel.ASK_ARM_MS - 1)); assertTrue(m.askArmed(10_000 + LockModel.ASK_ARM_MS))
        m.askFront(20_000); assertFalse("brought forward again", m.askArmed(20_100)); assertTrue(m.askArmed(20_000 + LockModel.ASK_ARM_MS))
        assertTrue(LockModel.ASK_ARM_MS in 500..700)
        // the "eusafe is waiting for you" notice: for a question, or a program waiting for the unlock; never for a plain Open eusafe
        assertTrue(Waiting.waits(asking = true, attention = null, screen = LockModel.Screen.Open))
        assertTrue(Waiting.waits(asking = false, attention = "eubrowser asks", screen = LockModel.Screen.Locked))
        for (sc in listOf<LockModel.Screen>(LockModel.Screen.Locked, LockModel.Screen.Welcome, LockModel.Screen.Recover, LockModel.Screen.Damaged, LockModel.Screen.Open))
            assertFalse("Open eusafe on $sc", Waiting.waits(asking = false, attention = null, screen = sc))
        // the question to make a passkey says the whole of it with a proof asked as without
        for (prove in listOf(false, true)) {
            val words = com.eumeter.keys.ui.passkeyMakeWords(LockModel.PasskeyAsk("a made-up browser", "shop.example.com", "The Shop Ltd", "anna@example.com", "The Shop", prove, sign = false,
                answer = kotlinx.coroutines.CompletableDeferred())).joinToString(" ")
            for (w in listOf("a made-up browser", "anna@example.com", "shop.example.com", "\"The Shop\"", "\"The Shop Ltd\"", "works only at shop.example.com")) assertTrue("$w, prove=$prove", w in words)
        }
        // the shortcut's command is one word however the program's file is named; the desktop's other words for Super are read
        assertEquals("/opt/eusafe/bin/eusafe", FindShortcut.quoted("/opt/eusafe/bin/eusafe"))
        assertEquals("'/home/a b/eusafe'", FindShortcut.quoted("/home/a b/eusafe"))
        assertEquals("'/tmp/it'\\''s; rm -rf x/eusafe'", FindShortcut.quoted("/tmp/it's; rm -rf x/eusafe"))
        assertEquals(GnomeKey.keys("<Super><Shift>l"), GnomeKey.keys("<Mod4><Shift>L")); assertEquals(GnomeKey.keys("<Super>l"), GnomeKey.keys("<Meta>l"))
        assertEquals(GnomeKey.keys("<Alt>x"), GnomeKey.keys("<Mod1>x"))
        assertTrue("stays there until you remove it here" in GnomeKey.STAYS)
    }

    // ── closing, and what someone from before is told ────────────────────────

    @Test fun closingGoesToTheTrayOnlyWhileTheIconIsThere() {
        assertTrue(SafeStay.closeHides(FamilyTray.State.UP))
        for (st in listOf(null, FamilyTray.State.STARTING, FamilyTray.State.NO_TRAY)) assertFalse("$st: closing quits", SafeStay.closeHides(st))
        assertTrue("stays in the tray" in SafeStay.words(FamilyTray.State.UP)!!)
        SafeStay.words(FamilyTray.State.NO_TRAY)!!.let { assertTrue("No tray on this desktop" in it && "closing the window quits eusafe" in it) }
        assertNull(SafeStay.words(FamilyTray.State.STARTING)); assertNull(SafeStay.words(null))
        // what used to keep it going unseen (what someone from before is told depends on it)
        assertFalse(BridgeSettings().staysOn)
        assertTrue(BridgeSettings(enabled = true).staysOn); assertTrue(BridgeSettings(sshAgent = true).staysOn); assertTrue(BridgeSettings(terminal = true).staysOn)
    }

    /** Jim, 2026-12-24: with nothing reaching eusafe from outside, closing the window locks it, unless the person chose. */
    @Test fun closingLocksWhereNothingReachesEusafeUnlessThePersonChose() {
        assertTrue(BridgeSettings().lockOnClose)
        for (on in listOf(BridgeSettings(enabled = true), BridgeSettings(sshAgent = true), BridgeSettings(terminal = true))) assertFalse(on.lockOnClose)
        // their own choice stands either way, whatever is switched on or off afterwards
        assertFalse(BridgeSettings(closeLocks = false).lockOnClose); assertTrue(BridgeSettings(enabled = true, closeLocks = true).lockOnClose)
        assertFalse(BridgeSettings(closeLocks = false).copy(enabled = true).copy(enabled = false).lockOnClose)
        // nothing is written until they choose, and a choice comes back as it was written
        assertFalse("lockOnClose" in BridgeSettings().toJson()); assertNull(BridgeSettings.parse(BridgeSettings(terminal = true).toJson()).closeLocks)
        assertEquals(false, BridgeSettings.parse(BridgeSettings(closeLocks = false).toJson()).closeLocks)
        assertEquals(true, BridgeSettings.parse(BridgeSettings(closeLocks = true).toJson()).closeLocks)
        // a file from before today always held the value: it counts as their choice, on or off
        assertFalse(BridgeSettings.parse("""{"enabled": false, "lockOnClose": false}""").lockOnClose)
        assertTrue(BridgeSettings.parse("""{"enabled": true, "lockOnClose": true}""").lockOnClose)
        assertTrue(BridgeSettings.parse("{}").lockOnClose); assertTrue(BridgeSettings.parse(null).lockOnClose)
        // the switch in Settings writes the choice
        val dir = tmp.newFolder("close-config"); val p = DesktopPlatform(dir, tmp.newFolder("close-data"))
        p.bridge = Bridge(opened(p), dir, dir.toPath().resolve("no.sock"), raise = {})
        assertTrue(p.lockOnClose); p.lockOnClose = false; assertFalse(p.lockOnClose)
        assertEquals(false, BridgeSettings.kept(dir).closeLocks)
    }

    @Test fun someoneFromBeforeIsToldOnceAndSomeoneNewNever() {
        // someone new: nothing here yet
        val fresh = tmp.newFolder("new")
        TrayTold(fresh).let { it.atStart(); assertFalse(it.due) }
        File(fresh, "device.json").writeText("{}")   // (their vault comes later: still nobody to tell)
        TrayTold(fresh).let { it.atStart(); assertFalse(it.due) }
        // someone who had eusafe: due, through restarts, until put away, and never again
        for (had in listOf("device.json", "bridge.json")) {
            val old = tmp.newFolder("old-$had").also { File(it, had).writeText("{}") }
            TrayTold(old).let { it.atStart(); assertTrue(it.due) }
            TrayTold(old).let { it.atStart(); assertTrue("still due after a restart", it.due); it.said(); assertFalse(it.due) }
            TrayTold(old).let { it.atStart(); assertFalse(it.due) }
        }
        // what is said fits the tray as it is, and waits until the tray has answered
        assertTrue("stays in the tray" in TrayTold.words(FamilyTray.State.UP, stayed = false)!!)
        assertTrue("Quit eusafe" in TrayTold.words(FamilyTray.State.UP, stayed = true)!!)
        assertTrue("closing the window now quits" in TrayTold.words(FamilyTray.State.NO_TRAY, stayed = true)!!)
        assertNull("no tray and nothing was on: closing quits as it always did", TrayTold.words(FamilyTray.State.NO_TRAY, stayed = false))
        assertNull(TrayTold.words(FamilyTray.State.STARTING, stayed = true)); assertNull(TrayTold.words(null, stayed = true))
        for (w in listOfNotNull(TrayTold.words(FamilyTray.State.UP, false), TrayTold.words(FamilyTray.State.NO_TRAY, true))) assertFalse('—' in w)
    }

    // ── the shortcut ─────────────────────────────────────────────────────────

    /** A stand-in for the desktop's settings: what `gsettings` would hold. */
    private class Desk(var list: String = "@as []", val taken: Map<String, String> = emptyMap()) {
        val item = HashMap<String, String>(); val ran = ArrayList<List<String>>()
        fun run(cmd: List<String>): String? {
            ran += cmd
            return when {
                cmd == listOf("gsettings", "--version") -> "2.80"
                cmd.take(2) == listOf("gsettings", "list-recursively") -> taken[cmd[2]].orEmpty()
                cmd.take(2) == listOf("gsettings", "get") && cmd[3] == "custom-keybindings" -> list
                cmd.take(2) == listOf("gsettings", "get") -> "'" + item[cmd[2] + " " + cmd[3]].orEmpty() + "'"
                cmd.take(2) == listOf("gsettings", "set") && cmd[3] == "custom-keybindings" -> { list = cmd[4]; "" }
                cmd.take(2) == listOf("gsettings", "set") -> { item[cmd[2] + " " + cmd[3]] = cmd[4]; "" }
                cmd.take(2) == listOf("gsettings", "reset") -> { item.remove(cmd[2] + " " + cmd[3]); "" }
                else -> null
            }
        }
    }

    @Test fun theKeyIsOffUntilChosenRefusesKeysThatAreTakenAndGoesWhole() {
        val find = FindShortcut.PATH
        val d = Desk("['$find']", taken = mapOf("org.gnome.settings-daemon.plugins.media-keys" to
            "org.gnome.settings-daemon.plugins.media-keys screensaver ['<Super>l']\norg.gnome.settings-daemon.plugins.media-keys custom-keybindings ['$find']\n",
            "org.gnome.desktop.wm.keybindings" to "org.gnome.desktop.wm.keybindings move-to-monitor-left ['<Shift><Super>Left']\n"))
        d.item["${GnomeKey.ITEM}:$find binding"] = FindShortcut.BINDING; d.item["${GnomeKey.ITEM}:$find name"] = "eusafe quick find"
        val s = LockShortcut(d::run, "ubuntu:GNOME")
        assertTrue(s.gnome); assertNull("off until the person chooses a key", s.bound())
        assertTrue("looking wrote nothing", d.ran.none { it.getOrNull(1) in setOf("set", "reset") })
        // the desktop's own lock-screen key is not taken, however it is written
        for (b in listOf("<Super>l", "<Super>L", "<Shift><Super>Left")) {
            val why = s.set(b); assertNotNull(why); assertTrue(why!!.contains("Nothing was changed"))
        }
        assertTrue(s.set("<Super>l")!!.contains("screensaver"))
        // nor another custom shortcut's keys (quick find's), named as the desktop lists it
        assertTrue(s.set("<Shift><Control>space")!!.contains("eusafe quick find"))
        assertNull(s.bound()); assertEquals("['$find']", d.list)
        // the default: free, set beside the person's other shortcuts
        assertNull(s.set(command = "/opt/eusafe/bin/eusafe --toggle-lock"))
        assertEquals("['$find', '${LockShortcut.PATH}']", d.list)
        assertEquals("/opt/eusafe/bin/eusafe --toggle-lock", d.item["${GnomeKey.ITEM}:${LockShortcut.PATH} command"])
        assertEquals("eusafe lock or unlock", d.item["${GnomeKey.ITEM}:${LockShortcut.PATH} name"])
        assertEquals("<Super><Shift>l", s.bound()); assertEquals("Super+Shift+L", GnomeKey.words(s.bound()!!))
        // and it is noted for euinstaller, which takes it out once eusafe is off this computer (eu-desk Leaves)
        val noted = com.eumeter.desk.Leaves.GNOME_KEY + " " + LockShortcut.PATH
        assertTrue(noted in com.eumeter.desk.Leaves.read("eusafe"))
        // changed to the other choice: its own keys are not "taken" by itself; not listed twice
        assertNull(s.set("<Control><Alt><Shift>l", "/opt/eusafe/bin/eusafe --toggle-lock")); assertEquals("['$find', '${LockShortcut.PATH}']", d.list)
        assertEquals("Ctrl+Alt+Shift+L", GnomeKey.words(s.bound()!!))
        // removed: whole, and quick find's stays as it was
        assertTrue(s.remove()); assertEquals("['$find']", d.list); assertNull(s.bound())
        assertFalse("removed by the person: nothing left to undo", noted in com.eumeter.desk.Leaves.read("eusafe"))
        assertTrue(GnomeKey.STAYS, "Taking eusafe off with euinstaller removes it too" in GnomeKey.STAYS)
        assertTrue(d.item.keys.none { LockShortcut.PATH in it }); assertEquals(FindShortcut.BINDING, d.item["${GnomeKey.ITEM}:$find binding"])
        // no secret and nothing of the vault in anything that was run
        assertTrue(d.ran.flatten().none { PASS in it })
        // another desktop: no way to set one, and nothing is tried
        assertFalse(LockShortcut(d::run, "KDE").gnome)
        assertNotNull("a desktop that refuses changes nothing", LockShortcut({ null }, "GNOME").set())
        assertEquals(setOf("control", "shift") to "space", GnomeKey.keys("<Primary><Shift>space"))
    }

    /**
     * The real `gsettings`, writing into a settings file under the test's own home (the keyfile backend), never the
     * session's: the three calls and the list are what the desktop's tool takes, and taking the key away leaves the
     * person's other shortcut as it was. Skipped where gsettings or the schema is not installed.
     */
    @Test fun theRealSettingsToolTakesItInAHomeOfTheTestsOwn() {
        val home = System.getProperty("eu.test.home")
        val config = System.getenv("XDG_CONFIG_HOME")
        assumeTrue("a test home", home != null && config != null && File(config).canonicalPath.startsWith(File(home).canonicalPath))
        fun run(cmd: List<String>): String? = runCatching {
            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            pb.environment().let { it["GSETTINGS_BACKEND"] = "keyfile"; it.remove("DBUS_SESSION_BUS_ADDRESS") }
            val p = pb.start(); val out = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(5, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            out.takeIf { p.exitValue() == 0 }
        }.getOrNull()
        assumeTrue("gsettings and GNOME's shortcut schema are here", run(listOf("gsettings", "get", GnomeKey.SCHEMA, "custom-keybindings")) != null)
        val kept = File(config, "glib-2.0/settings/keyfile")
        val mine = "/org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/made-up/"
        assertNotNull(run(listOf("gsettings", "set", "${GnomeKey.ITEM}:$mine", "binding", "<Super><Shift>m")))
        assertNotNull(run(listOf("gsettings", "set", GnomeKey.SCHEMA, "custom-keybindings", "['$mine']")))
        val s = LockShortcut(::run, "ubuntu:GNOME")
        assertTrue(s.gnome); assertNull(s.bound())
        assertTrue("the desktop's lock-screen key is refused", s.set("<Super>l")!!.contains("screensaver"))
        assertTrue("and the person's own shortcut's keys", s.set("<Shift><Super>M") != null)
        assertNull(s.set(command = "/opt/eusafe/bin/eusafe --toggle-lock"))
        assertEquals(LockShortcut.BINDING, s.bound())
        kept.readText().let { assertTrue(it, "eusafe-lock" in it && "--toggle-lock" in it && "made-up" in it) }
        assertTrue(s.remove()); assertNull(s.bound())
        // (the settings file may keep the emptied group's heading; nothing is under it and the list no longer names it)
        kept.readText().let { assertFalse(it, "--toggle-lock" in it || "eusafe lock or unlock" in it || "eusafe-lock/'" in it); assertTrue("the person's own stays", "made-up/']" in it && "<Super><Shift>m" in it) }
    }

    /**
     * A made-up vault as a home's two folders, for the play that runs the packaged eusafe on an invisible desktop
     * (eushell/tests/closes.py copies it into its empty home): build/eu-play/eusafe-home, passphrase [PLAY_PASS].
     */
    @Test fun aMadeUpVaultForThePlay() {
        val home = File("build/eu-play/eusafe-home").apply { deleteRecursively(); mkdirs() }
        val p = DesktopPlatform(File(home, ".config/eusafe").apply { mkdirs() }, File(home, ".local/share/eusafe").apply { mkdirs() })
        val m = LockModel(p, scope()).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val ph = (m.screen as LockModel.Screen.Start).phrase
        m.establish(ph, "", "")
        waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(ph, PLAY_PASS.toCharArray())
        waitFor("open") { m.screen == LockModel.Screen.Open }
        waitFor("saved") { runBlocking { m.saveNow(null, EntryDraft(title = "Made-up Bank", user = "made.up@example.org", password = "made-up-s3cret")) } != null }
        // (and three more, for the panel at the tray: one with a one-time code)
        for (d in listOf(EntryDraft(title = "Made-up Mail", user = "made.up", password = "mail-s3cret", totp = "JBSWY3DPEHPK3PXP"), EntryDraft(title = "Made-up Library", user = "reader 12", password = "library-s3cret"), EntryDraft(title = "Made-up Train", user = "made.up@example.org", password = "train-s3cret")))
            waitFor("saved too") { runBlocking { m.saveNow(null, d) } != null }
        // The terminal command switched on, AS EUSAFE ITSELF WRITES IT, under this vault's seal (2026-12-24): the play
        // used to write the switch into bridge.json by hand, which eusafe no longer believes (Bridge.trusted). Kept
        // beside it under another name; the play puts it in place when it comes to the terminal command.
        val kept = File(home, ".config/eusafe/bridge.json")
        // (as the running program does it: what is kept is looked at when the vault opens, Main.kt, and the switch is
        // the person's after that. A switch turned on settings not yet seen to be eusafe's own is put back, and until
        // 2026-12-25 that is what this wrote: a sealed file with the command OFF, which the play then found)
        val b = Bridge(m, File(home, ".config/eusafe"), File(home, "run/agent.sock").toPath(), raise = {})
        assertTrue(b.trusted())
        b.update { it.copy(terminal = true) }
        waitFor("sealed, the command on") { runCatching { org.json.JSONObject(kept.readText()).let { it.optString("seal").isNotEmpty() && it.optBoolean("terminal") } }.getOrDefault(false) }
        assertTrue("the switch stands under the seal", b.settings.terminal)
        assertTrue(kept.renameTo(File(home, ".config/eusafe/bridge-terminal.json")))
        locked(m); m.closeNow()
        assertTrue(File(home, ".config/eusafe/device.json").isFile)
        // and it opens with that passphrase, started again
        val again = LockModel(DesktopPlatform(File(home, ".config/eusafe"), File(home, ".local/share/eusafe")), scope()).also { it.start() }
        waitFor("locked page") { again.screen == LockModel.Screen.Locked }
        again.unlockTyped(PLAY_PASS.toCharArray())
        waitFor("opens") { again.screen == LockModel.Screen.Open }
        again.lock(); waitFor("locked") { !again.keyHeld && !again.busy }; again.closeNow()
        File(home, ".local/share/eusafe/opened").deleteRecursively()
    }

    /**
     * A made-up vault of 300 logins, for the measure of a real start on an invisible desktop
     * (scripts/desktop-runtime/start-time.sh, EU_VAULT): build/eu-play/big-home, [PLAY_PASS]. Only when asked for (EU_PLAY_BIG=1).
     */
    @Test fun aMadeUpVaultOfThreeHundred() {
        org.junit.Assume.assumeTrue(System.getenv("EU_PLAY_BIG") == "1")
        val home = File("build/eu-play/big-home").apply { deleteRecursively(); mkdirs() }
        val m = LockModel(DesktopPlatform(File(home, ".config/eusafe").apply { mkdirs() }, File(home, ".local/share/eusafe").apply { mkdirs() }), scope()).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null); val ph = (m.screen as LockModel.Screen.Start).phrase
        m.establish(ph, "", ""); waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(ph, PLAY_PASS.toCharArray()); waitFor("open") { m.screen == LockModel.Screen.Open }
        repeat(300) { i ->
            waitFor("saved $i") { runBlocking { m.saveNow(null, EntryDraft(title = "Made-up place %03d".format(i), user = "made.up$i@example.org", password = "made-up-s3cret-$i", urls = listOf("https://place$i.example.org"))) } != null }
        }
        locked(m); m.closeNow(); File(home, ".local/share/eusafe/opened").deleteRecursively()
        assertTrue(File(home, ".config/eusafe/device.json").isFile)
    }

    /**
     * The made-up home for the walk with the real browser (eushell/tests/fillwalk.py): one login for a page on this
     * computer, the filling on and eubrowser allowed, sealed by eusafe itself. build/eu-play/fill-home, [PLAY_PASS].
     */
    @Test fun aMadeUpVaultForTheFillWalk() {
        val home = File("build/eu-play/fill-home").apply { deleteRecursively(); mkdirs() }; val config = File(home, ".config/eusafe").apply { mkdirs() }
        val m = LockModel(DesktopPlatform(config, File(home, ".local/share/eusafe").apply { mkdirs() }).also { it.seal = DeviceSeal(config) }, scope()).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null); val ph = (m.screen as LockModel.Screen.Start).phrase
        m.establish(ph, "", ""); waitFor("quick") { m.screen is LockModel.Screen.Quick }
        m.enrolQuick(ph, PLAY_PASS.toCharArray()); waitFor("open") { m.screen == LockModel.Screen.Open }
        waitFor("saved") { runBlocking { m.saveNow(null, EntryDraft(title = "Made-up Shop", user = "me", password = "pw-123", urls = listOf("http://127.0.0.1"))) } != null }
        val b = Bridge(m, config, File(home, "run/agent.sock").toPath(), raise = {})
        assertTrue(b.trusted())
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest("made-up-token".toByteArray()).joinToString("") { "%02x".format(it) }
        b.update { it.switchedOn().copy(clients = listOf(BridgeSettings.Client("eubrowser", hash, 1, "/tmp/out/eb/firefox/firefox-bin"))) }
        waitFor("sealed, the filling on") { runCatching { org.json.JSONObject(File(config, "bridge.json").readText()).let { it.optString("seal").isNotEmpty() && it.optBoolean("enabled") } }.getOrDefault(false) }
        DeviceSeal(config).look(m) { it() }; locked(m); m.closeNow(); File(home, ".local/share/eusafe/opened").deleteRecursively()
    }

    /** A question waiting on the person is one fact, whichever question it is; and the notice of last resort says nothing of what is asked. */
    @Test fun aQuestionWaitingIsOneFactAndItsNoticeSaysNothingOfIt() {
        val home = java.nio.file.Files.createTempDirectory("eusafe-asking").toFile()
        val m = LockModel(DesktopPlatform(File(home, "c").apply { mkdirs() }, File(home, "d").apply { mkdirs() }), scope())
        try {
            assertFalse(m.asking)
            val a = kotlinx.coroutines.CompletableDeferred<Boolean>()
            m.secretAsk = LockModel.SecretAsk("Made-up Bank", "Made-up Bank", "its password", "/usr/bin/made-up", a)
            assertTrue(m.asking)
            m.lock()   // a lock answers every question no and leaves none waiting
            assertFalse(m.asking); assertEquals(false, runBlocking { a.await() })
            for (w in listOf(Waiting.TITLE, Waiting.BODY)) { assertFalse(w, w.contains('\u2014')); assertFalse(w, w.contains("Made-up")) }
        } finally { m.closeNow(); home.deleteRecursively() }
    }

    private companion object {
        const val PASS = "made-up tray passphrase"
        /** Lowercase letters and figures only: the play types it key by key. */
        const val PLAY_PASS = "madeup4821play"
    }
}
