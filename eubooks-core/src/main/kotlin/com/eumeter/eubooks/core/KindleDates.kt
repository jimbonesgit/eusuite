package com.eumeter.eubooks.core

/**
 * KINDLE'S OWN DATE OF A HIGHLIGHT, read from the words a Kindle writes ("Added on Monday, 2 November 2026 10:11:12",
 * in the Kindle's own language). Only My Clippings carries one; the apps' exports and Kindle's website give none.
 *
 * A Kindle writes no time zone, so the clock time it names is taken as it stands (as if UTC): good for putting
 * highlights in the order they were made and for showing the day, not for comparing with a clock elsewhere.
 * The stored row keeps the words as they came ([Annotation.made]) and this reading of them ([Annotation.madeAt]).
 */
object KindleDates {
    private fun year(vararg names: String): Map<String, Int> = buildMap { names.forEachIndexed { i, n -> for (one in n.split('/')) put(one, i + 1) } }
    /** The months as Kindles write them out, in the languages a Kindle speaks with words for its months. */
    private val MONTHS: Map<String, Int> = buildMap {
        fun put(vararg names: String) = putAll(year(*names))
        put("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        put("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september", "oktober", "november", "dezember")
        put("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
        put("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre/setiembre", "octubre", "noviembre", "diciembre")
        put("gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre")
        put("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro")
        put("januari", "februari", "maart", "april", "mei", "juni", "juli", "augustus", "september", "oktober", "november", "december")
    }
    /** Shortened, as some older Kindles write them; looked at only when no month is written out. */
    private val SHORT = year("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep/sept", "oct", "nov", "dec")
    private val CJK = Regex("""(\d{4})\s*年\s*(\d{1,2})\s*月\s*(\d{1,2})\s*日""")
    private val ISO = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val YEAR = Regex("""\b(19|20)\d{2}\b""")
    private val TIME = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)?""")
    private val WORD = Regex("""[\p{L}]+""")
    private val DAY = Regex("""(?<![\d:])(\d{1,2})(?![\d:])""")

    /** Milliseconds since 1970 of the date and time [text] names, or 0 when it names none that can be read. */
    fun parse(text: String): Long {
        if (text.isBlank()) return 0
        val t = text.lowercase()
        val time = TIME.find(t)
        var hour = time?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val minute = time?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val second = time?.groupValues?.get(3)?.toIntOrNull() ?: 0
        val half = time?.groupValues?.get(4).orEmpty()
        val pm = half.startsWith("p") || "午後" in t || "下午" in t
        val am = half.startsWith("a") || "午前" in t || "上午" in t
        if (pm && hour < 12) hour += 12
        if (am && hour == 12) hour = 0
        val y: Int; val m: Int; val d: Int
        val cjk = CJK.find(t); val iso = ISO.find(t)
        if (cjk != null) { y = cjk.groupValues[1].toInt(); m = cjk.groupValues[2].toInt(); d = cjk.groupValues[3].toInt() }
        else if (iso != null) { y = iso.groupValues[1].toInt(); m = iso.groupValues[2].toInt(); d = iso.groupValues[3].toInt() }
        else {
            val year = YEAR.find(t) ?: return 0
            y = year.value.toInt()
            val words = WORD.findAll(t).map { it.value }.toList()
            m = words.firstNotNullOfOrNull { MONTHS[it] } ?: words.firstNotNullOfOrNull { SHORT[it] } ?: return 0
            // the day: a number of one or two digits that is neither the year nor part of the time
            val rest = StringBuilder(t)
            for (r in listOfNotNull(year.range, time?.range).sortedByDescending { it.first }) rest.replace(r.first, r.last + 1, " ")
            d = DAY.findAll(rest).map { it.groupValues[1].toInt() }.firstOrNull { it in 1..31 } ?: return 0
        }
        if (m !in 1..12 || d !in 1..31 || hour > 23 || minute > 59 || second > 59) return 0
        return (days(y, m, d) * 86_400L + hour * 3600L + minute * 60L + second) * 1000L
    }

    /** Days from 1970-01-01 to the given day of the Gregorian calendar. */
    private fun days(y: Int, m: Int, d: Int): Long {
        val yy = if (m <= 2) y - 1 else y
        val era = (if (yy >= 0) yy else yy - 399) / 400
        val yoe = yy - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }
}

/**
 * WHERE A ROW CAME FROM, in a person's words. [Annotation.source] holds "eubooks" for what was made here and, for
 * what came from Kindle, which of Kindle's doors it came through.
 */
object KindleSource {
    /** True for every row that came from Kindle, whichever way. */
    fun isKindle(source: String): Boolean = source.startsWith("kindle")

    /** "Kindle e-reader", "Kindle app", "Kindle website"…; null for a row made in eubooks. */
    fun words(source: String): String? = when (source) {
        MyClippings.SOURCE -> "Kindle e-reader"
        KindleNotebook.SOURCE -> "Kindle app"
        KindleWebNotebook.SOURCE -> "Kindle website"
        KindleCsv.SOURCE -> "Kindle e-reader's notes file"
        KindleQuote.SOURCE -> "Shared from Kindle"
        else -> if (isKindle(source)) "Kindle" else null
    }
}
