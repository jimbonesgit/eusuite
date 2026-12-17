package com.eumeter.eucalendar.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.eumeter.eucalendar.core.EvTime
import com.eumeter.eucalendar.core.Event
import com.eumeter.eucalendar.shared.CalendarApp
import com.eumeter.eucalendar.shared.LocalCalHost
import com.eumeter.eucalendar.shared.Store
import com.eumeter.look.EuEndlessPager
import com.eumeter.look.EuFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime

/**
 * THINGS SIDE BY SIDE FOLLOW THE FINGER (Jim, 2026-12-17: "no animations on swipes and just jerky transitions"):
 * eu-look's EuEndlessPager, and the whole calendar drawn off screen at a phone's size over a throw-away folder.
 * EUCAL_SHOTS=folder keeps the pictures.
 */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class SwipeTest {
    private suspend fun ImageComposeScene.settle(ms: Long = 500) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { render(System.nanoTime()).close(); delay(8) }
    }

    private suspend fun ImageComposeScene.drag(from: Offset, by: Float, type: PointerType, lift: Boolean = true) {
        sendPointerEvent(PointerEventType.Press, from, type = type)
        for (i in 1..10) { sendPointerEvent(PointerEventType.Move, from + Offset(by * i / 10, 0f), type = type); settle(20) }
        if (lift) { sendPointerEvent(PointerEventType.Release, from + Offset(by, 0f), type = type); settle(900) }
    }

    private fun scene(w: Int, h: Int, content: @Composable () -> Unit) =
        ImageComposeScene(w, h, Density(1f), coroutineContext = Dispatchers.Swing) { EuFamily(true) { Surface(Modifier0, color = MaterialTheme.colorScheme.background) { content() } } }

    private val Modifier0 = androidx.compose.ui.Modifier.fillMaxSize()

    @Test fun `a page follows the finger, settles on one, and tells it once`() = runBlocking(Dispatchers.Swing) {
        var value by mutableStateOf(5)
        val told = mutableListOf<Int>()
        val s = scene(400, 300) { EuEndlessPager(value, { it }, { it }, { told += it; value = it }) { n -> Box(Modifier0) { Text("page $n") } } }
        try {
            s.settle()
            s.drag(Offset(350f, 150f), -250f, PointerType.Touch); assertEquals(6, value)
            s.drag(Offset(50f, 150f), 250f, PointerType.Touch); assertEquals(5, value)
            // a touch that thinks better of it stays
            s.drag(Offset(200f, 150f), -30f, PointerType.Touch); assertEquals(5, value)
            // a mouse drags too
            s.drag(Offset(350f, 150f), -200f, PointerType.Mouse); assertEquals(6, value)
            assertEquals(listOf(6, 5, 6), told)
            // from outside: near and far, and quick ones on top of each other, end where they were sent and tell nobody
            told.clear()
            value = 7; s.settle(60); value = 8; s.settle(60); value = 9; s.settle(900); assertEquals(9, value)
            value = 300; s.settle(); assertEquals(300, value)
            value = -4; s.settle(); assertEquals(-4, value)
            assertTrue("told $told", told.isEmpty())
        } finally { s.close() }
    }

    @Test fun `the calendar at a phone's size`() {
        val home = Files.createTempDirectory("eucal").toFile()
        val shots = System.getenv("EUCAL_SHOTS")?.let(::File)?.apply { mkdirs() }
        System.setProperty("eucalendar.data", home.absolutePath)
        try {
            runBlocking(Dispatchers.Swing) {
                val host = DeskHost(DeskBack())
                val store = Store(host)
                val s = scene(412, 860) { CompositionLocalProvider(LocalCalHost provides host) { CalendarApp(store) } }
                fun shot(name: String) { shots?.let { File(it, "$name.png").writeBytes(s.render(System.nanoTime()).use { i -> i.encodeToData()!!.bytes }) } }
                try {
                    s.settle(1500)
                    val today = LocalDate.now()
                    store.saveEvent(store.ownCalendars.first().id, Event(uid = "a@test", summary = "Dentist", start = EvTime(today, LocalTime.of(15, 0), store.zone.id), end = EvTime(today, LocalTime.of(16, 0), store.zone.id)), null, null)
                    s.settle(800); shot("1-month")
                    s.drag(Offset(360f, 250f), -200f, PointerType.Touch, lift = false); shot("2-following")
                    s.sendPointerEvent(PointerEventType.Release, Offset(160f, 250f), type = PointerType.Touch); s.settle(900); shot("3-next")
                    s.sendPointerEvent(PointerEventType.Press, Offset(60f, 24f), type = PointerType.Touch); s.settle(40)
                    s.sendPointerEvent(PointerEventType.Release, Offset(60f, 24f), type = PointerType.Touch); s.settle(700); shot("4-jump")
                    s.sendPointerEvent(PointerEventType.Press, Offset(5f, 5f), type = PointerType.Touch); s.sendPointerEvent(PointerEventType.Release, Offset(5f, 5f), type = PointerType.Touch); s.settle(300)
                    // the day under the month, pulled down by its bar to its name alone, as eumaps' list is under its map
                    val bar = 860f - 0.44f * (860f - 64f) + 9f
                    fun pull(from: Float, by: Float) { s.sendPointerEvent(PointerEventType.Press, Offset(200f, from), type = PointerType.Touch)
                        for (i in 1..12) { s.sendPointerEvent(PointerEventType.Move, Offset(200f, from + by * i / 12), type = PointerType.Touch); runBlocking { s.settle(16) } }
                        s.sendPointerEvent(PointerEventType.Release, Offset(200f, from + by), type = PointerType.Touch) }
                    pull(bar, 330f); s.settle(700); shot("5-month-whole")
                    assertEquals(0f, store.settings.dayShare)
                    val low = 860f - 76f + 9f
                    s.sendPointerEvent(PointerEventType.Press, Offset(200f, low), type = PointerType.Touch); s.settle(30)
                    s.sendPointerEvent(PointerEventType.Release, Offset(200f, low), type = PointerType.Touch); s.settle(700); shot("6-day-back")
                    assertTrue("back: ${store.settings.dayShare}", store.settings.dayShare >= 0.3f)
                    pull(860f - store.settings.dayShare * 796f + 9f, -200f); s.settle(700)
                    assertTrue("up: ${store.settings.dayShare}", store.settings.dayShare > 0.6f)
                    assertEquals(store.settings.dayShare, com.eumeter.eucalendar.core.Shelf(home).load().settings.dayShare)
                } finally { s.close() }
            }
        } finally { System.clearProperty("eucalendar.data"); home.deleteRecursively() }
    }
}
