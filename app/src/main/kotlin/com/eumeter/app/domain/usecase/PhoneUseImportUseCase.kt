package com.eumeter.app.domain.usecase

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.app.domain.sync.PhoneUseFormat
import com.eumeter.ui.model.MetricForm
import com.eumeter.ui.model.PanelInputType
import com.eumeter.ui.model.toConfigJson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * PHONE USE — what Android already records about the person, brought into
 * their own record as DATA, only when they switch it on (Settings → Phone
 * use) and grant Android's usage access themselves.
 *
 * RAW EVENTS, never summaries: every screen-on stretch, every unlock, every
 * stretch an app was in front — one event each; totals are the views' job.
 *
 * KEPT APART (Jim, 2026-10-22): a few hundred events a day would be ten
 * times the record within a year, so they live in their own table
 * (PhoneUseEntity), not metric_entries, and travel as SEALED DAILY FILES
 * (PhoneUseFormat) written once a day is over — the main record only, never
 * a room. The METRICS are ordinary rows of the record, shaped like the
 * Habits import's: derived identities, ARCHIVED with no panel until the
 * person brings one to home; a metric the person deleted is a tombstone
 * like any other and its events are not brought in.
 *
 * Android keeps these events for about a week; nothing older can be read.
 */
@Singleton
class PhoneUseImportUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val metricRepository: MetricRepository,
    private val metricDao: MetricDao,
    private val phoneUseDao: com.eumeter.app.data.local.dao.PhoneUseDao,
    private val settings: SettingsDataStore,
) {
    private val mutex = Mutex()

    fun hasAccess(): Boolean = runCatching {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /** One closed stretch of something, ready to be a row. */
    private data class Stretch(val kind: String, val pkg: String, val start: Long, val end: Long)

    /** Bring in everything Android holds that is not here yet. [force] skips the throttle. */
    suspend fun run(force: Boolean = false) = mutex.withLock {
        if (!settings.phoneUseEnabled.first()) return@withLock
        if (!hasAccess()) return@withLock
        val now = System.currentTimeMillis()
        if (!force && now - settings.phoneUseLastRun.first() < THROTTLE_MS) return@withLock
        settings.setPhoneUseLastRun(now)
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return@withLock

        // From a little before where the last run stopped — a stretch that
        // was still open then is whole now — never further back than
        // Android keeps. Derived uids make the overlap free.
        val mark = settings.phoneUseWatermark.first()
        val from = maxOf(now - LOOKBACK_MS, if (mark > 0) mark - OVERLAP_MS else 0L)
        val (stretches, unlocks) = read(usm, from, now)

        // The metrics by derived uid, tombstones included: a deleted one
        // stays deleted, and its events are not brought in.
        val metricsByUid = metricDao.getAllForBackup().sortedBy { it.deletedAt != null }
            .groupBy { it.uid }.mapValues { it.value.first() }
        val wanted = HashMap<String, Boolean>()
        suspend fun keep(kind: String, pkg: String): Boolean {
            val key = PhoneUseFormat.configValue(kind, pkg)
            wanted[key]?.let { return it }
            val uid = SyncStamp.importUid(SOURCE, "metric", key)
            val existing = metricsByUid[uid]
            val ok = when {
                existing == null -> {
                    val (name, type, acc) = when (kind) {
                        "screen" -> Triple("Screen on", PanelInputType.DURATION, false)
                        "unlock" -> Triple("Unlocks", PanelInputType.NUMERIC, true)
                        else -> Triple(appLabel(pkg), PanelInputType.DURATION, false)
                    }
                    createArchived(uid, name, type, acc, key); true
                }
                else -> existing.deletedAt == null
            }
            wanted[key] = ok
            return ok
        }
        // THE CLOCK IT HAPPENED ON: each event takes the zone in force at its
        // own start (ZoneTimeline), never the zone at import — the record's
        // convention, so a trip never refiles last week's evenings.
        com.eumeter.app.domain.ZoneTimeline.record(context, now)
        val zoneAt = com.eumeter.app.domain.ZoneTimeline.resolver(context)
        fun row(kind: String, pkg: String, start: Long, end: Long): com.eumeter.app.data.local.entity.PhoneUseEntity {
            val tz = zoneAt(start)
            return com.eumeter.app.data.local.entity.PhoneUseEntity(
                kind = kind, pkg = pkg, start = start, end = end,
                tzOffsetMin = tz.getOffset(start) / 60_000, tzId = tz.id,
            )
        }
        val rows = mutableListOf<com.eumeter.app.data.local.entity.PhoneUseEntity>()
        for (s in stretches) {
            if (s.end - s.start < 1000L) continue
            val kind = if (s.kind == "screen") "screen" else "app"
            if (!keep(kind, s.pkg)) continue
            rows += row(kind, s.pkg, s.start, s.end)
        }
        if (unlocks.isNotEmpty() && keep("unlock", "")) unlocks.forEach { t -> rows += row("unlock", "", t, t) }
        rows.chunked(BATCH).forEach { phoneUseDao.insertAll(it) }
        settings.setPhoneUseWatermark(now)
        runCatching { sealFinishedDays(now) }
    }

    /**
     * Every day that is over everywhere AND read past by a whole overlap is
     * final: written as phone-use/<writer>/<date>.csv, once, never again.
     * The DATE is each event's own (its start on the clock where it
     * happened), so a day spent in two zones is still one day. A date is
     * over once the latest clock on Earth (UTC-12) has left it. No folder
     * chosen (local-only use) = the table alone, all this phone needs.
     */
    private suspend fun sealFinishedDays(now: Long) {
        val folder = settings.storageFolderUri.first() ?: return
        val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, android.net.Uri.parse(folder)) ?: return
        val writer = settings.getOrCreateInstallId()
        val safeBefore = now - OVERLAP_MS
        val sealedThrough = settings.phoneUseSealedThrough.first()
        val dayMs = 24 * 3_600_000L
        val from = utcMidnight(sealedThrough)?.let { it - 2 * dayMs } ?: (phoneUseDao.earliest() ?: return)
        val byDate = phoneUseDao.startingBetween(from, now)
            .map { PhoneUseFormat.Event(it.kind, it.pkg, it.start, it.end, it.tzOffsetMin, it.tzId) }
            .groupBy { it.localDate }
            .filterKeys { it > sealedThrough }
            .toSortedMap()
        var dir: androidx.documentfile.provider.DocumentFile? = null
        var names: Set<String>? = null
        for ((date, events) in byDate) {
            val over = (utcMidnight(date) ?: continue) + dayMs + 12 * 3_600_000L
            if (over > safeBefore) break
            if (dir == null) {
                val top = root.findFile(PhoneUseFormat.DIR) ?: root.createDirectory(PhoneUseFormat.DIR) ?: return
                dir = top.findFile(writer) ?: top.createDirectory(writer) ?: return
                names = dir.listFiles().mapNotNull { it.name }.toSet()
            }
            val name = PhoneUseFormat.fileName(date)
            if (name !in names!!) {
                val file = dir.createFile("text/csv", name) ?: return
                val text = buildString {
                    append(PhoneUseFormat.HEADER).append('\n')
                    events.sortedBy { it.start }.forEach { append(PhoneUseFormat.line(it)).append('\n') }
                }
                context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(text.toByteArray()) } ?: return
            }
            settings.setPhoneUseSealedThrough(date)
        }
    }

    /** "yyyy-MM-dd" → that date's 00:00 UTC, or null. */
    private fun utcMidnight(date: String): Long? = runCatching {
        val p = date.split('-').map { it.toInt() }
        java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear(); set(p[0], p[1] - 1, p[2])
        }.timeInMillis
    }.getOrNull()

    /**
     * Android's event log → closed stretches (screen on, each app in
     * front) and unlock moments. An app that swaps one of its screens for
     * another pauses and resumes within a moment; that is one stretch, not
     * two. A stretch still open at [to] is left for the next run.
     */
    private fun read(usm: UsageStatsManager, from: Long, to: Long): Pair<List<Stretch>, List<Long>> {
        val events = usm.queryEvents(from, to)
        val e = UsageEvents.Event()
        val out = mutableListOf<Stretch>()
        val unlocks = mutableListOf<Long>()
        var screenSince: Long? = null
        val appSince = HashMap<String, Long>()
        val appLeft = HashMap<String, Long>()   // paused at, maybe coming straight back
        fun closeApp(pkg: String) {
            val start = appSince.remove(pkg) ?: return
            val end = appLeft.remove(pkg) ?: return
            out += Stretch("app", pkg, start, end)
        }
        fun settle(now: Long) {
            appLeft.entries.filter { now - it.value > JOIN_MS }.map { it.key }.forEach(::closeApp)
        }
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val t = e.timeStamp
            settle(t)
            when (e.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> if (screenSince == null) screenSince = t
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    screenSince?.let { out += Stretch("screen", "", it, t) }
                    screenSince = null
                    // Nothing is in front with the screen off.
                    appSince.keys.toList().forEach { pkg -> if (pkg !in appLeft) appLeft[pkg] = t; closeApp(pkg) }
                }
                UsageEvents.Event.KEYGUARD_HIDDEN -> unlocks += t
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    val pkg = e.packageName ?: continue
                    if (appLeft.remove(pkg) == null) appSince.putIfAbsent(pkg, t)
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val pkg = e.packageName ?: continue
                    if (pkg in appSince && pkg !in appLeft) appLeft[pkg] = t
                }
            }
        }
        settle(to)
        return out to unlocks
    }

    private fun appLabel(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** A metric under its derived uid, archived with no panel — the Habits import's shape. */
    private suspend fun createArchived(uid: String, base: String, type: PanelInputType, accumulate: Boolean, key: String): Long {
        var name = base
        var n = 2
        while (metricRepository.getMetricByName(name) != null) name = "$base ·${n++}"
        val form = MetricForm(name = name, inputType = type, accumulate = accumulate)
        val now = System.currentTimeMillis()
        // Straight to the DAO: the repository mints a random uid, and this
        // row's identity must be the derived one.
        return metricDao.insert(
            MetricEntity(
                name = name,
                inputType = form.storedInputType.name,
                config = org.json.JSONObject(form.toConfigJson()).put(PhoneUseFormat.CONFIG_KEY, key).toString(),
                description = "From Android's usage access (Settings → Phone use).",
                isArchived = true,
                createdAt = now,
                lifecycleLog = """[{"event":"CREATED","timestamp":$now},{"event":"ARCHIVED","timestamp":$now}]""",
                uid = uid,
            ),
        )
    }

    companion object {
        private const val SOURCE = "phone-use"
        private const val THROTTLE_MS = 15 * 60_000L
        private const val LOOKBACK_MS = 7 * 24 * 3_600_000L
        /** Re-read this far behind the last run, so a stretch open then is caught whole. */
        private const val OVERLAP_MS = 12 * 3_600_000L
        /** An app back in front within this is the same stretch. */
        private const val JOIN_MS = 2_000L
        private const val BATCH = 500
    }
}
