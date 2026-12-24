package com.eumeter.keys.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.ui.ArrivalGuard
import com.eumeter.keys.ui.ListMemories
import com.eumeter.keys.ui.LocalKeys
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import com.eumeter.keys.ui.OpenVault
import com.eumeter.keys.ui.handleKey
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE LIST, ITS SEARCH AND THE WAY BETWEEN PAGES, AS A PERSON USES THEM (2026-12-23, Jim, the first day of real use:
 * "search doesnt really work i found, first letter starts searching and rest get discarded. the navigation is not
 * smooth in clicks either"). The real screens over a made-up vault of three hundred logins, with real key and mouse
 * events: a whole word typed into home's search stays whole and finds the entry, at a person's speed and all at once,
 * on the computer (the caret is in the field from the start) and on the phone (the field is tapped first); Enter opens
 * the first result; back from an entry the search and the place in the list are as they were, and typing goes on.
 */
class ListSearchFlowTest {
    @get:Rule val tmp = TemporaryFolder()
    private val quiet = CoroutineExceptionHandler { _, _ -> }
    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.Default + quiet)
    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 60_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out waiting for $what") }; Thread.sleep(10) }
    }

    /** Three hundred made-up logins in one go, as a CSV of made-up rows brought in, then the few the tests look for. */
    private fun fill(m: LockModel): Map<String, String> {
        val csv = buildString {
            append("title,url,username,password,notes\n")
            for (i in 1..MANY) append("Made-up ${WORDS[i % WORDS.size]} $i,https://${WORDS[i % WORDS.size]}$i.example.org,ana$i@example.org,made-up-pass-$i,${if (i % 9 == 0) "garden gate" else ""}\n")
        }
        m.readImport("made-up.csv") { csv.byteInputStream() }
        waitFor("read") { !m.busy && m.importPreview != null }
        m.runImport()
        waitFor("in") { !m.busy && m.vault.kept.size >= MANY }
        m.cancelImport()
        fun add(d: EntryDraft) = runBlocking { m.saveNow(null, d) }!!
        val uids = mapOf(
            "github" to add(EntryDraft(title = "GitHub", user = "jim-made-up", password = "made-up-Gh-1", urls = listOf("https://github.com/login"), totp = "JBSWY3DPEHPK3PXP")),
            "gitea" to add(EntryDraft(title = "Home Gitea", user = "jim", password = "made-up-Gt-1", urls = listOf("https://git.example.org"))),
            "cafe" to add(EntryDraft(title = "Café Lumière", user = "ana@example.org", password = "made-up-Cf-1", urls = listOf("https://cafe.example.org"))),
            "hub" to add(EntryDraft(title = "Parcel desk", user = "github-relay@example.org", password = "made-up-Pd-1", urls = listOf("https://parcels.example.org"))),
        )
        waitFor("all in") { m.vault.kept.size >= MANY + uids.size }
        return uids
    }

    /** A vault on the computer (a real keyboard: the caret starts in the search), or on the stand-in phone. */
    private fun opened(name: String, phone: Boolean = false, config: File = tmp.newFolder("$name-config"), data: File = tmp.newFolder("$name-data")): LockModel {
        val platform: LockPlatform = if (phone) PhoneFlowTest.FakePhone(config, data).also { it.hasFinger = false } else DesktopPlatform(config, data)
        val m = LockModel(platform, scope()).also { it.start() }
        waitFor("welcome") { m.screen == LockModel.Screen.Welcome }
        m.begin(null)
        val ph = (m.screen as LockModel.Screen.Start).phrase
        if (phone) m.startVault(ph, PASS.toCharArray(), finger = false)
        else { m.establish(ph, "", ""); waitFor("quick") { m.screen is LockModel.Screen.Quick }; m.enrolQuick(ph, PASS.toCharArray()) }
        waitFor("open") { m.screen == LockModel.Screen.Open }
        m.wordsWritten(m.wordsOf(runBlocking { m.fresh(PASS.toCharArray()) }!!))
        waitFor("words") { m.record!!.wordsKept }
        m.takeStartDoor()
        return m
    }

    private val shots = System.getProperty("eusafe.shots")?.let(::File)?.also { it.mkdirs() }

    /** The open vault as the window shows it (keys go through the window's own door first), driven by real events. */
    private inner class Stage(val m: LockModel, val lists: ListMemories, w: Int = 900, h: Int = 700, val d: Float = 1f, content: (@Composable () -> Unit)? = null) {
        // The page's own work (the caret going to the search a moment after the page arrives) runs on this thread, between
        // two frames, as it runs on the window's own thread in the app: never from a timer's thread.
        private val turns = java.util.concurrent.ConcurrentLinkedQueue<Runnable>()
        private val own = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { turns += block }
        }
        private fun turn() { while (true) (turns.poll() ?: break).run() }
        val scene = ImageComposeScene((w * d).toInt(), (h * d).toInt(), Density(d), own) {
            com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                CompositionLocalProvider(LocalKeys provides m.keys) {
                    Box(Modifier.fillMaxSize()) { if (content != null) content() else OpenVault(m, lists) }
                }
            } }
        }
        private var t = 0L
        var clock = 1_000L
        /** Frames for [ms] of real time: effects, the arriving page, the caret going to the field. */
        fun settle(ms: Long = 400) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { frame(); Thread.sleep(8) } }
        fun frame(): Long { val a = System.nanoTime(); turn(); t += 16_000_000; scene.render(t); turn(); return (System.nanoTime() - a) / 1_000_000 }
        fun shot(name: String) { shots?.let { File(it, "list-$name.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes) } }
        fun press(x: Float, y: Float) { clock += 20; scene.sendPointerEvent(PointerEventType.Move, Offset(x * d, y * d), timeMillis = clock); scene.sendPointerEvent(PointerEventType.Press, Offset(x * d, y * d), timeMillis = clock) }
        fun release(x: Float, y: Float) { clock += 30; scene.sendPointerEvent(PointerEventType.Release, Offset(x * d, y * d), timeMillis = clock) }
        fun click(x: Float, y: Float) { press(x, y); frame(); release(x, y); frame() }
        private val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
        private val comp = java.awt.Canvas()
        private fun awt(id: Int, code: Int, ch: Char) = androidx.compose.ui.input.key.KeyEvent(toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, clock, 0, code, ch))!!)
        /** A key as the window gets it: the page's doors first (the window's onPreviewKeyEvent, Main.kt), then whatever has the keyboard. */
        private fun send(e: androidx.compose.ui.input.key.KeyEvent) { if (!handleKey(m.keys, e)) scene.sendKeyEvent(e) }
        /** Real keys, one by one; [between]: frames drawn between two letters (0: all at once, faster than any hand). */
        fun type(text: String, between: Int = 2) {
            for (ch in text) {
                val code = java.awt.event.KeyEvent.getExtendedKeyCodeForChar(ch.code)
                send(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, ch))
                send(awt(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch))
                send(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, ch))
                repeat(between) { frame() }
            }
            frame()
        }
        fun key(code: Int) {
            send(awt(java.awt.event.KeyEvent.KEY_PRESSED, code, java.awt.event.KeyEvent.CHAR_UNDEFINED))
            send(awt(java.awt.event.KeyEvent.KEY_RELEASED, code, java.awt.event.KeyEvent.CHAR_UNDEFINED)); frame()
        }
        fun close() = scene.close()
    }

    @Test fun aWholeWordTypedIntoHomesSearchStaysWholeAndFindsTheEntry() {
        val m = opened("typed"); val uids = fill(m)
        val lists = ListMemories()
        val s = Stage(m, lists)
        try {
            s.settle()                                   // (the caret goes to the search by itself where there is a keyboard)
            s.shot("1-home")
            s.type("github")                             // at a person's speed: a frame or two between letters
            assertEquals("every letter typed is in the field, not only the first", "github", lists.home.query.text)
            s.shot("2-github")
            // Enter opens the first result, and the first is the one whose NAME starts with what was typed (not the
            // one whose username merely holds it)
            s.key(java.awt.event.KeyEvent.VK_ENTER); s.settle()
            waitFor("GitHub was opened") { m.record!!.recent.firstOrNull() == uids["github"] }
            s.shot("3-entry")
            // back (Esc, the page's own way back): the search is as it was, the keyboard is in it again, and typing goes on at its end
            s.key(java.awt.event.KeyEvent.VK_ESCAPE); s.settle()
            assertEquals("back from the entry the search is still there", "github", lists.home.query.text)
            s.shot("3b-back")
            s.type("x")
            assertEquals("and typing goes on where it stopped", "githubx", lists.home.query.text)
            // Esc empties the search; the page is still home
            s.key(java.awt.event.KeyEvent.VK_ESCAPE); s.settle(100)
            assertEquals("", lists.home.query.text)
            // typed all at once, faster than any hand: nothing is lost either
            s.type("made-up 17", between = 0)
            assertEquals("made-up 17", lists.home.query.text)
            s.shot("4-fast")
        } finally { s.close(); m.closeNow() }
    }

    @Test fun onThePhoneTheFieldIsTappedAndEveryLetterArrives() {
        val m = opened("phone", phone = true); fill(m)
        val lists = ListMemories()
        val s = Stage(m, lists, w = 360, h = 780, d = 2f)
        try {
            s.settle()
            s.type("git")
            assertEquals("no keyboard is up before the field is tapped (the phone's caret does not start there)", "", lists.home.query.text)
            s.click(FIELD_X, FIELD_Y); s.settle(200)    // home's search field, under the bar
            s.type("git hub")
            assertEquals("git hub", lists.home.query.text)
            s.shot("5-phone")
        } finally { s.close(); m.closeNow() }
    }

    /** Jim, 2026-12-24: the lists stay last used first, but a row never moves while he is in the list or back from an entry. */
    @Test fun anEntryOpenedDoesNotMoveInItsListUntilTheListIsOpenedAfresh() {
        val m = opened("order"); val uids = fill(m)
        val list = com.eumeter.keys.ui.ListMemory()
        val before = list.settled(m.byUse(m.vault.kept)).map { it.uid }
        val tenth = before[9]
        m.used(tenth); waitFor("used") { m.record?.recent?.firstOrNull() == tenth }
        assertEquals("by use it is first now", tenth, m.byUse(m.vault.kept).first().uid)
        assertEquals("back from the entry, every row is where it was", before, list.settled(m.byUse(m.vault.kept)).map { it.uid })
        // one made meanwhile stands first, and nothing else moves
        val made = runBlocking { m.saveNow(null, EntryDraft(title = "Made just now", user = "jim", password = "made-up-Mj-1")) }!!
        waitFor("made") { m.vault.kept.any { it.uid == made } }
        assertEquals(listOf(made) + before, list.settled(m.byUse(m.vault.kept)).map { it.uid })
        // the list's own Back, and the next opening has the new order
        list.forget()
        val after = list.settled(m.byUse(m.vault.kept)).map { it.uid }
        assertTrue("opened afresh, the last used lead: $tenth, $made", after.take(2).toSet() == setOf(tenth, made))
        // home takes its order again when come to from a list, not from an entry
        val home = com.eumeter.keys.ui.ListMemory(); val h = home.settled(m.byUse(m.vault.kept)).map { it.uid }
        m.used(uids.getValue("cafe")); waitFor("used") { m.record?.recent?.firstOrNull() == uids.getValue("cafe") }
        assertEquals(h, home.settled(m.byUse(m.vault.kept)).map { it.uid })
        home.afresh()
        assertEquals(uids.getValue("cafe"), home.settled(m.byUse(m.vault.kept)).first().uid)
    }

    @Test fun aLetterTypedOverThreeHundredLoginsIsDrawnAtOnce() {
        val m = opened("speed"); fill(m)
        val lists = ListMemories()
        val s = Stage(m, lists)
        try {
            s.settle()
            // "a" is in nearly every one of them: the worst case for the page under the field
            val times = "an".map { ch -> s.type(ch.toString(), between = 0); s.frame() }
            println("ListSearchFlowTest: frames after a letter over ${m.vault.kept.size} logins: $times ms")
            assertEquals("an", lists.home.query.text)
            assertTrue("a letter typed is drawn in well under a blink: $times ms", times.all { it < 400 })
        } finally { s.close(); m.closeNow() }
    }

    /** Home's "Recovery words" row opens a settings group; Back from it went to the settings' first page, never opened. */
    @Test fun aSettingsGroupOpenedFromHomeGoesBackHomeAndOneOpenedInTheSettingsGoesBackToThem() {
        val pages = com.eumeter.look.EuSettingsState()
        pages.go("recovery", direct = true)
        assertFalse("Back from a group opened from outside leaves the settings", pages.back()); assertNull(pages.open)
        pages.go("recovery")
        assertTrue("Back from a group opened in the settings is a step inside them", pages.back()); assertNull(pages.open)
        assertFalse(pages.back())
    }

    @Test fun theSecondClickOfADoubleClickDoesNotLandOnThePageTheFirstOpened() {
        val m = opened("double")
        var page by mutableStateOf(Any()); var taps = 0
        val guard = ArrivalGuard()
        val s = Stage(m, ListMemories()) {
            guard.changedTo(page)
            // every page is one big button that opens the next: what a row is to an entry's page, and a Copy button under the same place
            com.eumeter.look.EuPageArrive(page, 1, guard.modifier()) { Box(Modifier.fillMaxSize().clickable { taps++; page = Any() }) }
        }
        try {
            s.settle(100)
            s.click(300f, 300f); s.click(300f, 300f); s.settle(100)      // a double click: the second straight after the first, at its place
            assertEquals("the second click of a double click presses nothing on the new page", 1, taps)
            s.settle(300)
            s.click(500f, 420f); s.settle(300)                            // a click elsewhere: it is a click
            assertEquals(2, taps)
            Thread.sleep(300); s.click(500f, 420f); s.settle(100)         // and the same place again, after a moment, is a click too
            assertEquals(3, taps)
            // in the bar (Back pressed twice, quickly, at one place) both count
            s.settle(400)
            s.click(300f, 20f); s.click(300f, 20f); s.settle(100)
            assertEquals(5, taps)
        } finally { s.close(); m.closeNow() }
    }

    /**
     * A made-up vault of three hundred logins as a home's two folders, for the play that runs the packaged eusafe on
     * an invisible desktop (eushell/tests/safesearch.py copies it into its empty home): build/eu-play/eusafe-list-home,
     * passphrase [PASS]. Its 24 words count as written down, so home is the plain page.
     */
    @Test fun aMadeUpVaultOfThreeHundredForThePlay() {
        val home = File("build/eu-play/eusafe-list-home").apply { deleteRecursively(); mkdirs() }
        val m = opened("play", config = File(home, ".config/eusafe").apply { mkdirs() }, data = File(home, ".local/share/eusafe").apply { mkdirs() })
        fill(m)
        m.lock(); waitFor("locked") { m.screen == LockModel.Screen.Locked && !m.keyHeld && !m.busy }; m.closeNow()
        File(home, ".local/share/eusafe/opened").deleteRecursively()
        assertTrue(File(home, ".config/eusafe/device.json").isFile)
    }

    private companion object {
        /** Lowercase letters and figures only: the play types it key by key. */
        const val PASS = "madeup4821play"
        const val MANY = 300
        /** Home's search field on the stand-in phone (360 wide): under the bar, in the page's middle. */
        const val FIELD_X = 180f
        const val FIELD_Y = 98f
        val WORDS = listOf("shop", "bank", "forum", "library", "garden", "choir", "trains", "post", "school", "clinic", "market", "museum")
    }
}
