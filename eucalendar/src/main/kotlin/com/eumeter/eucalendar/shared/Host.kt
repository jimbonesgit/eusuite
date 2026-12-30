package com.eumeter.eucalendar.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
import com.eumeter.eucalendar.core.Shown
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/**
 * WHAT DIFFERS BETWEEN THE PHONE AND THE COMPUTER, injected (as euweather's
 * and eubooks' Host): every screen and the store are the same files on both;
 * the file chooser, the calendars already on the device and the way to
 * eumeter are each device's own.
 */
interface CalHost {
    /** "phone" or "computer", for the words on screen. */
    val device: String
    /** eucalendar's own folder (Shelf). */
    val dataDir: File

    /** The system's own chooser for one or more calendar files; [onPicked] gets each file's name and text. Nothing is called when the person backs out. */
    fun pickCalendarFiles(onPicked: (List<Pair<String, String>>) -> Unit)

    /** The system's own "save as" for [text] under [suggestedName]; [done] says where it went in words, or null when nothing was written. */
    fun saveCalendarFile(suggestedName: String, text: String, done: (String?) -> Unit)

    fun copy(text: String)

    /** An event's place in whichever map app the person has. False when none took it (a computer has none). */
    fun openMap(place: String): Boolean
    /** One of the device's own events in the app it belongs to. */
    fun openDeviceEvent(row: Shown): Boolean

    /** What a family link opened has been left: back to the app it was tapped in. Windows on a computer stand side by side, so there it is nothing. */
    fun giveBack() = Unit

    /** The calendars already on this device (the phone's calendar provider); null where there is no such thing (the computer). */
    val deviceCalendars: DeviceCalendars?

    /** eumeter (and eutime), as this device reaches them. */
    val eumeter: EumeterSide

    @Composable fun Back(enabled: Boolean, onBack: () -> Unit)
}

/** One calendar of the device's own store, as its app named it. */
data class DeviceCal(val id: String, val name: String, val account: String, val colour: Int)

/**
 * THE CALENDARS ALREADY ON THE PHONE: whatever Google Calendar, Outlook or
 * any other app syncs into Android's calendar store, read where it is.
 * eucalendar has no internet; those apps do the fetching. READ ONLY in v1.
 * Asked for only when the person taps "Show the calendars on this phone".
 */
interface DeviceCalendars {
    fun granted(): Boolean
    /** Android's own question; [done] true when the person said yes. */
    fun ask(done: (Boolean) -> Unit)
    /** Blocking. */
    fun list(): List<DeviceCal>
    /** Blocking: every row of the person's days [from] to [to] (a day ends [dayEnd] minutes after midnight) of the calendars not in [off]. */
    fun rows(from: LocalDate, to: LocalDate, zone: ZoneId, off: Set<String>, order: Int, dayEnd: Int = 0): List<Shown>
}

/** eumeter's alarms and reminders, read through the family seam (phone) or its family socket (computer). All blocking but [open], [askAll] and [remindOne]. */
interface EumeterSide {
    /** eumeter is here and answers. */
    fun present(): Boolean
    /** eumeter is on this device, running or not. */
    fun installed(): Boolean
    /**
     * eumeter's "day change time", minutes after midnight (its context word, eu-common FamilyContext.dayChangeMinute):
     * the calendar's day ends when eumeter's does. Null = eumeter is not saying now (absent, or not started).
     */
    fun dayChange(): Int?
    /** What rings between two moments (eu-common FamilyClock.OP_LIST); null = absent. */
    fun list(fromMs: Long, toMs: Long): FamilyClock.Listing?
    /** One reminder of eumeter's read whole, or an act on it (FamilyClock.OP_REMINDERS); null = eumeter is absent or too old. */
    fun reminders(act: FamilyClock.RemindersAct): FamilyClock.RemindersPage?
    /** An alarm's switch. */
    fun arm(a: FamilyClock.Arm): Boolean
    /** A change to an alarm that exists. */
    fun edit(e: FamilyClock.Edit): Boolean
    /** One of eumeter's rows opened in eumeter itself, when the person asks for that. False when nothing took it. */
    fun open(row: Shown): Boolean
    /** Does the eumeter here take an event's reminder by itself ([hand])? One from before 2026-12-30 takes single ones only ([remindOne]). */
    fun takesSets(): Boolean
    /**
     * Hands eumeter every reminder eucalendar's events ask for, as one set ([itemsText], eu-common
     * FamilyCapture.ReminderSet), with no question: eumeter keeps them in step and its own engine reminds. The answer
     * says which events it reminds of, and whether something new needs the person's yes ([askAll]). [now]: the link of
     * the one event the person asks for. Null = no answer.
     */
    fun hand(itemsText: String, now: String?): FamilyCapture.SetReply?
    /** The same set with eumeter's own question on the screen: which tile, once for all. [done] when it was answered. */
    fun askAll(itemsText: String, now: String?, done: (Boolean) -> Unit)
    /** One reminder by itself, for an eumeter that takes no set. [done] false when it was not taken. */
    fun remindOne(text: String, atMs: Long, link: String, done: (Boolean) -> Unit)
}

/**
 * WHO REMINDS. eucalendar shows no notification of its own and arms nothing (the question put to Jim on
 * 2026-12-14, "Remove it, or keep it as a quiet fallback?": "remove"). An event's reminder stays part of the
 * event and of its file (VALARM); it reaches the person through eumeter, handed over when the event is saved
 * ([EumeterSide.hand], core Handover). One muted line, said where a reminder is set; an event's page says how it
 * stands for that event (EventScreens Reminding).
 */
fun reminderAbout(eumeterHere: Boolean, takesSets: Boolean, device: String): String =
    if (eumeterHere && takesSets) "eumeter reminds you: it is handed the reminder when you save."
    else if (eumeterHere) "eumeter reminds you once you hand it over: $HAND_OVER, on the event's page."
    else "eucalendar does not remind by itself: eumeter does. eumeter is not on this $device, or is not answering, so the reminder is kept with the event and nothing will ring."

/** The button on an event's page while eumeter does not remind of it. */
const val HAND_OVER = "Remind me in eumeter"

val LocalCalHost = staticCompositionLocalOf<CalHost> { error("no host") }
