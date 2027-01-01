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
        // EUMETER HAS READ THE FOLDER (its run began at this time): what eusync brought before then is no longer
        // owed to it (EusyncStore.owe). Not a request to sync: nothing starts.
        intent.getLongExtra("ingested_started_at", 0L).takeIf { it > 0L }?.let { startedAt ->
            runCatching {
                val store = EusyncStore.get(context)
                if (store.owedToEumeter() > 0) RunLog.note(context, "eumeter | read the folder (its run began ${(System.currentTimeMillis() - startedAt) / 1000} s ago): nothing owed to it now")
                store.ingested(startedAt)
            }
            // Awake anyway: is the last look overdue? (EusyncWorker.lookOverdueMs)
            if (EusyncWorker.lookOverdueMs(context.applicationContext) > 0L) {
                EusyncWorker.quickSyncNow(context.applicationContext, fromEumeter = true, overdue = true)
            }
            return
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
        // THE SELF-CHECK: every word from eumeter wakes this app, and an overdue look goes now instead of after
        // the grace (EusyncWorker.lookOverdueMs).
        val overdue = EusyncWorker.lookOverdueMs(app) > 0L
        // ONE SHARED ROOM, by name — the sync button in eumeter's room
        // banner. Only that room is carried, ahead of everything else
        // queued; the rest of the record is not touched by this press.
        // A room with its own mirror runs on its own; a room shared IN
        // PLACE (a folder inside the record's Drive folder) is the
        // record's mirror scoped to that folder. A name that is not a
        // shared room is not a sync request at all.
        intent.getStringExtra("room_name")?.takeIf { it.isNotBlank() }?.let { name ->
            val store = EusyncStore.get(context)
            val rooms = store.rooms().filter { it.kind != "main" }
            val room = rooms.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: rooms.firstOrNull {
                    it.name.substringAfterLast('/').equals(name.substringAfterLast('/'), ignoreCase = true)
                } ?: return
            if (room.mirrored) {
                EusyncWorker.syncRoomNow(context.applicationContext, room.key, thorough = !quick)
                return
            }
            store.rooms().firstOrNull { it.kind == "main" && it.mirrored }?.let { main ->
                EusyncWorker.syncRoomNow(
                    context.applicationContext, main.key, thorough = !quick,
                    scope = recordRoomScope(room.name),
                )
            }
            return
        }
        // WHY eumeter asked, in the history: a hole it found in another
        // device's journal (BackupUseCase.noteJournalGap) is worth a line
        // here, where the full check it triggers is also recorded.
        intent.getStringExtra("history_note")?.takeIf { it.isNotBlank() }?.let { note ->
            runCatching {
                val store = EusyncStore.get(context)
                val main = store.rooms().firstOrNull { it.kind == "main" }?.name ?: "your eumeter record"
                store.addSyncEvent(main, ok = true, note = note)
            }
        }
        // THE RECORD ALONE — eumeter's home arrow. The rooms shared in
        // place travel with the record's surface anyway; joined rooms have
        // their own arrow in their own banner.
        if (intent.getBooleanExtra("record_only", false)) {
            EusyncStore.get(context).rooms().firstOrNull { it.kind == "main" && it.mirrored }?.let { main ->
                EusyncWorker.syncRoomNow(
                    context.applicationContext, main.key, thorough = !quick, changedPath = changed,
                )
                return
            }
        }
        // ONLY A LOOK, while a session of the person's own is on eumeter's screen: nothing runs unless another device wrote.
        if (intent.getBooleanExtra("look", false)) { EusyncWorker.lookNow(app); return }
        when {
            // A named file AND quick: eumeter just wrote one journal and
            // wants the round trip. Carry that file, then take everyone
            // else's — the fastest possible "my note is on the other
            // device, and I have theirs".
            // These three are eumeter's AUTOMATIC asks (nobody pressed a
            // sync button): they wait a short grace and hold while the
            // eusync screen is up — see Looking.
            quick && changed != null ->
                EusyncWorker.quickSyncNow(
                    context.applicationContext, changedPath = changed,
                    append = intent.getBooleanExtra("append", false), fromEumeter = true, overdue = overdue,
                    session = intent.getBooleanExtra("session", false),
                )
            // Quick with nothing named: opening the app or a note, where
            // there is nothing new to send but other devices' recent work
            // is wanted now.
            quick -> EusyncWorker.quickSyncNow(context.applicationContext, fromEumeter = true, overdue = overdue)
            // Everything else is a full pass — eumeter finished a real
            // backup and the whole record may have moved.
            else -> EusyncWorker.requestNow(context.applicationContext, changedPath = changed, fromEumeter = true)
        }
    }
}

/** `rooms/A/rooms/B` for a room path "A/B" — the record folder's own nesting. */
internal fun recordRoomScope(roomPath: String): String =
    "rooms/" + roomPath.split('/').filter { it.isNotBlank() }.joinToString("/rooms/") { sanitizeDirName(it) }
