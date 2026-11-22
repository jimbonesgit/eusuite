package com.eumeter.euclock

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.ui.unit.dp
import com.eumeter.common.FamilyClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WHAT A TILE CARRIES ON ITS FACE (Jim, 2026-11-22: "what good is a panel
 * when nothing is useful unless you click it"): the acts by their words when
 * they fit, by their icons when they don't, the most used kept when even
 * those don't — and a timer's Reset wherever a run is in progress.
 */
class TileActsTest {
    private fun act(word: String, keep: Int, main: Boolean = false) = TileAct(word, Icons.Outlined.PlayArrow, keep, main) {}
    private val running = listOf(act("Pause", 0, main = true), act("Lap", 3), act("Record", 2), act("Reset", 1))

    @Test fun `a wide tile shows every act by its word`() {
        val plan = TileActsPlan.of(running, 260.dp, rows = 1)
        assertTrue(plan.words)
        assertEquals(listOf("Pause", "Lap", "Record", "Reset"), plan.rows.single().map { it.word })
    }

    @Test fun `a tall tile gives the words two rows before it falls back to icons`() {
        val plan = TileActsPlan.of(running, 152.dp, rows = 2)
        assertTrue(plan.words)
        assertEquals(2, plan.rows.size)
        assertEquals(running.map { it.word }, plan.rows.flatten().map { it.word })
    }

    @Test fun `the usual tile shows every act by its icon`() {
        // half a phone's width, one row of acts: the four don't fit by their words, and all do as icons
        val plan = TileActsPlan.of(running, 154.dp, rows = 1)
        assertFalse(plan.words)
        assertEquals(running.map { it.word }, plan.rows.single().map { it.word })
        assertTrue(plan.width <= 154.dp)
    }

    @Test fun `a narrow tile keeps the most used first - start or pause, then Reset, then Record`() {
        assertEquals(listOf("Pause", "Record", "Reset"), TileActsPlan.of(running, 120.dp, rows = 1).rows.single().map { it.word })
        assertEquals(listOf("Pause", "Reset"), TileActsPlan.of(running, 80.dp, rows = 1).rows.single().map { it.word })
        // never nothing: the round button stays even where it is alone
        assertEquals(listOf("Pause"), TileActsPlan.of(running, 30.dp, rows = 1).rows.single().map { it.word })
    }

    @Test fun `a timer in progress always has Reset, and Stop only where eumeter keeps the run`() {
        val going = FamilyClock.Run(startedAt = 1_000, targetMs = 600_000)
        val paused = going.copy(pauseStartedAt = 5_000)
        fun kinds(run: FamilyClock.Run?, eumeter: Boolean) = TimerActs.of(run, eumeter).map { it.kind }
        assertEquals(listOf("toggle"), kinds(null, true))
        assertEquals(listOf("toggle", "extend", "stop", "reset"), kinds(going, true))
        assertEquals(listOf("toggle", "stop", "reset"), kinds(paused, true))
        // eutime alone keeps no timer runs: one way to end it, called what it does
        assertEquals(listOf("toggle", "extend", "reset"), kinds(going, false))
        assertEquals(listOf("toggle", "reset"), kinds(paused, false))
        assertEquals(listOf("off"), kinds(going.copy(finishedAt = 700_000), true))
        assertEquals("Resume", TimerActs.of(paused, false).first().word)
    }

    @Test fun `a metric made in eumeter while the picker is open stands apart to pick`() {
        val before = listOf(FamilyClock.MetricChoice("a", "Reading"))
        val after = before + FamilyClock.MetricChoice("b", "Minutes read", "No tile", FamilyClock.TYPE_NUMERIC)
        assertEquals(listOf("b"), justMade(before.map { it.uid }.toSet(), after).map { it.uid })
        assertTrue(justMade(null, after).isEmpty())
        assertTrue(justMade(before.map { it.uid }.toSet(), before).isEmpty())
    }
}
