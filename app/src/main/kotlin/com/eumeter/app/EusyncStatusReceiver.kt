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
        com.eumeter.app.FreezeWatch.note(
            "eusync status running=$running pulled=${intent.getIntExtra("pulled", 0)} ingestOnly=$ingestOnly",
        )
        if (!ingestOnly) {
            val editor = context.getSharedPreferences("eusync_status", Context.MODE_PRIVATE)
                .edit()
                .putBoolean("running", running)
                .putString("note", intent.getStringExtra("note") ?: "")
                .putLong("at", intent.getLongExtra("at", System.currentTimeMillis()))
            // Per-room carry state, when the report carries it — room
            // settings reads this to say "shared through eusync".
            intent.getStringExtra("rooms")?.let { editor.putString("rooms", it) }
            // A "started" report carries no outcome — leave the last real one
            // alone rather than overwriting it with a default. Only a finished
            // run states ok/failed.
            if (!running) {
                val ok = intent.getBooleanExtra("ok", true)
                editor.putBoolean("ok", ok)
                // A WAIT, not a failure: eusync found no usable network and
                // ran nothing. Settings says "waiting", never "couldn't".
                editor.putBoolean("waiting", intent.getBooleanExtra("waiting", false))
                // The last SUCCESSFUL carry, separately: revival keys off
                // "how long since something was carried", and a run that
                // failed every 15 minutes kept that stamp fresh — so the
                // one cure for a consent bounce (launching eusync) never
                // fired.
                if (ok) editor.putLong("okAt", intent.getLongExtra("at", System.currentTimeMillis()))
                // WHICH SNAPSHOTS ARE ON THE FAR SIDE. A run that pushed a
                // data.json and STARTED after our pass finished writing it
                // carried that snapshot; the journal may then roll rows up
                // to that pass's start (BackupUseCase.journalRollKeepAfter —
                // the 2026-10-27 hole). A run that started mid-write may
                // have read the older file: not confirmed, the next one is.
                if (ok) {
                    val startedAt = intent.getLongExtra("started_at", 0L)
                    val prefs = context.getSharedPreferences("eusync_status", Context.MODE_PRIVATE)
                    if (startedAt > 0L) intent.getStringExtra("pushed").orEmpty().split('\n')
                        .filter { it == "data.json" || it.endsWith("/data.json") }
                        .forEach { path ->
                            val writtenAt = prefs.getLong("snapshotWrittenAt.$path", 0L)
                            if (writtenAt > 0L && startedAt > writtenAt) {
                                editor.putLong("carriedSnapshotStartedAt.$path", prefs.getLong("snapshotStartedAt.$path", 0L))
                            }
                        }
                }
            }
            editor.apply()
        }
        // New lines landed in the folder — merge them into the record NOW.
        // NOT time-debounced: eusync reports main and each room one after
        // another, seconds apart, and a 10s "return early" here DROPPED
        // every report but the first — the run it started may already
        // have swept that room before its lines landed, and the runner's
        // queued follow-up (which the old comment promised) was never
        // asked for. The runner collapses a burst to ONE follow-up run
        // itself (queueIfBusy + pending), which is the debounce this needs.
        if (intent.getIntExtra("pulled", 0) > 0) com.eumeter.app.domain.SyncEvents.bumpFiles()
        if (!running && intent.getIntExtra("pulled", 0) > 0) {
            runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    EusyncStatusEntryPoint::class.java,
                ).backupRunner().start("eusync-pulled", queueIfBusy = true)
            }
        }
    }

}
