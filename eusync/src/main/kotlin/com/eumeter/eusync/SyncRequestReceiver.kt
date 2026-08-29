package com.eumeter.eusync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The seam between the apps (Jim: eumeter keeps its Backup area, eusync
 * does the carrying): when eumeter finishes writing its record — a manual
 * "Back up now", a scheduled run — it sends an explicit broadcast here, and
 * eusync immediately carries everything it holds. Explicit intents only; no
 * network anywhere in the exchange.
 */
class SyncRequestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // eumeter tells us who this install is. Remembering it is what lets
        // eusync recognise ITSELF in a revocation list — a device cannot
        // honour "you have been removed" if it does not know its own name.
        intent.getStringExtra("writer_id")?.takeIf { it.isNotBlank() }?.let {
            EusyncStore(context.applicationContext).writerId = it
        }
        // RE-ASSERT THE BACKGROUND SCHEDULE while we are awake.
        //
        // schedule() used to be called ONLY from MainActivity.onCreate, so
        // the periodic quick exchange existed only once someone had opened
        // eusync — and never came back after a force-stop, which clears an
        // app's jobs. Someone who set eusync up months ago and has not opened
        // it since would have had no periodic carry at all, leaving every
        // exchange to depend on eumeter poking it.
        //
        // KEEP policy, so this is a no-op whenever the work is already
        // healthy — but "no-op" still means two WorkManager database writes,
        // and eumeter can poke us several times a minute while someone is
        // working. Once a day is plenty to heal a schedule that got cleared,
        // so the rest are skipped on a cheap timestamp read.
        val prefs = context.applicationContext
            .getSharedPreferences("eusync_sched", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("assertedAt", 0L) > 24 * 60 * 60_000L) {
            prefs.edit().putLong("assertedAt", now).apply()
            runCatching { EusyncWorker.schedule(context.applicationContext) }
        }

        // eumeter may name the ONE file it just wrote (a quick push). Carry
        // exactly that instead of walking the record to rediscover it.
        val changed = intent.getStringExtra("changed_path")?.takeIf { it.isNotBlank() }
        val quick = intent.getBooleanExtra("quick", false)
        when {
            // A named file AND quick: eumeter just wrote one journal and
            // wants the round trip. Carry that file, then take everyone
            // else's — the fastest possible "my note is on the other
            // device, and I have theirs".
            quick && changed != null ->
                EusyncWorker.quickSyncNow(context.applicationContext, changedPath = changed)
            // Quick with nothing named: opening the app or a note, where
            // there is nothing new to send but other devices' recent work
            // is wanted now.
            quick -> EusyncWorker.quickSyncNow(context.applicationContext)
            // Everything else is a full pass — eumeter finished a real
            // backup and the whole record may have moved.
            else -> EusyncWorker.requestNow(context.applicationContext, changedPath = changed)
        }
    }
}
