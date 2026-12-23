package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.security.MessageDigest

/**
 * The real thing end to end: this eusafe (vault + bridge) and a real,
 * headless eubrowser in front of it (filling, saving, and suggested passwords), driven by
 * eubrowser/desktop/tests/eulock_fill_test.py --runtime.
 *
 * Needs the installed eubrowser engine, so it runs only when asked:
 *   EULOCK_E2E=1 … :eusafe-desktop:test --tests '*EubrowserEndToEnd*'
 */
class EubrowserEndToEndTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) { check(System.currentTimeMillis() < until) { stuck("timed out: $what") }; Thread.sleep(20) }
    }

    @Test fun eubrowserFillsAndSavesThroughTheRealEulock() {
        assumeTrue(System.getenv("EULOCK_E2E") == "1")
        val harness = File("../eubrowser/desktop/tests/eulock_fill_test.py").absoluteFile
        assumeTrue(harness.isFile)
        val engine = engineArgs()

        val model = LockModel(DesktopPlatform(tmp.newFolder("config"), tmp.newFolder("data")),
            CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { it.start() }
        waitFor("welcome") { model.screen == LockModel.Screen.Welcome }
        model.begin(null)
        val p = (model.screen as LockModel.Screen.Start).phrase
        model.establish(p, tmp.newFolder("Sync").path, "Sync")
        waitFor("quick") { model.screen is LockModel.Screen.Quick }
        model.skipQuick(p)
        waitFor("open") { model.screen == LockModel.Screen.Open }
        model.save(null, EntryDraft(title = "Test site", user = "me", password = "pw-123", urls = listOf("http://127.0.0.1"))) {}
        model.save(null, EntryDraft(title = "Elsewhere", user = "x", password = "never-here", urls = listOf("https://other.example"))) {}
        // identities and cards (2026-12-15): the ones the harness's pages expect, with more in them than the pages show
        fun f(name: String, value: String, hidden: Boolean = false) = EntryVersion.Field(name, value, hidden)
        model.save(null, EntryDraft(kind = "identity", title = "Anna at home", fields = listOf(f("First names", "Anna"), f("Last name", "Dyke"), f("Birthday", "1988-04-07"),
            f("Address line 1", "12 Long Lane"), f("Address line 2", "Preset by the page"), f("City", "Exampleton"), f("State or region", "Leinster"), f("Postcode", "EX1 2MP"),
            f("Country", "Ireland"), f("Phone", "+353 1 555 0100"), f("Email", "anna@example.org"), f("Company", "Dyke & Co")))) {}
        model.save(null, EntryDraft(kind = "card", title = "Everyday card", fields = listOf(f("Cardholder", "Anna Dyke"), f("Card number", "4111 1111 1111 1111", true),
            f("Expires", "04/31"), f("Security code", "737", true), f("PIN", "9999", true)))) {}
        waitFor("saved") { model.vault.live.size == 4 }

        val runtime = tmp.newFolder("runtime")
        val bridge = Bridge(model, tmp.newFolder("bridge"), File(runtime, "eusafe/agent.sock").toPath(), raise = {})
        // As if the person had allowed eubrowser once (the harness's profile holds this token).
        val hash = MessageDigest.getInstance("SHA-256").digest("test-token".toByteArray()).joinToString("") { "%02x".format(it) }
        bridge.update { it.copy(enabled = true, clients = listOf(BridgeSettings.Client("eubrowser", hash, 0))) }
        bridge.start()

        // The person at eusafe's own window: a card's security code is asked about there, and only there (docs/EUSAFE.md §14.13).
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val person = kotlin.concurrent.thread(isDaemon = true) {
            try { while (true) { model.fillAsk?.let { asked += it.what; it.answer.complete(true) }; Thread.sleep(50) } } catch (_: InterruptedException) {}
        }
        val port = ServerSocket(0).use { it.localPort }
        // (not -I: the harness takes own_home.py from its own folder, which -I leaves out; -E -s still shuts out PYTHON* and the user's own packages)
        val proc = ProcessBuilder(listOf("python3", "-E", "-s", harness.path, "--runtime", runtime.path, "--port", port.toString()) + engine)
            .redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        println(out)
        person.interrupt()
        bridge.stop()
        assertEquals(out, 0, code)
        assertEquals("only the card's code was asked about, and it was", setOf("card"), asked.toSet())
        // The save bar's Save reached the real vault: the password changed, the old one is history.
        waitFor("updated") { model.vault.live.first { it.current.title == "Test site" }.current.password == "changed-pw" }
        assertEquals(listOf("pw-123", "changed-pw"), model.vault.live.first { it.current.title == "Test site" }.versions.map { it.password })
        assertEquals("never-here", model.vault.live.first { it.current.title == "Elsewhere" }.current.password)

        // Suggested passwords, through the real bridge and vault (2026-12-14). The harness prints the two it saw filled.
        val (first, adjusted) = Regex("MADE (\\S+) (\\S+)").find(out)!!.destructured
        assertEquals(16, first.length); assertEquals(14, adjusted.length)
        // held at each fill, then the bar's yes: ONE login for the sign-up, with the username on the page,
        // and the password made before it still in its history
        val made = model.vault.live.single { it.current.user == "newuser" }
        assertEquals("login", made.current.kind)
        assertEquals(adjusted, made.current.password)
        assertEquals(listOf("made", "made", "login"), made.versions.map { it.kind })
        assertEquals(listOf(first, adjusted, adjusted), made.versions.map { it.password })
        assertEquals(emptyList<String>(), model.vault.made.map { it.uid })
        // what was set at the box is remembered for that site, in the vault
        assertEquals(com.eumeter.keys.core.Choice(14, symbols = false), com.eumeter.keys.core.SiteMemory.choice(model.vault, "http://127.0.0.1", null))
        assertEquals(3, model.vault.kept.count { it.current.kind == "login" })

        // Identities and cards through the real bridge and vault (2026-12-15): what the bars' yes saved.
        fun EntryVersion.field(name: String) = fields.firstOrNull { it.name == name }?.value.orEmpty()
        val cards = model.vault.live.filter { it.current.kind == "card" }.map { it.current }
        val identities = model.vault.live.filter { it.current.kind == "identity" }.map { it.current }
        // the address typed into the shop's form, saved on Save
        val brian = identities.single { it.field("First names") == "Brian" }
        assertEquals(listOf("Boru", "1 Castle Street", "Killaloe", "V94", "brian@example.org"), listOf("Last name", "Address line 1", "City", "Postcode", "Email").map { brian.field(it) })
        // a new card: its number and expiry, and NOT its security code (the box was left unticked)
        val mc = cards.single { it.field("Card number").filter(Char::isDigit) == "5555555555554444" }
        assertEquals("09/30", mc.field("Expires")); assertEquals("", mc.field("Security code")); assertEquals("Brian Boru", mc.field("Cardholder"))
        // the box ticked: with it
        val amex = cards.single { it.field("Card number").filter(Char::isDigit) == "378282246310005" }
        assertEquals("1357", amex.field("Security code"))
        // Update: the expiry moved, the code and PIN it held are still there, the earlier expiry is history
        val every = model.vault.live.single { it.current.title == "Everyday card" }
        assertEquals("09/34", every.current.field("Expires")); assertEquals("737", every.current.field("Security code")); assertEquals("9999", every.current.field("PIN"))
        assertEquals(listOf("04/31", "09/34"), every.versions.map { it.field("Expires") })
        assertEquals(3, cards.size)
        // eubrowser's own saved addresses brought in: the one with a street; the one that is only a first name and an email is too little
        val carla = identities.single { it.field("First names") == "Carla" }
        assertEquals(listOf("Own", "5 Browser Row", "Tabtown", "TB1"), listOf("Last name", "Address line 1", "City", "Postcode").map { carla.field(it) })
        assertEquals(setOf("Anna", "Brian", "Carla"), identities.map { it.field("First names") }.toSet())
        // the identity that was only filled from is as it was
        assertEquals(1, model.vault.live.single { it.current.title == "Anna at home" }.versions.size)
    }
}
