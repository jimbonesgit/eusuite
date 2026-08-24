package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.model.Pulse
import com.eumeter.app.domain.repository.PulseRepository
import javax.inject.Inject

class LogPulseUseCase @Inject constructor(
    private val pulseRepository: PulseRepository,
) {
    suspend operator fun invoke(
        score: Int,
        sessionId: Long? = null,
        roomId: Long? = null,
        inRoomOnly: Boolean = false,
    ): Long {
        require(score in 1..100) { "Pulse score must be 1–100, got $score" }
        val pulse = Pulse(
            score = score,
            timestamp = System.currentTimeMillis(),
            sessionId = sessionId,
            roomId = roomId,
            inRoomOnly = inRoomOnly,
        )
        return pulseRepository.insert(pulse)
    }
}
