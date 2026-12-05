package com.eumeter.eutube.phone.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerModelTest {
    private val engine = FakeEngine()
    private var now = 1_000L
    private val model = PlayerModel(engine, { now }) { }
    private val ui get() = model.ui

    private fun playing(at: Long = 0) { engine.positionMs = at; model.onPlaying(); model.tick() }

    @Test fun `starts loading with a spinner and nothing to seek`() {
        assertEquals(Phase.LOADING, ui.phase)
        assertTrue(ui.spinner)
        assertFalse(ui.canSeek)
        model.playPause()
        assertTrue(engine.did.isEmpty())
    }

    @Test fun `controls leave by themselves while playing, three seconds after they were shown`() {
        playing()
        assertTrue(ui.controls)
        now += PlayerModel.HIDE_MS - 1; model.tick()
        assertTrue(ui.controls)
        now += 1; model.tick()
        assertFalse(ui.controls)
    }

    @Test fun `tap shows and hides the controls while playing`() {
        playing()
        model.tap(); assertFalse(ui.controls)
        model.tap(); assertTrue(ui.controls)
        now += PlayerModel.HIDE_MS; model.tick()
        assertFalse(ui.controls)
    }

    @Test fun `paused, the controls stay however long and a tap does not hide them`() {
        playing(); model.onPaused()
        now += 60_000; model.tick()
        assertTrue(ui.controls)
        model.tap()
        assertTrue(ui.controls)
    }

    @Test fun `play and pause go to the engine`() {
        playing()
        model.playPause(); model.onPaused()
        model.playPause()
        assertEquals(listOf("pause", "play"), engine.did)
    }

    @Test fun `ended shows the controls and play starts from the beginning`() {
        playing(600_000); model.onEnded()
        assertTrue(ui.controls)
        assertFalse(ui.offersPause)
        model.playPause()
        assertEquals(listOf("seek:0", "play"), engine.did)
    }

    @Test fun `the thirds of the picture`() {
        assertEquals(Zone.BACK, PlayerModel.zone(10f, 300f))
        assertEquals(Zone.MIDDLE, PlayerModel.zone(150f, 300f))
        assertEquals(Zone.FORWARD, PlayerModel.zone(290f, 300f))
        assertEquals(Zone.MIDDLE, PlayerModel.zone(5f, 0f))
    }

    @Test fun `double tap on the right skips ten seconds forward`() {
        playing(30_000)
        model.doubleTap(290f, 300f)
        assertEquals(listOf("seek:40000"), engine.did)
        assertEquals(10, ui.skipped)
        assertEquals(40_000, ui.positionMs)
    }

    @Test fun `double taps in a row add up, then the flash goes`() {
        playing(30_000)
        model.doubleTap(290f, 300f); now += 300
        model.doubleTap(290f, 300f); now += 300
        model.doubleTap(290f, 300f)
        assertEquals(30, ui.skipped)
        assertEquals("seek:60000", engine.did.last())
        now += PlayerModel.SKIP_RUN_MS; model.tick()
        assertEquals(0, ui.skipped)
        model.doubleTap(290f, 300f)
        assertEquals("a new run starts at ten", 10, ui.skipped)
    }

    @Test fun `turning the other way starts a new count`() {
        playing(30_000)
        model.doubleTap(290f, 300f); now += 200
        model.doubleTap(10f, 300f)
        assertEquals(-10, ui.skipped)
        assertEquals("seek:30000", engine.did.last())
    }

    @Test fun `skips stop at the beginning and at the end and say what was really skipped`() {
        playing(4_000)
        model.doubleTap(10f, 300f)
        assertEquals("seek:0", engine.did.last())
        assertEquals(-4, ui.skipped)
        now += 5_000; model.tick()
        engine.positionMs = 597_000; model.tick()
        model.doubleTap(290f, 300f)
        assertEquals("seek:600000", engine.did.last())
        assertEquals(3, ui.skipped)
    }

    @Test fun `double tap in the middle plays or pauses`() {
        playing()
        model.doubleTap(150f, 300f)
        assertEquals(listOf("pause"), engine.did)
    }

    @Test fun `no skipping before the length is known`() {
        engine.durationMs = -1
        model.onPlaying(); model.tick()
        model.doubleTap(290f, 300f)
        assertTrue(engine.did.isEmpty())
    }

    @Test fun `dragging the bar shows where it would go and seeks only when let go`() {
        playing(60_000)
        model.scrubStart()
        model.scrubTo(0.5f)
        assertEquals(300_000L, ui.scrubMs)
        assertEquals(300_000L, ui.shownMs)
        assertTrue(engine.did.isEmpty())
        engine.positionMs = 61_000; model.tick()   // playback goes on underneath
        assertEquals("the readout stays with the finger", 300_000L, ui.shownMs)
        model.scrubEnd()
        assertEquals(listOf("seek:300000"), engine.did)
        assertNull(ui.scrubMs)
    }

    @Test fun `the controls do not leave while the bar is held`() {
        playing()
        model.scrubStart()
        now += 30_000; model.tick()
        assertTrue(ui.controls)
        model.scrubEnd()
        now += PlayerModel.HIDE_MS; model.tick()
        assertFalse(ui.controls)
    }

    @Test fun `the bar cannot be dragged past its ends`() {
        playing()
        model.scrubStart()
        model.scrubTo(1.7f); assertEquals(600_000L, ui.scrubMs)
        model.scrubTo(-0.2f); assertEquals(0L, ui.scrubMs)
    }

    @Test fun `dragging back after the end plays again`() {
        playing(600_000); model.onEnded()
        model.scrubStart(); model.scrubTo(0.25f); model.scrubEnd()
        assertEquals(listOf("seek:150000", "play"), engine.did)
    }

    @Test fun `buffering shows the spinner and still offers pause`() {
        playing(); model.onBuffering()
        assertTrue(ui.spinner)
        assertTrue(ui.offersPause)
        model.onPlaying()
        assertFalse(ui.spinner)
    }

    @Test fun `a failure shows its message with the controls and nothing to seek`() {
        playing(); model.tap()
        model.onFailed("This video is private")
        assertEquals(Phase.FAILED, ui.phase)
        assertEquals("This video is private", ui.error)
        assertTrue(ui.controls)
        assertFalse(ui.canSeek)
        now += 60_000; model.tick()
        assertTrue(ui.controls)
    }

    @Test fun `tick follows the engine and never shows a place past the end`() {
        playing(10_000)
        engine.positionMs = 700_000; engine.bufferedMs = 90_000
        model.tick()
        assertEquals(600_000, ui.positionMs)
        assertEquals(90_000, ui.bufferedMs)
    }

    @Test fun `the clock`() {
        assertEquals("0:00", PlayerModel.clock(0))
        assertEquals("0:07", PlayerModel.clock(7_999))
        assertEquals("12:34", PlayerModel.clock(754_000))
        assertEquals("1:02:03", PlayerModel.clock(3_723_000))
        assertEquals("0:00", PlayerModel.clock(-1))
    }

    @Test fun `the skip label`() {
        assertEquals("+30 s", PlayerModel.skipLabel(30))
        assertEquals("−10 s", PlayerModel.skipLabel(-10))
    }
}
