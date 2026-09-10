package com.eumeter.app.domain.usecase

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "THE RECORD IS BEING REWRITTEN — DON'T PRETEND TO BE READY."
 *
 * On 2026-09-10 a 525-note vault imported on the desktop reached this
 * phone as a 65 MB journal. Ingesting it took minutes, and for all of
 * those minutes every screen looked normal: panels drawn, the standing
 * note editor open and taking text, the sync arrow finishing and saying
 * it was done. A note edited in that window was lost.
 *
 * The rule: never show a working app while it is not one. A heavy ingest
 * flips this on, and anything that would write into the record says so and
 * waits instead of accepting an edit it might drop. Ordinary syncs — a few
 * rows — never touch it, because the common case must stay invisible.
 */
@Singleton
class IngestBusy @Inject constructor() {

    private val _busy = MutableStateFlow(false)

    /** True while a large ingest is rewriting the record. */
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    fun setHeavyIngest(active: Boolean) { _busy.value = active }
}
