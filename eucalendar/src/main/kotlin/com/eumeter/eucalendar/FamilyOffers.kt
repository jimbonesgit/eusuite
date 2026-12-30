package com.eumeter.eucalendar

import android.content.Context
import android.os.Bundle
import com.eumeter.common.FamilyCalendar
import com.eumeter.common.FamilyCapture
import com.eumeter.eucalendar.core.Agenda
import com.eumeter.eucalendar.core.Handover
import com.eumeter.eucalendar.core.Shelf
import com.eumeter.seam.EuOffers
import com.eumeter.seam.EuTriggers
import java.time.ZoneId

/**
 * WHAT EUCALENDAR OFFERS THE FAMILY on the phone (eu-seam):
 *  - `events` (eu-common FamilyCalendar.OP_EVENTS; arg = "from..to", local
 *    dates, at most 62 days): each day's events, for the calendar that drops
 *    down from eumeter's top bar. Answered to EUMETER ALONE (Android names
 *    the caller; it must be signed as this app is), and only while
 *    Settings › With eumeter › "Show my events in eumeter's calendar" is on.
 *    A window, shown and never kept by eumeter (EuOffers' window exception).
 *  - `reminders-wanted` (eu-common FamilyCapture.OP_WANTED): the reminders of the person's own events as they are now
 *    (core Handover), the same set eucalendar hands eumeter when it starts. To eumeter alone, which asks only once it
 *    has been handed one. A calendar that cannot be read answers nothing: its events are unknown, not gone.
 *
 * Read from the plain files each time, so it answers with no screen open.
 * The phone's own calendars are in the answer only when the person has asked
 * eucalendar to show them. eumeter's own alarms and reminders are never
 * handed back to it.
 */
class FamilyOffers : EuOffers {
    override fun offers(ctx: Context): List<String> =
        listOf(FamilyCapture.OP_WANTED) + if (runCatching { Shelf(shelfDir(ctx)).load().settings.lendToEumeter }.getOrDefault(false)) listOf(FamilyCalendar.OP_EVENTS) else emptyList()

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?): Bundle? = null

    override fun answer(ctx: Context, method: String, arg: String?, extras: Bundle?, caller: String?): Bundle? {
        if (method != FamilyCalendar.OP_EVENTS && method != FamilyCapture.OP_WANTED) return null
        if (!FamilyCalendar.mayAsk(caller) || !EuTriggers.signedAlike(ctx, caller)) return null
        if (method == FamilyCapture.OP_WANTED) return runCatching { wanted(Shelf(shelfDir(ctx))) }.getOrNull()
        val (from, to) = FamilyCalendar.parseWindow(arg) ?: return null
        val shelf = Shelf(shelfDir(ctx))
        val state = shelf.load()
        if (!state.settings.lendToEumeter) return null
        val zone = ZoneId.systemDefault()
        // THE DAYS ARE THE PERSON'S, and the asker is eumeter: its own day change, as it says it now (so the two
        // agree even before eucalendar has ever been opened), else what was last heard, else eucalendar's own
        val dayEnd = eumeterDayChange(ctx) ?: state.settings.dayEndMinute
        val rows = ArrayList(Agenda.shelfRows(state.calendars, { shelf.read(it).events }, from, to, zone, dayEnd))
        if (state.settings.device) {
            val dev = PhoneCalendars(ctx.applicationContext, ask = null)
            if (dev.granted()) runCatching { rows += dev.rows(from, to, zone, state.settings.deviceOff, state.calendars.size, dayEnd) }
        }
        return Bundle().apply { putString(FamilyCalendar.KEY_JSON, FamilyCalendar.toJson(Agenda.glance(rows, from, to, zone))) }
    }

    private fun wanted(shelf: Shelf): Bundle? {
        val own = shelf.load().calendars.filter { it.kind == Shelf.Kind.OWN }.map { it.id to shelf.read(it.id) }
        if (own.any { it.second.unreadable }) return null
        val items = Handover.items(own.map { it.first to it.second.events }, System.currentTimeMillis(), ZoneId.systemDefault())
        return Bundle().apply { putString(FamilyCapture.KEY_ITEMS, FamilyCapture.ReminderSet(items).itemsText()) }
    }
}
