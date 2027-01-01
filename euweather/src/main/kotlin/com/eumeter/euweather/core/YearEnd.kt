package com.eumeter.euweather.core

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

// THE LAST DAYS OF A YEAR (Jim, 2027-01-01). The archive runs about five days behind, so thirty years asked for in the
// first week of January come without the end of December; and the past is kept for good. Such a file asks for those
// days ONCE more, when the place is opened from 7 January on, and says in itself that it has.

/** The day from which the archive can have the whole of the year before [today]'s: the lag every other ask keeps to. */
fun yearEndDue(today: LocalDate): Boolean = today.minusDays(6).year == today.year

private const val ASKED = "year_end_asked"

/**
 * The first of the last days of [year] that [json], a kept answer, has no figure for, or null: none is missing, or it
 * has asked already. A column with no figure at all in December was never the archive's to give, and is not waited for.
 */
fun yearEndGap(json: String, year: Int): LocalDate? {
    // told from the words alone for nearly every file: a gap at the end is a column that ends in null, or no such day
    if (json.contains("\"$ASKED\"") || (!Regex("null\\s*]").containsMatchIn(json) && json.contains("\"$year-12-31\""))) return null
    return runCatching {
        val d = JSONObject(json).optJSONObject("daily") ?: return null
        val at = d.getJSONArray("time").let { t -> (0 until t.length()).associateBy { t.getString(it) } }
        val cols = d.keys().asSequence().filter { it != "time" }.mapNotNull { d.optJSONArray(it) }.toList()
        val december = (1..31).map { LocalDate.of(year, 12, it) }
        fun has(a: JSONArray, day: LocalDate) = at["$day"]?.let { it < a.length() && !a.isNull(it) } == true
        cols.mapNotNull { a -> december.lastOrNull { has(a, it) }?.plusDays(1)?.takeIf { it.year == year } }.minOrNull()
    }.getOrNull()
}

/** [kept] with what [later] knows of the days it has no figure for: only its own columns, and never a figure changed. */
fun withYearEnd(kept: String, later: String): String {
    val root = JSONObject(kept); val d = root.getJSONObject("daily"); val time = d.getJSONArray("time")
    val n = JSONObject(later).getJSONObject("daily"); val days = n.getJSONArray("time")
    val at = HashMap<String, Int>().also { m -> for (i in 0 until time.length()) m[time.getString(i)] = i }
    for (i in 0 until days.length()) days.getString(i).let { day -> if (day !in at && (time.length() == 0 || day > time.getString(time.length() - 1))) { at[day] = time.length(); time.put(day) } }
    for (k in d.keys().asSequence().filter { it != "time" }.toList()) {
        val a = d.optJSONArray(k) ?: continue; val b = n.optJSONArray(k)
        while (a.length() < time.length()) a.put(JSONObject.NULL)
        if (b != null) for (i in 0 until minOf(days.length(), b.length())) { val j = at[days.getString(i)] ?: continue; if (a.isNull(j) && !b.isNull(i)) a.put(j, b.get(i)) }
    }
    return root.put(ASKED, true).toString()
}
