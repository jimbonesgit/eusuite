package com.eumeter.eureferences

/** Dates as CSL-JSON keeps them, read from what a person types or a file says, and shown the family's way (2026/12/20). */
object CslDate {
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val FULL = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
    private val SEASONS = listOf("spring", "summer", "autumn", "winter")

    /** One date as [year, month, day], months 13 to 16 standing for the seasons; null when it is not one. */
    private fun one(s: String): List<Int>? {
        val t = s.trim()
        Regex("""^(-?\d{1,4})(?:[-/.](\d{1,2})(?:[-/.](\d{1,2})(?:[T ]\d.*)?)?)?$""").find(t)?.let { m ->
            val y = m.groupValues[1].toInt(); val mo = m.groupValues[2].toIntOrNull(); val d = m.groupValues[3].toIntOrNull()
            if (mo == null || mo == 0) return listOf(y)
            if (mo in 21..24) return listOf(y, mo - 8)
            if (mo !in 1..12) return null
            return if (d == null || d == 0) listOf(y, mo) else if (d in 1..31) listOf(y, mo, d) else null
        }
        val words = t.lowercase().split(Regex("""[\s,./-]+""")).filter { it.isNotEmpty() }
        if (words.size !in 2..3) return null
        var y: Int? = null; var mo: Int? = null; var d: Int? = null
        for (w in words) {
            val n = Regex("""^(\d{1,4})(?:st|nd|rd|th)?$""").find(w)?.groupValues?.get(1)?.toInt()
            when {
                n != null && (n > 31 || w.length == 4) && y == null -> y = n
                n != null && n in 1..31 && d == null -> d = n
                w in SEASONS -> mo = 13 + SEASONS.indexOf(w)
                w == "fall" -> mo = 15
                w.length >= 3 && (w.take(3) in MONTHS) && FULL[MONTHS.indexOf(w.take(3))].startsWith(w.trimEnd('.')) || w == "sept" -> mo = MONTHS.indexOf(w.take(3)) + 1
                else -> return null
            }
        }
        if (y == null || mo == null) return null
        return if (d == null) listOf(y, mo) else if (mo <= 12) listOf(y, mo, d) else null
    }

    /** [text] as a CSL date; null when it is empty. What cannot be read as a date is kept as it was said. */
    fun of(text: String): Map<String, Any?>? {
        var t = text.trim(); if (t.isEmpty()) return null
        val about = Regex("""^(?:about|around|approx\.?|circa|ca\.?|c\.|~)\s*(?=\S)|\?$|~$""", RegexOption.IGNORE_CASE)
        val circa = about.containsMatchIn(t); if (circa) t = about.replace(t, "").trim()
        val parts = Regex("""\s+(?:to|until)\s+|\s*(?:–|—|\.\.)\s*|\s+-\s+|\s+/\s+""").split(t).let { p ->
            // 2019-03/2019-05, 2019/2020 (EDTF)
            if (p.size == 1) Regex("""^(\d{4}(?:-\d\d){0,2})/(\d{4}(?:-\d\d){0,2})$""").find(t)?.let { listOf(it.groupValues[1], it.groupValues[2]) } ?: Regex("""^(\d{4})-(\d{4})$""").find(t)?.let { listOf(it.groupValues[1], it.groupValues[2]) } ?: p else p
        }
        val dates = parts.map { one(it) }
        val out = LinkedHashMap<String, Any?>()
        if (parts.size > 2 || dates.any { it == null }) return mapOf("literal" to text.trim())
        out["date-parts"] = dates.map { d -> d!!.map { it.toDouble() } }
        if (circa) out["circa"] = true
        return out
    }

    /** One CSL date's parts, with a season given apart as its month (13 to 16). */
    fun parts(v: Any?): List<List<Int>> {
        val o = Json.obj(v) ?: return emptyList()
        val season = Json.text(o["season"]).let { s -> s.toIntOrNull() ?: (SEASONS.indexOf(s.lowercase()) + 1).takeIf { it > 0 } }
        val l = Json.list(o["date-parts"]).map { p -> Json.list(p).mapNotNull { Json.text(it).trim().toIntOrNull() } }.filter { it.isNotEmpty() }
            .ifEmpty { Json.text(o["raw"]).ifEmpty { Json.text(o["edtf"]) }.let { r -> if (r.isEmpty()) emptyList() else of(r)?.let { if ("raw" in it || "literal" in it) emptyList() else parts(it) } ?: emptyList() } }
        return l.map { p -> if (p.size == 1 && season in 1..4) listOf(p[0], 12 + season!!) else if (p.size >= 2 && p[1] in 21..24) listOf(p[0], p[1] - 8) else p }
    }

    /** As a person reads and types it: 2019, 2019/03, 2019/03/04, spring 2019, "about 1850", two of them with "to". */
    fun show(v: Any?): String {
        val o = Json.obj(v) ?: return ""
        val l = parts(o)
        if (l.isEmpty()) return Json.text(o["literal"]).ifEmpty { Json.text(o["raw"]) }
        fun two(n: Int) = n.toString().padStart(2, '0')
        val s = l.take(2).joinToString(" to ") { d -> when { d.size == 1 || d[1] == 0 -> "${d[0]}"; d[1] in 13..16 -> SEASONS[d[1] - 13] + " ${d[0]}"; d.size == 2 || d[2] == 0 -> "${d[0]}/${two(d[1])}"; else -> "${d[0]}/${two(d[1])}/${two(d[2])}" } }
        return (if (o["circa"].let { it != null && it != false && Json.text(it) != "0" && Json.text(it) != "" }) "about " else "") + s
    }
}
