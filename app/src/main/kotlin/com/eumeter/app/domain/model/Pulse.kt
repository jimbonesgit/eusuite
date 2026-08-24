package com.eumeter.app.domain.model

data class Pulse(
    val id: Long = 0,
    val score: Int,
    val timestamp: Long,
    val editLockedAt: Long? = null,
    val note: String? = null,
    /** Free-form comma-separated tags (annotation). */
    val tags: String? = null,
    /** Room session link (room capture scoping); null = general stream. */
    val sessionId: Long? = null,
    /** Room link, independent of sessions; null = general only. */
    val roomId: Long? = null,
    /** True = room-only; false with roomId = kept in BOTH places. */
    val inRoomOnly: Boolean = false,
)
