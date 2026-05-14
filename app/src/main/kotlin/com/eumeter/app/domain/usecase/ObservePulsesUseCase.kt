package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.domain.repository.PulseRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObservePulsesUseCase @Inject constructor(
    private val pulseRepository: PulseRepository,
) {
    operator fun invoke(): Flow<List<Pulse>> = pulseRepository.observeAll()
}
