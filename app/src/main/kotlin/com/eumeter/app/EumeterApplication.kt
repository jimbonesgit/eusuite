package com.eumeter.app

import android.app.Application
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.repository.MetricRepository
import com.eumeter.app.domain.repository.PanelRepository
import com.eumeter.app.domain.usecase.EnforceLockGracesUseCase
import com.eumeter.app.domain.usecase.GeneratePeriodReportsUseCase
import com.eumeter.app.domain.usecase.LogPeriodSummariesUseCase
import com.eumeter.app.domain.usecase.RepairArchiveInvariantUseCase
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
    @Inject lateinit var settings: SettingsDataStore
    @Inject lateinit var metricRepository: MetricRepository
    @Inject lateinit var panelRepository: PanelRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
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
