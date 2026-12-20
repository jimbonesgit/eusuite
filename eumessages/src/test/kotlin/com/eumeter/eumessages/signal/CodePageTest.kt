package com.eumeter.eumessages.signal

import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

/** The page another screen shows Signal's code on (CodePage), asked on this machine only, with a made-up code. */
class CodePageTest {
    private fun get(u: String): Pair<Int, String> {
        val c = URL(u).openConnection() as HttpURLConnection
        val ok = c.responseCode
        return ok to (if (ok < 400) c.inputStream else c.errorStream).bufferedReader().readText()
    }

    @Test fun `the code stands on the page, is replaced, and the linking is said`() {
        var code: String? = null; var linked = false
        val at = "http://" + CodePage.start({ CodePage.Standing(code, linked) }, "127.0.0.1")!!
        try {
            assertTrue(get(at).second.contains("Link a new device"))
            assertEquals("", get("$at/now").second)
            code = "sgnl://linkdevice?uuid=made-up&pub_key=one"
            val one = get("$at/now").second
            assertTrue(one.startsWith("<svg"))
            code = "sgnl://linkdevice?uuid=made-up&pub_key=two"
            assertNotEquals(one, get("$at/now").second)
            linked = true
            assertEquals("linked", get("$at/now").second)
            // without the four digits nothing is told
            val (status, words) = get(at.substringBeforeLast('/') + "/0000")
            assertEquals(404, status); assertFalse(words.contains("sgnl")); assertFalse(words.contains("svg"))
        } finally { CodePage.stop() }
        assertTrue(runCatching { get(at) }.isFailure)
    }
}
