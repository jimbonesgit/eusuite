package com.eumeter.eucalendar

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.common.FamilyCapture
import com.eumeter.common.FamilyClock
import com.eumeter.common.FamilyContext
import com.eumeter.common.FamilyDay
import com.eumeter.eucalendar.core.Layer
import com.eumeter.eucalendar.core.Shown
import com.eumeter.eucalendar.shared.CalHost
import com.eumeter.eucalendar.shared.DeviceCal
import com.eumeter.eucalendar.shared.DeviceCalendars
import com.eumeter.eucalendar.shared.EumeterSide
import com.eumeter.seam.EuSeam
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** A calendar file larger than this is not read (a year of a busy calendar is well under 2 MB). */
private const val MAX_FILE = 24L * 1024 * 1024

/** The name Android gives a picked document, and its text; null when it cannot be read or is too large. */
internal fun readDocument(ctx: Context, uri: Uri): Pair<String, String>? = runCatching {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "calendar.ics"
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { name = it }
        }
    }
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf); if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_FILE) return@runCatching null
        }
        out.toByteArray()
    } ?: return@runCatching null
    name to String(bytes, Charsets.UTF_8).removePrefix("﻿")
}.getOrNull()

private const val DEVICE_EVENT = "device-event-"

/** eucalendar's own folder on the phone (core/Shelf): the app's private files, `shelf/`. */
fun shelfDir(ctx: Context): File = File(ctx.filesDir, "shelf")

/**
 * THE PHONE'S SIDE OF EUCALENDAR (shared/Host.kt): Android's own document
 * chooser and "save as", the calendars other apps keep in Android's calendar
 * store, and eumeter through the family seam.
 * The questions Android asks (a permission, a document) go through
 * [MainActivity], which owns the launchers.
 */
class PhoneHost(private val activity: MainActivity) : CalHost {
    private val app: Context = activity.applicationContext
    override val device = "phone"
    override val dataDir: File = shelfDir(app)

    override fun pickCalendarFiles(onPicked: (List<Pair<String, String>>) -> Unit) = activity.pickFiles(onPicked)
    override fun saveCalendarFile(suggestedName: String, text: String, done: (String?) -> Unit) = activity.saveFile(suggestedName, text, done)

    override fun copy(text: String) {
        runCatching { app.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("eucalendar", text)) }
    }

    override val deviceCalendars: DeviceCalendars = PhoneCalendars(app) { done -> activity.askPermission(Manifest.permission.READ_CALENDAR, done) }

    private fun start(i: Intent): Boolean = runCatching { activity.startActivity(i); true }.getOrDefault(false)
    /** Any map app answers `geo:` (eumaps among them): the phone's own choice. */
    override fun openMap(place: String): Boolean = start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place.lines().joinToString(" ") { it.trim() }.trim()))))
    /** Android's own way to show one event of its calendar store; the moment says which day of a repeat. */
    override fun openDeviceEvent(row: Shown): Boolean {
        val id = row.eumeterUid.removePrefix(DEVICE_EVENT).toLongOrNull() ?: return false
        // an all-day event stands at UTC midnight in that store
        val begin = if (row.allDay) row.firstDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() else row.startMs
        val end = if (row.allDay) row.lastDay.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() else row.endMs
        return start(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end))
    }

    override val eumeter: EumeterSide = object : EumeterSide {
        @Volatile private var known: Pair<Long, Boolean>? = null

        override fun present(): Boolean {
            val now = System.currentTimeMillis()
            known?.let { (at, v) -> if (now - at < 30_000L) return v }
            val v = EuSeam.installed(app, EuApps.EUMETER) && EuSeam.hello(app, EuApps.EUMETER, 4_000L)?.offers?.contains(FamilyClock.OP_LIST) == true
            known = now to v
            return v
        }

        override fun installed(): Boolean = EuSeam.installed(app, EuApps.EUMETER)
        override fun dayChange(): Int? = eumeterDayChange(app)

        override fun list(fromMs: Long, toMs: Long): FamilyClock.Listing? =
            if (!present()) null
            else FamilyClock.Listing.parse(EuSeam.call(app, EuApps.EUMETER, FamilyClock.OP_LIST, FamilyClock.window(fromMs, toMs), timeoutMs = 4_000L)?.getString(FamilyClock.KEY_JSON))

        private fun ask(op: String, arg: String): String? = EuSeam.call(app, EuApps.EUMETER, op, arg, timeoutMs = 6_000L)?.getString(FamilyClock.KEY_JSON)
        override fun reminders(act: FamilyClock.RemindersAct) = FamilyClock.RemindersPage.parse(ask(FamilyClock.OP_REMINDERS, act.toJson()))
        override fun arm(a: FamilyClock.Arm) = FamilyClock.parseOk(ask(FamilyClock.OP_ARM, a.toJson()))?.ok == true
        override fun edit(e: FamilyClock.Edit) = FamilyClock.parseOk(ask(FamilyClock.OP_EDIT, e.toJson()))?.ok == true

        override fun open(row: Shown): Boolean {
            if (row.eumeterUid.isBlank()) return false
            return EuSeam.open(app, FamilyClock.inEumeter(row.eumeterUid, row.eumeterKind, row.title))
        }

        override fun takesSets(): Boolean = EuSeam.offers(app, EuApps.EUMETER, FamilyCapture.OP_SET)
        override fun hand(itemsText: String, now: String?) = FamilyCapture.SetReply.parse(
            EuSeam.call(app, EuApps.EUMETER, FamilyCapture.OP_SET, FamilyCapture.setArg(itemsText, now), timeoutMs = 8_000L)?.getString(FamilyClock.KEY_JSON))

        /** eumeter's own capture ask (family/CaptureActivity): started for a result so Android names the caller. */
        private fun capture(done: (Boolean) -> Unit, put: Intent.() -> Unit) {
            val pkg = EuApps.EUMETER.androidPackage
            if (pkg == null || !EuSeam.installed(app, EuApps.EUMETER)) { done(false); return }
            val i = Intent().setComponent(ComponentName(pkg, "com.eumeter.app.family.CaptureActivity")).apply(put)
            activity.runOnUiThread { activity.startCapture(i, done) }
        }
        override fun askAll(itemsText: String, now: String?, done: (Boolean) -> Unit) = capture(done) {
            putExtra(FamilyCapture.KEY_KIND, FamilyCapture.KIND_SET).putExtra(FamilyCapture.KEY_ITEMS, itemsText); now?.let { putExtra(FamilyCapture.KEY_NOW, it) }
        }
        override fun remindOne(text: String, atMs: Long, link: String, done: (Boolean) -> Unit) = capture(done) {
            putExtra(FamilyCapture.KEY_TEXT, text).putExtra(FamilyCapture.KEY_AT, atMs).putExtra(FamilyCapture.KEY_LINK, link)
        }
    }

    override fun giveBack() = EuSeam.giveBack(activity)

    @Composable override fun Back(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)
}

