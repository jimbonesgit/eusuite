package com.eumeter.eucalendar.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import com.eumeter.common.FamilyClock
import com.eumeter.eucalendar.core.Shown
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/**
 * WHAT DIFFERS BETWEEN THE PHONE AND THE COMPUTER, injected (as euweather's
 * and eubooks' Host): every screen and the store are the same files on both;
 * the file chooser, the calendars already on the device, the way to eumeter
 * and the way a reminder is shown are each device's own.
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

    /** The calendars already on this device (the phone's calendar provider); null where there is no such thing (the computer). */
    val deviceCalendars: DeviceCalendars?

    /** eumeter (and eutime), as this device reaches them. */
    val eumeter: EumeterSide

    /** How an event's reminder is shown here. */
    val reminders: ReminderSide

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
    /** Blocking: every row from [from] to [to] of the calendars not in [off]. */
    fun rows(from: LocalDate, to: LocalDate, zone: ZoneId, off: Set<String>, order: Int): List<Shown>
}

/** eumeter's alarms and reminders, read through the family seam (phone) or its family socket (computer). All blocking but [open] and [remind]. */
interface EumeterSide {
    /** eumeter is here and answers. */
    fun present(): Boolean
    /** What rings between two moments (eu-common FamilyClock.OP_LIST); null = absent. */
    fun list(fromMs: Long, toMs: Long): FamilyClock.Listing?
    /** One of eumeter's rows opened IN ITS HOME (eutime where it is, else eumeter): never a copy here. False when nothing took it. */
    fun open(row: Shown): Boolean
    /**
     * Hands eumeter a reminder ([text] at [atMs], with a [link] back to the event): eumeter asks the person the
     * first time, then keeps it in a reminders tile and its own engine reminds. [done] false when eumeter is not there.
     */
    fun remind(text: String, atMs: Long, link: String, done: (Boolean) -> Unit)
}

/** An own event's reminder, shown by eucalendar itself: a plain notification. */
interface ReminderSide {
    /** One honest line about how they arrive on this device (Settings and the editor show it). */
    val about: String
    /** May a notification be shown at all? */
    fun allowed(): Boolean
    /** The system's own question (the phone's notification permission); [done] with the answer. */
    fun askAllowed(done: (Boolean) -> Unit)
    /** Own events changed, or the app started: plan the next reminder again. */
    fun rearm()
}

val LocalCalHost = staticCompositionLocalOf<CalHost> { error("no host") }
