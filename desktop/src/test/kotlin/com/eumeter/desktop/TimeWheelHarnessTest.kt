package com.eumeter.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HEADLESS HARNESS for the shared recorded-time wheel (EntryTimeField).
 *
 * The picker is a plain absolute selector now — each column SETS its field
 * to whatever the centre row shows at rest, hard ends, no carry, no turn
 * arithmetic. This drives the real composable — LazyColumn, snap fling,
 * settle/agreement logic — with synthetic pointer input, because that glue
 * is where a wheel bug silently records a wrong moment (Jim hit an entry
 * that vanished after a time edit). If the glue misfires, the timestamps
 * emitted here say so.
 */
class TimeWheelHarnessTest {

    private fun drive(drag: (send: (PointerEventType, Offset, Long) -> Unit) -> Unit): List<Long> {
        val t0 = 1_756_600_000_000L // fixed instant
        val applied = mutableListOf<Long>()
        val scene = ImageComposeScene(width = 400, height = 200, density = Density(1f)) {
            MaterialTheme {
                com.eumeter.ui.time.EntryTimeField(
                    timestamp = t0,
                    tzOffsetMin = 0,
                    onApply = { applied += it },
                )
            }
        }
        try {
            var now = 0L
            fun frames(ms: Long) {
                var t = 0L
                while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }
                now += ms
            }
            frames(200) // open, settle at rest
            val atRest = applied.toList()
            drag { ev, pos, dtMs ->
                now += kotlin.math.abs(dtMs)
                if (ev == PointerEventType.Scroll) {
                    // The user's own repro: the MOUSE WHEEL. One notch = one
                    // tooth; a negative dtMs encodes a forward notch here.
                    scene.sendPointerEvent(
                        ev, pos,
                        scrollDelta = Offset(0f, if (dtMs < 0) 1f else -1f),
                        timeMillis = now,
                    )
                } else {
                    scene.sendPointerEvent(ev, pos, timeMillis = now, type = PointerType.Touch)
                }
                scene.render(now * 1_000_000L).close()
            }
            frames(2_500) // let snap/fling settle fully
            println("HARNESS applied deltas at rest=${atRest.map { it - t0 }}")
        } finally {
            scene.close()
        }
        println("HARNESS all deltas=${applied.map { it - 1_756_600_000_000L }}")
        return applied.map { it - t0 }
    }

    /** Headless drag engagement is timing-sensitive: an attempt that never
     *  engaged the list (zero emissions) proves nothing either way, so
     *  drag tests retry on a fresh scene. What the assertions PIN — exact
     *  teeth, no momentum — is judged on the attempt that engaged. */
    private fun engaging(attempt: () -> List<Long>): List<Long> {
        repeat(3) {
            val out = attempt()
            if (out.isNotEmpty()) return out
        }
        return emptyList()
    }

    /** Opening the editor must apply NOTHING — a spurious settle at open
     *  would rewrite the time of every entry merely edited. */
    @Test
    fun `opening the wheel applies nothing`() {
        val deltas = drive { _ -> }
        assertTrue("expected no emissions at rest, got $deltas", deltas.isEmpty())
    }

    /** A slow upward touch drag on the SECONDS gear (rightmost column):
     *  a few teeth forward — the delta must be a small, positive, whole
     *  number of seconds. A wild value here is the vanished-entry bug. */
    @Test
    fun `a small turn on the seconds gear is a few seconds forward`() {
        val x = 400f - 17f
        val deltas = engaging { drive { send ->
            send(PointerEventType.Press, Offset(x, 70f), 0)
            var y = 70f
            // 10px steps: each move is unambiguously past any slop noise,
            // so the synthetic gesture can never dissolve into micro-moves
            // the runtime rounds away (the flaky-run failure mode).
            repeat(15) { send(PointerEventType.Move, Offset(x, y), 25).also { y -= 10f } }
            send(PointerEventType.Release, Offset(x, y), 25)
        } }
        assertTrue("no emission: $deltas", deltas.isNotEmpty())
        val d = deltas.last()
        assertTrue("not whole seconds: $deltas", d % 1_000L == 0L)
        // 150px minus touch slop ≈ 4-5 teeth. More would mean the gear
        // moved further than the finger — the silent-drift bug.
        assertTrue("wrong direction or wild: $deltas", d in 3_000L..6_000L)
    }

    /** A sustained drag on the HOUR wheel moves whole hours — exactly as
     *  far as dragged (t0's hour is 00, the wheel's hard end, so the drag
     *  goes forward). Hour column sits left of colon+minute+colon+second
     *  at the row's right edge. */
    @Test
    fun `a drag on the hour wheel is exact whole hours`() {
        val xSecond = 400f - 17f
        val xMinute = xSecond - 34f - 8f
        val xHour = xMinute - 34f - 8f
        val deltas = engaging { drive { send ->
            // Press at the wheel row's bottom and drag to its top — the
            // whole gesture stays inside the scene (events outside it are
            // not deliverable).
            send(PointerEventType.Press, Offset(xHour, 110f), 0)
            var y = 110f
            repeat(9) { send(PointerEventType.Move, Offset(xHour, y), 25).also { y -= 10f } }
            send(PointerEventType.Release, Offset(xHour, y), 25)
        } }
        assertTrue("no emission: $deltas", deltas.isNotEmpty())
        val d = deltas.last()
        assertTrue("not whole hours: $deltas", d % 3_600_000L == 0L)
        assertTrue("wrong direction or wild: $deltas", d in 1 * 3_600_000L..4 * 3_600_000L)
    }

    /** MOMENTUM IS DEAD (Jim: "just let me move the gears to where they
     *  belong and take it"): a fast flick moves the gear only as far as
     *  the finger dragged, snapped to the nearest tooth — never a lap. */
    @Test
    fun `a flick moves only as far as it was dragged`() {
        val x = 400f - 17f
        val deltas = engaging { drive { send ->
            // Press INSIDE the wheel (its row spans roughly y 25..115 —
            // a press below that lands on the readout and scrolls nothing).
            send(PointerEventType.Press, Offset(x, 110f), 0)
            var y = 110f
            // A fast ~90px flick: well past slop, high velocity. Under the
            // old momentum fling this travelled 15+ teeth; without it the
            // gear can only land within the dragged distance.
            repeat(6) { send(PointerEventType.Move, Offset(x, y), 8).also { y -= 15f } }
            send(PointerEventType.Release, Offset(x, y), 8)
        } }
        assertTrue("no emission after retries: $deltas", deltas.isNotEmpty())
        val d = deltas.last()
        assertTrue("not whole seconds: $deltas", d % 1_000L == 0L)
        // ~90px minus slop ≈ 2-3 teeth. Anything more is momentum.
        assertTrue("momentum crept back: $deltas", d in 1_000L..4_000L)
    }

    /** Two wheel notches on the hour wheel are EXACTLY two hours, one at
     *  a time — never anything hidden in the date. (Forward, because t0's
     *  hour 00 is the hard end; a back-notch there must move nothing,
     *  which `a notch at the hard end does nothing` pins.) */
    @Test
    fun `two scroll notches on the hour wheel are exactly two hours`() {
        val xSecond = 400f - 17f
        val xHour = xSecond - 2 * (34f + 8f)
        val deltas = drive { send ->
            send(PointerEventType.Scroll, Offset(xHour, 70f), -120)
            send(PointerEventType.Scroll, Offset(xHour, 70f), -120)
        }
        // Rapid notches may coalesce into one settle — what is PINNED is
        // where the time ends up: exactly two hours, nothing else.
        assertTrue("no emission: $deltas", deltas.isNotEmpty())
        assertEquals("final value: $deltas", 7_200_000L, deltas.last())
    }

    /** THE WHEELS WRAP, like every standard picker: hour 00 notched
     *  backwards rolls to 23 — and selection is ABSOLUTE, so that means
     *  23:xx of the SAME day (+23 h), exactly as iOS/Android pickers do.
     *  The drift readout is what tells the user so. */
    @Test
    fun `a back-notch at hour 00 wraps to 23 of the same day`() {
        val xSecond = 400f - 17f
        val xHour = xSecond - 2 * (34f + 8f)
        val deltas = drive { send ->
            send(PointerEventType.Scroll, Offset(xHour, 70f), 120)
        }
        assertTrue("no emission: $deltas", deltas.isNotEmpty())
        assertEquals("00 -> 23, same day: $deltas", 23L * 3_600_000L, deltas.last())
    }

    /** THE MONTH-LENGTH REGRESSION (the phantom "14 h" drifts): changing
     *  the month so the DAY wheel's length shrinks (Mar → Feb, 31→28 rows)
     *  must commit exactly the month change and NOTHING else — the day
     *  wheel's relayout is never a user act. */
    @Test
    fun `a month change that shrinks the day wheel commits only the month`() {
        val t0 = 1_772_324_760_000L // 2026-03-01T00:26:00Z
        val applied = mutableListOf<Long>()
        val scene = ImageComposeScene(width = 400, height = 200, density = Density(1f)) {
            MaterialTheme {
                com.eumeter.ui.time.EntryTimeField(
                    timestamp = t0,
                    tzOffsetMin = 0,
                    onApply = { applied += it },
                )
            }
        }
        try {
            var now = 0L
            fun frames(ms: Long) {
                var t = 0L
                while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }
                now += ms
            }
            frames(200)
            val xMonth = 34f + 23f // day column is 34px, month column centre
            scene.sendPointerEvent(
                PointerEventType.Scroll, Offset(xMonth, 70f),
                scrollDelta = Offset(0f, -1f), timeMillis = now, // one notch back: Mar → Feb
            )
            scene.render(now * 1_000_000L).close()
            frames(2_500)
        } finally {
            scene.close()
        }
        assertEquals(
            "Mar 1 → Feb 1, exactly, once: ${applied.map { it - t0 }}",
            listOf(-28L * 86_400_000L), applied.map { it - t0 },
        )
    }

    /** THE ENTRY-SWITCH REGRESSION: one editor slot reused for a different
     *  entry (new timestamp + resetKey) must forget the previous entry
     *  completely — no emission on the switch, and the first notch after
     *  it moves the NEW entry's time, not a stale copy of the old one's. */
    @Test
    fun `switching entries in one slot starts clean`() {
        val tA = 1_756_600_000_000L
        val tB = 1_756_500_000_000L // a different entry, ~28h earlier
        val ts = androidx.compose.runtime.mutableStateOf(tA)
        val key = androidx.compose.runtime.mutableStateOf(1)
        val applied = mutableListOf<Long>()
        val scene = ImageComposeScene(width = 400, height = 200, density = Density(1f)) {
            MaterialTheme {
                com.eumeter.ui.time.EntryTimeField(
                    timestamp = ts.value,
                    tzOffsetMin = 0,
                    onApply = { applied += it },
                    resetKey = key.value,
                )
            }
        }
        try {
            var now = 0L
            fun frames(ms: Long) {
                var t = 0L
                while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }
                now += ms
            }
            frames(300)
            // The slot is handed a DIFFERENT entry.
            ts.value = tB
            key.value = 2
            frames(2_500)
            assertTrue("the switch itself must apply nothing: $applied", applied.isEmpty())
            // First act on the new entry: one hour-notch back.
            val xHour = 400f - 17f - 2 * (34f + 8f)
            scene.sendPointerEvent(
                PointerEventType.Scroll, Offset(xHour, 70f),
                scrollDelta = Offset(0f, -1f), timeMillis = now,
            )
            frames(2_500)
        } finally {
            scene.close()
        }
        assertEquals(
            "notch must move the NEW entry's time: ${applied.map { it - tB }}",
            listOf(-3_600_000L), applied.map { it - tB },
        )
    }

    /** And forward on the minutes gear, for the carry direction. */
    @Test
    fun `scroll notches forward on the minute gear are exact minutes`() {
        val xSecond = 400f - 17f
        val xMinute = xSecond - (34f + 8f)
        val deltas = drive { send ->
            send(PointerEventType.Scroll, Offset(xMinute, 70f), -120)
            send(PointerEventType.Scroll, Offset(xMinute, 70f), -120)
            send(PointerEventType.Scroll, Offset(xMinute, 70f), -120)
        }
        assertTrue("no emission: $deltas", deltas.isNotEmpty())
        assertEquals("final value: $deltas", 180_000L, deltas.last())
    }

    /** The editor with a MOUSE and a keyboard. [act] gets the scene, a send for the mouse and frames to let pass. */
    private fun byMouse(act: (androidx.compose.ui.ImageComposeScene, (PointerEventType, Float, Float) -> Unit, (Long) -> Unit, List<Long>) -> Unit): List<Long> {
        val t0 = 1_756_600_000_000L
        val applied = mutableListOf<Long>()
        val scene = ImageComposeScene(width = 400, height = 200, density = Density(1f)) {
            MaterialTheme { com.eumeter.ui.time.EntryTimeField(timestamp = t0, tzOffsetMin = 0, onApply = { applied += it - t0 }) }
        }
        try {
            var now = 0L
            fun frames(ms: Long) { var t = 0L; while (t < ms) { t += 16; scene.render((now + t) * 1_000_000L).close() }; now += ms }
            frames(200)
            act(scene, { ev, x, y ->
                now += 16
                scene.sendPointerEvent(ev, Offset(x, y), timeMillis = now, type = PointerType.Mouse,
                    buttons = androidx.compose.ui.input.pointer.PointerButtons(isPrimaryPressed = ev != PointerEventType.Release),
                    button = if (ev == PointerEventType.Move) null else androidx.compose.ui.input.pointer.PointerButton.Primary)
                scene.render(now * 1_000_000L).close()
            }, ::frames, applied)
            frames(1_500)
        } finally { scene.close() }
        return applied
    }
    private val xSecond = 400f - 17f
    private val xMinute = xSecond - 34f - 8f
    private val xHour = xMinute - 34f - 8f

    /** HELD WITH THE MOUSE AND DRAGGED (Jim, 2027-01-01): four rows up is four hours, set once, when it is let go. */
    @Test
    fun `the mouse drags the hour wheel exactly as far as it goes, and sets it on letting go`() {
        val got = byMouse { _, send, frames, applied ->
            send(PointerEventType.Press, xHour, 110f)
            for (i in 1..12) send(PointerEventType.Move, xHour, 110f - 10f * i)
            frames(600)
            assertTrue("nothing is set while it is held: $applied", applied.isEmpty())
            send(PointerEventType.Release, xHour, -10f)
        }
        assertEquals("once, four hours", listOf(4 * 3_600_000L), got)
    }

    /** The pointer may leave the wheel and the window: a far value in one drag, and back again. */
    @Test
    fun `a long drag goes on outside the wheel, and a drag back undoes itself`() {
        val far = byMouse { _, send, _, _ ->
            send(PointerEventType.Press, xMinute, 70f)
            for (i in 1..30) send(PointerEventType.Move, xMinute, 70f - 30f * i)
            send(PointerEventType.Release, xMinute, 70f - 900f)
        }
        assertEquals("30 rows, 30 minutes", listOf(30 * 60_000L), far)
        val back = byMouse { _, send, _, _ ->
            send(PointerEventType.Press, xMinute, 70f)
            for (i in 1..10) send(PointerEventType.Move, xMinute, 70f - 30f * i)
            for (i in 9 downTo 0) send(PointerEventType.Move, xMinute, 70f - 30f * i)
            send(PointerEventType.Release, xMinute, 70f)
        }
        assertTrue("back where it was: nothing set, got $back", back.isEmpty())
    }

    /** A click that does not move is still a click: the centre row opens for typing, and what is typed is taken. */
    @Test
    fun `a click on the middle value lets it be typed`() {
        val got = byMouse { scene, send, frames, _ ->
            send(PointerEventType.Press, xMinute, 70f); send(PointerEventType.Release, xMinute, 70f)
            frames(300)
            val toCompose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt").getMethod("toComposeEvent", java.awt.event.KeyEvent::class.java)
            val comp = java.awt.Canvas()
            fun key(id: Int, code: Int, ch: Char) { scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(toCompose.invoke(null, java.awt.event.KeyEvent(comp, id, 0L, 0, code, ch))!!)); frames(32) }
            for (ch in "45") {
                key(java.awt.event.KeyEvent.KEY_PRESSED, ch.code, ch)
                key(java.awt.event.KeyEvent.KEY_TYPED, java.awt.event.KeyEvent.VK_UNDEFINED, ch)
                key(java.awt.event.KeyEvent.KEY_RELEASED, ch.code, ch)
            }
            key(java.awt.event.KeyEvent.KEY_PRESSED, java.awt.event.KeyEvent.VK_ENTER, '\n')
        }
        // (the made-up time is at minute 26)
        assertEquals("26 -> 45", listOf(19 * 60_000L), got)
    }
}
