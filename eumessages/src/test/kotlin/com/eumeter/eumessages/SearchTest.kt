package com.eumeter.eumessages

import org.junit.Assert.assertEquals
import org.junit.Test

/** The search rule both stores ask (shared/Search.kt); the SQL itself runs against SQLite in the desktop's SearchTest. */
class SearchTest {
    @Test fun wordsAreSplitTrimmedAndOnceEach() {
        assertEquals(listOf("anna", "Tuesday"), Search.words("  anna   Tuesday ANNA "))
        assertEquals(emptyList<String>(), Search.words("   "))
    }

    @Test fun likePatternsTakeWildcardsLiterally() {
        assertEquals("%50\\%%", Search.like("50%"))
        assertEquals("%a\\_b%", Search.like("a_b"))
        assertEquals("%c:\\\\d%", Search.like("c:\\d"))
    }

    @Test fun oneClausePerWordNameCommunityOrMessage() {
        val (sql, args) = Search.convClause(listOf("a", "b"))
        assertEquals(2, Regex("AND \\(title LIKE").findAll(sql).count())
        assertEquals(listOf("%a%", "%a%", "%a%", "%b%", "%b%", "%b%"), args)
        assertEquals("" to emptyList<String>(), Search.convClause(emptyList()))
    }

    @Test fun theLineIsNeededOnlyForWordsTheNameLacks() {
        assertEquals(listOf("dinner"), Search.notInName("Anna Berg", listOf("anna", "dinner")))
        assertEquals(emptyList<String>(), Search.notInName("Anna Berg", listOf("berg")))
    }
}
