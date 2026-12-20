package com.eumeter.app.family

import android.content.Context
import com.eumeter.common.EuApps
import com.eumeter.common.FamilyCalendar
import com.eumeter.seam.EuSeam
import com.eumeter.ui.time.GlanceDay
import com.eumeter.ui.time.GlanceEvents
import com.eumeter.ui.time.GlanceLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * EUCALENDAR BESIDE THE GREETING'S CALENDAR (Jim, 2026-12-08;
 * docs/EUCALENDAR.md §4). With eucalendar installed, the card a tap on the
 * greeting opens marks the days that have events, names a tapped day's
 * events and has one row, "Open eucalendar".
 *
 * eumeter ASKS eucalendar's door (eu-seam, signature-guarded) for the month
 * on show, each time the card opens, and keeps nothing: no row of the
 * record, no file, no cache. eumeter gains no permission by it; the
 * calendars are eucalendar's to read. Not installed: [glance] is null and the
 * card is exactly as it was.
 */
object CalendarLink {
    fun glance(ctx: Context): GlanceEvents? {
        val app = ctx.applicationContext
        if (!EuSeam.installed(app, EuApps.EUCALENDAR)) return null
        return GlanceEvents(
            app = EuApps.EUCALENDAR.name,
            month = { year, month ->
                withContext(Dispatchers.IO) {
                    val first = LocalDate.of(year, month + 1, 1)
                    val json = EuSeam.call(app, EuApps.EUCALENDAR, FamilyCalendar.OP_EVENTS, FamilyCalendar.window(first, first.withDayOfMonth(first.lengthOfMonth())), timeoutMs = 3_000L)
                        ?.getString(FamilyCalendar.KEY_JSON)
                    days(FamilyCalendar.parse(json), year, month)
                }
            },
            open = { year, month, day -> EuSeam.open(app, FamilyCalendar.dayLink(LocalDate.of(year, month + 1, day))) },
            openLine = { l -> com.eumeter.common.EuLink.parse(l.link)?.let { EuSeam.open(app, it) } },
        )
    }

    /** eucalendar's answer as the glance takes it: the days of that month, by day of the month. */
    fun days(answer: Map<LocalDate, FamilyCalendar.Day>?, year: Int, month: Int): Map<Int, GlanceDay>? =
        answer?.filterKeys { it.year == year && it.monthValue == month + 1 }
            ?.mapKeys { it.key.dayOfMonth }
            ?.mapValues { (_, d) -> GlanceDay(d.rows.map { GlanceLine(it.span, it.title, it.rgb, it.link) }, d.more) }
}
