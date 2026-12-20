package com.eumeter.desktop

import com.eumeter.common.EuApps
import com.eumeter.common.FamilyCalendar
import com.eumeter.desk.FamilyOpen
import com.eumeter.desk.FamilySocket
import com.eumeter.ui.time.GlanceDay
import com.eumeter.ui.time.GlanceEvents
import com.eumeter.ui.time.GlanceLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate

/**
 * EUCALENDAR BESIDE THE GREETING'S CALENDAR, on a computer (Jim,
 * 2026-12-08; docs/EUCALENDAR.md §4). With eucalendar installed here, the
 * card a click on the greeting opens has one row, "Open eucalendar"; while
 * eucalendar is RUNNING it also marks the days that have events and names a
 * clicked day's events, asked of eucalendar's family socket each time and
 * kept nowhere. Not installed and not running: [glance] is null and the card
 * is exactly as it was.
 */
object CalendarLink {
    fun glance(): GlanceEvents? {
        val here = com.eumeter.desk.XdgPaths.socket(EuApps.EUCALENDAR.name).exists() || FamilyOpen.program(EuApps.EUCALENDAR.name) != null
        if (!here) return null
        return GlanceEvents(
            app = EuApps.EUCALENDAR.name,
            month = { year, month ->
                withContext(Dispatchers.IO) {
                    val first = LocalDate.of(year, month + 1, 1)
                    val json = FamilySocket.ask(
                        EuApps.EUCALENDAR,
                        JSONObject().put("op", FamilyCalendar.OP_EVENTS).put("arg", FamilyCalendar.window(first, first.withDayOfMonth(first.lengthOfMonth()))),
                        1_500,
                    )?.takeIf { it.optBoolean("ok") }?.optString(FamilyCalendar.KEY_JSON)?.ifBlank { null }
                    FamilyCalendar.parse(json)?.filterKeys { it.year == year && it.monthValue == month + 1 }
                        ?.mapKeys { it.key.dayOfMonth }
                        ?.mapValues { (_, d) -> GlanceDay(d.rows.map { GlanceLine(it.span, it.title, it.rgb, it.link) }, d.more) }
                }
            },
            // the running eucalendar goes to the day and comes forward; a closed one is started at it
            open = { year, month, day -> FamilyOpen.openAsync(FamilyCalendar.dayLink(LocalDate.of(year, month + 1, day))) },
            openLine = { l -> com.eumeter.common.EuLink.parse(l.link)?.let { FamilyOpen.openAsync(it) } },
        )
    }
}
