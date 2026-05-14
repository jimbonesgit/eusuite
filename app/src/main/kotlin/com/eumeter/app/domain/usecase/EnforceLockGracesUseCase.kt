package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.repository.PulseRepository
import com.eumeter.app.domain.repository.MetricRepository
import javax.inject.Inject

class EnforceLockGracesUseCase @Inject constructor(
    private val pulseRepository: PulseRepository,
    private val metricRepository: MetricRepository,
) {
    suspend operator fun invoke(pulseGraceWindowMillis: Long) {
        val now = System.currentTimeMillis()
        pulseRepository.enforceLocks(now, pulseGraceWindowMillis)
        metricRepository.enforceEntryLocks(now)
    }
}
