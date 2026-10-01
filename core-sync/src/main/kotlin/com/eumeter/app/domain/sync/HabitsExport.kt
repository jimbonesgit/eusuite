package com.eumeter.app.domain.sync

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/**
 * Reading a Loop Habit Tracker CSV export ("Habits" on the launcher,
 * org.isoron.uhabits) — the zip its "Export as CSV" writes. Pure, so the
 * phone and the desktop read one export identically and derive the same
 * identities from it.
 *
 * What the zip holds (HabitsCSVExporter in Loop's source):
 *  - `Habits.csv`, one row per habit. Up to 2.3.0 its columns are
 *    Position, Name, Question, Description, NumRepetitions, Interval, Color
 *    — nothing says which habits are numerical. 2.3.1 added Type, Unit,
 *    Target Type, Target Value, Archived?.
 *  - `NNN <name>/Checkmarks.csv` per habit, NNN being its Position. The
 *    folder name is the habit's name with everything but letters, digits,
 *    space, dot, dash and underscore stripped, so it is not the real name.
 *  - a root `Checkmarks.csv`: `Date,<name>,<name>,` and a row per day. The
 *    names are written raw — a name with a comma in it shifts the columns.
 *  - `Scores.csv` files, Loop's own strength figure; not data, ignored.
 *
 * A day's value is Loop's Entry constant: 2 checked by the person, 1
 * counted as done by the habit's frequency rule (nobody checked it), 0 not
 * done, 3 skipped, -1 unknown. 2.3.1 writes those five as words
 * (YES_MANUAL, YES_AUTO, NO, SKIP, UNKNOWN); earlier versions write the
 * number. A numerical habit stores the amount × 1000.
 */
object HabitsExport {

    /** Names this importer in every identity it derives. */
    const val SOURCE = "habits-import"

    const val YES_MANUAL = 2
    const val YES_AUTO = 1
    const val NO = 0
    const val SKIP = 3
    const val UNKNOWN = -1

    /** One calendar day of one habit, as the export states it. */
    data class Day(val date: String, val value: Int, val note: String? = null)

    data class Habit(val name: String, val numeric: Boolean, val unit: String?, val days: List<Day>)

    /** [warnings] are plain sentences for the person; an empty [habits]
     *  means the file was not a Loop export at all. */
    data class Parsed(val habits: List<Habit>, val warnings: List<String>)

    /** A day worth an entry: something the person did. [amount] is null for a yes/no habit. */
    data class CheckIn(val date: String, val amount: Double?, val note: String?)

    /**
     * The days that become entries.
     *
     * Yes/no: only a check the person made. YES_AUTO is Loop saying "you
     * were not due today" — recording it as done would invent check-ins
     * that never happened. Numerical: every real amount; a skip is stored
     * as 3, which would otherwise read as 0.003.
     */
    fun checkIns(habit: Habit): List<CheckIn> = habit.days.mapNotNull { d ->
        when {
            habit.numeric ->
                if (d.value > 0 && d.value != SKIP) CheckIn(d.date, d.value / 1000.0, d.note) else null
            d.value == YES_MANUAL -> CheckIn(d.date, null, d.note)
            else -> null
        }
    }

    fun metricName(habit: Habit): String = "$SOURCE-${habit.name}"

    fun metricUid(habit: Habit): String = SyncStamp.importUid(SOURCE, habit.name)

    fun entryUid(habit: Habit, date: String): String = SyncStamp.importUid(SOURCE, habit.name, date)

    /**
     * Local noon of [isoDate] in [zone]. A habit day has no time of day;
     * noon sits clear of any day-change hour and of both DST edges, so the
     * entry can never land on the neighbouring date.
     */
    fun noonMillis(isoDate: String, zone: TimeZone): Long? {
        val (y, m, d) = dateParts(isoDate) ?: return null
        return GregorianCalendar(zone).apply {
            clear()
            set(y, m - 1, d, 12, 0, 0)
        }.timeInMillis
    }

    /** Where a habit's metric stands in the record being imported into. */
    enum class Standing { NEW, HERE, DELETED }

    /** [fresh] is the part of [checkIns] the record does not hold yet. */
    class PlannedHabit(
        val habit: Habit,
        val standing: Standing,
        val checkIns: List<CheckIn>,
        val fresh: List<CheckIn>,
    )

    /** What an import would do — the confirm step's numbers, and the work list. */
    class Plan(val habits: List<PlannedHabit>, val warnings: List<String>) {
        val checkIns: Int get() = habits.sumOf { it.checkIns.size }
        val fresh: Int get() = habits.sumOf { it.fresh.size }
        val alreadyHere: Int
            get() = habits.filter { it.standing == Standing.HERE }.sumOf { it.checkIns.size - it.fresh.size }
        val firstDate: String? get() = habits.mapNotNull { it.checkIns.firstOrNull()?.date }.minOrNull()
        val lastDate: String? get() = habits.mapNotNull { it.checkIns.lastOrNull()?.date }.maxOrNull()
        /** True when running it would write nothing. */
        val nothingNew: Boolean get() = fresh == 0 && habits.none { it.standing == Standing.NEW }
    }

