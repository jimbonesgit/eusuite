package com.eumeter.ui.widget

import com.eumeter.app.domain.sync.BrowserUseFormat
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A website tile that counts visits (Jim, 2026-11-14). */
class WidgetVisitsTest {
    @Test fun `a link's site is named the way eubrowser files its visits`() {
        assertEquals("example.com", siteOf("https://www.example.com/a/b?c=d#e"))
        assertEquals("example.com", siteOf("example.com"))
        assertEquals("sub.example.co.uk", siteOf("http://user@Sub.Example.co.uk:8080/x"))
        assertEquals("", siteOf("mailto:someone@example.com"))
        assertEquals("", siteOf("gnome-terminal --window"))
        assertEquals("", siteOf("localhost"))
        assertEquals("", siteOf(""))
    }

    @Test fun `counting is ordinary metric config - the browser-use key and the usual reset keys`() {
        val base = JSONObject().put("drawerUid", "d1").toString()
        fun cfg(v: String) = JSONObject(WidgetSpec(WidgetKind.WEB, url = "https://www.example.com/x", visits = v).toConfig(base))

        val day = cfg(VISITS_DAY)
        assertEquals(BrowserUseFormat.Key("visit", "example.com"), BrowserUseFormat.keyOf(day.toString()))
        assertEquals("fixed", day.getString("resetMode")); assertFalse(day.has("periodHours"))
        assertEquals("d1", day.getString("drawerUid"))                       // filing untouched

        val week = cfg(VISITS_WEEK); assertEquals("rolling", week.getString("resetMode")); assertEquals(168, week.getInt("periodHours"))
        val month = cfg(VISITS_MONTH); assertEquals(720, month.getInt("periodHours"))
        val all = cfg(VISITS_ALL); assertEquals("never", all.getString("resetMode"))

        for (v in listOf(VISITS_DAY, VISITS_WEEK, VISITS_MONTH, VISITS_ALL)) assertEquals(v, WidgetSpec.parse(cfg(v).toString())!!.visits)

        // switched off again: every trace of it leaves the config, nothing else does
        val off = JSONObject(WidgetSpec.parse(week.toString())!!.copy(visits = "").toConfig(week.toString()))
        assertFalse(off.has(BrowserUseFormat.CONFIG_KEY)); assertFalse(off.has("resetMode")); assertFalse(off.has("periodHours"))
        assertEquals("d1", off.getString("drawerUid")); assertEquals("", WidgetSpec.parse(off.toString())!!.visits)
    }

    @Test fun `a tile with no site cannot count, and an ordinary widget is left alone`() {
        val cmd = JSONObject(WidgetSpec(WidgetKind.APP, desktopTarget = "gnome-terminal", visits = VISITS_DAY).toConfig())
        assertFalse(cmd.has(BrowserUseFormat.CONFIG_KEY))
        val plain = JSONObject(WidgetSpec(WidgetKind.WEB, url = "https://example.com").toConfig())
        assertFalse(plain.has(BrowserUseFormat.CONFIG_KEY)); assertFalse(plain.has("resetMode"))
        // a desktop web target counts too
        assertTrue(JSONObject(WidgetSpec(WidgetKind.BROWSER, desktopTarget = "https://news.example.org", visits = VISITS_ALL).toConfig()).has(BrowserUseFormat.CONFIG_KEY))
    }
}
