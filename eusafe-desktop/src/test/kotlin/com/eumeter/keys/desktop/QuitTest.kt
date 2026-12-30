package com.eumeter.keys.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.ComposeSceneContext
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.eumeter.keys.core.VaultFolder
import com.eumeter.keys.ui.LockModel
import com.eumeter.keys.ui.LockPlatform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * EUSAFE CAN BE ENDED WITHOUT BEING UNLOCKED (Jim, 2026-12-25: "eusafe cant be properly closed without unlocking
 * currently- should be able to close it without unlocking those arent tied togheter"; docs/EUSAFE.md §14.52).
 */
class QuitTest {
    @get:Rule val tmp = TemporaryFolder()
    private val quits = AtomicInteger()
    private lateinit var model: LockModel
    private lateinit var platform: DesktopPlatform

    private fun waitFor(what: String, ms: Long = 20_000, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(10) }
    }
    private fun newModel(config: File = tmp.newFolder(), data: File = tmp.newFolder(), start: Boolean = true, wrap: (DesktopPlatform) -> LockPlatform = { it }) {
        platform = DesktopPlatform(config, data).also { it.quit = { quits.incrementAndGet() } }
        model = LockModel(wrap(platform), CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { if (start) it.start() }
    }
    private fun opened(config: File = tmp.newFolder(), data: File = tmp.newFolder(), wrap: (DesktopPlatform) -> LockPlatform = { it }) {
        newModel(config, data, wrap = wrap); waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null); val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder().path, "Sync"); waitFor("quick") { model.screen is LockModel.Screen.Quick && !model.busy }
        model.enrolQuick(p, "computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy }
    }
    private fun lock() { model.lock(); waitFor("locked") { model.screen == LockModel.Screen.Locked && !model.busy } }

    /** A page off screen that can be read and pressed, its dialogs too. */
    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    private fun on(content: @Composable () -> Unit = { com.eumeter.keys.ui.EulockApp(model) }, act: suspend PageOn.() -> Unit) = runBlocking(Dispatchers.Swing) {
        val owners = LinkedHashSet<SemanticsOwner>()
        val ctx = object : PlatformContext by PlatformContext.Empty {
            override val semanticsOwnerListener = object : PlatformContext.SemanticsOwnerListener {
                override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) { owners += semanticsOwner }
                override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) { owners -= semanticsOwner }
                override fun onSemanticsChange(semanticsOwner: SemanticsOwner) {}
                override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) {}
            }
        }
        val size = IntSize(560, 760)
        val scene = CanvasLayersComposeScene(Density(1f), size = size, coroutineContext = Dispatchers.Swing,
            composeSceneContext = object : ComposeSceneContext { override val platformContext: PlatformContext get() = ctx })
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(size.width, size.height)
        try {
            scene.setContent { com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(androidx.compose.ui.Modifier.fillMaxSize(), color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() } } }
            val page = PageOn(owners, { surface.makeImageSnapshot() }) { surface.canvas.clear(0); scene.render(surface.canvas.asComposeCanvas(), System.nanoTime()) }
            page.settle(); page.act()
        } finally { scene.close(); surface.close() }
    }
    private inner class PageOn(private val owners: Set<SemanticsOwner>, private val seen: () -> org.jetbrains.skia.Image, private val draw: () -> Unit) {
        suspend fun settle(ms: Long = 300) { val s = System.currentTimeMillis(); while (System.currentTimeMillis() - s < ms) { draw(); delay(8) } }
        /** The page as it is drawn, into the folder SAFE_SHOTS names; nothing without one. */
        fun shot(name: String) { System.getenv("SAFE_SHOTS")?.let { File(it, "$name.png").writeBytes(seen().encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes) } }
        suspend fun until(what: String, ok: () -> Boolean) { val s = System.currentTimeMillis(); while (!ok()) { check(System.currentTimeMillis() - s < 10_000) { what }; settle(40) } }
        private fun nodes(): List<SemanticsNode> = owners.toList().flatMap { o -> val l = ArrayList<SemanticsNode>(); fun go(n: SemanticsNode) { l += n; n.children.forEach(::go) }; go(o.rootSemanticsNode); l }
        private fun textOf(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }
        fun words() = nodes().joinToString("\n", transform = ::textOf)
        fun button(label: String) = nodes().lastOrNull { textOf(it) == label && it.config.getOrNull(SemanticsActions.OnClick) != null }
        suspend fun press(label: String) { val b = button(label) ?: throw AssertionError("no \"$label\" on:\n${words()}"); b.config[SemanticsActions.OnClick].action!!.invoke(); settle() }
        suspend fun pressIcon(label: String) { nodes().first { label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }.let { n -> generateSequence(n) { it.parent }.first { it.config.getOrNull(SemanticsActions.OnClick) != null } }.config[SemanticsActions.OnClick].action!!.invoke(); settle(60) }
        suspend fun type(nth: Int, s: String) { nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }[nth].config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(s)); settle() }
        /** In sight without scrolling: the line stands under the page, not at the end of it. */
        fun inSight(label: String) = (button(label) ?: throw AssertionError("no \"$label\" on:\n${words()}")).boundsInRoot.let { it.height > 0 && it.bottom <= 760f }
        /** One press ends eusafe, with the page and the vault as they were: nothing is asked of either. */
        suspend fun quitsHere(what: String) {
            val before = quits.get(); val screen = model.screen; val held = model.keyHeld
            assertTrue("$what: in sight without scrolling", inSight("Quit eusafe"))
            press("Quit eusafe")
            assertEquals("$what: one press ends eusafe", before + 1, quits.get()); assertTrue(what, model.screen == screen); assertEquals(what, held, model.keyHeld)
        }
    }

    @Test fun everyPageBeforeTheUnlockHasItAndNoneAsksForTheVault() {
        newModel(start = false)
        on { quitsHere("nothing read yet") }
        val config = tmp.newFolder(); val data = tmp.newFolder()
        newModel(config, data); waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        on { quitsHere("the first page") }
        model.beginRecover(); waitFor("recover") { model.screen == LockModel.Screen.Recover }
        on { quitsHere("bringing a vault here, nothing typed") }
        model.backToWelcome(); waitFor("back") { model.screen == LockModel.Screen.Welcome }
        model.begin(null); val p = (model.screen as LockModel.Screen.Start).phrase
        on { quitsHere("choosing a passphrase") }
        model.startVault(p, "computer pass".toCharArray(), false); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy }
        on { assertTrue(words(), "recovery words" in words()); quitsHere("the words of a first set-up") }
        lock()
        on { assertTrue("eusafe is locked" in words()); quitsHere("locked"); press("Use the 24 words instead"); quitsHere("locked, the words' way") }
        // its record damaged
        File(config, "device.json").writeText("{"); File(config, "device.json.bak").writeText("{")
        newModel(config, data); waitFor("damaged") { model.screen == LockModel.Screen.Damaged }
        on { quitsHere("a damaged record") }
        // an easier way in, offered after the words
        newModel(); waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null); model.establish((model.screen as LockModel.Screen.Start).phrase, tmp.newFolder().path, "Sync"); waitFor("quick") { model.screen is LockModel.Screen.Quick && !model.busy }
        on { quitsHere("an easier way in") }
    }

    /**
     * THE SMALL UNLOCK BOX TAKES LETTERS BEFORE ANYTHING IS READ (docs/EUSAFE.md §14.56): with the record still on its way from the
     * disk and the vault's own copy never answering, what is typed stands, the press is kept, and it opens as soon as it can. Held by
     * what has to have happened and not by a clock: a box that waits for the vault's list again never gets past the first line here.
     */
    @Test fun theUnlockBoxTakesThePassphraseBeforeAnythingIsRead() {
        val config = tmp.newFolder(); val data = tmp.newFolder(); opened(config, data); lock(); assertTrue(SafeTray.boxAtStart(config)); assertFalse("no vault yet: the window", SafeTray.boxAtStart(tmp.newFolder()))
        val record = CountDownLatch(1); val folder = AtomicInteger()
        newModel(config, data, wrap = { real -> object : LockPlatform by real {
            override fun loadDevice(): com.eumeter.keys.core.DeviceRecord? { record.await(); return real.loadDevice() }
            override fun localFolder(): VaultFolder { folder.incrementAndGet(); return real.localFolder() }
        } })
        on({ UnlockBox(model, 1, cancel = {}, inWindow = {}) }) {
            type(0, "computer pass"); settle(LockModel.ASK_ARM_MS + 100)
            assertTrue(model.screen is LockModel.Screen.Loading); press("Unlock"); assertTrue("it says that it works: ${words()}", "Opening" in words())
            assertEquals("nothing of the vault was read for the box", 0, folder.get()); record.countDown()
            until("the kept press opens it") { model.screen == LockModel.Screen.Open }
        }
    }

    /** What eusafe makes at a start that begins with the box, in the order it is written: the box, and only after it what can wait. */
    @Test fun nothingThatCanWaitStandsBeforeTheBox() {
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText().substringAfter("    application {")
        val box = main.indexOf("com.eumeter.look.desk.TrayPop(\"eusafe\""); val gate = main.indexOf("if (made < 1) return@application"); assertTrue(box in 1 until gate)
        for (later in listOf("FamilySocket(\"eusafe\"", "Bridge(model", "SshAgent(model", "SecretDoor(model", "StayTray(", "BeforeSleep(", "PassphraseWrap.wrap(", "title = \"eusafe\"", "title = \"eusafe quick find\""))
            assertTrue(later, main.indexOf(later).let { it > gate || (later == "PassphraseWrap.wrap(" && it > box) })
    }

    /** Only the page that already asks before it is left asks: with something half typed, in its own words. */
    @Test fun halfTypedWordsAreLeftOnlyAfterTheWordThatWasThere() {
        newModel(); waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.beginRecover(); waitFor("recover") { model.screen == LockModel.Screen.Recover }
        on {
            type(0, "half a passphrase")
            press("Quit eusafe")
            assertEquals("asked first", 0, quits.get()); assertTrue(words(), "would have to be typed again" in words())
            press("Stay"); assertEquals(0, quits.get())
            press("Quit eusafe"); press("Quit"); assertEquals(1, quits.get())
        }
        // (back, with the same word, still goes back and does not quit)
        on {
            type(0, "half a passphrase"); com.eumeter.keys.ui.quitEusafe(model); settle(); press("Stay")
            model.keys.back!!.invoke(); settle(); press("Leave")
            until("back") { model.screen == LockModel.Screen.Welcome }; settle(); assertEquals(1, quits.get())
            assertNull("the page took its question with it", model.keys.leaving)
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun ctrlQIsTheSameInEveryWindow() {
        opened()
        fun q(ctrl: Boolean = true, type: KeyEventType = KeyEventType.KeyDown, shift: Boolean = false, key: Key = Key.Q) =
            com.eumeter.keys.ui.quitKey(model, KeyEvent(key, type, isCtrlPressed = ctrl, isShiftPressed = shift))
        assertTrue("open", q()); assertEquals(1, quits.get())
        lock(); assertTrue("locked", q()); assertEquals(2, quits.get()); assertEquals(LockModel.Screen.Locked, model.screen)
        assertTrue("let go: taken and nothing done", q(type = KeyEventType.KeyUp)); assertFalse("a q typed", q(ctrl = false)); assertFalse(q(shift = true)); assertFalse(q(key = Key.W))
        assertEquals(2, quits.get())
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        assertEquals("the three windows hand it over first", 3, main.split("com.eumeter.keys.ui.quitKey(model, it)").size - 1)
        // the one Quit: the window's close where no tray shows, Settings, the tray, the socket
        assertTrue("platform.quit = { quitting.now() }" in main); assertEquals("nothing else ends the program", 1, Regex("exitApplication\\(\\)").findAll(main).count())
    }

    /** THE PANEL AT THE TRAY, unlocked (T33): the logins as one types, a copy of each part with the ordinary clearing, never a password in sight. */
    @Test fun thePanelFindsAndCopiesAndShowsNoPassword() {
        opened(); val clip = java.awt.datatransfer.Clipboard("test"); platform.clipboard = { clip }
        fun held() = runCatching { clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String }.getOrNull()
        runBlocking { model.saveNow(null, com.eumeter.keys.core.EntryDraft(title = "Bank", user = "jim", password = "s3cret-bank", totp = "JBSWY3DPEHPK3PXP")); model.saveNow(null, com.eumeter.keys.core.EntryDraft(title = "Library", user = "reader", password = "s3cret-lib")) }
        var closed = 0; var shown by androidx.compose.runtime.mutableStateOf(1); val open = AtomicInteger(); val locks = AtomicInteger()
        on({ SafePanel(model, shown, QuickKeys(), close = { closed++ }, openInMain = {}, open = { open.incrementAndGet() }, lock = { locks.incrementAndGet() }) }) {
            assertFalse("the ways first, no names: " + words(), "Bank" in words() || "Library" in words()); assertTrue(words(), "All logins" in words() && "One-time codes" in words()); type(0, "ban"); assertFalse(words(), "Library" in words()); assertFalse("no password in sight", "s3cret" in words())
            shown++; settle(50); type(0, "ban"); pressIcon("Copy the password"); if (closed == 0) assertNull("a press as it comes up copies nothing", held())
            settle(LockModel.ASK_ARM_MS + 100); pressIcon("Copy the user name"); assertEquals("jim", held())
            pressIcon("Copy the one-time code"); assertTrue(held(), held()!!.matches(Regex("\\d{6}")))
            pressIcon("Copy the password"); assertEquals("s3cret-bank", held()); assertTrue("copying puts the panel away", closed >= 3)
            press("Open eusafe"); press("Lock"); assertEquals(1 to 1, open.get() to locks.get())
        }
        model.lock(); waitFor("the lock takes the copy off the clipboard") { held().isNullOrEmpty() }
    }

    /** The ways (Jim, 2026-12-30): one is gone into, its arrow and Escape come back, the keys walk them, and typing finds everything from inside too. */
    @OptIn(InternalComposeUiApi::class)
    @Test fun thePanelsWaysAreGoneIntoAndComeBack() {
        opened(); val clip = java.awt.datatransfer.Clipboard("test"); platform.clipboard = { clip }
        fun held() = runCatching { clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String }.getOrNull()
        runBlocking { model.saveNow(null, com.eumeter.keys.core.EntryDraft(title = "Bank", user = "jim", password = "s3cret-bank", totp = "JBSWY3DPEHPK3PXP")); model.saveNow(null, com.eumeter.keys.core.EntryDraft(title = "Library", user = "reader", password = "s3cret-lib")); model.saveNow(null, com.eumeter.keys.core.EntryDraft(kind = "card", title = "Blue card")) }
        val keys = QuickKeys(); var closed = 0; var shown by androidx.compose.runtime.mutableStateOf(1); val opens = ArrayList<String>()
        fun key(k: Key) = keys.door!!(KeyEvent(k, KeyEventType.KeyDown))
        on({ SafePanel(model, shown, keys, close = { closed++ }, openInMain = { opens += it }, open = {}, lock = {}) }) {
            fun lines(vararg on: String) = on.all { it in words() }
            assertTrue(words(), lines("All logins", "One-time codes", "Payment cards", "Generate a password", "Lock", "Open eusafe")); shot("panel-ways"); assertFalse("a kind the vault does not have", "Wi-Fi" in words())
            // the first is All logins (nothing was used yet): Enter goes in at once; Escape comes back, and only then closes
            key(Key.Enter); settle(); assertTrue(words(), lines("Bank", "Library", "Esc: back")); shot("panel-logins"); assertFalse("Blue card" in words())
            key(Key.Enter); settle(60); assertNull("the second press of a double one gives nothing", held()); assertEquals(0, closed)
            key(Key.Escape); settle(); assertTrue(words(), "All logins" in words() && "Bank" !in words()); assertEquals(0, closed)
            key(Key.DirectionDown); key(Key.Enter); settle(); assertTrue("the codes: " + words(), lines("Bank", "Enter: code") && "Library" !in words()); shot("panel-codes")
            settle(LockModel.ASK_ARM_MS + 100); key(Key.Enter); assertTrue("" + held(), held()!!.matches(Regex("\\d{6}"))); assertEquals(1, closed)
            // typed from inside one: everything is looked through; Escape lets go of it, then of the place
            type(0, "blue"); assertTrue(words(), "Blue card" in words()); key(Key.Escape); settle(); assertTrue(words(), lines("One-time codes", "Bank")); pressIcon("Back"); settle(); assertTrue(words(), "All logins" in words())
            // brought up again it begins at the beginning
            key(Key.Enter); settle(); shown++; settle(); assertTrue(words(), "Generate a password" in words()); assertFalse(words(), "Library" in words())
            press("Payment cards"); assertTrue(words(), "Blue card" in words()); key(Key.Escape); settle()
            press("Generate a password"); settle(LockModel.ASK_ARM_MS + 100); assertTrue(words(), lines("20 characters", "Keep as a login")); shot("panel-make"); press("Copy"); assertEquals(20, held()!!.length); assertEquals(2, closed)
            press("Keep as a login"); until("kept") { opens.size == 1 }; assertEquals(20, model.vault.entry(opens[0])!!.current.password.length)
            key(Key.Escape); settle(); key(Key.Escape); assertEquals("and at the ways Escape closes", 4, closed)
        }
        model.lock(); waitFor("the lock takes the copy off the clipboard") { held().isNullOrEmpty() }
    }

    /** Settings › This computer has the one switch; an eusafe that is not an installed one (this test's) says so and does not offer it. */
    @Test fun startingWithTheComputerIsOneRowInSettings() {
        opened()
        on({ com.eumeter.keys.ui.DeviceBody(model) }) {
            assertTrue(words(), "Start with the computer" in words() && "Only an eusafe installed on this computer" in words()); shot("settings-not-installed")
        }
        val installed = object : LockPlatform by platform { override val startsWithDevice = false; override val canStartWithDevice = true; override fun startWithDevice(on: Boolean) = on }
        val m = LockModel(installed, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }; waitFor("read") { m.screen != LockModel.Screen.Loading }
        on({ androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) { com.eumeter.keys.ui.DeviceBody(m) } }) { assertTrue(words(), "In the tray and locked, with no window." in words()); shot("settings-start") }
    }

    /** The search's keys end with the search: nothing answers, and nothing is held, once it is gone or eusafe is locked. */
    @Test fun theSearchsKeysEndWithIt() {
        opened(); runBlocking { model.saveNow(null, com.eumeter.keys.core.EntryDraft(title = "Bank", user = "jim", password = "s3cret-bank")) }
        val keys = QuickKeys(); var there by androidx.compose.runtime.mutableStateOf(true)
        on({ if (there) SafePanel(model, 1, keys, close = {}, openInMain = {}, open = {}, lock = {}) }) {
            assertTrue("while it is there", keys.door != null); there = false; settle(100); assertNull("gone with it", keys.door)
            there = true; settle(100); assertTrue("and there again", keys.door != null)
            // locked with the page still there in a window that is out of sight, which draws nothing and so lets nothing go by itself
            var ended = 0; lock(); keys.locked(showing = false) { ended++ }; assertNull("locked", keys.door); assertEquals("the hidden window is let go", 1, ended)
            keys.locked(showing = false) { ended++ }; assertEquals("once", 1, ended)
        }
        val seen = QuickKeys().also { it.stands = true }; seen.locked(showing = true) { error("a window in sight draws the unlock itself") }
    }

    /**
     * A question comes up in the panel where the search was, under the pointer: for the first moment NO button of it does anything,
     * neither the refusing ones nor Quit; after it each does what it says.
     */
    @Test fun everyButtonOfAQuestionInThePanelWaitsAMoment() {
        opened()
        fun answer() = CompletableDeferred<Boolean>()
        val panel: @Composable () -> Unit = { CompositionLocalProvider(com.eumeter.keys.ui.LocalQuitHere provides { com.eumeter.keys.ui.quitEusafe(model) }) { com.eumeter.keys.ui.Asks(model) } }
        fun fill(a: CompletableDeferred<Boolean>, card: LockModel.CardAsk? = null) = LockModel.FillAsk("a made-up browser", "Bank", "jim", "https://bank.example.org", listOf("bank.example.org"),
            elsewhere = false, plain = false, many = true, mayRemember = false, shared = null, answer = a, card = card)
        val asks = listOf<Pair<List<String>, (CompletableDeferred<Boolean>) -> Unit>>(
            listOf("Allow", "Don't allow") to { a -> model.pairAsk = LockModel.PairAsk("a made-up browser", a) },
            listOf("Sign", "Don't sign") to { a -> model.sshAsk = LockModel.SshAsk("a key", "ed25519", "SHA256:made-up", "/usr/bin/ssh", "a login", false, a) },
            listOf("Give it", "Don't give it", "Don't, and switch this off") to { a -> model.secretAsk = LockModel.SecretAsk("Bank", "Bank", "the password", "/usr/bin/bash (process 5)", a) },
            listOf("Close", "Close, and switch this off") to { a -> model.secretAsk = LockModel.SecretAsk(null, "Bank", "the password", "/usr/bin/bash (process 5)", a) },
            listOf("Sign in", "Not now") to { a -> model.passkeyAsk = LockModel.PasskeyAsk("a made-up browser", "bank.example.org", "Bank", "jim", null, prove = false, sign = true, answer = a, many = true) },
            listOf("Fill", "Don't fill") to { a -> model.fillAsk = fill(a) },
            listOf("Fill", "Don't fill", "Fill without the code") to { a -> model.fillAsk = fill(a, LockModel.CardAsk("ends 1234", true, null, false)) },
            listOf("Don't fill") to { a -> model.fillAsk = fill(a, LockModel.CardAsk("ends 1234", false, null, true)) })
        for ((labels, put) in asks) for (label in labels) {
            val a = answer()
            on({ panel() }) {
                put(a); settle(60)
                for (l in labels + "Quit eusafe") button(l).let { b -> assertTrue(l + " is not on:\n" + words(), b != null); b!!.config[SemanticsActions.OnClick].action!!.invoke() }
                settle(60); assertFalse("$label: nothing is answered as it comes up", a.isCompleted); assertEquals("$label: nor is eusafe ended", 0, quits.get())
                settle(LockModel.ASK_ARM_MS + 150); press(label); assertTrue("$label: a moment later it answers", a.isCompleted)
            }
        }
        val a = answer()
        on({ panel() }) { asks[0].second(a); settle(LockModel.ASK_ARM_MS + 200); press("Quit eusafe"); assertEquals("and Quit ends eusafe", 1, quits.get()); assertFalse("which answers nothing", a.isCompleted) }
    }

    /** Ctrl+Q waits as the buttons of a question do; with none standing it ends eusafe at once. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun whileAQuestionStandsTheKeyWaitsAsTheButtonsDo() {
        opened(); val a = CompletableDeferred<Boolean>()
        fun q() = com.eumeter.keys.ui.quitKey(model, KeyEvent(Key.Q, KeyEventType.KeyDown, isCtrlPressed = true))
        model.pairAsk = LockModel.PairAsk("a made-up browser", a); model.askFront()
        assertTrue("taken, and nothing done", q()); assertEquals(0, quits.get())
        Thread.sleep(LockModel.ASK_ARM_MS + 50); q(); assertEquals("a moment later it ends eusafe", 1, quits.get()); assertFalse("and answers nothing", a.isCompleted)
        model.pairAsk = null; model.askFront(); q(); assertEquals("no question: at once", 2, quits.get())
    }

    /** A page's keys end at the lock, not when its window, out of sight then, is drawn again. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun aLockEndsThePagesKeys() {
        opened(); var given = 0
        model.keys.page = { given++; true }; model.keys.back = { given++ }
        model.lock(); com.eumeter.keys.ui.handleKey(model.keys, KeyEvent(Key.B, KeyEventType.KeyDown, isCtrlPressed = true)); com.eumeter.keys.ui.handleKey(model.keys, KeyEvent(Key.Escape, KeyEventType.KeyDown))
        assertEquals("nothing answers", 0, given); assertNull(model.keys.page); assertNull(model.keys.back)
    }

    /** What waits to clear a copied password lets go of it at the lock, not when its time is over. */
    @Test fun aLockEndsTheWaitThatHeldACopiedPassword() {
        opened(); val clip = java.awt.datatransfer.Clipboard("test"); platform.clipboard = { clip }
        fun waiting() = Thread.getAllStackTraces().keys.filter { it.name == "eusafe-clipboard" }.toSet()
        val before = waiting(); model.copy("s3cret-made-up", sensitive = true); val mine = waiting() - before
        assertEquals("its clearing waits", 1, mine.size); model.lock()
        mine.single().join(5_000); assertFalse("and ends with the lock", mine.single().isAlive)
        assertEquals("", clip.getData(java.awt.datatransfer.DataFlavor.stringFlavor))
    }

    /** The panel and the window's locked page say that something was typed in them, so that put away like that they are let go. */
    @Test fun theLockedPagesSayWhatIsHalfTyped() {
        opened(); lock(); model.keys.typed = false
        on({ UnlockBox(model, 1, cancel = {}, inWindow = {}) }) { settle(100); assertFalse(model.keys.typed); type(0, "made"); settle(100); assertTrue("half typed", model.keys.typed) }
        model.keys.typed = false
        on({ com.eumeter.keys.ui.LockedScreen(model) }) { settle(100); assertFalse(model.keys.typed); type(0, "made"); settle(100); assertTrue("the window's locked page too", model.keys.typed) }
    }

    /**
     * WHAT A LOCKED EUSAFE KEEPS OF ITS PAGES. The windows themselves are looked at in a running eusafe, its memory searched
     * (eushell/tests/safeheap.py, no display here); this holds the parts that make it so: every hidden window let go, and Swing's painter with it.
     */
    @Test fun lockedEveryWindowOutOfSightIsLetGo() {
        val main = File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText()
        for (part in listOf("if (!panel.isOpen) panel.dispose(); if (!finding) findAgain++; if (!visible || minimized)", "if (wasOpen.getAndSet(false) || ", "key(mainAgain) { Window(", "if (typedLeft > 0 && !panel.isOpen) letAllGo()", "forgetPainted() } }")) assertTrue(part, part in main)
        val before = javax.swing.RepaintManager.currentManager(null); forgetPainted(); assertTrue("a painter that has painted nothing", javax.swing.RepaintManager.currentManager(null) !== before)
    }

    @Test fun theUnlockBoxAndAQuestionsOwnWindowHaveItToo() {
        opened(); lock()
        on({ UnlockBox(model, 1, cancel = {}, inWindow = {}) }) { quitsHere("the small unlock box") }
        val answer = CompletableDeferred<Boolean>()
        model.secretAsk = LockModel.SecretAsk("Bank", "Bank", "the password", "/usr/bin/bash (process 5)", answer)
        on({ CompositionLocalProvider(com.eumeter.keys.ui.LocalQuitHere provides { com.eumeter.keys.ui.quitEusafe(model) }) { com.eumeter.keys.ui.Asks(model) } }) { settle(LockModel.ASK_ARM_MS + 100); quitsHere("a question in its own window") }
        assertFalse("which answers nothing", answer.isCompleted)
        on({ com.eumeter.keys.ui.Asks(model) }) { assertNull("over eusafe's own page the page has it", button("Quit eusafe")) }
        // the program gives the question's window the way out
        assertTrue("LocalQuitHere provides" in File("src/main/kotlin/com/eumeter/keys/desktop/Main.kt").readText())
    }

    // ── nothing holds it up, and nothing being written is cut off ──

    /** Quits as the program does; how long until the windows went. (With a limit of the test's own: it fails, it never hangs.) */
    private fun quit(q: (exit: () -> Unit) -> Quitting): Long {
        val gone = CountDownLatch(1); val exits = AtomicInteger(); val t = System.nanoTime()
        q { exits.incrementAndGet(); gone.countDown() }.let { it.now(); it.now() }
        assertTrue("the press itself holds nothing up", System.nanoTime() - t < 1_000_000_000)
        assertTrue("the windows go", gone.await(20, java.util.concurrent.TimeUnit.SECONDS))
        val ms = (System.nanoTime() - t) / 1_000_000; Thread.sleep(200); assertEquals("once", 1, exits.get()); return ms
    }
    private fun quitModel(): Long = quit { Quitting({ Quitting.finish(model) }, listOf({ model.closeNow() }), exit = it, leave = {}) }

    @Test fun aStepThatNeverEndsHoldsNothingUp() {
        val done = AtomicInteger(); var leaves = -1L; val never = CountDownLatch(1)
        val ms = quit { Quitting({ never.await() }, listOf({ done.incrementAndGet() }, { never.await() }, { done.incrementAndGet() }), exit = it, leave = { l -> leaves = l }, finishMs = 300, stepsMs = 300) }
        assertTrue("$ms ms", ms in 500..3_000); assertEquals(1, done.get()); never.countDown()
        assertEquals("a program still there leaves by the family's sure end, asked before anything could stand", 600 + Quitting.LEAVE_MS, leaves)
        assertTrue("which is EndSure", "EndSure.leaving(it)" in File("src/main/kotlin/com/eumeter/keys/desktop/Quitting.kt").readText())
        // nothing in the way: every step is done, past one that fails, and there is no wait
        val steps = AtomicInteger()
        val quick = quit { Quitting({}, listOf({ steps.incrementAndGet() }, { error("made up") }, { steps.incrementAndGet() }), exit = it, leave = {}) }
        assertEquals(2, steps.get()); assertTrue("$quick ms", quick < 1_000)
    }

    @Test fun whileAnUnlockIsBeingWorkedOutOrAFolderDoesNotAnswer() {
        val hang = java.util.concurrent.atomic.AtomicBoolean(); val asked = CountDownLatch(1); val never = CountDownLatch(1)
        val config = tmp.newFolder(); val data = tmp.newFolder()
        // (a backup folder on a drive that went away: every question to it stands)
        val wrap: (DesktopPlatform) -> LockPlatform = { real -> object : LockPlatform by real {
            override fun openFolder(ref: String): VaultFolder? { if (hang.get()) { asked.countDown(); never.await() }; return real.openFolder(ref) }
        } }
        opened(config, data, wrap); lock()
        // the passphrase is being stretched
        model.unlockQuick("computer pass".toCharArray()); waitFor("at work") { model.busy }
        val a = quitModel(); assertTrue("while an unlock is worked out: $a ms", a <= Quitting.OPENING_MS + Quitting.STEPS_MS + 500); assertFalse("and it opens nothing any more", model.keyHeld)
        // the folder does not answer: eusafe stands at "Opening…" for ever
        newModel(config, data, wrap = wrap); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        hang.set(true); model.unlockQuick("computer pass".toCharArray()); assertTrue("the folder is asked", asked.await(20, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(model.busy)
        try {
            on { quitsHere("while it opens and nothing comes") }
            val b = quitModel(); assertTrue("while a folder does not answer: $b ms", b <= Quitting.OPENING_MS + Quitting.STEPS_MS + 500)
        } finally { never.countDown() }
    }

    /** Save, and Ctrl+Q at once: what was being written, and what stood in line behind it, is there at the next start; an editor's text too. */
    @Test fun aSaveUnderWayIsWrittenBeforeEusafeEnds() {
        val slow = java.util.concurrent.atomic.AtomicBoolean(); val writing = CountDownLatch(1)
        val config = tmp.newFolder(); val data = tmp.newFolder()
        // (a slow disk: each line of the vault's own copy takes over a second)
        val wrap: (DesktopPlatform) -> LockPlatform = { real -> object : LockPlatform by real {
            override fun localFolder(): VaultFolder = real.localFolder().let { f -> object : VaultFolder by f {
                override fun appendVaultLines(name: String, lines: List<String>) { if (slow.get()) { writing.countDown(); Thread.sleep(1_200) }; f.appendVaultLines(name, lines) }
                override fun appendVault(name: String, line: String) = appendVaultLines(name, listOf(line))
            } }
        } }
        opened(config, data, wrap); slow.set(true)
        val editing = com.eumeter.keys.core.EntryDraft(title = "Half written", password = "half")
        model.editorOpened { LockModel.EditorNow(null, editing) }
        model.save(null, com.eumeter.keys.core.EntryDraft(title = "One", password = "1")) {}; model.save(null, com.eumeter.keys.core.EntryDraft(title = "Two", password = "2")) {}
        assertTrue(writing.await(10, java.util.concurrent.TimeUnit.SECONDS))
        val ms = quitModel(); assertTrue("it waited for both: $ms ms", ms >= 1_500); assertFalse(model.keyHeld); slow.set(false)
        newModel(config, data); waitFor("locked") { model.screen == LockModel.Screen.Locked }
        model.unlockQuick("computer pass".toCharArray()); waitFor("open") { model.screen == LockModel.Screen.Open && !model.busy }
        assertEquals(setOf("One", "Two"), model.vault.live.map { it.current.title }.toSet())
        assertEquals("the editor's text waits, sealed", "Half written", model.takeParked()?.draft?.title)
    }
}
