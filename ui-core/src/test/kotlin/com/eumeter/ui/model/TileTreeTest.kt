package com.eumeter.ui.model

import com.eumeter.ui.model.TileTree.BAR
import com.eumeter.ui.model.TileTree.COLOUR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** The composer's operations on a tile's channels (TileTree.kt): pure, any depth. */
class TileTreeTest {
    private val fresh = TileSource.Fresh(6.0)
    private val active = TileSource.Active
    private val period = TileSource.PeriodPassed
    private fun new(s: TileSource) = TileCarried.New(s, "x")
    private fun card(vararg p: Int) = TileCarried.Card(p.toList(), "x")

    @Test fun `an untouched tile has colour following the goal and no bar`() {
        assertEquals(TileSource.Goal, TileTree.root(TileChannels.DEFAULT, COLOUR))
        assertNull(TileTree.root(TileChannels.DEFAULT, BAR))
    }

    @Test fun `an ingredient let go on a channel is what the channel follows`() {
        val b = TileTree.drop(TileChannels.DEFAULT, new(fresh), TileDrop.Wire(BAR))
        assertEquals(TileChannel(on = true, follow = fresh), b.fill)
        assertNull("colour was not touched, so it is not written", b.saturation)
    }

    @Test fun `an ingredient let go onto a card makes the two a group, joined as asked`() {
        val b = TileTree.drop(TileChannels.DEFAULT, new(fresh), TileDrop.Onto(listOf(COLOUR)), TileJoin.MEAN)
        assertEquals(TileSource.Mean(listOf(TileSource.Goal, fresh)), b.saturation!!.follow)
    }

    @Test fun `into a group at a place, and deeper`() {
        var b = TileTree.wire(TileChannels.DEFAULT, BAR, TileSource.AllOf(listOf(fresh, active)))
        b = TileTree.drop(b, new(period), TileDrop.Into(listOf(BAR), 1))
        assertEquals(TileSource.AllOf(listOf(fresh, period, active)), b.fill!!.follow)
        b = TileTree.drop(b, new(TileSource.Full), TileDrop.Onto(listOf(BAR, 2)), TileJoin.ANY)
        assertEquals(TileSource.AllOf(listOf(fresh, period, TileSource.AnyOf(listOf(active, TileSource.Full)))), b.fill!!.follow)
        assertEquals(TileSource.Full, TileTree.at(b, listOf(BAR, 2, 1)))
        b = TileTree.drop(b, new(TileSource.GoalMet), TileDrop.Into(listOf(BAR, 2), 0))
        assertEquals(TileSource.GoalMet, TileTree.at(b, listOf(BAR, 2, 0)))
    }

    @Test fun `a card carried within its group lands where the line showed`() {
        val start = TileTree.wire(TileChannels.DEFAULT, BAR, TileSource.AllOf(listOf(fresh, active, period)))
        // Index is among the ingredients as they are before the move.
        assertEquals(TileSource.AllOf(listOf(active, period, fresh)), TileTree.drop(start, card(BAR, 0), TileDrop.Into(listOf(BAR), 3)).fill!!.follow)
        assertEquals(TileSource.AllOf(listOf(period, fresh, active)), TileTree.drop(start, card(BAR, 2), TileDrop.Into(listOf(BAR), 0)).fill!!.follow)
        assertEquals("to where it stands changes nothing", start, TileTree.drop(start, card(BAR, 1), TileDrop.Into(listOf(BAR), 1)))
        assertEquals(start, TileTree.drop(start, card(BAR, 1), TileDrop.Into(listOf(BAR), 2)))
    }

    @Test fun `a card carried to the other channel leaves the first and keeps its numbers`() {
        val start = TileTree.wire(TileTree.wire(TileChannels.DEFAULT, COLOUR, TileSource.AnyOf(listOf(fresh, active))), BAR, period)
        val b = TileTree.drop(start, card(COLOUR, 0), TileDrop.Onto(listOf(BAR)), TileJoin.TIMES)
        assertEquals("a group left with one ingredient is that ingredient", active, b.saturation!!.follow)
        assertEquals(TileSource.Times(listOf(period, fresh)), b.fill!!.follow)
    }

    @Test fun `the only card of a channel carried away switches the channel off`() {
        val start = TileTree.wire(TileChannels.DEFAULT, BAR, fresh)
        val out = TileTree.drop(start, card(BAR), TileDrop.Out)
        assertEquals("a tile put back is a tile never touched", TileChannels.DEFAULT, out)
        val moved = TileTree.drop(start, card(BAR), TileDrop.Wire(COLOUR))
        assertEquals(fresh, moved.saturation!!.follow)
        assertNull(TileTree.root(moved, BAR))
        val colourOff = TileTree.drop(TileChannels.DEFAULT, card(COLOUR), TileDrop.Out)
        assertEquals(false, colourOff.saturation!!.on)
    }

