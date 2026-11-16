package com.eumeter.app.domain.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserUseFormatTest {
    @Test fun `metric config names the rows it stands for`() {
        assertEquals(BrowserUseFormat.Key("visit", ""), BrowserUseFormat.keyOf("""{"browserUse":"visits"}"""))
        assertEquals(BrowserUseFormat.Key("session", ""), BrowserUseFormat.keyOf("""{"browserUse":"open"}"""))
        assertEquals(BrowserUseFormat.Key("visit", "example.com"), BrowserUseFormat.keyOf("""{"browserUse":"site:example.com"}"""))
        assertNull(BrowserUseFormat.keyOf("""{"phoneUse":"screen"}"""))
        assertNull(BrowserUseFormat.keyOf("""{"browserUse":"site:"}"""))
        for (v in listOf("visits", "downloads", "bookmarks", "open", "blocked", "site:example.com")) {
            val k = BrowserUseFormat.keyOf("""{"browserUse":"$v"}""")!!
            assertEquals(v, BrowserUseFormat.configValue(k.kind, k.site))
        }
    }

    // Exactly what eubrowser/desktop/eumeter_outbox.py wrote from real Firefox history (2026-11-13).
    private val file = """
        kind,site,start,end,tzOffsetMin,tzId,value,url,title
        visit,127.0.0.1,1794609007293,1794609007293,60,Europe/Berlin,,http://127.0.0.1:38471/one.html,"First page, ""quoted""${'"'}
        bookmark,mozilla.org,1794609007424,1794609007424,60,Europe/Berlin,,https://www.mozilla.org/about/,About Us
        visit,example.com,1794609007929,1794609007929,60,Europe/Berlin,,,
        session,,1794609008633,1794609068633,60,Europe/Berlin,,,
        blocked,tracker,1794524400000,1794610799999,60,Europe/Berlin,17,,
    """.trimIndent() + "\n"

    @Test fun `a day file from eubrowser reads row for row`() {
        val e = BrowserUseFormat.parse(file)
        assertEquals(5, e.size)
        assertEquals("First page, \"quoted\"", e[0].title)
        assertEquals("http://127.0.0.1:38471/one.html", e[0].url)
        assertEquals("", e[2].url)                       // the basic level: the site's name alone
        assertEquals(60, e[0].tzOffsetMin); assertEquals("Europe/Berlin", e[0].tzId)
        assertEquals(1L, e[0].value)                     // one visit
        assertEquals(60L, e[3].value)                    // a minute open, in seconds
        assertEquals(17L, e[4].value)                    // Firefox's own count
        assertEquals("2026-11-13", e[0].localDate)
    }

    @Test fun `a metric takes its own rows and each row keeps one identity`() {
        val e = BrowserUseFormat.parse(file)
        val visits = BrowserUseFormat.Key("visit", ""); val oneSite = BrowserUseFormat.Key("visit", "example.com")
        assertEquals(2, e.count { visits.takes(it) })
        assertEquals(1, e.count { oneSite.takes(it) })
        assertFalse(BrowserUseFormat.Key("download", "").takes(e[0]))
        assertTrue(BrowserUseFormat.Key("session", "").takes(e[3]))
        assertEquals(e.size, e.map { it.uid }.toSet().size)
        assertEquals(e[0].uid, BrowserUseFormat.parse(file)[0].uid)
        // two pages of one site opened in the same millisecond are still two rows
        assertNotEquals(e[0].uid, e[0].copy(url = "http://127.0.0.1:38471/two.html").uid)
        assertEquals(BrowserUseFormat.metricUid("visits"), BrowserUseFormat.metricUid("visits"))
    }

    @Test fun `a title with a line break or a comma stays one field`() {
        val text = BrowserUseFormat.HEADER + "\nvisit,a.com,1,1,0,UTC,,https://a.com/x,\"two\nlines, one title\"\nvisit,b.com,2,2,0,UTC,,,\n"
        val e = BrowserUseFormat.parse(text)
        assertEquals(2, e.size)
        assertEquals("two\nlines, one title", e[0].title)
        assertEquals("b.com", e[1].site)
    }

    @Test fun `file names carry the date`() {
        assertEquals("2026-11-13", BrowserUseFormat.dateOfFile(BrowserUseFormat.fileName("2026-11-13")))
        assertNull(BrowserUseFormat.dateOfFile("notes.csv"))
    }
}
