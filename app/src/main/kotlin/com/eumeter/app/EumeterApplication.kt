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
    @Inject lateinit var looseNotes: com.eumeter.app.domain.usecase.NewLooseNoteUseCase
    @Inject lateinit var clearForcedClockMetrics: com.eumeter.app.domain.usecase.ClearForcedClockMetricsUseCase
    @Inject lateinit var repairCabinets: com.eumeter.app.domain.usecase.RepairCabinetsUseCase
    @Inject lateinit var repairRoomSurveyResidue: RepairRoomSurveyResidueUseCase
    @Inject lateinit var repairDuplicateSessions: RepairDuplicateSessionsUseCase
    @Inject lateinit var repairSuffixedNames: com.eumeter.app.domain.usecase.RepairSuffixedNamesUseCase
    @Inject lateinit var repairOrphanRoomCaptures: RepairOrphanRoomCapturesUseCase
    @Inject lateinit var leaveRoom: com.eumeter.app.domain.usecase.LeaveRoomUseCase
    @Inject lateinit var settings: SettingsDataStore
    @Inject lateinit var phoneUseImport: com.eumeter.app.domain.usecase.PhoneUseImportUseCase
    @Inject lateinit var familyUseImport: com.eumeter.app.domain.usecase.FamilyUseImportUseCase
    @Inject lateinit var familyAnnouncer: com.eumeter.app.family.FamilyAnnouncer
    @Inject lateinit var metricRepository: MetricRepository
    @Inject lateinit var panelRepository: PanelRepository
    @Inject lateinit var alarmEngine: AlarmEngine
    @Inject lateinit var timerEngine: com.eumeter.app.data.time.TimerEngine
    @Inject lateinit var reminderEngine: com.eumeter.app.data.time.ReminderEngine
    @Inject lateinit var routineEngine: com.eumeter.app.data.routine.RoutineEngine
    @Inject lateinit var syncDao: com.eumeter.app.data.local.dao.SyncDao

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // The grounds follow the day and seasons unless this phone said not (Settings › Appearance).
        com.eumeter.app.ui.theme.Tones.load(this)
        // Sync stamps (SYNC_ENGINE_SPEC.md §3–4): seed the writer id and the
        // HLC-lite clock floor as early as possible — rows created before the
        // seed lands carry writerId "" and are treated as legacy (harmless,
        // merely anonymous). The max-known-stamp seed restores clock
        // monotonicity across process death even if the wall clock regressed.
        // The day change hour, for the shared time code (random alarms draw
        // inside the person's own day).
        appScope.launch { settings.dayChangeTime.collect { com.eumeter.ui.time.DayStart.set(it) } }
        // And the day the week begins on (a goal's weeks are the record's weeks).
        appScope.launch { settings.weekStartDay.collect { com.eumeter.ui.time.DayStart.setWeekStart(it) } }
        appScope.launch {
            com.eumeter.app.domain.sync.SyncStamp.writerId = settings.getOrCreateInstallId()
            runCatching { syncDao.maxKnownStamp() }.getOrNull()
                ?.let { com.eumeter.app.domain.sync.SyncStamp.observe(it) }
        }
        // Freeze forensics: a main thread that stalls gets its stack written
        // to filesDir/freeze.log, with the last few UI moments (entering or
        // leaving a room) beside it — so "leaving a room freezes" becomes a
        // named frame, not a guess repeated across sessions.
        FreezeWatch.start(this)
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
        // Where the phone is now — the backstop to the zone-change receiver.
        runCatching { com.eumeter.app.domain.ZoneTimeline.record(this) }
        // Phone use: does nothing unless switched on AND access granted.
        appScope.launch { runCatching { phoneUseImport.run() } }
        // The family's use streams (messages-use): only what a family app offers,
        // which it does only after the person turned it on there.
        appScope.launch { runCatching { familyUseImport.run() } }
        // Where the person is (room, session, house rules), told to the family.
        runCatching { familyAnnouncer.start(appScope) }
        appScope.launch {
            // Filing first: an unfiled note gets its cabinet and filing
            // panel here, so the archive invariant below never has to
            // guess a surface for it.
            runCatching { repairCabinets() }
            // Before the repair below, which would give each of them a tile.
            runCatching { clearForcedClockMetrics() }
            repairArchiveInvariant()
            // A title line written since names the note now, opened again or not.
            runCatching { looseNotes.settleAllNames() }
        }
        appScope.launch {
            repairRoomSurveyResidue()
        }
        appScope.launch {
            repairDuplicateSessions()
            // Names suffixed "·2" only because ANOTHER record on this device
            // had the name get it back (names are unique per record now).
            runCatching { repairSuffixedNames() }
        }
        appScope.launch {
            repairOrphanRoomCaptures()
            // No door leads to a deleted room (LeaveRoomUseCase).
            runCatching { leaveRoom.settleDoors() }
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
                                .append(", main thread stack:\n")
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
        // NO SCHEDULE HERE. All sync and backup timing belongs to eusync,
        // through and through (Jim): eumeter writes its record when it has
        // something to write — opening, leaving, or the sync button — and
        // calls eusync to carry it. A second scheduler in eumeter would be a
        // rival to the one that actually owns the job.
        //
        // Cancelled rather than merely not-enqueued: installs that ran the
        // old "daily"/"sync" schedules already have periodic work registered
        // with WorkManager, and that survives upgrades. Without this it would
        // keep firing forever with nothing left in the app that chose it.
        appScope.launch {
            runCatching {
                androidx.work.WorkManager.getInstance(this@EumeterApplication)
                    .cancelUniqueWork(com.eumeter.app.domain.usecase.BackupWorker.WORK_NAME)
            }
        }

        // Time machinery: re-arm metric alarms and reminders.
        ensureTimeChannel(this)
        appScope.launch {
            // The removed stopwatch/countdown left runs in the settings store.
            runCatching { settings.clearRetiredTimeRuns() }
            alarmEngine.restore()
            runCatching { timerEngine.restore() }
            runCatching { reminderEngine.rescheduleAll() }
            // eucalendar's events that have a reminder: when eumeter starts, at most once a day (family/FamilySets)
            kotlinx.coroutines.delay(20_000L)
            com.eumeter.app.family.FamilySets.follow(this@EumeterApplication, daily = true)
        }
        // Routines (docs/ROUTINES.md): listen for answered alarms, arm the
        // next time-triggered routine, and re-arm whenever routines change.
        runCatching { routineEngine.start() }
        // Any metric change (create/edit/archive/delete) can change what should
        // ring when — re-arm from the source of truth, debounced.
        appScope.launch {
            metricRepository.observeActive().collectLatest {
                delay(500L)
                runCatching { alarmEngine.rescheduleAll() }
                runCatching { reminderEngine.rescheduleAll() }
            }
        }
        // Keep home-screen Panel widgets in sync: re-render on any entry or
        // panel/metric change while the process is alive (widget taps run in
        // this process too, so they're covered either way). collectLatest +
        // delay debounces bursts; updateAll is a no-op with zero widgets.
        appScope.launch {
            // No widget placed, nothing to keep in sync: this flow rebuilt
            // every panel's metrics on each change, in every process —
            // background ones woken just to flush a journal included. A
            // newly placed widget renders through its own receiver.
            // BOTH widget kinds: the metric widget was left out of this loop
            // and only redrew on its own taps or the launcher's half-hour.
            val manager = androidx.glance.appwidget.GlanceAppWidgetManager(this@EumeterApplication)
            val hasWidgets = runCatching {
                manager.getGlanceIds(PanelWidget::class.java).isNotEmpty() ||
                    manager.getGlanceIds(com.eumeter.app.widget.MetricWidget::class.java).isNotEmpty()
            }.getOrDefault(true)
            // the redraw at the next reset, for when this process is gone (every start: a restart of the phone, an update)
            com.eumeter.app.widget.WidgetResetTick.arm(this@EumeterApplication)
            if (!hasWidgets) return@launch
            merge(
                // A change SIGNAL — the old form materialised the whole
                // entries table, every note version included, on every write
                // just to learn that something changed.
                metricRepository.observeEntriesChanged().map { },
                panelRepository.observePanelsWithMetrics().map { },
                // The newer machinery moves without an entry: an alarm armed
                // or disarmed, a reminder edited (both live in the metric's
                // config).
                metricRepository.observeActive().map { },
                // A RESET IS A CHANGE TOO, and no row need be written for it: a widget is a still picture, and
                // with nothing redrawing it at the metric's reset it showed yesterday's value, lit, until the
                // launcher's half-hourly redraw came round (2026-12-08). Once a minute, while the process
                // lives, the reset times of the live metrics are asked whether one has passed since the last
                // look; when one has, the widgets are redrawn. Wall clock against wall clock, so it holds
                // through sleep. With the process gone, widget/WidgetResetTick does the same from an ordinary
                // inexact alarm (no permission), set again here at every start.
                kotlinx.coroutines.flow.flow {
                    var looked = System.currentTimeMillis()
                    while (true) {
                        delay(60_000L)
                        val now = System.currentTimeMillis()
                        val anchors = runCatching {
                            metricRepository.observeActive().first().mapNotNullTo(HashSet()) { m ->
                                val cfg = com.eumeter.ui.model.ConfigCache.parse(m.config)
                                if (com.eumeter.app.domain.effectiveResetMode(cfg, m.inputType) == "fixed") cfg.optString("periodResetAnchor", "04:00") else null
                            }
                        }.getOrDefault(emptySet<String>())
                        if (anchors.any { com.eumeter.ui.time.periodAnchorMs(it, now) > looked }) emit(Unit)
                        looked = now
                    }
                },
            ).collectLatest {
                delay(500L)
                runCatching { PanelWidget().updateAll(this@EumeterApplication) }
                runCatching { com.eumeter.app.widget.MetricWidget().updateAll(this@EumeterApplication) }
            }
        }
    }
}
