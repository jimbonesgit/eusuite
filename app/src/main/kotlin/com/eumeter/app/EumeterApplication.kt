package com.eumeter.app

import android.app.Application
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.EnforceLockGracesUseCase
import com.eumeter.app.domain.usecase.GeneratePeriodReportsUseCase
import com.eumeter.app.domain.usecase.LogPeriodSummariesUseCase
import com.eumeter.app.domain.usecase.RepairArchiveInvariantUseCase
import com.eumeter.app.domain.usecase.RepairDuplicateSessionsUseCase
import com.eumeter.app.domain.usecase.RepairOrphanRoomCapturesUseCase
import com.eumeter.app.domain.usecase.RepairRoomSurveyResidueUseCase
import com.eumeter.app.data.time.AlarmEngine
import com.eumeter.app.data.time.TimeKeeper
import com.eumeter.app.data.time.ensureTimeChannel
import androidx.glance.appwidget.updateAll
import com.eumeter.app.widget.PanelWidget
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class EumeterApplication : Application() {

    @Inject lateinit var enforceLocks: EnforceLockGracesUseCase
    @Inject lateinit var logPeriodSummaries: LogPeriodSummariesUseCase
    @Inject lateinit var generatePeriodReports: GeneratePeriodReportsUseCase
    @Inject lateinit var repairArchiveInvariant: RepairArchiveInvariantUseCase
    @Inject lateinit var repairRoomSurveyResidue: RepairRoomSurveyResidueUseCase
    @Inject lateinit var repairDuplicateSessions: RepairDuplicateSessionsUseCase
    @Inject lateinit var repairOrphanRoomCaptures: RepairOrphanRoomCapturesUseCase
    @Inject lateinit var settings: SettingsDataStore
    @Inject lateinit var metricRepository: MetricRepository
    @Inject lateinit var panelRepository: PanelRepository
    @Inject lateinit var timeKeeper: TimeKeeper
    @Inject lateinit var alarmEngine: AlarmEngine
    @Inject lateinit var syncDao: com.eumeter.app.data.local.dao.SyncDao

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Sync stamps (SYNC_ENGINE_SPEC.md §3–4): seed the writer id and the
        // HLC-lite clock floor as early as possible — rows created before the
        // seed lands carry writerId "" and are treated as legacy (harmless,
        // merely anonymous). The max-known-stamp seed restores clock
        // monotonicity across process death even if the wall clock regressed.
        appScope.launch {
            com.eumeter.app.domain.sync.SyncStamp.writerId = settings.getOrCreateInstallId()
            runCatching { syncDao.maxKnownStamp() }.getOrNull()
                ?.let { com.eumeter.app.domain.sync.SyncStamp.observe(it) }
        }
        // Crash forensics: whatever kills the app gets its full stack written
        // to filesDir/crash.log BEFORE the process dies, so "it crashed when I
        // closed the room" becomes a named line of code, not a guess. The
        // previous handler still runs (system dialog / process death intact).
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val log = java.io.File(filesDir, "crash.log")
                log.appendText(
                    "=== crash ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
                        .format(java.util.Date())} thread=${thread.name}\n" +
                        android.util.Log.getStackTraceString(throwable) + "\n",
                )
                if (log.length() > 200_000) {
                    val text = log.readText()
                    log.writeText(text.substring(text.length / 2))
                }
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
        appScope.launch {
            val graceMs = settings.pulseGraceMinutes.first().toLong() * 60_000L
            enforceLocks(graceMs)
        }
        appScope.launch {
            logPeriodSummaries()
        }
        appScope.launch {
            generatePeriodReports()
        }
        appScope.launch {
            repairArchiveInvariant()
        }
        appScope.launch {
            repairRoomSurveyResidue()
        }
        appScope.launch {
            repairDuplicateSessions()
        }
        appScope.launch {
            repairOrphanRoomCaptures()
        }
        // NOTE: no startup door repair — doors are derived ONLY for rooms
        // arriving via sync ingestion (BackupUseCase). Running it over all
        // rooms resurrected doors the user had deliberately removed.
        // Freeze forensics: a crash leaves a stack in crash.log, but a FREEZE
        // (main thread stuck) leaves nothing — this watchdog turns "it froze"
        // into the exact main-thread stack. A sentinel is posted to the main
        // looper; if it hasn't run within 5s, the UI is wedged and every
        // thread's stack is dumped to filesDir/anr.log (exported to the
        // backup's diagnostics/ folder on the next run).
        Thread(null, {
            val handler = android.os.Handler(mainLooper)
            while (true) {
                try {
                    val done = java.util.concurrent.CountDownLatch(1)
                    handler.post { done.countDown() }
                    val responded = done.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    if (!responded) {
                        runCatching {
                            val log = java.io.File(filesDir, "anr.log")
                            val main = mainLooper.thread
                            val sb = StringBuilder()
                            sb.append("=== UI FROZEN ")
                                .append(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT)
                                    .format(java.util.Date()))
                                .append(" — main thread stack:\n")
                            main.stackTrace.forEach { sb.append("  at ").append(it).append('\n') }
                            sb.append("--- other threads (truncated):\n")
                            Thread.getAllStackTraces().forEach { (t, st) ->
                                if (t !== main && st.isNotEmpty()) {
                                    sb.append("Thread ").append(t.name).append(" (").append(t.state).append(")\n")
                                    st.take(10).forEach { sb.append("  at ").append(it).append('\n') }
                                }
                            }
                            log.appendText(sb.toString())
                            if (log.length() > 300_000) {
                                val text = log.readText()
                                log.writeText(text.substring(text.length / 2))
                            }
                        }
                        // One dump per freeze episode, not one per loop tick:
                        // wait for the sentinel (i.e. recovery) before rearming.
                        done.await(60, java.util.concurrent.TimeUnit.SECONDS)
                    }
                    Thread.sleep(3_000)
                } catch (_: InterruptedException) {
                    return@Thread
                }
            }
        }, "eumeter-anr-watchdog").apply { isDaemon = true; start() }
        // The backup schedule the user chose must be TRUE, not just chosen:
        // WorkManager state can be lost (force-stop quirks, OS restores, a
        // crash between toggle and enqueue), and nothing else re-asserts it.
        // Reconcile on every launch — KEEP makes this a no-op when healthy.
        appScope.launch {
            val wm = androidx.work.WorkManager.getInstance(this@EumeterApplication)
            when (settings.backupSchedule.first()) {
                "daily" -> wm.enqueueUniquePeriodicWork(
                    com.eumeter.app.domain.usecase.BackupWorker.WORK_NAME,
                    androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                    androidx.work.PeriodicWorkRequestBuilder<com.eumeter.app.domain.usecase.BackupWorker>(
                        1, java.util.concurrent.TimeUnit.DAYS,
                    ).build(),
                )
                // Multi-device sync mode: WorkManager's 15-minute floor.
                "sync" -> wm.enqueueUniquePeriodicWork(
                    com.eumeter.app.domain.usecase.BackupWorker.WORK_NAME,
                    androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                    androidx.work.PeriodicWorkRequestBuilder<com.eumeter.app.domain.usecase.BackupWorker>(
                        15, java.util.concurrent.TimeUnit.MINUTES,
                    ).build(),
                )
                else -> wm.cancelUniqueWork(com.eumeter.app.domain.usecase.BackupWorker.WORK_NAME)
            }
        }

        // Time machinery: restore wall-clock timer runs (settling any countdown
        // that finished while the process was dead) and re-arm metric alarms.
        ensureTimeChannel(this)
        appScope.launch {
            timeKeeper.restore()
            alarmEngine.restore()
        }
        // Any metric change (create/edit/archive/delete) can change what should
        // ring when — re-arm from the source of truth, debounced.
        appScope.launch {
            metricRepository.observeActive().collectLatest {
                delay(500L)
                runCatching { alarmEngine.rescheduleAll() }
            }
        }
        // Keep home-screen Panel widgets in sync: re-render on any entry or
        // panel/metric change while the process is alive (widget taps run in
        // this process too, so they're covered either way). collectLatest +
        // delay debounces bursts; updateAll is a no-op with zero widgets.
        appScope.launch {
            merge(
                metricRepository.observeAllEntries().map { },
                panelRepository.observePanelsWithMetrics().map { },
            ).collectLatest {
                delay(500L)
                runCatching { PanelWidget().updateAll(this@EumeterApplication) }
            }
        }
    }
}
