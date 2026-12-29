package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.Translating
import com.eumeter.eumessages.Translating.Item
import com.eumeter.eumessages.Translating.Said
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a conversation does with eumail's answers (a made-up eumail: German is known by "ich", and is shouted in English). */
class TranslatingTest {
    private val asked = ArrayList<Triple<String, String, Boolean>>()
    private val kept = HashMap<Long, String>()
    private var never = ""
    private var offer = false; private var gone = false; private var busy = 0
    private val t = Translating(
        ask = { text, sample, press ->
            asked += Triple(text, sample, press)
            when {
                gone -> null
                never == "de" || "ich" !in sample -> Said("none")
                offer && !press -> Said("offer", "de", "en", "German", "English", toFetch = 34_000_000)
                busy-- > 0 -> Said("busy", "de", "en", "German", "English")
                else -> Said("done", "de", "en", "German", "English", text.uppercase())
            }
        },
        never = { never = it; true }, keep = { id, k -> kept[id] = k }, forget = { kept.clear() }, io = Dispatchers.Unconfined,
    )
    private fun items() = listOf(
        Item(1, "Anna", "Dann komme ich morgen mit dem Zug um neun Uhr und bringe den Kuchen mit", kept[1]),
        Item(2, "Ben", "See you all tomorrow at the station then, I will bring the plan with me", kept[2]),
        Item(3, "Anna", "Ja, gut", kept[3]),
        Item(4, "Anna", "👍", kept[4]),
    )
    private fun shown(id: Long) = items().first { it.id == id }.let { t.shown(id, it.text, it.kept) }
    private fun line(id: Long) = items().first { it.id == id }.let { t.line(id, it.text, it.kept) }

    @Test fun aGermanMessageIsReadInEnglishAndKept() = runBlocking {
        t.consider(items())
        assertEquals("JA, GUT", shown(3)); assertEquals("Translated from German" to "Show original", line(3))
        // the short one was told by its sender's others; Ben's, in the person's own language, is left as it came
        assertTrue(asked.first().second.contains("ich"))
        assertTrue(shown(2).startsWith("See you")); assertNull(line(2)); assertNull(line(4))
        assertTrue("a thumb is not asked about", asked.none { it.first == "👍" })
        t.press(3, items()); assertEquals("Ja, gut", shown(3)); assertEquals("" to "Show translation", line(3))
        t.press(3, items()); assertEquals("JA, GUT", shown(3))
        // opened again: there at once, nothing asked of eumail about it
        asked.clear()
        val again = Translating({ a, b, c -> asked += Triple(a, b, c); Said("none") }, { false }, { _, _ -> }, {}, Dispatchers.Unconfined)
        assertEquals("JA, GUT", items()[2].let { again.shown(3, it.text, it.kept) })
        again.consider(items()); assertTrue(asked.none { it.first == "Ja, gut" })
        // its words were changed by the sender: the old translation is not shown for them
        assertEquals("Nein, ich nicht", again.shown(3, "Nein, ich nicht", kept[3]))
    }

    @Test fun offeredOnceAndPressedForTheWholeConversation() = runBlocking {
        offer = true
        t.consider(items())
        assertEquals("Ja, gut", shown(3)); assertNull("one offer, at the newest", line(1))
        assertEquals("Its files (34 MB) come from Mozilla once." to "Translate to English", line(3))
        busy = 2
        t.press(3, items())
        assertEquals("JA, GUT", shown(3)); assertTrue(shown(1).startsWith("DANN")); assertEquals("Translated from German", line(1)!!.first)
    }

    @Test fun neverGermanPutsEveryOriginalBack() = runBlocking {
        t.consider(items())
        assertTrue(t.never(3, items()[2].text, items()[2].kept))
        assertEquals("de", never); assertEquals("Ja, gut", shown(3)); assertNull(line(3)); assertTrue(kept.isEmpty())
        t.consider(items()); assertEquals("Ja, gut", shown(3))
    }

    @Test fun withNoEumailNothingIsSaid() = runBlocking {
        gone = true
        t.consider(items())
        assertEquals("asked once, not for every message", 1, asked.size); assertNull(line(3)); assertFalse(kept.isNotEmpty())
    }

    @Test fun keptWithItsMessageInTheStore() {
        val dir = java.nio.file.Files.createTempDirectory("eumt").toFile()
        val s = Store(dir)
        try {
            val id = s.ingest(Sources.WHATSAPP, Parsed("t:Anna", "Anna", false, true, listOf(Incoming("Anna", "Ja, gut", 1_000, false)))).conv
            val m = s.page(id, 10).msgs.single()
            s.setTrans(m.id, Translating.write(m.text, Said("done", "de", "en", "German", "English", "Yes, good")))
            assertEquals("Yes, good", s.page(id, 10).msgs.single().let { Translating.read(it.trans, it.text) }!!.text)
            s.forgetTrans("fr"); assertTrue(s.page(id, 10).msgs.single().trans != null)
            s.forgetTrans("de"); assertNull(s.page(id, 10).msgs.single().trans)
        } finally { dir.deleteRecursively() }
    }
}