/**
 * eumeter's "day change time" as it says it now (its `context` answer, the word every family app already
 * follows: eu-seam ClockFollow), minutes after midnight; null when eumeter is not on the phone or does not answer.
 * Blocking. The calendar's day ends when eumeter's does (docs/EUCALENDAR.md §11).
 */
internal fun eumeterDayChange(ctx: Context): Int? = runCatching {
    val app = ctx.applicationContext ?: ctx
    if (!EuSeam.installed(app, EuApps.EUMETER)) return null
    val word = EuSeam.call(app, EuApps.EUMETER, "context", timeoutMs = 3_000L)?.getString(FamilyContext.EXTRA_JSON) ?: return null
    FamilyContext.parse(word).dayChangeMinute
}.getOrNull()

/**
 * THE CALENDARS ALREADY ON THE PHONE (Android's Calendar Provider): what a
 * Google or Outlook account, or any other calendar app, syncs onto the
 * phone. READ ONLY: nothing here inserts, updates or deletes, and the
 * manifest has no WRITE_CALENDAR. Nothing is copied into eucalendar's files:
 * the rows are read each time they are shown. Repeats are Android's own
 * expansion (CalendarContract.Instances), so they agree with the app the
 * calendar belongs to.
 */
class PhoneCalendars(private val app: Context, private val ask: (((Boolean) -> Unit) -> Unit)?) : DeviceCalendars {
    override fun granted(): Boolean = app.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    override fun ask(done: (Boolean) -> Unit) { ask?.invoke(done) ?: done(false) }

    /** In the phone's own order (its ids), never by name. */
    override fun list(): List<DeviceCal> {
        val out = ArrayList<DeviceCal>()
        app.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, CalendarContract.Calendars.ACCOUNT_NAME, CalendarContract.Calendars.CALENDAR_COLOR),
            null, null, CalendarContract.Calendars._ID + " ASC",
        )?.use { c ->
            while (c.moveToNext()) out += DeviceCal(c.getLong(0).toString(), c.getString(1)?.ifBlank { null } ?: "Calendar", c.getString(2).orEmpty(), c.getInt(3) and 0xFFFFFF)
        }
        return out
    }

    override fun rows(from: LocalDate, to: LocalDate, zone: ZoneId, off: Set<String>, order: Int, dayEnd: Int): List<Shown> {
        // a day either side: an all-day event is kept at UTC midnight, whatever the phone's zone; and the last of
        // the person's days runs on past midnight to its own end
        val a = from.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val b = to.plusDays(3).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, a); ContentUris.appendId(it, b) }.build()
        val out = ArrayList<Shown>()
        app.contentResolver.query(
            uri,
            arrayOf(
                CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.CALENDAR_ID, CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.DISPLAY_COLOR,
                CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.DESCRIPTION, CalendarContract.Instances.EVENT_ID,
            ),
            null, null, CalendarContract.Instances.BEGIN + " ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val calId = c.getLong(4).toString()
                if (calId in off) continue
                val begin = c.getLong(1)
                val end = c.getLong(2).coerceAtLeast(begin)
                val allDay = c.getInt(3) != 0
                val first: LocalDate; val last: LocalDate; val startMs: Long; val endMs: Long
                if (allDay) {
                    first = Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate()
                    last = Instant.ofEpochMilli((end - 1).coerceAtLeast(begin)).atZone(ZoneOffset.UTC).toLocalDate()
                    startMs = first.atStartOfDay(zone).toInstant().toEpochMilli()
                    endMs = last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                } else {
                    // the person's days (eu-common FamilyDay): 01:00 belongs to the day before while the day ends later
                    first = FamilyDay.dateOf(begin, zone, dayEnd)
                    // an event that ends as a day ends is not on the day that then begins
                    last = FamilyDay.dateOf(if (end > begin) end - 1 else end, zone, dayEnd)
                    startMs = begin; endMs = end
                }
                if (last < from || first > to) continue
                out += Shown(
                    title = c.getString(0)?.ifBlank { null } ?: "(no title)", allDay = allDay, startMs = startMs, endMs = endMs, firstDay = first, lastDay = last,
                    layer = Layer.DEVICE, calendarId = "device-$calId", calendarName = c.getString(5)?.ifBlank { null } ?: "Calendar",
                    colour = c.getInt(6) and 0xFFFFFF, order = order, place = c.getString(7).orEmpty(), note = c.getString(8).orEmpty(),
                    // told apart in a list by the phone's own id for the event
                    eumeterUid = DEVICE_EVENT + c.getLong(9),
                )
            }
        }
        return out
    }
}
