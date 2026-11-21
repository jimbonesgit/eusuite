package com.eumeter.app.domain.usecase

import android.content.Context
import android.net.Uri
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.dao.MetricEntryDao
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.domain.currentTzId
import com.eumeter.app.domain.currentTzOffsetMin
import com.eumeter.app.domain.model.MetricEntry
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.sync.HabitsExport
import com.eumeter.ui.importing.HabitsImportProgress
import com.eumeter.ui.importing.habitsImportForm
import com.eumeter.ui.model.toConfigJson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/**
 * History from the Habits app (Loop Habit Tracker's CSV export), brought
 * into the record as data: one metric per habit, named
 * `habits-import-<habit>`, with an entry for every day the person checked.
 * The metrics are ARCHIVED and have no panel — they are history to look
 * at, not something to log against, and archived is what "not on home"
 * is called here.
 *
 * Every identity is DERIVED from the habit's name and the day
 * (HabitsExport.metricUid / entryUid), never random: importing the same
 * file again, a newer export of the same habits, or the same file on the
 * desktop adds only what is not already there.
 *
 * Runs in its own scope so leaving the screen never abandons an import
 * half-way; the screen watches [progress].
 */
@Singleton
class HabitsImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val metricRepository: MetricRepository,
    private val metricDao: MetricDao,
    private val entryDao: MetricEntryDao,
    private val nameScope: MetricNameScopeUseCase,
    private val quickPush: QuickPushUseCase,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<HabitsImportProgress?>(null)
    val progress: StateFlow<HabitsImportProgress?> = _progress.asStateFlow()

    fun clear() { if (_progress.value?.finished != false) _progress.value = null }

    /**
     * Read the file and count what an import would do — the confirm
     * step's numbers. Null when it is not a Loop export or cannot be read.
     */
    suspend fun plan(uri: Uri): HabitsExport.Plan? {
        val parsed = runCatching {
            context.contentResolver.openInputStream(uri)?.use { HabitsExport.parse(it) }
        }.getOrNull() ?: return null
        if (parsed.habits.isEmpty()) return null
        return against(parsed).first
    }

    /**
     * Writes what [plan] listed. The plan carries the parsed file, so
     * what the person confirmed is what is written — the file is not
     * read a second time.
     */
    fun start(plan: HabitsExport.Plan) {
        if (_progress.value?.finished == false) return
        _progress.value = HabitsImportProgress(0, 0)
        scope.launch {
            runCatching { run(plan) }
                .onFailure { e ->
                    _progress.value = (_progress.value ?: HabitsImportProgress(0, 0))
                        .copy(finished = true, error = com.eumeter.app.domain.plainError(e))
                }
        }
    }

    /**
     * The parsed export set against the record as it is NOW, and the
     * local id of each habit's live metric. Tombstones count as present
     * throughout: a metric or a day deleted here must not come back.
     */
    private suspend fun against(parsed: HabitsExport.Parsed): Pair<HabitsExport.Plan, Map<String, Long>> {
        // Live row first, so a uid that somehow has both reads as live.
        val byUid = metricDao.getAllForBackup().sortedBy { it.deletedAt != null }
            .groupBy { it.uid }.mapValues { it.value.first() }
        val liveIds = mutableMapOf<String, Long>()
        val held = mutableMapOf<String, Set<String>>()
        for (h in parsed.habits) {
            val uid = HabitsExport.metricUid(h)
            val row = byUid[uid]?.takeIf { it.deletedAt == null } ?: continue
            liveIds[uid] = row.id
            held[uid] = entryDao.uidsForMetricAny(row.id).toHashSet()
        }
        val plan = HabitsExport.plan(
            parsed,
            standing = { uid ->
                when {
                    uid in liveIds -> HabitsExport.Standing.HERE
                    uid in byUid -> HabitsExport.Standing.DELETED
                    else -> HabitsExport.Standing.NEW
                }
            },
            hasEntry = { metricUid, entryUid -> held[metricUid]?.contains(entryUid) == true },
        )
        return plan to liveIds
    }

    private suspend fun run(confirmed: HabitsExport.Plan) {
        // Counted again: a sync may have brought some of it in since the
        // confirm step was shown.
        val (plan, liveIds) = against(HabitsExport.Parsed(confirmed.habits.map { it.habit }, confirmed.warnings))
        var p = HabitsImportProgress(0, plan.fresh, alreadyHere = plan.alreadyHere)
        _progress.value = p
        val now = System.currentTimeMillis()
        val zone = TimeZone.getDefault()
        val names = nameScope.snapshot()
        val takenNow = mutableSetOf<String>()

        for (ph in plan.habits) {
            if (ph.standing == HabitsExport.Standing.DELETED) continue
            val h = ph.habit
            val metricUid = HabitsExport.metricUid(h)
            val metricId = liveIds[metricUid] ?: run {
                // Identity is the uid; the name only has to be free among
                // the personal record's metrics, where a panel-less metric
                // lives.
                val base = HabitsExport.metricName(h)
                var name = base
                var n = 2
                while (names.clash(name, null) != null || name.lowercase() in takenNow) name = "$base ·${n++}"
                takenNow += name.lowercase()
                val form = habitsImportForm(h.numeric, h.unit)
                // Straight to the DAO: the repository's insert mints a
                // random uid, and this row's must be the derived one. The
                // lifecycle log is written the way the repository writes it.
                metricDao.insert(
                    MetricEntity(
                        name = name,
                        inputType = form.storedInputType.name,
                        config = form.toConfigJson(),
                        unit = form.unit.ifBlank { null },
                        tags = form.tags,
                        // No panel is made, so the metric is archived —
                        // the two must always agree.
                        isArchived = true,
                        // NOW, not the first check-in: creation is the
                        // lower bound of the summary job's backwards walk,
                        // and an early one would invite it into history.
                        createdAt = now,
                        lifecycleLog = """[{"event":"CREATED","timestamp":$now},{"event":"ARCHIVED","timestamp":$now}]""",
                        uid = metricUid,
                    ),
                )
            }
            p = p.copy(habits = p.habits + 1); _progress.value = p

            for (batch in ph.fresh.chunked(BATCH)) {
                metricRepository.insertEntries(
                    batch.mapNotNull { c ->
                        val ts = HabitsExport.noonMillis(c.date, zone) ?: return@mapNotNull null
                        MetricEntry(
                            metricId = metricId,
                            timestamp = ts,
                            valueBool = if (h.numeric) null else true,
                            valueNumeric = c.amount,
                            note = c.note,
                            // Born locked. These are years past any grace
                            // window; left open, the next lock pass would
                            // gather every one of them into a single
                            // UPDATE … IN (…) and restamp the lot.
                            editLockedAt = now,
                            isBackfill = true,
                            // The offset the zone had ON THAT DAY, so the
                            // entry reads as noon either side of a clock
                            // change.
                            tzOffsetMin = currentTzOffsetMin(ts),
                            tzId = currentTzId(),
                            uid = HabitsExport.entryUid(h, c.date),
                        )
                    },
                )
                p = p.copy(done = p.done + batch.size, checkIns = p.checkIns + batch.size); _progress.value = p
            }
        }

        runCatching { quickPush.request("habits-import") }
        _progress.value = p.copy(finished = true)
    }

    private companion object {
        /** One transaction, one observer wake, per this many entries. */
        const val BATCH = 500
    }
}
