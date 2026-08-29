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
    private val quickPush: QuickPushUseCase,
) {
    private companion object {
        /** The thorough pass is a backstop here, never a per-open cost. */
        const val FULL_PASS_EVERY_MS = 60 * 60_000L
    }

    @Volatile
    private var lastRequestAt = 0L

    /** When the thorough pass last ran from a freshness check. */
    @Volatile
    private var lastFullAt = 0L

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
     * There is no schedule to consult any more: eusync owns WHEN syncing
     * happens, through and through (Jim), and eumeter simply asks for what
     * it needs when it needs it. Priority only changes urgency.
     */
    suspend fun request(reason: String, priority: Boolean = false) {
        val now = System.currentTimeMillis()
        val window = if (priority) 3_000L else 30_000L
        if (now - lastRequestAt < window) return
        if (settings.storageFolderUri.first() == null) return
        lastRequestAt = now
        // ASK EUSYNC FIRST, and cheaply. This is a FRESHNESS check — "has
        // anyone else written since I last looked" — and the answer lives
        // in the journals, which a quick exchange fetches in a couple of
        // requests. Starting a full backup for it was the heaviest possible
        // way to ask the cheapest possible question, and it meant opening a
        // note waited on a walk of the whole record.
        quickPush.requestPull(reason)
        // And that is USUALLY ALL. The journals carry every recorded
        // change, so a freshness check is answered by the quick exchange
        // alone — opening a note must never wait on a walk of the whole
        // record, which is minutes on a real dataset.
        //
        // The thorough pass is kept as an occasional backstop, not a
        // per-open cost: it rebuilds data.json and the readable
        // projections, and being an hour stale there costs nothing.
        val now2 = System.currentTimeMillis()
        if (priority && now2 - lastFullAt > FULL_PASS_EVERY_MS) {
            lastFullAt = now2
            backupRunner.start("check-$reason", queueIfBusy = false)
        }
    }
}
