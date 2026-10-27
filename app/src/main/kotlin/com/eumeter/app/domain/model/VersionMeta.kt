package com.eumeter.app.domain.model

/**
 * One standing-note version WITHOUT its text: what the version graph needs
 * (who wrote it, when, descending from what) and nothing a reader would
 * pay for. The editor shows the latest version and loads a past one's text
 * only when a merge or a review actually asks for it — history must not
 * burden usage (Jim, 2026-10-09).
 */
data class VersionMeta(
    val uid: String,
    val basedOnUids: String?,
    val timestamp: Long,
    val writerId: String,
    val updatedAt: Long,
)
