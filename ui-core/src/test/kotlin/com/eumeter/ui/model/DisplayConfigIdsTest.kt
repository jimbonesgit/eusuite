package com.eumeter.ui.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** A compound's rule must name the SAME metrics on every device. */
class DisplayConfigIdsTest {

    @Test
    fun `rule leaves and goal nodes are rewritten through the layout's pairs`() {
        val pairs = JSONArray()
            .put(JSONObject().put("panelId", 1).put("metricId", 11).put("metricUid", "a"))
            .put(JSONObject().put("panelId", 1).put("metricId", 12).put("metricUid", "b"))
        val map = DisplayConfigIds.mapOf(pairs) { uid -> mapOf("a" to 501L, "b" to 502L)[uid] }
        assertEquals(mapOf(11L to 501L, 12L to 502L), map)

        val cfg = JSONObject()
            .put("colorHex", "#FF0000")
            .put("satisfactionRule", SatRule.Group(true, listOf(SatRule.Leaf(11), SatRule.Leaf(12))).toJson())
            .put("panelGoalExpr", JSONObject()
                .put("op", "and")
                .put("children", JSONArray()
                    .put(JSONObject().put("op", "constituentSat").put("metricId", 11))
                    .put(JSONObject().put("op", "rawCheck").put("metricId", 12)
                        .put("check", JSONObject().put("op", "constituentSat").put("metricId", 11)))))
            .toString()
        val out = JSONObject(DisplayConfigIds.remap(cfg, map))
        val rule = SatRule.fromJson(out.getJSONObject("satisfactionRule")) as SatRule.Group
        assertEquals(listOf(501L, 502L), rule.children.map { (it as SatRule.Leaf).metricId })
        val goal = out.getJSONObject("panelGoalExpr").getJSONArray("children")
        assertEquals(501L, goal.getJSONObject(0).getLong("metricId"))
        assertEquals(502L, goal.getJSONObject(1).getLong("metricId"))
        assertEquals(501L, goal.getJSONObject(1).getJSONObject("check").getLong("metricId"))
        assertEquals("#FF0000", out.getString("colorHex"))
    }

    @Test
    fun `unknown ids and configs without rules are left exactly as they were`() {
        val cfg = JSONObject().put("satisfactionRule", SatRule.Leaf(99).toJson()).toString()
        assertSame(cfg, DisplayConfigIds.remap(cfg, mapOf(1L to 2L)))
        val plain = "{\"colorHex\":\"#000000\"}"
        assertSame(plain, DisplayConfigIds.remap(plain, mapOf(1L to 2L)))
    }
}
