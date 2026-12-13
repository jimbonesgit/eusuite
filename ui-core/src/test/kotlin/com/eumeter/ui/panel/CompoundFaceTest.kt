package com.eumeter.ui.panel

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.eumeter.ui.model.FillFrom
import com.eumeter.ui.model.TileFill
import com.eumeter.ui.model.TileLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The one rule for a compound tile's body, shared by the tile in the app and the home-screen widget. */
class CompoundFaceTest {
    private val unlit = Color(0xFF202020)
    private val own = Color(0xFF3366CC)
    private val cfg = "{\"colorHex\":\"#3366CC\"}"

    @Test fun `with no look the face is the plain rule it always was`() {
        assertEquals(unlit, compoundFace(null, cfg, satisfied = false, activeThisPeriod = true, unlit = unlit).color)
        assertEquals(own, compoundFace(null, cfg, satisfied = true, activeThisPeriod = true, unlit = unlit).color)
        assertEquals(lerp(unlit, own, 0.30f), compoundFace(null, cfg, satisfied = true, activeThisPeriod = false, unlit = unlit).color)
        assertNull(compoundFace(null, cfg, satisfied = true, activeThisPeriod = true, unlit = unlit).fill)
        // partial illumination off: active or not, nothing between
        val flat = "{\"colorHex\":\"#3366CC\",\"partialIllumination\":false}"
        assertEquals(own, compoundFace(null, flat, satisfied = false, activeThisPeriod = true, unlit = unlit).color)
        assertEquals(unlit, compoundFace(null, flat, satisfied = true, activeThisPeriod = false, unlit = unlit).color)
    }

    @Test fun `a look places the colour between unlit and the tile's own, and carries the bar with the unlit rest`() {
        val look = TileLook(saturation = 0.5f, fill = TileFill(0.25f, FillFrom.BOTTOM))
        val face = compoundFace(look, cfg, satisfied = false, activeThisPeriod = false, unlit = unlit)
        assertEquals(lerp(unlit, own, 0.5f), face.color)
        assertEquals(TileFill(0.25f, FillFrom.BOTTOM), face.fill!!.fill)
        assertEquals(unlit, face.fill!!.rest)
        // a look with a bar only: the colour stays the plain rule's
        val barOnly = compoundFace(TileLook(saturation = null, fill = TileFill(1f, FillFrom.LEFT)), cfg, satisfied = true, activeThisPeriod = true, unlit = unlit)
        assertEquals(own, barOnly.color)
        // a broken config is the family's amber, as on the tile
        assertEquals(com.eumeter.ui.theme.AmberGlow, compoundFace(null, "not json", satisfied = true, activeThisPeriod = true, unlit = unlit).color)
    }
}
