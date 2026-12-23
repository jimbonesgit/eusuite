package com.eumeter.keys.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.ui.EntryScreen
import com.eumeter.keys.ui.EulockApp
import com.eumeter.keys.ui.HealthPage
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * eusafe's pictures for its store page (store/README.md): the real screens over a throwaway vault in which every
 * name, password and code is invented. Does nothing unless STORE_SHOTS names a folder.
 */
class StoreShotsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val out = System.getenv("STORE_SHOTS")?.let { File(it).apply { mkdirs() } }
    private fun until(what: String, ok: () -> Boolean) { val end = System.currentTimeMillis() + 20_000; while (!ok()) { check(System.currentTimeMillis() < end) { stuck("never: $what") }; Thread.sleep(20) } }
    private fun f(n: String, v: String, hidden: Boolean = false) = EntryVersion.Field(n, v, hidden)

    private fun draw(name: String, w: Int = 360, h: Int = 780, d: Float = 3f, content: @Composable () -> Unit) {
        val scene = ImageComposeScene((w * d).toInt(), (h * d).toInt(), Density(d)) { com.eumeter.keys.ui.EuLockTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() } } }
        try { var t = 0L; repeat(10) { scene.render(t); t += 100_000_000; Thread.sleep(30) }; File(out, "$name.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes) } finally { scene.close() }
    }

    @Test fun pictures() {
        assumeTrue(out != null)
        val m = LockModel(PhoneFlowTest.FakePhone(tmp.newFolder("c"), tmp.newFolder("d")), CoroutineScope(SupervisorJob() + Dispatchers.Default), AtomicLong(1_797_700_000_000)::get, offersQuick = true).also { it.start() }
        until("welcome") { m.screen == LockModel.Screen.Welcome }
        draw("eusafe-welcome") { EulockApp(m) }
        m.begin(null); m.startVault((m.screen as LockModel.Screen.Start).phrase, "271828".toCharArray(), finger = true)
        until("open") { m.screen == LockModel.Screen.Open }
        fun add(d: EntryDraft) = runBlocking { m.saveNow(null, d) }!!
        val mail = add(EntryDraft(title = "Example Mail", user = "ana@example.org", password = "river-lantern-47-Moss", urls = listOf("https://mail.example.org"), totp = "JBSWY3DPEHPK3PXP", fields = listOf(f("Recovery number", "884 120 337", true)), notes = "The spare address is Grandma's."))
        val library = add(EntryDraft(title = "Town library", user = "ana", password = "lantern", urls = listOf("https://library.example.org"), fields = listOf(f("Card", "2 4410 0093"), f("Door code", "4471", true))))
        add(EntryDraft(title = "Choir calendar", user = "ana@example.org", password = "lantern", urls = listOf("https://choir.example.org")))
        add(EntryDraft(title = "Garden shop", user = "ana@example.org", password = "lantern", urls = listOf("https://garden.example.org")))
        add(EntryDraft(title = "Old forum", user = "ana_b", password = "12345678", urls = listOf("https://forum.example.org")))
        add(EntryDraft(title = "Train tickets", user = "ana@example.org", password = "Pebble.Orchard.91.Finch", urls = listOf("https://trains.example.org"), totp = "GEZDGNBVGY3TQOJQ"))
        add(EntryDraft(kind = "card", title = "Everyday card", fields = listOf(f("Cardholder", "Ana Example"), f("Card number", "4111 1111 1111 1111", true), f("Expires", "09/29"))))
        add(EntryDraft(kind = "identity", title = "Ana at home", fields = listOf(f("First names", "Ana"), f("Last name", "Example"), f("Town", "Harbour"))))
        add(EntryDraft(kind = "wifi", title = "Wi-Fi at home", fields = listOf(f("Network name", "Lantern"), f("Password", "seven small boats", true)))); add(EntryDraft(kind = "document", title = "Passport", fields = listOf(f("Number", "X0000000", true), f("Runs out", "2031-04"))))
        until("all in") { m.vault.live.size >= 10 }
        runCatching { m.mark(mail) { it.copy(favourite = true, tags = listOf("Home")) }; m.mark(library) { it.copy(favourite = true, tags = listOf("Town")) } }
        until("marked") { m.vault.live.any { it.current.favourite } }
        draw("eusafe-list") { EulockApp(m) }
        draw("eusafe-computer", 1120, 720, 1.5f) { EulockApp(m) }
        draw("eusafe-login") { EntryScreen(m, mail, {}, {}) }
        draw("eusafe-health") { HealthPage(m, {}, {}) }
    }
}
