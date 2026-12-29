package com.eumeter.eumessages.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.eumeter.eumessages.HomeView
import com.eumeter.eumessages.Places
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Words selected from one message on into the next ones, and copied: each message on its own line, no times between. Made up. */
class SelectAcrossTest {
    @get:Rule val tmp = TemporaryFolder()

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun acrossMessages() {
        val s = Store(tmp.newFolder())
        val now = System.currentTimeMillis()
        fun says(text: String, min: Long, me: Boolean = false) =
            s.ingest(Sources.WHATSAPP, Parsed("t:Tom", "Tom", false, true, listOf(Incoming(if (me) "" else "Tom", text, now - min * 60_000, me)))).conv
        says("The ladder is in the shed", 40); says("Take the long one", 30); says("I will fetch it tonight", 20, me = true); val id = says("Mind the step", 10)
        Look.set(s) { it.copy(home = HomeView.LIST, inbox = true) }; s.place = Places.INBOX
        var copied: AnnotatedString? = null
        val board = object : ClipboardManager { override fun getText() = copied; override fun setText(annotatedString: AnnotatedString) { copied = annotatedString } }
        val scene = ImageComposeScene(1100, 760) { CompositionLocalProvider(LocalClipboardManager provides board) { App(s, null, startOpen = id) } }
        try {
            var t = 0L
            fun settle(n: Int = 6) = repeat(n) { scene.render(t); t += 120_000_000L; Thread.sleep(30) }
            fun shot(name: String) = System.getenv("EUMESSAGES_SHOT")?.takeIf { it.isNotBlank() }?.let { File(it, "$name.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes) }
            settle(14); shot("thread")
            fun drag(from: Offset, to: Offset) {
                val left = PointerButtons(isPrimaryPressed = true)
                scene.sendPointerEvent(PointerEventType.Move, from)
                scene.sendPointerEvent(PointerEventType.Press, from, buttons = left, button = PointerButton.Primary); settle(1)
                for (i in 1..8) { scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (i / 8f), buttons = left); settle(1) }
                scene.sendPointerEvent(PointerEventType.Release, to, button = PointerButton.Primary); settle(2)
            }
            fun copy() { for (k in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(KeyEvent(Key.C, k, isCtrlPressed = true)); settle(1) }
            drag(Offset(411f, 119f), Offset(526f, 292f))
            shot("selected"); copy()
            assertEquals("The ladder is in the shed\nTake the long one\nI will fetch it tonight\nMind the step", copied?.text?.trimEnd())
        } finally { scene.close() }
    }

    /** A kept translation stands in place of the message with its line under it, and the menu has the app's own way in. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun translatedAndTheMenu() {
        val out = System.getenv("EUMESSAGES_SHOT")?.takeIf { it.isNotBlank() } ?: return
        val s = Store(tmp.newFolder()); val now = System.currentTimeMillis()
        var id = 0L
        for ((i, w) in listOf("Kommst du morgen?", "Ich bringe den Kuchen mit").withIndex()) id = s.ingest(Sources.WHATSAPP, Parsed("t:Anna", "Anna", false, true, listOf(Incoming("Anna", w, now - (9 - i) * 60_000, false)))).conv
        val said = mapOf("Kommst du morgen?" to "Are you coming tomorrow?", "Ich bringe den Kuchen mit" to "I am bringing the cake")
        for (m in s.page(id, 10).msgs) s.setTrans(m.id, com.eumeter.eumessages.Translating.write(m.text, com.eumeter.eumessages.Translating.Said("done", "de", "en", "German", "English", said.getValue(m.text))))
        Look.set(s) { it.copy(home = HomeView.LIST, inbox = true) }; s.place = Places.INBOX
        val scene = ImageComposeScene(1100, 760) { App(s, null, startOpen = id) }
        try {
            var t = 0L
            fun settle(n: Int = 6) = repeat(n) { scene.render(t); t += 120_000_000L; Thread.sleep(30) }
            fun shot(name: String) = File(out, "$name.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            fun click(at: Offset) {
                scene.sendPointerEvent(PointerEventType.Move, at)
                scene.sendPointerEvent(PointerEventType.Press, at, buttons = PointerButtons(isPrimaryPressed = true), button = PointerButton.Primary); settle(1)
                scene.sendPointerEvent(PointerEventType.Release, at, button = PointerButton.Primary); settle()
            }
            settle(14); shot("translated")
            click(Offset(1074f, 30f)); shot("menu")
        } finally { scene.close() }
    }
}
