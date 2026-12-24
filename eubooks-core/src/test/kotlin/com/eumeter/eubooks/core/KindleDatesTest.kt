package com.eumeter.eubooks.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kindle's own date of a highlight, and where a row came from: what "All highlights" shows and sorts by
 * (docs/EUBOOKS.md, "What a Kindle highlight's row keeps").
 */
class KindleDatesTest {
    /** 2026-11-02 10:11:12, the clock time as it stands. */
    private val at = 1_793_614_272_000L

    @Test fun theDateIsReadInTheKindlesOwnLanguage() {
        assertEquals("the figure this test holds everything against", 1_793_614_272_000L, java.time.LocalDateTime.of(2026, 11, 2, 10, 11, 12).toEpochSecond(java.time.ZoneOffset.UTC) * 1000)
        for (words in listOf(
            "Added on Monday, 2 November 2026 10:11:12",
            "Added on Monday, November 2, 2026 10:11:12 AM",
            "Hinzugefügt am Montag, 2. November 2026 10:11:12",
            "Ajouté le lundi 2 novembre 2026 10:11:12",
            "Añadido el lunes, 2 de noviembre de 2026 10:11:12",
            "Aggiunto in data lunedì 2 novembre 2026 10:11:12",
            "Adicionado: segunda-feira, 2 de novembro de 2026 10:11:12",
            "Toegevoegd op maandag 2 november 2026 10:11:12",
            "作成日: 2026年11月2日月曜日 10:11:12",
            "添加于 2026年11月2日星期一 上午10:11:12",
            "Added on Mon, 2 Nov 2026 10:11:12",
            "2026-11-02 10:11:12",
        )) assertEquals(words, at, KindleDates.parse(words))
        assertEquals("the afternoon", at + 12 * 3600_000L, KindleDates.parse("Added on Monday, November 2, 2026 10:11:12 PM"))
        assertEquals("the afternoon, in Japanese", at + 12 * 3600_000L, KindleDates.parse("作成日: 2026年11月2日月曜日 午後10:11:12"))
        assertEquals("midnight is 0, not 12", at - 10 * 3600_000L - 11 * 60_000L - 12_000L, KindleDates.parse("Added on Monday, November 2, 2026 12:00:00 AM"))
        assertEquals("a day without a time is its first moment", at - 10 * 3600_000L - 11 * 60_000L - 12_000L, KindleDates.parse("Added on Monday, 2 November 2026"))
        // what names no date is no date: never a guess
        for (none in listOf("", "Added on", "Location 31-32", "page 12", "02/11/2026 10:11:12", "Added on Monday 10:11:12")) assertEquals(none, 0L, KindleDates.parse(none))
    }

    @Test fun aKindleRowKeepsItsSourceItsDateAndItsPlaceInKindle() {
        val text = BookText(listOf("Emma Woodhouse, handsome, clever, and rich, with a comfortable home and happy disposition, seemed to unite some of the best blessings of existence."))
        val clip = MyClippings.parse("Emma (Jane Austen)\r\n- Your Highlight on page 3 | Location 31-32 | Added on Monday, 2 November 2026 10:11:12\r\n\r\n" +
            "Emma Woodhouse, handsome, clever, and rich\r\n==========\r\n").single()
        val row = Placer.place(text, clip, "book1", "w", 5).single()
        assertEquals("kindle-clippings", row.source)
        assertEquals("Kindle e-reader", KindleSource.words(row.source))
        assertTrue(KindleSource.isKindle(row.source))
        assertEquals("Added on Monday, 2 November 2026 10:11:12", row.made)
        assertEquals(at, row.madeAt)
        assertEquals("3", row.kindlePage)
        assertEquals("31-32", row.kindleLocation)
        // written and read again, the same
        val again = Annotation.fromJson(JSONObject(row.toJson().toString()))
        assertEquals(row, again)
        // a row made here says so, and has no Kindle date
        val own = Annotation("u", "book1", Kind.HIGHLIGHT, null, Placement.PLACED, updatedAt = 9)
        assertNull(KindleSource.words(own.source)); assertEquals(0L, own.madeAt)
    }

    @Test fun aRowWrittenBeforeTheDateWasKeptAsAMomentStillHasIt() {
        // as eubooks wrote it until 2026-12-24: Kindle's words, no madeAt
        val old = JSONObject().put("uid", "u1").put("book", "b").put("kind", "HIGHLIGHT").put("anchor", JSONObject.NULL).put("placement", "UNPLACED")
            .put("quote", "words").put("source", "kindle-clippings").put("made", "Added on Monday, 2 November 2026 10:11:12").put("updatedAt", 7)
        val row = Annotation.fromJson(old)
        assertEquals(at, row.madeAt)
        assertEquals("the words stay as they came", "Added on Monday, 2 November 2026 10:11:12", row.made)
        // an app's export gave no date: none is made up
        assertEquals(0L, Annotation.fromJson(JSONObject(old.toString()).put("made", "").put("source", "kindle-notebook")).madeAt)
        assertEquals("Kindle app", KindleSource.words("kindle-notebook"))
        assertEquals("Kindle website", KindleSource.words("kindle-web"))
    }

    @Test fun theDateComesWithALaterFileFromTheEReader() {
        // the app's export first (no date), then the e-reader's My Clippings with the same highlight: one highlight, with the date
        val app = KindleClip(Kind.HIGHLIGHT, "Emma Woodhouse, handsome, clever, and rich", colour = "yellow", locStart = 31, source = KindleNotebook.SOURCE, seq = 0, maybeCut = true)
        val reader = KindleClip(Kind.HIGHLIGHT, "Emma Woodhouse, handsome, clever, and rich", locStart = 31, locEnd = 32, added = "Added on Monday, 2 November 2026 10:11:12", source = MyClippings.SOURCE, seq = 1)
        val merged = KindleImport.combine(listOf(KindleBook("Emma", "Jane Austen", listOf(app)), KindleBook("Emma", "Jane Austen", listOf(reader))))
        val one = merged.single().clips.single()
        assertEquals("yellow", one.colour); assertEquals("Added on Monday, 2 November 2026 10:11:12", one.added)
    }
}
