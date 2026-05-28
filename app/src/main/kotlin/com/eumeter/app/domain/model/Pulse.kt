package com.eumeter.app.domain.model

data class Pulse(
    val id: Long = 0,
    val score: Int,
    val timestamp: Long,
    val editLockedAt: Long? = null,
    val note: String? = null,
)
