package com.eumeter.app.domain.usecase

import android.content.Context
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.local.dao.MetricDao
import com.eumeter.app.data.local.entity.MetricEntity
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.sync.SyncStamp
import com.eumeter.common.EuApps
import com.eumeter.common.UseRows
import com.eumeter.seam.EuSeam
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
 * WHAT THE OTHER FAMILY APPS KNOW, KEPT AS EUMETER'S OWN DATA
 * (docs/INTEGRATION.md §3.2, §10.6; Jim, 2026-11-17: every app shows its
 * own data AND "should have identical analytics tracking within eumeter").
 *
 * First stream: messages-use — eumessages' mirror rows (when a message
 * arrived, through which app; never who, never what), offered over its
 * family door only while the person has turned "Let eumeter record these"
 * on in eumessages. That switch is the consent; eumeter adds no permission
 * and asks for nothing.
 *
 * The rows become SEALED DAILY FILES in the record folder, the phone-use
 * shape (PhoneUseImportUseCase):
 *
 *     messages-use/<writerId>/<yyyy-MM-dd>.csv
 *
 * written once a day is over everywhere, never changed, main record only,
 * never a room — eusync carries each file once. The METRICS are ordinary
 * archived rows of the record under derived uids, brought to home by the
 * person like phone-use's ("Messages arrived", and one per app).
 *
 * No table: eumeter keeps no second copy on the phone. Today's figures, and
 * any view on this phone, are read from eumessages at the moment they are
 * shown (live) — and from the sealed files on every other device.
 */
@Singleton
class FamilyUseImportUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val metricRepository: MetricRepository,
    private val metricDao: MetricDao,
    private val settings: SettingsDataStore,
) {
    private val mutex = Mutex()
    private val prefs get() = context.getSharedPreferences("family-use", Context.MODE_PRIVATE)

    /** Seal every finished day the family apps offer. Throttled unless [force]. */
    suspend fun run(force: Boolean = false) = mutex.withLock {
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("lastRun", 0L) < THROTTLE_MS) return@withLock
        prefs.edit().putLong("lastRun", now).apply()
        runCatching { messages(now) }
    }

    private suspend fun messages(now: Long) {
        val stream = UseRows.MESSAGES
        val sealedThrough = prefs.getString("sealed.${stream.dir}", "").orEmpty()
        // From the day after the last sealed one (a fortnight back at most), to now.
        val from = utcMidnight(sealedThrough)?.plus(DAY_MS - 14 * HOUR_MS) ?: (now - LOOKBACK_MS)
        val reply = EuSeam.call(context, EuApps.EUMESSAGES, "use", "$from..$now", timeoutMs = 4_000) ?: return
        val rows = UseRows.parse(reply.getString("rows").orEmpty())
        if (rows.isNotEmpty()) {
            ensureMetric(stream, "arrivals", "Messages arrived")
            rows.map { it.subject }.distinct().forEach { pkg -> ensureMetric(stream, "app:$pkg", "Messages: " + appLabel(pkg)) }
        }
        seal(stream, rows, sealedThrough, now)
    }

    /**
     * Writes each day that is over everywhere (the latest clock on Earth,
     * UTC-12, has left it) and not yet sealed. No folder chosen = nothing
     * to write: this phone reads eumessages live anyway.
     */
    private suspend fun seal(stream: UseRows.Stream, rows: List<UseRows.Row>, sealedThrough: String, now: Long) {
        val folder = settings.storageFolderUri.first() ?: return
        val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, android.net.Uri.parse(folder)) ?: return
        val writer = settings.getOrCreateInstallId()
        // the last date that is over everywhere
        // (date D is over everywhere when its UTC midnight + a day + 12 h has passed)
        val lastOver = java.time.LocalDate.ofEpochDay(Math.floorDiv(now - DAY_MS - 12 * HOUR_MS, DAY_MS)).toString()
        val byDate = UseRows.daysToSeal(rows, today = nextDate(lastOver), sealedThrough = sealedThrough)
        var dir: androidx.documentfile.provider.DocumentFile? = null
        var names: Set<String>? = null
        for ((date, dayRows) in byDate) {
            if (dir == null) {
                val top = root.findFile(stream.dir) ?: root.createDirectory(stream.dir) ?: return
                dir = top.findFile(writer) ?: top.createDirectory(writer) ?: return
                names = dir.listFiles().mapNotNull { it.name }.toSet()
            }
            val name = UseRows.fileName(date)
            if (name !in names!!) {
                val file = dir.createFile("text/csv", name) ?: return
                context.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(UseRows.file(dayRows).toByteArray()) } ?: return
            }
        }
        // Every day up to the last that is over is now final, rows or none.
        if (lastOver > sealedThrough) prefs.edit().putString("sealed.${stream.dir}", lastOver).apply()
    }

    /** A metric under its derived uid, archived with no panel; a deleted one stays deleted. */
    private suspend fun ensureMetric(stream: UseRows.Stream, key: String, base: String) {
        val uid = SyncStamp.importUid(stream.source, "metric", key)
        if (metricDao.getAllForBackup().any { it.uid == uid }) return
        var name = base
        var n = 2
        while (metricRepository.getMetricByName(name) != null) name = "$base ·${n++}"
        val form = MetricForm(name = name, inputType = PanelInputType.NUMERIC, accumulate = true)
        val now = System.currentTimeMillis()
        metricDao.insert(
            MetricEntity(
                name = name,
                inputType = form.storedInputType.name,
                config = org.json.JSONObject(form.toConfigJson()).put(stream.configKey, key).toString(),
                description = "From eumessages (Settings › Mirror › Let eumeter record these).",
                isArchived = true,
                createdAt = now,
                lifecycleLog = """[{"event":"CREATED","timestamp":$now},{"event":"ARCHIVED","timestamp":$now}]""",
                uid = uid,
            ),
        )
    }

    private fun appLabel(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun utcMidnight(date: String): Long? =
        runCatching { java.time.LocalDate.parse(date).toEpochDay() * DAY_MS }.getOrNull()

    private fun nextDate(date: String): String = java.time.LocalDate.parse(date).plusDays(1).toString()

    companion object {
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24 * HOUR_MS
        private const val THROTTLE_MS = 60 * 60_000L
        private const val LOOKBACK_MS = 14 * DAY_MS
    }
}
