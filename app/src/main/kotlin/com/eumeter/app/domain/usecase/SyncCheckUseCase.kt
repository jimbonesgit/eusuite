package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.SettingsDataStore
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The "did another device write?" nudge — the tight, concise inbound check
 * (Jim). Callers fire it at moments freshness matters: opening a standing
 * note, a foreground tick, returning to the app. It simply starts a backup
 * run — the fingerprint FAST PATH inside makes an unchanged check cost a few
 * metadata queries and nothing else, and a changed one flows straight into a
 * real ingest. Debounced (30s) so bursts of triggers collapse; silent when
 * sync mode is off or no folder is linked (an automatic check must never
 * surface a "no folder" error).
 */
@Singleton
class SyncCheckUseCase @Inject constructor(
    private val settings: SettingsDataStore,
    private val backupRunner: BackupRunner,
) {
    @Volatile
    private var lastRequestAt = 0L

    /**
     * A check the user is WAITING ON — opening a standing note is the case
     * that matters (Jim): you open it to read the latest, so an inbound
     * check must not be swallowed by a debounce meant for background ticks.
     *
     * Priority requests differ in three ways from routine ones:
     *  - they use a much shorter debounce (a burst still collapses, but two
     *    deliberate opens seconds apart both check);
     *  - they are QUEUED when a run is already going, instead of vanishing —
     *    the pending check runs the moment the current one finishes;
     *  - they fire whenever a folder is linked, not only in "sync" mode.
     *    Freshness on open is about the moment, not the schedule.
     */
    suspend fun request(reason: String, priority: Boolean = false) {
        val now = System.currentTimeMillis()
        val window = if (priority) 3_000L else 30_000L
        if (now - lastRequestAt < window) return
        // Routine nudges stay opt-in via the sync schedule; a check the user
        // is waiting on only needs somewhere to read from.
        if (!priority && settings.backupSchedule.first() != "sync") return
        if (settings.storageFolderUri.first() == null) return
        lastRequestAt = now
        backupRunner.start("check-$reason", queueIfBusy = priority)
    }
}
