package com.eumeter.app.domain.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LayoutFingerprintTest {
    private fun layout(writer: String, idBase: Long, colour: String = "#112233", col: Int = 0): JSONObject =
        JSONObject()
            .put("writerId", writer)
            .put("panels", JSONArray()
                .put(JSONObject().put("id", idBase).put("gridPage", 0).put("gridCol", col).put("gridRow", 0)
                    .put("gridColSpan", 2).put("gridRowSpan", 2).put("displayConfig", "{\"colorHex\":\"$colour\"}")
                    .put("parentPanelId", JSONObject.NULL))
                .put(JSONObject().put("id", idBase + 1).put("gridPage", 0).put("gridCol", 2).put("gridRow", 0)
                    .put("gridColSpan", 2).put("gridRowSpan", 2).put("displayConfig", "{}")
                    .put("parentPanelId", JSONObject.NULL)))
            .put("panelMetrics", JSONArray()
                .put(JSONObject().put("panelId", idBase).put("metricId", 9).put("metricUid", "m1").put("position", 0)))

    @Test fun `same arrangement under different ids is the same fingerprint`() =
        assertEquals(LayoutFingerprint.of(layout("a", 1)), LayoutFingerprint.of(layout("b", 500)))

    @Test fun `a colour change is a different arrangement`() =
        assertNotEquals(LayoutFingerprint.of(layout("a", 1)), LayoutFingerprint.of(layout("a", 1, colour = "#ffffff")))

    @Test fun `a move is a different arrangement`() =
        assertNotEquals(LayoutFingerprint.of(layout("a", 1)), LayoutFingerprint.of(layout("a", 1, col = 4)))
}
