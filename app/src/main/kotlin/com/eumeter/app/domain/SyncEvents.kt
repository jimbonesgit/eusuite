package com.eumeter.app.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-process sync signals. Most of the UI already refreshes itself when
 * ingestion writes foreign changes into the database (Room flows recompose
 * the home grid, log, panels…); [ingestTick] exists for the screens that
 * deliberately DON'T live-observe — the standing-note editor holds its text
 * stable while you write, so it needs an explicit "the world changed
 * underneath you" nudge to refresh its fork banner or (when untouched)
 * reload.
 */
object SyncEvents {

    private val _ingestTick = MutableStateFlow(0L)

    /** Bumped after every ingest that applied foreign changes. */
    val ingestTick: StateFlow<Long> = _ingestTick

    fun bumpIngest() {
        _ingestTick.value++
    }
}
