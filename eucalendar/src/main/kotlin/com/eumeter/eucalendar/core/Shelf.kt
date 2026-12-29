package com.eumeter.eucalendar.core

import com.eumeter.common.SafeFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * THE SHARED SPACE, ON DISK (docs/EUCALENDAR.md §2): plain files in
 * eucalendar's own folder, written with the family's safe write.
 *
 *     calendars.json     the calendars in the person's own order, and the settings
 *     cal/<id>.ics       one calendar file per calendar: its events as iCalendar
 *
 * A calendar is [OWN] (made here; its events are added, edited and deleted
 * here) or a [FILE] (imported from a .ics the person picked: read-only here,
 * updated by importing a newer export). The calendars already on a phone
 * (Android's Calendar Provider) and eumeter's alarms and reminders are not
 * files of ours: they are layers read where they live, with only their
 * switches kept here ([Settings]).
 *
 * Plain Kotlin (java.io, org.json, eu-common's SafeFile): the phone's screens,
 * the phone's family door (which may answer with no screen open) and the
 * desktop all read the same files through this.
 */
class Shelf(val dir: File) {
    private val index = File(dir, "calendars.json")
    private val calDir = File(dir, "cal")

    enum class Kind { OWN, FILE }

    data class Cal(
        val id: String,
        val name: String,
        val kind: Kind,
        /** Index into [Dots.COLOURS]. */
        val colour: Int = 0,
        val on: Boolean = true,
        /** FILE: the picked file's name, and when it was last read in. */
        val source: String = "",
        val importedAt: Long = 0L,
    )

    data class Settings(
        /** MON … SUN: the day a week starts on. */
        val weekStart: String = "MON",
        /** eumeter's alarms and reminders on their days. */
        val eumeterLayer: Boolean = true,
        /** eumeter's calendar glance may read the days (FamilyCalendar.OP_EVENTS). */
        val lendToEumeter: Boolean = true,
        /** The person asked for "the calendars on this phone". */
        val device: Boolean = false,
        /** Device calendars switched off, by the phone's own id for them. */
        val deviceOff: Set<String> = emptySet(),
        /** Minutes before, offered first for a new event's reminder; null = none. */
        val defaultReminder: Int? = null,
        /** How much of a phone's height the day under the month takes (dragged by its bar); 0 = only its name. */
        val dayShare: Float = 0.44f,
        /**
         * "MY DAY ENDS AT", eucalendar's own: minutes after midnight (0 = midnight); null = never chosen, which is
         * midnight too, so nobody's calendar changes unasked. Used while eumeter has not said its own ([eumeterDay]).
         */
        val dayEnd: Int? = null,
        /**
         * eumeter's "day change time" as it was last heard (minutes after midnight): with eumeter on the device the
         * calendar's day IS eumeter's day, one setting, changed there. Kept so the days stand the same with no
         * screen open and while eumeter is not running; null = eumeter has never said (eucalendar alone).
         */
        val eumeterDay: Int? = null,
        /** What stands for the reminders last handed to eumeter (core Handover.mark); "" = none are kept there. */
        val handedMark: String = "",
        /** The view last looked at: "month" (the month with the day's list), "week" or "day" (columns of hours). */
        val view: String = "month",
    ) {
        /** WHEN THE PERSON'S DAY ENDS, minutes after midnight: eumeter's where it has said, else eucalendar's own, else midnight. */
        val dayEndMinute: Int get() = (eumeterDay ?: dayEnd ?: 0).coerceIn(0, 24 * 60 - 1)
        /** The day's end is eumeter's to set (it is on the device and has said). */
        val dayFollowsEumeter: Boolean get() = eumeterDay != null
    }

    data class State(val calendars: List<Cal>, val settings: Settings)

    /** What is kept, or a first own calendar when nothing is yet. Never throws: an index that cannot be read is treated as none (the calendar files stay). */
    fun load(): State {
        val o = runCatching { JSONObject(index.readText()) }.getOrNull()
        // an index that is there and cannot be read is about to be written anew (the next change saves the
        // list): a copy is kept beside it first, once, so names, colours and settings can be had back by hand
        if (o == null) runCatching {
            val aside = File(dir, "calendars.json.unreadable")
            if (index.exists() && index.length() > 0 && !aside.exists()) index.copyTo(aside)
        }
        val cals = o?.optJSONArray("calendars")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val c = a.optJSONObject(i) ?: return@mapNotNull null
                val id = c.optString("id").takeIf { ID.matches(it) } ?: return@mapNotNull null
                Cal(id, c.optString("name").ifBlank { "Calendar" }, if (c.optString("kind") == "file") Kind.FILE else Kind.OWN,
                    c.optInt("colour", 0).coerceIn(0, Dots.COLOURS.size - 1), c.optBoolean("on", true), c.optString("source"), c.optLong("importedAt"))
            }
        }.orEmpty().toMutableList()
        // calendar files with no row (an index lost or cut short): found again, never orphaned
        calDir.listFiles { f -> f.isFile && f.name.endsWith(".ics") && !SafeFile.isTemp(f.name) }.orEmpty().sortedBy { it.name }.forEach { f ->
            val id = f.name.removeSuffix(".ics")
            if (ID.matches(id) && cals.none { it.id == id }) cals += Cal(id, if (id == FIRST_ID) FIRST_NAME else "Calendar", if (id.startsWith("own")) Kind.OWN else Kind.FILE, cals.size % Dots.COLOURS.size)
        }
        if (cals.none { it.kind == Kind.OWN }) cals.add(0, Cal(FIRST_ID, FIRST_NAME, Kind.OWN, 0))
        val s = o?.optJSONObject("settings")
        val settings = Settings(
            weekStart = s?.optString("weekStart")?.takeIf { it in DAYS } ?: "MON",
            eumeterLayer = s?.optBoolean("eumeterLayer", true) ?: true,
            lendToEumeter = s?.optBoolean("lendToEumeter", true) ?: true,
            device = s?.optBoolean("device", false) ?: false,
            deviceOff = s?.optJSONArray("deviceOff")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.toSet() }.orEmpty(),
            defaultReminder = s?.takeIf { it.has("defaultReminder") }?.optInt("defaultReminder")?.takeIf { it >= 0 },
            dayShare = (s?.optDouble("dayShare", 0.44) ?: 0.44).toFloat().takeIf { it.isFinite() }?.coerceIn(0f, DAY_MOST) ?: 0.44f,
            dayEnd = s?.takeIf { it.has("dayEnd") }?.optInt("dayEnd", -1)?.takeIf { it in 0 until 24 * 60 },
            eumeterDay = s?.takeIf { it.has("eumeterDay") }?.optInt("eumeterDay", -1)?.takeIf { it in 0 until 24 * 60 },
            handedMark = s?.optString("handedMark").orEmpty(),
            view = s?.optString("view")?.takeIf { it in VIEWS } ?: "month",
        )
        return State(cals, settings)
    }

    fun save(state: State) {
        dir.mkdirs()
        val o = JSONObject().put("v", 1)
        o.put("calendars", JSONArray().apply {
            for (c in state.calendars) put(JSONObject().put("id", c.id).put("name", c.name).put("kind", if (c.kind == Kind.FILE) "file" else "own")
                .put("colour", c.colour).put("on", c.on).apply { if (c.source.isNotBlank()) put("source", c.source); if (c.importedAt > 0) put("importedAt", c.importedAt) })
        })
        val s = state.settings
        o.put("settings", JSONObject().put("weekStart", s.weekStart).put("eumeterLayer", s.eumeterLayer).put("lendToEumeter", s.lendToEumeter)
            .put("device", s.device).put("deviceOff", JSONArray(s.deviceOff.sorted())).put("dayShare", s.dayShare.toDouble()).apply {
                s.defaultReminder?.let { put("defaultReminder", it) }
                s.dayEnd?.let { put("dayEnd", it) }
                s.eumeterDay?.let { put("eumeterDay", it) }
                if (s.handedMark.isNotEmpty()) put("handedMark", s.handedMark)
                if (s.view != "month") put("view", s.view)
            })
        SafeFile.writeText(index, o.toString(2))
    }

    /**
     * One calendar's file as read; an empty calendar when there is none yet. A file that IS there and cannot be
     * read (the disk refused, or what is in it is not a calendar) is an empty calendar marked
     * [IcalFile.unreadable]: until 2026-12-13 it was plain "empty", and the next event added was written over
     * the file with only that event in it. A file with nothing in it has nothing to lose and is plain empty.
     */
    fun read(id: String): IcalFile {
        val f = file(id)
        if (!f.exists()) return IcalFile(null, emptyList(), emptyList(), 0)
        val text = runCatching { f.readText() }.getOrNull() ?: return IcalFile(null, emptyList(), emptyList(), 0, unreadable = true)
        if (text.isBlank()) return IcalFile(null, emptyList(), emptyList(), 0)
        return runCatching { Ical.parse(text) }.getOrNull() ?: IcalFile(null, emptyList(), emptyList(), 0, unreadable = true)
    }

    /** Is [id]'s file there and not a calendar that can be read? Then it is never written over ([write]). */
    fun unreadable(id: String): Boolean {
        val f = file(id)
        if (!f.exists()) return false
        val text = runCatching { f.readText() }.getOrNull() ?: return true
        return text.isNotBlank() && !Ical.isCalendar(text)
    }

    /**
     * Writes [cal]'s file. REFUSED ([Unreadable]) while the file that is there cannot be read: whoever asks
     * holds, at best, an empty calendar in its place, and writing that would lose what the file still has.
     */
    fun write(cal: Cal, events: List<Event>, other: List<String> = emptyList()) {
        calDir.mkdirs()
        if (unreadable(cal.id)) throw Unreadable(file(cal.id))
        SafeFile.writeText(file(cal.id), Ical.write(cal.name, events, other))
    }

    class Unreadable(val file: File) : java.io.IOException("its file could not be read, so nothing was written over it (${file.path} is kept as it is)")

    /** The calendar's file goes. One that cannot be read is never deleted: it is set aside beside it ([asideOf]), out of the list. */
    fun delete(id: String) {
        runCatching {
            if (unreadable(id)) {
                val aside = asideOf(id)
                if (aside.exists()) aside.delete()
                if (!file(id).renameTo(aside)) file(id).copyTo(aside, overwrite = true).also { file(id).delete() }
            } else file(id).delete()
        }
    }

    /** Where a calendar file that could not be read is set aside when its calendar is removed. */
    fun asideOf(id: String): File = File(calDir, "$id.ics.unreadable")

    fun file(id: String): File = File(calDir, "$id.ics")

    /** An id no calendar in [taken] has: "own-2", "file-3". */
    fun newId(kind: Kind, taken: Collection<Cal>): String {
        val stem = if (kind == Kind.OWN) "own" else "file"
        var n = taken.size + 1
        while (taken.any { it.id == "$stem-$n" } || file("$stem-$n").exists()) n++
        return "$stem-$n"
    }

    companion object {
        const val FIRST_ID = "own-1"
        const val FIRST_NAME = "My calendar"
        /** The most of the height the day may take: the month keeps a row's worth. */
        const val DAY_MOST = 0.8f
        /** The views, in the order they are offered: the widest first. Never by name. */
        val VIEWS = listOf("month", "week", "day")
        val DAYS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
        private val ID = Regex("^[a-z]+-[0-9]{1,6}$")
    }
}

