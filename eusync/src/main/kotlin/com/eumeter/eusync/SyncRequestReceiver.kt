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
            EusyncStore.get(context).writerId = it
        }
        // RE-ASSERT THE BACKGROUND SCHEDULE while we are awake — and ASK
        // WORKMANAGER whether it needs it, rather than consulting a note
        // about the past.
        //
        // schedule() is otherwise called only from MainActivity.onCreate, so
        // the periodic exchange would exist only once someone had opened
        // eusync, and would never come back after a force-stop (which clears
        // an app's jobs). This receiver is the healing path, and it runs on
        // every poke from eumeter — including the one eumeter's BootReceiver
        // sends after each reboot, which is what makes recovery automatic
        // rather than dependent on the user noticing something is wrong.
        //
        // The guard used to be a 24-hour timestamp, written BEFORE the
        // scheduling call it was meant to record — so a throw (WorkManager
        // not yet initialised in a cold receiver-only process is the real
        // case) was swallowed and still marked as done, and the one path
        // that heals a cleared schedule could disable itself for a day.
        // Asking WorkManager is both more honest and cheap: two queries
        // against its own database, no worse than the KEEP-policy writes it
        // replaces, and it cannot go stale.
        val app = context.applicationContext
        if (!EusyncWorker.scheduled(app)) {
            runCatching { EusyncWorker.schedule(app) }
        }

        // eumeter may name the ONE file it just wrote (a quick push). Carry
        // exactly that instead of walking the record to rediscover it.
        val changed = intent.getStringExtra("changed_path")?.takeIf { it.isNotBlank() }
        val quick = intent.getBooleanExtra("quick", false)
        // ONE ROOM, by name — the sync button in eumeter's room banner.
        // Only that room is carried, ahead of everything else queued; the
        // personal record is not touched by this press.
        intent.getStringExtra("room_name")?.takeIf { it.isNotBlank() }?.let { name ->
            val store = EusyncStore.get(context)
            val rooms = store.rooms().filter { it.kind != "main" && it.mirrored }
            val room = rooms.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: rooms.firstOrNull {
                    it.name.substringAfterLast('/').equals(name.substringAfterLast('/'), ignoreCase = true)
                }
            if (room != null) {
                EusyncWorker.syncRoomNow(context.applicationContext, room.key, thorough = !quick)
                return
            }
        }
        when {
            // A named file AND quick: eumeter just wrote one journal and
            // wants the round trip. Carry that file, then take everyone
            // else's — the fastest possible "my note is on the other
            // device, and I have theirs".
            quick && changed != null ->
                EusyncWorker.quickSyncNow(
                    context.applicationContext, changedPath = changed,
                    append = intent.getBooleanExtra("append", false),
                )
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