    /**
     * Sets a parsed export against a record. [standing] and [hasEntry]
     * answer by derived uid and must count tombstones as present: a
     * metric or a day the person deleted here stays deleted, however
     * often the file is imported again.
     */
    fun plan(
        parsed: Parsed,
        standing: (metricUid: String) -> Standing,
        hasEntry: (metricUid: String, entryUid: String) -> Boolean,
    ): Plan = Plan(
        parsed.habits.map { h ->
            val uid = metricUid(h)
            val all = checkIns(h)
            val where = standing(uid)
            val fresh = when (where) {
                Standing.NEW -> all
                Standing.HERE -> all.filterNot { hasEntry(uid, entryUid(h, it.date)) }
                Standing.DELETED -> emptyList()
            }
            PlannedHabit(h, where, all, fresh)
        },
        parsed.warnings,
    )

    fun parse(zip: InputStream): Parsed {
        val warnings = mutableListOf<String>()
        var habitsCsv: Pair<Int, String>? = null
        var rootTable: Pair<Int, String>? = null
        val perHabit = sortedMapOf<Int, Pair<String, String>>()
        try {
            ZipInputStream(zip).use { zin ->
                var scanned = 0
                while (true) {
                    val e = zin.nextEntry ?: break
                    if (++scanned > MAX_ENTRIES) break
                    if (e.isDirectory) continue
                    // Depth decides between two files of one name: a zip
                    // someone re-packed holds everything one folder down.
                    val parts = e.name.replace('\\', '/').trim('/').split('/')
                    val file = parts.last()
                    when {
                        file.equals("Habits.csv", ignoreCase = true) ->
                            if (habitsCsv == null || parts.size < habitsCsv!!.first) {
                                read(zin)?.let { habitsCsv = parts.size to it }
                            }
                        file.equals("Checkmarks.csv", ignoreCase = true) -> {
                            val dir = parts.getOrNull(parts.size - 2)?.let { HABIT_DIR.matchEntire(it) }
                            if (dir != null) {
                                val pos = dir.groupValues[1].toInt()
                                if (pos !in perHabit) read(zin)?.let { perHabit[pos] = dir.groupValues[2].trim() to it }
                            } else if (rootTable == null || parts.size < rootTable!!.first) {
                                read(zin)?.let { rootTable = parts.size to it }
                            }
                        }
                    }
                }
            }
        } catch (_: ZipException) {
            // A damaged archive still gives up whatever came before the damage.
            warnings += "The zip is damaged; only part of it could be read."
        }

        val listed = habitsCsv?.second?.let { listedHabits(it) }
        val byPosition = listed.orEmpty().associateBy { it.position }
        val raw = mutableListOf<RawHabit>()
        when {
            // The folders are matched to Habits.csv by position, which gives
            // each habit its exact name — commas and all — and, from 2.3.1,
            // the notes written beside its days. Preferred whenever it works.
            perHabit.isNotEmpty() && perHabit.keys.all { it in byPosition } ->
                for ((pos, file) in perHabit) {
                    val info = byPosition.getValue(pos)
                    raw += RawHabit(info.name, info, habitDays(file.second, warnings))
                }
            rootTable != null -> {
                val pool = listed.orEmpty().toMutableList()
                for ((name, days) in tableHabits(rootTable!!.second, warnings)) {
                    val info = pool.firstOrNull { it.name == name.trim() }?.also { pool.remove(it) }
                    raw += RawHabit(name, info, days)
                }
            }
            perHabit.isNotEmpty() -> {
                warnings += "Habit names were taken from the folder names, which leave out punctuation."
                for ((pos, file) in perHabit) {
                    raw += RawHabit(file.first.ifBlank { "habit $pos" }, null, habitDays(file.second, warnings))
                }
            }
        }
        if (raw.isNotEmpty() && listed == null) {
            warnings += "No habit list (Habits.csv) could be read — a habit counts as an amount only if its values are amounts."
        }

        val taken = mutableSetOf<String>()
        val habits = raw.map { r ->
            val base = r.name.trim().ifBlank { "habit" }
            var name = base
            var n = 2
            while (name.lowercase() in taken) name = "$base ·${n++}"
            taken += name.lowercase()
            // Without a Type column the values are the only evidence: no
            // yes/no state is above SKIP, so anything larger is an amount.
            val numeric = r.info?.numeric ?: r.days.any { it.value > SKIP }
            Habit(
                name = name,
                numeric = numeric,
                unit = r.info?.unit?.trim()?.takeIf { numeric && it.isNotEmpty() },
                days = r.days.distinctBy { it.date }.sortedBy { it.date },
            )
        }
        return Parsed(habits, warnings.distinct())
    }

    // ── internals ────────────────────────────────────────────────────────

    private class Listed(val position: Int, val name: String, val numeric: Boolean?, val unit: String?)
    private class RawHabit(val name: String, val info: Listed?, val days: List<Day>)

    /** `001 Morning run` — three digits, then the sanitised name (which may be empty). */
    private val HABIT_DIR = Regex("""^(\d{3})(?: (.*))?$""")
    private val ISO_DATE = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")