    @Test fun `a card cannot be put into itself, and a drop that cannot be made changes nothing`() {
        val start = TileTree.wire(TileChannels.DEFAULT, BAR, TileSource.AllOf(listOf(TileSource.AnyOf(listOf(fresh, active)), period)))
        assertSame(start, TileTree.drop(start, card(BAR, 0), TileDrop.Into(listOf(BAR, 0), 1)))
        assertSame(start, TileTree.drop(start, card(BAR, 0), TileDrop.Onto(listOf(BAR, 0, 1))))
        assertSame(start, TileTree.drop(start, card(BAR, 7), TileDrop.Out))
        assertSame(start, TileTree.drop(start, new(fresh), TileDrop.Into(listOf(BAR, 1), 0)))
    }

    @Test fun `turned round is a mark on the card, not a level`() {
        val turned = TileSource.Reversed(TileSource.AllOf(listOf(fresh, TileSource.Reversed(period))))
        var b = TileTree.wire(TileChannels.DEFAULT, BAR, turned)
        assertEquals(TileSource.Reversed(period), TileTree.at(b, listOf(BAR, 1)))
        b = TileTree.turn(b, listOf(BAR, 1))
        assertEquals(TileSource.Reversed(TileSource.AllOf(listOf(fresh, period))), b.fill!!.follow)
        b = TileTree.turn(b, listOf(BAR))
        assertEquals(TileSource.AllOf(listOf(fresh, period)), b.fill!!.follow)
        // Taking one of two out of a turned group leaves the other, turned.
        val one = TileTree.remove(TileTree.wire(TileChannels.DEFAULT, BAR, turned), listOf(BAR, 0))
        assertEquals(period, one.fill!!.follow)
    }

    @Test fun `replace, rejoin, switch`() {
        var b = TileTree.wire(TileChannels.DEFAULT, BAR, TileSource.AllOf(listOf(fresh, active)))
        b = TileTree.replace(b, listOf(BAR, 0), TileSource.Fresh(12.0))
        b = TileTree.rejoin(b, listOf(BAR), TileJoin.ANY)
        assertEquals(TileSource.AnyOf(listOf(TileSource.Fresh(12.0), active)), b.fill!!.follow)
        val off = TileTree.switch(b, BAR, false)
        assertNull(TileTree.root(off, BAR))
        assertEquals("what it followed is kept for when it is switched on again", b, TileTree.switch(off, BAR, true))
        assertEquals("an edit elsewhere does not forget it either", b.fill!!.follow,
            TileTree.wire(off, COLOUR, period).fill!!.follow)
    }

    @Test fun `where the pointer would land`() {
        val zones = listOf(TileZone(COLOUR, 0f, 0f, 300f, 100f), TileZone(BAR, 0f, 110f, 300f, 400f))
        val boxes = listOf(
            TileBox(listOf(COLOUR), 10f, 40f, 290f, 90f, isGroup = false, inGroup = false),
            TileBox(listOf(BAR), 10f, 150f, 290f, 390f, isGroup = true, inGroup = false),
            TileBox(listOf(BAR, 0), 20f, 190f, 280f, 250f, isGroup = false, inGroup = true),
            TileBox(listOf(BAR, 1), 20f, 260f, 280f, 320f, isGroup = false, inGroup = true),
        )
        fun at(x: Float, y: Float, from: TilePath? = null) = resolveTileDrop(boxes, zones, x, y, from)
        assertEquals(TileDrop.Wire(COLOUR), at(150f, 20f))
        assertEquals(TileDrop.Onto(listOf(COLOUR)), at(150f, 60f))
        assertEquals(TileDrop.Wire(BAR), at(150f, 120f))
        assertEquals(TileDrop.Into(listOf(BAR), 0), at(150f, 170f))
        assertEquals(TileDrop.Into(listOf(BAR), 2), at(150f, 380f))
        assertEquals(TileDrop.Into(listOf(BAR), 0), at(150f, 195f))
        assertEquals(TileDrop.Onto(listOf(BAR, 0)), at(150f, 220f))
        assertEquals(TileDrop.Into(listOf(BAR), 1), at(150f, 247f))
        assertEquals(TileDrop.Into(listOf(BAR), 2), at(150f, 315f))
        assertNull("a new ingredient over nothing lands nowhere", at(150f, 500f))
        assertEquals("a card over nothing is taken off", TileDrop.Out, at(150f, 500f, listOf(BAR, 0)))
        assertNull("over itself", at(150f, 220f, listOf(BAR, 0)))
        assertNull("a group over its own ingredient", at(150f, 220f, listOf(BAR)))
    }

    @Test fun `what the composer writes reads back the same`() {
        var b = TileTree.drop(TileChannels.DEFAULT, new(fresh), TileDrop.Wire(BAR))
        b = TileTree.drop(b, new(TileSource.Of("uid-1", TileSource.GoalMet)), TileDrop.Onto(listOf(BAR)), TileJoin.ANY)
        b = TileTree.turn(b, listOf(BAR, 1))
        assertEquals(b, TileChannels.of(TileChannels.write("{}", b)))
    }
}
