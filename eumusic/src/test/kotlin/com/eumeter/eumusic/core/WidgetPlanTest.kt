package com.eumeter.eumusic.core

import com.eumeter.eumusic.core.WidgetPlan.Card
import com.eumeter.eumusic.core.WidgetPlan.Shape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The widget's layout per size (Jim, 2026-12-27: "just stretched smaller size version"), at the sizes homes give, in dp. */
class WidgetPlanTest {
    /** The family face's own rule for one cell (eu-widget-kit WidgetSize.tile), repeated so these read as a home reports them. */
    private fun plan(w: Int, h: Int, players: Int = 1) =
        WidgetPlan.of(w, h, cell = w < 96 && h < 120 || h < 36 || w < 60, players = players)

    @Test fun `one cell is one button`() {
        assertEquals(Shape.CELL, plan(74, 90, players = 3).shape)
        assertEquals(Shape.CELL, plan(45, 45).shape)
    }

    @Test fun `narrow and tall is a button per player, as many as fit`() {
        assertEquals(WidgetPlan(Shape.COLUMN, 3), plan(74, 200, players = 5))
        assertEquals(WidgetPlan(Shape.COLUMN, 1), plan(140, 400, players = 1))
    }

    @Test fun `a strip is one line, with previous and next only where it is wide`() {
        assertEquals(WidgetPlan(Shape.LINES, 1, art = true, skip = false), plan(160, 45))
        assertEquals(WidgetPlan(Shape.LINES, 1, art = true, skip = true), plan(350, 45, players = 2))
        assertFalse(plan(120, 60).art)
        assertFalse("beside a card too: a narrow line keeps its title", plan(170, 200, players = 2).skip)
    }

    @Test fun `every player has a line before the first becomes a card`() {
        assertEquals(WidgetPlan(Shape.LINES, 3, art = true, skip = true), plan(350, 180, players = 4))
        assertEquals(WidgetPlan(Shape.LINES, 4, Card.BESIDE, art = true, skip = true), plan(350, 250, players = 4))
    }

    @Test fun `with room left the first player is a card, and a larger one where there is more`() {
        assertEquals(Card.STACKED, plan(170, 150).card)
        assertEquals(Card.TALL, plan(170, 200).card)
        assertEquals(Card.BESIDE, plan(350, 100).card)
        assertEquals(Card.BESIDE, plan(350, 200).card)
        assertEquals(Card.TALL, plan(350, 420, players = 2).card)
    }

    @Test fun `nothing takes more than the height, and more height never shows less`() {
        for (w in 40..420 step 7) for (n in 1..9) {
            var before = plan(w, 30, n)
            for (h in 30..640) {
                val now = plan(w, h, n); val at = "$w x $h, $n players: $before then $now"
                assertTrue(at, now.players in 1..n)
                val least = when (now.card) { Card.NONE -> WidgetPlan.LINE; Card.STACKED -> WidgetPlan.STACKED; Card.BESIDE -> WidgetPlan.BESIDE; Card.TALL -> WidgetPlan.TALL }
                if (now.shape == Shape.LINES && now.players > 1) assertTrue(at, least + (now.players - 1) * WidgetPlan.LINE <= WidgetPlan.inside(h))
                if (now.shape == Shape.COLUMN && now.players > 1) assertTrue(at, now.players * WidgetPlan.CELL <= WidgetPlan.inside(h))
                if (now.shape == before.shape) assertTrue(at, now.players >= before.players && now.card >= before.card)
                before = now
            }
        }
    }
}