/** The dots calendars wear: the family's amber and orange first, then tones that stay apart on the dark ground. 0xRRGGBB. */
object Dots {
    val COLOURS: List<Int> = listOf(0xFBB82E, 0xFD5F3A, 0xE8B84B, 0x8FB98A, 0x7FB2D9, 0xD98A9B, 0xA99AD6, 0xC9B38C)
    /** The quiet tone of eumeter's layer (the family's muted text colour). */
    const val EUMETER: Int = 0x9A8878
    fun hex(rgb: Int): String = "#%06X".format(rgb and 0xFFFFFF)
}

/**
 * A NEWER EXPORT OF THE SAME CALENDAR, read in over the one kept: matched by
 * UID (and, for a changed occurrence, which occurrence), so nothing doubles.
 * An event in both takes the file's version; one only in the file is added.
 * One only in what was kept STAYS (an export of "this year" must not delete
 * last year), and is counted, so the person is told.
 */
object Reimport {
    data class Result(val events: List<Event>, val added: Int, val updated: Int, val same: Int, val kept: Int)

    fun merge(kept: List<Event>, file: List<Event>): Result {
        val incoming = LinkedHashMap<String, Event>()
        for (e in file) incoming[e.key] = e           // a uid twice in one file: the later one stands
        val out = ArrayList<Event>()
        var updated = 0; var same = 0; var only = 0
        val seen = HashSet<String>()
        for (old in kept) {
            if (!seen.add(old.key)) continue
            val now = incoming.remove(old.key)
            when {
                now == null -> { out += old; only++ }
                now == old -> { out += old; same++ }
                else -> { out += now; updated++ }
            }
        }
        val added = incoming.size
        out += incoming.values
        return Result(out, added, updated, same, only)
    }

    /** How many of [file]'s events [kept] already has (by uid): how eucalendar recognises "the same calendar". */
    fun shared(kept: List<Event>, file: List<Event>): Int {
        val uids = kept.map { it.uid }.toHashSet()
        return file.map { it.uid }.distinct().count { it in uids }
    }
}
