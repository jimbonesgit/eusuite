package com.eumeter.app

import android.app.Application
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.domain.usecase.EnforceLockGracesUseCase
import com.eumeter.app.domain.usecase.GeneratePeriodReportsUseCase
import com.eumeter.app.domain.usecase.LogPeriodSummariesUseCase
import com.eumeter.app.domain.usecase.RepairArchiveInvariantUseCase
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class EumeterApplication : Application() {

    @Inject lateinit var enforceLocks: EnforceLockGracesUseCase
    @Inject lateinit var logPeriodSummaries: LogPeriodSummariesUseCase
    @Inject lateinit var generatePeriodReports: GeneratePeriodReportsUseCase
    @Inject lateinit var repairArchiveInvariant: RepairArchiveInvariantUseCase
    @Inject lateinit var settings: SettingsDataStore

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
    }
}