    // An export is a few hundred kilobytes. These only stop a hostile or
    // mistaken zip from being read into memory whole.
    private const val MAX_ENTRIES = 20_000
    private const val MAX_BYTES = 32 * 1024 * 1024

    private fun read(zin: ZipInputStream): String? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = zin.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_BYTES) return null
        }
        return out.toString(Charsets.UTF_8.name()).removePrefix("﻿")
    }

    private fun listedHabits(text: String): List<Listed>? {
        val rows = csv(text)
        val header = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return null
        val nameCol = header.indexOf("name")
        if (nameCol < 0) return null
        val posCol = header.indexOf("position")
        val typeCol = header.indexOf("type")
        val unitCol = header.indexOf("unit")
        return rows.drop(1).mapIndexedNotNull { i, row ->
            val name = row.getOrNull(nameCol)?.trim().orEmpty()
            if (name.isEmpty()) return@mapIndexedNotNull null
            Listed(
                position = row.getOrNull(posCol)?.trim()?.toIntOrNull() ?: (i + 1),
                name = name,
                numeric = row.getOrNull(typeCol)?.trim()?.takeIf { it.isNotEmpty() }
                    ?.equals("NUMERICAL", ignoreCase = true),
                unit = row.getOrNull(unitCol),
            )
        }
    }

    /** One habit's own file: `date,value[,notes]`, with a header row from 2.3.1 on. */
    private fun habitDays(text: String, warnings: MutableList<String>): List<Day> {
        var unread = 0
        val days = csv(text).mapNotNull { row ->
            val date = row.getOrNull(0)?.trim().orEmpty()
            if (date.isEmpty() || date.equals("Date", ignoreCase = true)) return@mapNotNull null
            val value = row.getOrNull(1)?.let { valueOf(it) }
            if (dateParts(date) == null || value == null) { unread++; return@mapNotNull null }
            Day(date, value, row.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() })
        }
        if (unread > 0) warnings += "Some rows could not be read and were left out."
        return days
    }

    /** The root table: a column per habit, a row per day. */
    private fun tableHabits(text: String, warnings: MutableList<String>): List<Pair<String, List<Day>>> {
        val rows = csv(text)
        val header = rows.firstOrNull() ?: return emptyList()
        // Every line ends in a comma, which reads as one empty last cell.
        val names = header.drop(1).dropLastWhile { it.isBlank() }
        val columns = List(names.size) { mutableListOf<Day>() }
        var unread = 0
        var shifted = false
        for (row in rows.drop(1)) {
            val date = row.getOrNull(0)?.trim().orEmpty()
            if (date.isEmpty()) continue
            if (dateParts(date) == null) { unread++; continue }
            if (row.drop(1).dropLastWhile { it.isBlank() }.size != names.size) shifted = true
            for (i in names.indices) {
                val value = row.getOrNull(i + 1)?.let { valueOf(it) } ?: continue
                columns[i] += Day(date, value)
            }
        }
        if (unread > 0) warnings += "Some rows could not be read and were left out."
        if (shifted) {
            warnings += "The columns do not line up with the habit names (a name with a comma in it?) — check the list."
        }
        return names.mapIndexed { i, name -> name to columns[i] }
    }

    private fun valueOf(cell: String): Int? = when (val c = cell.trim().uppercase()) {
        "YES_MANUAL" -> YES_MANUAL
        "YES_AUTO" -> YES_AUTO
        "NO" -> NO
        "SKIP" -> SKIP
        "UNKNOWN" -> UNKNOWN
        else -> c.toIntOrNull()
    }

    /** Year, month, day of a real calendar date, or null. */
    private fun dateParts(isoDate: String): Triple<Int, Int, Int>? {
        val m = ISO_DATE.matchEntire(isoDate.trim()) ?: return null
        val (y, mo, d) = m.destructured.toList().map { it.toInt() }
        if (mo !in 1..12 || d < 1) return null
        val last = GregorianCalendar(y, mo - 1, 1).getActualMaximum(Calendar.DAY_OF_MONTH)
        return if (d <= last) Triple(y, mo, d) else null
    }

    /**
     * CSV as Loop writes it and a little beyond: quoted fields may hold
     * commas, doubled quotes and line breaks; CRLF and LF both end a row.
     * A quote only opens a field at its very start, because the root
     * table's habit names are written raw and may contain one anywhere.
     */
    internal fun csv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var cellStart = true
        var i = 0
        fun endCell() { row.add(cell.toString()); cell.setLength(0); cellStart = true }
        fun endRow() {
            endCell()
            if (row.size > 1 || row[0].isNotEmpty()) rows.add(row)
            row = mutableListOf()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted -> when {
                    c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                    c == '"' -> quoted = false
                    else -> cell.append(c)
                }
                c == '"' && cellStart -> { quoted = true; cellStart = false }
                c == ',' -> endCell()
                c == '\n' -> endRow()
                c == '\r' -> Unit
                else -> { cell.append(c); cellStart = false }
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
        return rows
    }
}
