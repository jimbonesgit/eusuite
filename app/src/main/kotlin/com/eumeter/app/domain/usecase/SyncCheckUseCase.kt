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

    suspend fun request(reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastRequestAt < 30_000) return
        if (settings.backupSchedule.first() != "sync") return
        if (settings.storageFolderUri.first() == null) return
        lastRequestAt = now
        backupRunner.start("check-$reason")
    }
}
