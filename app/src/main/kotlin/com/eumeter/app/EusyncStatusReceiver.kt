package com.eumeter.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface EusyncStatusEntryPoint {
    fun backupRunner(): com.eumeter.app.domain.usecase.BackupRunner
}

/**
 * The return half of the eumeter↔eusync seam: eusync reports every record
 * carry (success or failure) here, and the Backup & sync area shows it —
 * eumeter's backup section is the CONTROL PANEL for eusync, so it must show
 * what actually happened, not just that a broadcast was sent.
 *
 * AND THE MISSING LINK IN SYNC LATENCY (Jim: "still some minutes after
 * hitting sync on both devices"): eusync pulling another device's journal
 * puts the new lines IN THE FOLDER — nothing showed them to the user until
 * eumeter's own occasional pass happened to ingest them, which was gated to
 * roughly hourly. The send side was quick end to end; the receive side
 * pulled quickly and then sat on the result. So when a finished run says it
 * PULLED something, the ingest runs now — its incremental fast path makes
 * that cost proportional to the few new lines, and the tap made on the
 * other phone is on this screen seconds after the pull instead of whenever
 * the next pass happened by.
 */
class EusyncStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val running = intent.getBooleanExtra("running", false)
        val ingestOnly = intent.getBooleanExtra("ingest_only", false)
        if (!ingestOnly) {
            val editor = context.getSharedPreferences("eusync_status", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("running", running)
                .putString("note", intent.getStringExtra("note") ?: "")
                .putLong("at", intent.getLongExtra("at", System.currentTimeMillis()))
            // A "started" report carries no outcome — leave the last real one
            // alone rather than overwriting it with a default. Only a finished
            // run states ok/failed.
            if (!running) editor.putBoolean("ok", intent.getBooleanExtra("ok", true))
            editor.apply()
        }
        // New lines landed in the folder — merge them into the record NOW.
        // Debounced: a burst of finished runs (main + rooms) is one ingest,
        // and the runner queues a follow-up if one is already going.
        if (!running && intent.getIntExtra("pulled", 0) > 0) {
            val now = System.currentTimeMillis()
            if (now - lastIngestAt < 10_000L) return
            lastIngestAt = now
            runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    EusyncStatusEntryPoint::class.java,
                ).backupRunner().start("eusync-pulled", queueIfBusy = true)
            }
        }
    }

    private companion object {
        @Volatile
        private var lastIngestAt = 0L
    }
}
