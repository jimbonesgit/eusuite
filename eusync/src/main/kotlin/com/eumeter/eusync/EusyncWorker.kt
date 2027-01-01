package com.eumeter.eusync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.NetworkType
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.eumeter.eusync.core.DriveEndpoint
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.WalkSchedule
import com.eumeter.eusync.core.WebDavClient
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * The silent half of eusync (Jim: "eusync silently in the background doing
 * all the important work"): a gentle periodic pass over everything carried —
 * the record and every room — plus a one-shot on app open. Anything that
 * can't run right now (no account yet, consent needed, folder gone) is
 * skipped quietly and retried next round; the app surfaces details when
 * opened.
 */
class EusyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    /**
     * Required for expedited work below Android 12, where "expedited" is
     * implemented as a short foreground service — without this the run
     * crashes instead of starting. Above 12 it is only consulted if the
     * system decides to surface the job, so the quiet path stays quiet
     * either way: a low-importance, no-sound line that says what is
     * happening and disappears when the carry ends.
     */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL, "Syncing",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { description = "Shown only while eusync is carrying your files." },
            )
        }
        val note = Notification.Builder(applicationContext, CHANNEL)
            .setContentTitle("eusync")
            .setContentText(RoomSync.currentOp.ifBlank { "carrying your record" })
            .setSmallIcon(R.drawable.ic_plane).setColor(0xFFFD5F3A.toInt())
            // Since when this run has been going — a carrying line with
            // no time on it cannot be told from one that is stuck.
            .setWhen(RoomSync.runningSince.takeIf { it > 0L } ?: System.currentTimeMillis())
            .setShowWhen(!com.eumeter.common.HiddenClock.hidden)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(
                NOTE_ID, note,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTE_ID, note)
        }
    }

    override suspend fun doWork(): Result {
        val store = EusyncStore.get(applicationContext)
        // A run the USER asked for, or one following eumeter's own write,
        // never takes the fast path. The cheap check trusts SAF's size+mtime
        // metadata, which is exactly what an explicit "sync now" cannot
        // afford to trust: the one moment someone taps sync is the moment
        // they KNOW they changed something. Walking is the whole point.
        val thorough = inputData.getBoolean(KEY_THOROUGH, false)
        val changedPath = inputData.getString(KEY_CHANGED_PATH)?.takeIf { it.isNotBlank() }
        // ONE ROOM ONLY, when asked for one (the room's own sync button in
        // eusync or in eumeter). Everything else is left alone this run.
        val onlyRoom = inputData.getString(KEY_ROOM)?.takeIf { it.isNotBlank() }
        // ONE SUBTREE of that room's mirror (`rooms/Gym`): a room that is a
        // folder inside the record, synced by its own buttons.
        val scope = inputData.getString(KEY_SCOPE)?.takeIf { it.isNotBlank() }
        // EUSAFE'S VAULT AND NOTHING ELSE: eusafe asked ([vaultNow]), the person is looking at its page.
        val vaultOnly = inputData.getBoolean(KEY_VAULT, false)
        // EUBOOKS' LIBRARY AND NOTHING ELSE: the books' own lane ([booksSoon]). The record is left alone.
        val booksOnly = inputData.getBoolean(KEY_BOOKS, false)
        // EUREFERENCES ASKED FOR ITS PDF NOW ([refsNow]): the libraries' lane, for eureferences alone, and its person
        // is watching: it does not step aside, it waits its turn.
        val refsOnly = inputData.getBoolean(KEY_REFS, false)
        val kind = when {
            refsOnly -> "eureferences' ask"
            booksOnly -> "books lane"
            vaultOnly -> "eusafe's ask"
            isCatchUp() -> "catch-up ${inputData.getInt(KEY_CATCHUP, 0)}"
            isPeriodic() -> if (inputData.getBoolean(KEY_QUICK, false)) "timed pass" else "six-hourly pass"
            isFromEumeter() -> "eumeter's ask"
            else -> "pressed"
        }
        fun log(line: String) = RunLog.note(applicationContext, "$kind | $line")
        if (booksOnly && !refsOnly) {
            // Nobody is waiting on a library: it steps aside for a run in flight, an open screen and the pause, and
            // comes round again by itself.
            val busy = RoomSync.runningSince != 0L
            if (busy || Looking.shown || store.paused) {
                log("stepped aside: " + (if (busy) "a run is going" else if (Looking.shown) "the screen is up" else "paused"))
                if (!store.paused) booksSoon(applicationContext, inputData.getString(KEY_ROOM).orEmpty(), again = true)
                return Result.success()
            }
        }
        // HOW LATE the timed pass is. Android may hold it back (Doze, battery saver, a low battery, the allowance of
        // background time it gives an app that is not charging) and nothing in eusync runs to notice; the next pass
        // that does run says how long it had been, so the run log shows a held-back hour as a held-back hour.
        if (isPeriodic() && inputData.getBoolean(KEY_QUICK, false)) {
            val last = store.lastTickAt()
            val now = System.currentTimeMillis()
            if (last > 0L && now - last > 25 * 60_000L) {
                // with what could have held it: the timed pass waits for a battery that is not low, and Android
                // holds an app that is not Unrestricted
                val battery = runCatching {
                    applicationContext.getSystemService(android.os.BatteryManager::class.java)
                        ?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                }.getOrNull()
                val unrestricted = runCatching {
                    applicationContext.getSystemService(android.os.PowerManager::class.java)
                        ?.isIgnoringBatteryOptimizations(applicationContext.packageName)
                }.getOrNull()
                log("LATE: ${(now - last) / 60_000L} min since the last timed pass (every 15 min is asked for; Android held it back, or the phone was off)" +
                    " | battery now ${battery ?: "?"}%, charging ${isCharging(applicationContext)}, battery setting " +
                    (when (unrestricted) { true -> "Unrestricted"; false -> "NOT Unrestricted"; else -> "unknown" }))
            }
            store.setLastTickAt(now)
        }
        // "Stop" stops THIS PASS — every room of it. The flag is reset here,
        // once, and never per room: reset inside each room's sync let the
        // next room start fresh a moment after the press, so Stop looked
        // like it did nothing.
        //
        // BUT ONLY ONCE THE PREVIOUS RUN HAS ACTUALLY ENDED. Android stops
        // a plain background job after ten minutes and WorkManager
        // re-enqueues it at once (WorkerWrapper: "Worker exceeding a 10 min
        // execution window" → ENQUEUED). The stopped run's engine call is
        // blocking, so it is still going when this re-run starts; the
        // watchdog below has asked it to stop at its next safe point, and
        // resetting the flag here would UN-stop it — the old run would
        // finish in full, this one would then queue behind it and do the
        // same work again, and so on for as long as the phone stayed awake
        // ("immediately after ending it restarts" — Jim). So: a requested
        // run waits for the old one to wind down (it was going to wait for
        // the lock anyway); an unattended tick just goes away, as its
        // busy-skip always did, and comes round again.
        if (RoomSync.runningSince != 0L) {
            // A catch-up that finds a run going has nothing to add: that run
            // is the carry it was waiting to make.
            // UNLESS THAT RUN IS EUBOOKS' PASS, which carries nothing of the record: stepping aside for it lost
            // the record its turn for another fifteen minutes. It gives way within one piece to anyone who says
            // they are waiting (RoomSync.wanted), so the timed pass waits that moment too.
            if (isUnattended() && !RoomSync.booksRunning) {
                log("stepped aside: a run is already going (${RoomSync.currentOp.take(80)})")
                return Result.success()
            }
            RoomSync.wanted.incrementAndGet()
            try {
                while (RoomSync.runningSince != 0L) kotlinx.coroutines.delay(500)
            } finally {
                RoomSync.wanted.decrementAndGet()
            }
        }
        // THE SCREEN IS UP = nothing automatic starts (see Looking). A
        // periodic tick that fires while someone is reading the status
        // goes away and comes round again; one of eumeter's own asks
        // HOLDS here — before touching the record, the network or the
        // live line — until the screen is left, then goes ahead as asked.
        // Hand-asked runs are the person asking and go straight through.
        if (Looking.shown && isPeriodic()) { log("stepped aside: the eusync screen is up"); return Result.success() }
        if (Looking.shown && (isFromEumeter() || isCatchUp())) {
            val until = System.currentTimeMillis() + LOOK_HOLD_MAX_MS
            while (Looking.shown && System.currentTimeMillis() < until) kotlinx.coroutines.delay(1_000)
            // Still looking after that long: come back later rather than
            // sit on a WorkManager slot for good (the journal keeps the rows).
            // AS A CATCH-UP ON ITS OWN LANE, never Result.retry(): a retry
            // parks THIS lane on the exponential backoff (1, 2, 4… minutes,
            // hours after a few), and while it sits there ENQUEUED every
            // new ask for the lane — eumeter's on-close push, the opened
            // note's pull, the Quick sync button — is dropped as "one
            // already waiting" (quickSyncNow). A desktop edit sat
            // uncarried through "multiple sync rounds" that way
            // (Jim, 2026-10-12).
            if (Looking.shown) { log("held for the open screen for 8 min, a catch-up follows"); queueCatchUp(); return Result.success() }
        }
        // ONLY A LOOK, every minute while a session of the person's own is on eumeter's screen ([lookNow]): one request
        // of Drive's feed, and no run at all unless another device has written. Where the feed cannot say (WebDAV, a
        // feed not proven yet) the folders are looked into, as eumeter's ask always did, every three minutes at most.
        if (inputData.getBoolean(KEY_PEEK, false)) {
            if (store.paused || RoomSync.runningSince != 0L) return Result.success()
            val main = store.rooms().firstOrNull { it.kind == "main" && it.mirrored } ?: return Result.success()
            val moved = runCatching {
                Looks.surfaces(store).firstOrNull { it.key == main.key }?.let { Looks.of(applicationContext)?.journalsMoved(it) }
            }.getOrNull()
            if (!peekGoesOn(moved, System.currentTimeMillis() - store.lookedAt(main.key))) return Result.success()
            log(if (moved == true) "another device has written: a quick sync follows" else "the feed cannot say: the folders are looked into")
        }
        com.eumeter.eusync.core.SyncInterrupt.reset()
        RoomSync.runKind = kind
        // PAUSED = the timers return at once. Only the unattended runs:
        // a hand-pressed button is the person asking, and they can see
        // the switch on the same screen.
        if (isUnattended() && store.paused) { log("stepped aside: paused"); return Result.success() }
        // THE SIX-HOURLY PASS IS QUICK TOO, unless a proper walk is due.
        // It used to be the one unattended run that was NOT quick, so it
        // walked the whole record whenever the fingerprint had been
        // dropped — and every quick pass that moved a byte drops it. That
        // is a full listing walk four times a day, in the middle of
        // whatever the person was doing, on a phone that had just synced
        // fine ("still seems to be doing full syncs every time" — Jim).
        // The desktop's heartbeat already works this way: quick, and a
        // walk only when WalkSchedule says the nightly one is owed.
        val walkDue = isPeriodic() && !inputData.getBoolean(KEY_QUICK, false) &&
            store.rooms().any { it.mirrored && WalkSchedule.due(store.lastFullWalkAt(it.key)) } &&
            // "Wi-Fi only for the full check": on mobile data the pass stays quick.
            !Net.holdFullCheck(applicationContext)
        val quick = inputData.getBoolean(KEY_QUICK, false) || (isPeriodic() && !walkDue)
        // The CONNECTED constraint is satisfied by networks that still can't
        // carry this app's traffic — unvalidated Wi-Fi, Data Saver blocking
        // background data, a background-restricted app. Running anyway just
        // manufactures "unable to resolve host" failures. Check first, and
        // tell eumeter WHY nothing was carried.
        //
        // Deliberately NOT Result.retry(): retry is a TIMER, and a timer is
        // the one thing that burns battery while offline — waking every
        // backoff interval on a plane only to rediscover there is still no
        // network. Ending the run lets the NETWORK CONSTRAINT do the
        // waiting instead: the OS re-runs this work the moment a usable
        // network appears, and costs nothing at all until it does.
        Net.problem(applicationContext, background = true)?.let { why ->
            if (booksOnly) {
                log("no run: waiting for the network ($why)")
                booksSoon(applicationContext, inputData.getString(KEY_ROOM).orEmpty(), again = true)
                return Result.success()
            }
            store.rooms().firstOrNull { it.mirrored && it.kind == "main" }?.let { main ->
                // SAID IN BOTH PLACES. This told eumeter and wrote nothing
                // here, so eumeter's settings read "couldn't carry it — no
                // connection" while eusync's own history showed no such
                // run (Jim). It is not a failure — no run happened — so
                // it goes in as a quiet wait that folds with the next one,
                // and eumeter is told it is a wait, not a failed carry.
                store.addSyncEvent(
                    main.name, ok = true, skipped = true,
                    note = "waiting for the network: $why; nothing carried",
                )
                reportToEumeter(
                    applicationContext, false,
                    "waiting to sync: $why (carries itself when the network is back)",
                    waiting = true,
                )
            }
            log("no run: waiting for the network ($why), a catch-up follows")
            // "Carries itself when the network is back" has to be TRUE: the
            // network this run saw already satisfied the constraint, so
            // ending here left nothing queued for the moment it works.
            queueCatchUp()
            return Result.success()
        }
        // ASK EUMETER FOR ANYTHING NEW, first — but only on the UNPROMPTED
        // runs, the timers nobody is waiting on.
        //
        // eumeter keeps no scheduler: it writes its journal when something
        // happens (opening, capturing, leaving, closing a note) and nothing
        // otherwise. A phone left alone for days would therefore be carried
        // punctually and carried STALE — eusync healthy, the record old.
        // One broadcast fixes that, and eumeter answers it by appending
        // whatever the database holds that the journal does not.
        //
        // Skipped when eumeter is the one who asked for this run (a request
        // carries KEY_THOROUGH or a changed path or is the quick one-shot):
        // it has just written, so asking it to write again is a wakeup for
        // nothing. Only the periodic passes go through here.
        if (isUnattended() && !booksOnly) {
            runCatching {
                applicationContext.sendBroadcast(
                    android.content.Intent("com.eumeter.app.action.EUSYNC_FLUSH")
                        .setPackage("com.eumeter.app")
                        // eumeter's process is usually not alive between
                        // runs, and Android drops broadcasts to a stopped
                        // package unless the sender opts in — the same rule
                        // that governs every message in the other direction.
                        .addFlags(android.content.Intent.FLAG_INCLUDE_STOPPED_PACKAGES),
                )
            }
            // Give it a moment to land and append. The carry is about to
            // walk the folder either way, so waiting a beat costs nothing
            // and is the difference between carrying today's rows and
            // carrying them next cycle. If it does not answer in time the
            // run proceeds regardless — nothing here depends on it.
            kotlinx.coroutines.delay(3_000)
        }
        val account = GoogleStandIn.account(applicationContext)
        var networkFailed = false
        // Did anything actually break? A run that ends in failure must not
        // report success: WorkManager's backoff is the only thing that
        // retries a transient server error sooner than the next timer, and
        // a permanent `success()` also means nothing can ever observe a
        // FAILED state.
        var anyFailed = false
        // A failure only a PERSON can clear (signed out, consent bounce)
        // or one that is by design not retried (a hand-pressed quick that
        // declined) must not become Result.retry(): that spawned a backoff
        // ladder of retries beside the next tick, each re-sounding the
        // "needs attention" notification.
        var permanentFailed = false
        // ROOMS FIRST, NEWEST FIRST, THE RECORD LAST. A shared room is the
        // thing another person is waiting on, and a room joined a minute
        // ago is the one they are waiting on most; the record is only ever
        // for this person's other devices. Stored order was insertion
        // order, which put the record first because it was set up first.
        val all = store.rooms()
        val ordered = (all.filter { it.kind != "main" }.asReversed() + all.filter { it.kind == "main" })
            .filter { onlyRoom == null || it.key == onlyRoom }
        var anySucceeded = false
        var stopped = false
        // Something was SEEN in the folder and not taken, or the folder could not be looked into at all, for a
        // reason that passes (MirrorSync.Result.retrySoon): asked again in a minute, on the catch-up lane, not
        // left to the next timed pass.
        var owesAnotherLook = false
        // THE WATCHDOG: two jobs, one coroutine, alive for the whole pass.
        //
        // 1. A run that lives past a few seconds is promoted to a foreground
        //    job. Android ends a plain background job at ten minutes; the
        //    walk over a big record, or a 12 MB record upload on a slow
        //    link, is longer than that. getForegroundInfo was written for
        //    this and never called — so every long run was stopped by the
        //    OS, re-enqueued, and re-run from the start, while the stopped
        //    one carried on unseen. Promoted late on purpose: the
        //    15-minute quick tick is seconds and must stay invisible (the
        //    notification is low-importance and disappears with the run).
        //    Best effort — Android 12+ may refuse a foreground start from
        //    the background, and that is exactly what job 2 is for.
        //    Re-asserted every few seconds so the line follows the file
        //    being carried, and a run can be told from a stuck one.
        //
        // 2. When WorkManager stops this worker (the ten-minute limit, a
        //    REPLACE from a newer request, a constraint lost), this
        //    coroutine is cancelled with it — and the engine's blocking
        //    call is NOT. It would run on as a zombie holding the sync
        //    lock, with the re-enqueued copy queued behind it to do the
        //    identical work again. Instead the engine is asked to stop at
        //    its next safe point, exactly as the Stop button does; every
        //    agreement is checkpointed, so the re-run carries on from
        //    where this one left off rather than from the top.
        val watchdog = kotlinx.coroutines.CoroutineScope(
            kotlin.coroutines.coroutineContext,
        ).launch {
            try {
                kotlinx.coroutines.delay(FOREGROUND_AFTER_MS)
                while (true) {
                    if (RoomSync.runningSince != 0L) {
                        runCatching { setForeground(getForegroundInfo()) }
                    }
                    kotlinx.coroutines.delay(5_000)
                }
            } finally {
                if (isStopped) {
                    // WHY Android stopped it, where it says (Android 12+): the allowance ran out, a constraint
                    // was lost, the ten-minute limit, a newer ask replaced it.
                    val reason = if (Build.VERSION.SDK_INT >= 31) runCatching { stopReason }.getOrNull() else null
                    log("STOPPED by the system or a newer ask" + (reason?.let { " (stop reason $it)" } ?: "") + " at: ${RoomSync.currentOp.take(80)}")
                    com.eumeter.eusync.core.SyncInterrupt.request(
                        "interrupted by the system",
                    )
                }
            }
        }
        // THE CHEAP LOOK (eusync-core CheapLook; docs/EUSYNC_SPEC.md §11; Jim, 2026-12-21: "most of the checks a lil
        // ping no changes and its done"). The timed look asks Drive's changes feed once, for everything this account's
        // eusync carries; only a part the feed says moved (or one of its belts asks for) has its folders listed. Every
        // other run (a press, eumeter's ask, a full check, a catch-up, one room, the vault's or books' own lane) looks
        // in the folders as before: `plan` is null and every part below runs as it always did.
        val cheap = if (isPeriodic() && quick && !thorough && changedPath == null && onlyRoom == null && scope == null && !vaultOnly && !booksOnly && account != null) Looks.of(applicationContext) else null
        // (whether eusafe lets eusync carry what it shares through rooms: asked once, and only if a room has its own storage;
        // no answer counts as yes, so the look is named as it always was)
        val eusafeShares by lazy { runCatching { SeamCarryPort.eusafe(applicationContext) != null }.getOrDefault(true) }
        val plan = cheap?.let { c -> runCatching { c.plan(Looks.surfaces(store) { eusafeShares }) }.getOrNull() }
        plan?.let { log("look | " + it.line()) }
        val part = com.eumeter.eusync.core.CheapLook
        for (room in ordered) {
            if (!room.mirrored || stopped) continue
            // Already stood down for this record: don't touch the network
            // at all, and don't log a "failure" every cycle.
            //
            // But DO say so once per run. The old comment said "the notice on
            // screen is the standing explanation", and that assumed someone
            // opens eusync — the whole point of this app is that they never
            // have to. A revoked record was skipped in total silence forever,
            // which looks exactly like a record that is up to date.
            val rev = store.revoked(room.key)
            if (rev != null) {
                val who = rev.byName.takeIf { it.isNotBlank() }?.let { " by $it" } ?: ""
                val why = "stopped syncing: this device was removed$who"
                store.putRoom(room.copy(lastSyncNote = why))
                store.addSyncEvent(room.name, ok = false, note = why)
                reportToEumeter(
                    applicationContext, false,
                    if (room.kind == "main") why else "${room.name}: $why",
                )
                continue
            }
            // NO ACCOUNT = NOTHING CAN BE CARRIED, and silence about it is
            // the worst possible answer. Signing out, clearing Play Services
            // data, or a profile change all land here, and this used to skip
            // the room without a word — so eusync went on running its timers
            // faithfully, carrying nothing, while eumeter's last status still
            // said "up to date". The network path above already reports its
            // reason; this one must too.
            if (room.recipe != "webdav" && account == null) {
                log("no run for ${room.name}: not signed in")
                if (room.kind == "main") {
                    reportToEumeter(
                        applicationContext, false,
                        "not signed in: open eusync once to reconnect the account",
                    )
                }
                store.putRoom(room.copy(lastSyncNote = "failed: not signed in"))
                // The history must say what eumeter is told (Jim).
                store.addSyncEvent(room.name, ok = false, note = "not signed in: open eusync once to reconnect the account")
                // Same class of problem as a consent bounce, same answer: it
                // will never clear on its own, so say so once rather than
                // retry in silence forever.
                notifyNeedsAttention(applicationContext, since = room.lastSyncAt)
                permanentFailed = true
                continue
            }
            val endpoint: Endpoint = when (room.recipe) {
                "webdav" -> WebDavClient(
                    baseUrl = room.endpoint.optString("url"),
                    user = room.endpoint.optString("user").takeIf { it.isNotBlank() },
                    secret = room.endpoint.optString("secret").takeIf { it.isNotBlank() },
                )
                else -> FixedRooms.endpoint(
                    store, room,
                    DriveEndpoint(
                        DriveClient(applicationContext, account!!, background = true).rest,
                        room.endpoint.optString("folderId"),
                    ),
                )
            }
            var recordCarried = false
            var quickDeclined = false
            // eusafe asked for its vault alone: the record is left as it is.
            if (vaultOnly || booksOnly) recordCarried = true
            else runCatching {
                // A FULL CHECK EXCHANGES JOURNALS FIRST. The walk over a big
                // record (thousands of cabinet files) can take minutes, and
                // the note someone just wrote must not wait behind it: the
                // quick pass is seconds, so it goes first, and the walk
                // then reconciles at its own pace. Best effort — a declined
                // quick exchange is exactly what the walk settles.
                if (thorough && !quick && changedPath == null) {
                    runCatching {
                        RoomSync(applicationContext, endpoint, store, background = true)
                            .sync(room, quick = true, waitIfBusy = !isPeriodic(), escalate = false, scope = scope)
                    }
                    com.eumeter.eusync.core.SyncInterrupt.check()
                }
                val result = RoomSync(applicationContext, endpoint, store, background = true)
                    .sync(
                        room, thorough = thorough, changedPath = changedPath, quick = quick,
                        far = plan?.look(room.key, part.RECORD) ?: true, lookNote = plan?.kind(room.key, part.RECORD),
                        // Hand-asked and eumeter-triggered runs QUEUE behind
                        // a sync already in flight; only the timers skip.
                        waitIfBusy = !isPeriodic(),
                        // Only the unattended periodic tick may turn a
                        // declined quick exchange into a full pass — the
                        // quick button and eumeter's pokes stay quick.
                        escalate = isPeriodic(),
                        scope = scope,
                    )
                store.putRoom(
                    room.copy(
                        lastSyncAt = System.currentTimeMillis(),
                        lastSyncNote = result.note(),
                    ),
                )
                // The in-place rooms this run covered are stamped by RoomSync itself (stampInPlaceRooms): every
                // record run that covers a room is that room's run, not only one narrowed to it.
                if (result.retrySoon) owesAnotherLook = true
                anySucceeded = true
                recordCarried = true
            }.onFailure { e ->
                // Colliding with a running sync is normal — skip quietly.
                // A REAL failure must not leave the previous "up to date"
                // note standing as if this run had worked.
                //
                // The test is SyncBusyException, not IllegalStateException:
                // the broad catch also swallowed a revocation, a vanished
                // mirror folder and every write error, so those left the
                // previous note standing and reported nothing — a record
                // could stop syncing for good and still read "up to date".
                if (e is com.eumeter.eusync.core.SyncInterruptedException) {
                    // Stopped at a safe point — by the person, or by the
                    // watchdog when the OS ended this job. Not a failure
                    // and not a retry: for the whole pass, so the rooms
                    // after this one are not started. A system stop is
                    // re-enqueued by WorkManager itself and resumes from
                    // the checkpoints; a person's stop stays stopped.
                    val who = e.message ?: com.eumeter.eusync.core.SyncInterrupt.STOPPED_BY_YOU
                    // WHERE IT STOOD, so the screen can answer "where was
                    // it?" after the live line is gone.
                    val at = RoomSync.lastStep.ifBlank { null }
                    store.putRoom(room.copy(
                        lastSyncNote = who + (at?.let { " at $it" } ?: "") + "; the next run carries on",
                    ))
                    stopped = true
                } else if (e !is SyncBusyException) {
                    val why = Net.describeFailure(applicationContext, e, true)
                    store.putRoom(room.copy(lastSyncNote = "failed: $why"))
                    // NEEDS A PERSON — the one failure class that will never
                    // clear itself. Google has asked for consent again (a
                    // password change, an access revocation, a scope or
                    // policy change), and a worker cannot show Google's
                    // screen. Left alone this retried every cycle forever
                    // while reporting success, so syncing simply stopped and
                    // nothing ever said so. This is the reason eusync holds
                    // POST_NOTIFICATIONS: to be able to say "I need you" the
                    // one time it is true.
                    val consent = rootIsConsent(e)
                    if (consent) notifyNeedsAttention(applicationContext, since = room.lastSyncAt)
                    val declinedQuick = e.message?.contains("couldn't exchange quickly") == true
                    quickDeclined = declinedQuick
                    // TELL EUMETER. RoomSync reports failures that escape its
                    // own try, but only for the main record — so a shared
                    // room could be broken for months with the user's only
                    // clue being a line inside eusync, an app they are not
                    // supposed to need to open. Say which room it was.
                    if (room.kind != "main") {
                        reportToEumeter(
                            applicationContext, false, "${room.name}: $why",
                        )
                    }
                    if (consent || declinedQuick) permanentFailed = true else anyFailed = true
                }
                if (isNetworkTrouble(e)) networkFailed = true
            }
            // EUSAFE'S VAULT, WITH EVERY RUN (RoomSync.syncVault; Jim, 2026-12-20: "the vault SHOULD be synced with
            // quick sync"): quick or full, pressed, timed, eumeter's own ask or a catch-up, both ways. No hourly
            // rule, and nothing this phone has to know first: eusafe's folder beside the record is listed each time.
            // Also when the record's own quick exchange was declined (the vault has no part in that). A vault that
            // could not go is SAID: on the card, in eumeter's line and the history, never under a plain success.
            // CHEAP LOOK HOOK, the one place the changes feed touches the vault's carrying: on a timed look whose feed
            // said the vault's folder did not move, and with nothing of the vault waiting on this phone, the pass is
            // not run (vaultLook); when it ran, the feed is told what it took and sent (vaultDone).
            val vaultLook = plan == null || plan.look(room.key, part.VAULT) || runCatching {
                part.vaultWaiting(SeamCarryPort.vault(applicationContext), store.loadSyncState(com.eumeter.eusync.core.SuitePass.stateKey(room.key)))
            }.getOrDefault(true)
            if (!vaultLook && room.kind == "main") log("eusafe's vault | " + plan!!.kind(room.key, part.VAULT) + " | nothing waits here | 0 requests")
            fun vaultDone(v: com.eumeter.eusync.core.SuitePass.Outcome?) = runCatching {
                if (room.recipe != "webdav") Looks.of(applicationContext)?.let { c ->
                    val agreed = store.loadSyncState(com.eumeter.eusync.core.SuitePass.stateKey(room.key))
                    c.done(room.key, part.VAULT, looked = v != null, ok = v != null && !v.failed,
                        took = part.refs(agreed, v?.result?.pulledPaths.orEmpty()), sent = part.refs(agreed, v?.result?.pushedPaths.orEmpty()),
                        dirs = v?.result?.dirs.orEmpty())
                }
            }
            if (vaultLook && (recordCarried || quickDeclined) && room.kind == "main" && scope == null && !stopped && !booksOnly) {
                try {
                    val v = RoomSync(applicationContext, endpoint, store, background = true).syncVault(room)
                    vaultDone(v)
                    if (vaultOnly) log(if (v == null) "its vault was not carried by this run: another run was in flight" else com.eumeter.eusync.core.VaultPass.note(v) ?: "its vault looked at, both ways: nothing to carry")
                    val why = v?.let { com.eumeter.eusync.core.VaultPass.problem(it) }
                    if (why != null) {
                        store.rooms().firstOrNull { it.key == room.key }?.let {
                            store.putRoom(it.copy(lastSyncNote = if (recordCarried && !vaultOnly) "failed in part: your record went, " + why.replaceFirst("eusafe", "but eusafe") else "failed: $why"))
                        }
                        reportToEumeter(applicationContext, false, why)
                        val cause = v.error?.cause ?: v.error
                        if (cause != null && rootIsConsent(cause)) { notifyNeedsAttention(applicationContext, since = room.lastSyncAt); permanentFailed = true }
                        else if (cause != null && isNetworkTrouble(cause)) networkFailed = true
                        else anyFailed = true
                    }
                } catch (e: com.eumeter.eusync.core.SyncInterruptedException) {
                    stopped = true
                } catch (e: Exception) {
                    android.util.Log.w("eusync", "eusafe's vault was not carried", e)
                    anyFailed = true
                }
            }
            // THE REST OF THE FAMILY (docs/EUSUITE.md): after the record's, in the
            // same run, on the same endpoint — only once the record carried
            // (a stood-down device never gets here), and only on the record's
            // whole runs, never a room's scoped one. A hand-asked Full check
            // always carries it; the timers and eumeter's ordinary asks at
            // most hourly (SuitePass.QUICK_EVERY_MS); a hand-pressed or
            // eumeter-asked quick sync leaves it (other apps' places and
            // settings, sealed backups) — it stays seconds. Its own
            // failure never fails the run: the record already counted.
            if (recordCarried && room.kind == "main" && scope == null && !stopped && !vaultOnly && !booksOnly) {
                val due = System.currentTimeMillis() - store.lastSuiteAt(room.key) >=
                    com.eumeter.eusync.core.SuitePass.QUICK_EVERY_MS
                // CHEAP LOOK: on a timed look the family's pass runs when the feed says one of its folders moved, and
                // at its hourly turn only if a full look is wanted (the belt, a feed not yet proven) or something of an
                // app waits here to be sent (asked of the apps on this phone, no network). Otherwise the hour is
                // counted as kept: the feed looked.
                val suiteLook = when {
                    plan == null -> due
                    plan.moved(room.key, part.SUITE) -> true
                    !due -> false
                    plan.look(room.key, part.SUITE) -> true
                    else -> runCatching {
                        val elsewhere = com.eumeter.eusync.core.FileTree(java.io.File(applicationContext.filesDir, RoomSync.SUITE_ELSEWHERE_DIR).apply { mkdirs() })
                        val tree = com.eumeter.eusync.core.UnderTree(com.eumeter.eusync.core.MirrorSync.SUITE_DIR, SeamCarryPort.suite(applicationContext, elsewhere))
                        part.waiting(
                            tree.statAll(),
                            store.loadSyncState(com.eumeter.eusync.core.SuitePass.stateKey(room.key)),
                            md5 = tree::md5,
                        ) { !com.eumeter.eusync.core.BooksPass.leftOutOfSuite(it) && !com.eumeter.eusync.core.RefsPass.leftOutOfSuite(it) }
                    }.getOrDefault(true).also { waits ->
                        if (!waits) { store.setLastSuiteAt(room.key, System.currentTimeMillis()); log("family apps | " + plan.kind(room.key, part.SUITE) + " | nothing waits here | 0 requests") }
                    }
                }
                if (thorough || ((!quick || isPeriodic()) && suiteLook)) {
                    try {
                        val s = RoomSync(applicationContext, endpoint, store, background = true).syncSuite(room)
                        if (room.recipe != "webdav") runCatching {
                            Looks.of(applicationContext)?.let { c ->
                                val agreed = store.loadSyncState(com.eumeter.eusync.core.SuitePass.stateKey(room.key))
                                c.done(room.key, part.SUITE, looked = s != null, ok = s != null && !s.failed,
                                    took = part.refs(agreed, s?.result?.pulledPaths.orEmpty()), sent = part.refs(agreed, s?.result?.pushedPaths.orEmpty()),
                                    dirs = s?.result?.dirs.orEmpty())
                            }
                        }
                    } catch (e: com.eumeter.eusync.core.SyncInterruptedException) {
                        stopped = true
                    } catch (e: Exception) {
                        android.util.Log.w("eusync", "family apps' pass failed", e)
                    }
                }
            }
            // EUBOOKS (RoomSync.syncBooks): where one is in a book should not wait for the family's hourly turn, and a
            // library of books must never hold up the record: a pass of its own, with a limit on its time.
            if (recordCarried && room.kind == "main" && scope == null && !stopped && !vaultOnly) {
                try {
                    // A RUN THAT CAME FOR THE RECORD GIVES BOOKS A MOMENT, NOT THREE MINUTES (BooksPass
                    // .BUDGET_ALONGSIDE_MS): the places and highlights go (they are first), and a library that is
                    // still crossing gets its own lane ([booksSoon]), where it gives way to the record. A Full
                    // check by hand is the person asking for everything and keeps its long turn.
                    val pass = com.eumeter.eusync.core.BooksPass
                    val charging = isCharging(applicationContext)
                    val o = if (refsOnly) null else RoomSync(applicationContext, endpoint, store, background = true).syncBooks(
                        room, asked = !isPeriodic() || booksOnly, whole = thorough,
                        budgetMs = when {
                            thorough -> pass.BUDGET_FULL_MS
                            booksOnly -> if (charging) pass.BUDGET_MS else BOOKS_OFF_CHARGER_MS
                            else -> pass.BUDGET_ALONGSIDE_MS
                        },
                        far = plan?.look(room.key, part.BOOKS) ?: true,
                    )
                    if (o != null && room.recipe != "webdav") runCatching {
                        Looks.of(applicationContext)?.let { c ->
                            val agreed = store.loadSyncState(pass.stateKey(room.key))
                            c.done(room.key, part.BOOKS, looked = true, ok = !o.failed && !o.more,
                                took = part.refs(agreed, o.pass.result?.pulledPaths.orEmpty()), sent = part.refs(agreed, o.pass.result?.pushedPaths.orEmpty()),
                                dirs = o.pass.result?.dirs.orEmpty())
                        }
                    }
                    if (o?.more == true) booksSoon(applicationContext, room.key, again = booksOnly)
                    // EUREFERENCES' PDFs (RoomSync.syncRefs): the pieces of what its person asked for on this phone,
                    // and nothing else of that library. Same lane and same manners as the books.
                    val refs = RoomSync(applicationContext, endpoint, store, background = true).syncRefs(
                        room, asked = !isPeriodic() || booksOnly, whole = thorough,
                        budgetMs = when {
                            thorough -> pass.BUDGET_FULL_MS
                            refsOnly -> pass.BUDGET_MS
                            booksOnly -> if (charging) pass.BUDGET_MS else BOOKS_OFF_CHARGER_MS
                            else -> pass.BUDGET_ALONGSIDE_MS
                        },
                        far = plan?.look(room.key, part.REFERENCES) ?: true, wait = refsOnly,
                    )
                    if (refs != null && room.recipe != "webdav") runCatching {
                        Looks.of(applicationContext)?.let { c ->
                            val agreed = store.loadSyncState(com.eumeter.eusync.core.RefsPass.stateKey(room.key))
                            c.done(room.key, part.REFERENCES, looked = true, ok = !refs.failed && !refs.more,
                                took = part.refs(agreed, refs.result?.pulledPaths.orEmpty()), sent = part.refs(agreed, refs.result?.pushedPaths.orEmpty()),
                                dirs = refs.result?.dirs.orEmpty())
                        }
                    }
                    if (refs?.more == true) { if (refsOnly) refsNow(applicationContext, room.key, again = true) else booksSoon(applicationContext, room.key, again = booksOnly) }
                } catch (e: com.eumeter.eusync.core.SyncInterruptedException) {
                    stopped = true
                } catch (e: Exception) {
                    android.util.Log.w("eusync", "eubooks' pass failed", e)
                }
            }
            // What eusafe shares with the people of this room (RoomSync.syncPeople): after the room's own pass,
            // never on a hand-pressed quick sync; its failure never fails the run.
            if (recordCarried && room.kind != "main" && scope == null && !stopped && (thorough || !quick || isPeriodic())) {
                try {
                    // CHEAP LOOK (2026-12-22; docs/EUSYNC_SPEC.md §11): the feed named nothing of eusafe's in this room's
                    // storage, no belt asks for a full look, and every collection file on this phone is as it was
                    // agreed (sizes and times through eusafe's door, no file opened, no network): nothing is listed.
                    // An eusafe that does not answer, or anything else unclear, runs the pass as before.
                    val peopleKey = com.eumeter.eusync.core.PeoplePass.stateKey(room.key)
                    // (null: eusafe is not on this phone, or its door is closed: no pass as before, and nothing to say)
                    val waits: Boolean? = if (plan == null || plan.look(room.key, part.PEOPLE)) true else runCatching<Boolean?> {
                        SeamCarryPort.eusafe(applicationContext)?.let { com.eumeter.eusync.core.PeoplePass.waiting(it.statAll(), room.key, store.loadSyncState(peopleKey), md5 = it::md5) }
                    }.getOrDefault(true)
                    if (waits == false) log("eusafe, shared with people in a room | " + plan!!.kind(room.key, part.PEOPLE) + " | nothing waits here | 0 requests")
                    if (waits == true) RoomSync(applicationContext, endpoint, store, background = true).syncPeople(room)?.let { (o, leftOut) ->
                        if (room.recipe != "webdav") runCatching {
                            Looks.of(applicationContext)?.let { c ->
                                val agreed = store.loadSyncState(peopleKey)
                                // what was left where it is keeps the look owed: the next one is a full one, as every one was before
                                c.done(room.key, part.PEOPLE, looked = true, ok = !o.failed && !leftOut,
                                    took = part.refs(agreed, o.result?.pulledPaths.orEmpty()), sent = part.refs(agreed, o.result?.pushedPaths.orEmpty()),
                                    behind = o.result?.listingBehind?.isNotEmpty() == true, dirs = o.result?.dirs.orEmpty())
                            }
                        }
                    }
                } catch (e: com.eumeter.eusync.core.SyncInterruptedException) {
                    stopped = true
                } catch (e: Exception) {
                    android.util.Log.w("eusync", "eusafe's pass in a room failed", e)
                }
            }
        }
        // The pass is over: the watchdog must not outlive it, or the
        // worker's own job never completes.
        watchdog.cancel()
        // HAS IT SIMPLY STOPPED? Every failure above is one this run could
        // see. The dangerous case is the one no run can see, because no run
        // is happening: a force-stop that cleared the schedule, an OEM
        // "cleaner", a battery restriction that deferred the timers into
        // never. eusync cannot notice its own absence — but the NEXT run,
        // whenever it finally lands, can notice how long it has been.
        //
        // Checked only on the timers, and only for the main record, which is
        // the one whose staleness actually costs the user something.
        if (isPeriodic()) checkStaleness(store)
        // A carry that worked answers the standing "needs attention"
        // notification, whatever put it up: the sign-in happened, the
        // consent was given, the battery setting was changed. It used to
        // stay until swiped, long after the problem was gone.
        if (anySucceeded) clearAttention(applicationContext)

        // Retry on any real failure, not only a network one. Offline is
        // still the exception: there the NETWORK CONSTRAINT does the waiting
        // for free, and a retry timer would only wake the phone to
        // rediscover there is no network (see the note at the top).
        if (permanentFailed && !anyFailed && !networkFailed) return Result.success()
        // THE NETWORK NEVER GOES ON A BACKOFF LADDER (Jim, 2026-09-24:
        // "away from internet a few hours, reconnected, and hours later no
        // push had happened"). Result.retry() on a network failure put this
        // work — the 15-minute pass included, whose period a retry REPLACES
        // — on WorkManager's exponential backoff: 1, 2, 4, 8… minutes, up
        // to five hours, reset only by a success. A few hours of patchy
        // signal pushed the next try hours past the reconnection. Instead:
        // this run ends, and a CATCH-UP quick sync waits on the network
        // constraint (JobScheduler holds it for a VALIDATED network), so it
        // fires the moment the phone is properly online — its own delay is
        // capped at 15 minutes and has long elapsed after any real outage.
        if (networkFailed) {
            log("the network failed mid-run, a catch-up follows")
            queueCatchUp()
            return Result.success()
        }
        // SEEN AND NOT TAKEN: look again in a minute (and another after that, 1, 2, 4, 8, then every 15), until a
        // run takes everything that was there when it looked.
        if (owesAnotherLook && !stopped) {
            log("something in the folder was not taken (or the folder could not be looked into): looking again soon")
            queueCatchUp()
            return Result.success()
        }
        // A carry went through: an earlier catch-up has nothing left to do.
        if (anySucceeded && !isCatchUp()) runCatching {
            WorkManager.getInstance(applicationContext).cancelUniqueWork(CATCHUP_WORK)
        }
        // Timers keep their period: a retry would replace it with a backoff.
        if (isPeriodic()) return Result.success()
        // NO ONE-TIME RUN RETRIES ON ITS OWN LANE EITHER. Result.retry()
        // left the run ENQUEUED on the backoff ladder, and a lane with a
        // run waiting swallows every later ask for it (quickSyncNow,
        // requestNow: "one waiting at most") — so one transient failure
        // silently dropped every quick ask for the next 1, 2, 4… minutes,
        // and the hand-pressed button with them. The catch-up lane does the
        // retrying (1, 2, 4, 8, then 15 minutes, network-gated), and the
        // asking lanes stay free to take the next ask at once.
        if (anyFailed) queueCatchUp()
        return Result.success()
    }

    /** This run is a catch-up queued by an earlier network failure. */
    private fun isCatchUp(): Boolean = inputData.getInt(KEY_CATCHUP, 0) > 0

    /** One of eumeter's automatic asks (on-close, on-open, a backup finished). */
    private fun isFromEumeter(): Boolean = inputData.getBoolean(KEY_FROM_EUMETER, false)

    /** Nobody pressed anything: a timer or a catch-up. */
    private fun isUnattended(): Boolean = isPeriodic() || isCatchUp()

    /**
     * Queue the next catch-up after a network failure. Its delay grows
     * 1, 2, 4, 8, then 15 minutes at most, so flaky signal cannot spin it;
     * the network constraint does the real waiting. One at a time: a
     * pending catch-up is kept rather than pushed back by a second failure,
     * except when THIS run is the catch-up, which chains the next one.
     */
    private fun queueCatchUp() = runCatching {
        val attempt = inputData.getInt(KEY_CATCHUP, 0) + 1
        val delayMin = minOf(15L, 1L shl minOf(attempt - 1, 4))
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            CATCHUP_WORK,
            if (isCatchUp()) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<EusyncWorker>()
                .addTag(ONESHOT_TAG)
                .setConstraints(NET)
                .setInitialDelay(delayMin, TimeUnit.MINUTES)
                .setInputData(
                    androidx.work.Data.Builder()
                        .putBoolean(KEY_QUICK, true)
                        .putInt(KEY_CATCHUP, attempt)
                        .build(),
                )
                .build(),
        )
    }

    /**
     * Warn when the record has not been carried for a long time.
     *
     * THREE DAYS, and once per stale spell rather than once per run — a
     * warning that repeats every cycle is one the user turns off, and then
     * it is worse than nothing. The mark is cleared by any successful carry,
     * so a phone that comes back to life goes quiet again by itself.
     *
     * Deliberately conservative about what counts: a record that has NEVER
     * synced is not stale, it is unconfigured, and telling someone their
     * sync has stopped when they never started it is just wrong.
     */
    private fun checkStaleness(store: EusyncStore) = runCatching {
        val main = store.rooms().firstOrNull { it.mirrored && it.kind == "main" }
            ?: return@runCatching
        if (main.lastSyncAt <= 0L) return@runCatching
        val days = (System.currentTimeMillis() - main.lastSyncAt) / 86_400_000L
        val prefs = applicationContext
            .getSharedPreferences("eusync_sched", Context.MODE_PRIVATE)
        if (days < STALE_DAYS) {
            // Back in touch — forget the warning so a future spell can warn
            // again.
            if (prefs.getBoolean("staleWarned", false)) {
                prefs.edit().putBoolean("staleWarned", false).apply()
            }
            return@runCatching
        }
        if (prefs.getBoolean("staleWarned", false)) return@runCatching
        prefs.edit().putBoolean("staleWarned", true).apply()
        store.addSyncEvent(main.name, ok = false, note = "nothing has synced for $days days")
        reportToEumeter(
            applicationContext, false,
            "nothing has synced for $days days: open eusync to check",
        )
        notifyNeedsAttention(
            applicationContext,
            title = "eusync hasn't synced in $days days",
            body = "Tap to check: it may have been stopped by battery settings.",
            since = main.lastSyncAt,
        )
    }

    /** Is a consent bounce at the root of this? */
    private fun rootIsConsent(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is DriveClient.NeedsConsent) return true
            cur = cur.cause?.takeIf { it !== cur }
        }
        return false
    }

    /**
     * The ONLY notification eusync ever posts of its own accord.
     *
     * Deliberately rationed: a background carrier that chirps is one the
     * user silences, and then the one message that mattered is silenced too.
     * So this fires for the single case that cannot resolve itself and that
     * no other surface would reveal — tapping it opens eusync, where the
     * consent bounce can actually be hosted.
     *
     * Best-effort throughout: without the runtime POST_NOTIFICATIONS grant
     * this does nothing, which is no worse than the silence it replaces.
     */
    private fun notifyNeedsAttention(
        context: Context,
        title: String = "eusync has stopped syncing",
        body: String = "Google needs you to sign in again. Tap to reconnect.",
        /** When the record was last carried, so the notification can say
         *  since when — "stopped" with no date left people guessing
         *  whether it meant an hour or a month. 0 = never carried. */
        since: Long = 0L,
    ) = runCatching {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(
                    ATTENTION_CHANNEL, "Needs attention",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Shown only when syncing has stopped and needs you."
                },
            )
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pi = open?.let {
            android.app.PendingIntent.getActivity(
                context, 0, it,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val sinceText = if (since > 0L) {
            " Last carried " + java.text.SimpleDateFormat(
                com.eumeter.look.EuClock.pattern("EEE yyyy/MM/dd HH:mm", "EEE yyyy/MM/dd"), java.util.Locale.getDefault(),
            ).format(java.util.Date(since)) + "."
        } else ""
        val note = Notification.Builder(context, ATTENTION_CHANNEL)
            .setContentTitle(title)
            .setContentText(body + sinceText)
            .setStyle(Notification.BigTextStyle().bigText(body + sinceText))
            .setSmallIcon(R.drawable.ic_plane).setColor(0xFFFD5F3A.toInt())
            // The time it was posted, shown — so the shade says from when.
            .setWhen(System.currentTimeMillis())
            .setShowWhen(!com.eumeter.common.HiddenClock.hidden)
            // Re-posting the same id must not re-sound it.
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .also { b -> pi?.let { b.setContentIntent(it) } }
            .build()
        nm.notify(ATTENTION_ID, note)
    }

    /**
     * Is this one of the timers, rather than a run someone asked for?
     *
     * The periodic passes carry no input data at all; every requested run
     * sets at least one of these. Distinguishing them is what keeps the
     * flush broadcast off the path eumeter itself just triggered.
     */
    private fun isPeriodic(): Boolean = inputData.getBoolean(KEY_PERIODIC, false)

    private fun isNetworkTrouble(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is java.net.UnknownHostException || cur is java.net.SocketException ||
                cur is java.net.SocketTimeoutException || cur is java.net.ConnectException
            ) {
                return true
            }
            cur = cur.cause?.takeIf { it !== cur }
        }
        return false
    }

    companion object {
        /** Periodic pass + a catch-up run now; call from app open. */
        // Background runs must WAIT for usable network, not fire under
        // Doze/Data-Saver restriction, fail on name resolution, and report
        // that failure as if something were broken.
        private val NET = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        /**
         * For the UNASKED-FOR runs: the timers nobody is waiting on.
         *
         * Same network rule plus "not on a low battery". A periodic carry is
         * a convenience — the record is already safe in the folder, and the
         * exchange loses nothing by waiting for a charger. When the phone is
         * nearly flat, the last thing it should spend its remaining minutes
         * on is asking a server whether anything changed.
         *
         * Deliberately NOT applied to hand-asked or eumeter-triggered work.
         * Someone pressing sync, or a note that must reach the other device,
         * is a request with a person behind it — refusing that because the
         * battery is low would be the app deciding it knows better.
         */
        private val NET_IDLE = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        /** The name the UI watches to know a hand-asked sync is still in
         *  flight after the screen goes off. */
        const val MANUAL_WORK = "eusync-manual"
        const val QUICK_WORK = "eusync-quick"
        /** The quick sync that waits for the network after a failure. */
        const val CATCHUP_WORK = "eusync-catchup"
        /** Input: which catch-up this is (1, 2, …); 0/absent = not one. */
        const val KEY_CATCHUP = "catchup"

        /** Input flag: skip the cheap unchanged-check and walk properly. */
        const val KEY_THOROUGH = "thorough"

        /** One file eumeter just wrote and named — carried without a walk. */
        const val KEY_CHANGED_PATH = "changedPath"

        /** Sync ONE room (its store key) and nothing else this run. */
        const val KEY_ROOM = "room"
        const val KEY_SCOPE = "scope"
        const val KEY_VAULT = "vault"
        /** eubooks' library alone, on its own lane ([booksSoon]). */
        const val KEY_BOOKS = "books"
        private const val BOOKS_WORK = "eusync-books"
        /** Off the charger the library's lane takes a short turn and a long rest: Android gives an app that is not
         *  charging about ten minutes of background work in two hours, and the record's passes come first. */
        const val BOOKS_OFF_CHARGER_MS = 2 * 60_000L
        private const val BOOKS_REST_OFF_CHARGER_MIN = 60L

        fun isCharging(context: Context): Boolean = runCatching {
            context.getSystemService(android.os.BatteryManager::class.java)?.isCharging == true
        }.getOrDefault(false)

        /**
         * THE LIBRARY'S OWN LANE (Jim, 2026-12-20: "of course want my books across devices!"; 2026-12-21: a change
         * made on the computer was an hour late on the phone). A library is hundreds of pieces of half a megabyte;
         * carried inside every run that came for the record it held the one sync lock for three minutes at a time,
         * on every timed pass and every press, for as long as it took to cross. Here it waits its turn instead:
         * a run of its own that carries pieces for a few minutes, gives way the moment anything else asks
         * (RoomSync.giveWay), and comes round again: half a minute later on the charger, an hour later off it.
         * One waiting at most. Not expedited, low-battery-shy like the timers: nobody is waiting on it.
         */
        fun booksSoon(context: Context, recordKey: String, again: Boolean = false) {
            if (recordKey.isBlank()) return
            runCatching {
                val delayMin = if (isCharging(context)) 0L else BOOKS_REST_OFF_CHARGER_MIN
                WorkManager.getInstance(context).enqueueUniqueWork(
                    BOOKS_WORK,
                    // from inside its own run the next turn is chained behind it; from anywhere else one is enough
                    if (again) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<EusyncWorker>()
                        .addTag(ONESHOT_TAG).setConstraints(NET_IDLE)
                        .setInitialDelay(if (delayMin == 0L) 30L else delayMin * 60L, TimeUnit.SECONDS)
                        .setInputData(
                            androidx.work.Data.Builder().putString(KEY_ROOM, recordKey)
                                .putBoolean(KEY_QUICK, true).putBoolean(KEY_BOOKS, true).build(),
                        )
                        .build(),
                )
                RunLog.note(context, "books lane | asked for a turn in " + (if (delayMin == 0L) "30 s (charging)" else "$delayMin min (not charging)"))
            }
        }
        /** eureferences alone, now ([refsNow]). Always with [KEY_BOOKS]: it is the libraries' lane. */
        const val KEY_REFS = "refs"
        private const val REFS_WORK = "eusync-refs"

        /**
         * EUREFERENCES' PDF, NOW (the seam's `carryNow`, FamilyOffers): its person pressed "Get the PDF" and is looking
         * at the progress. A run for eureferences' pieces alone, at once; the record is left alone, and one waiting
         * at most. [again]: more pieces are to come, chained behind the run that says so.
         */
        fun refsNow(context: Context, recordKey: String, again: Boolean = false) {
            if (recordKey.isBlank()) return
            runCatching {
                WorkManager.getInstance(context).enqueueUniqueWork(
                    REFS_WORK,
                    if (again) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
                    OneTimeWorkRequestBuilder<EusyncWorker>()
                        .addTag(ONESHOT_TAG).setConstraints(NET)
                        .apply { if (!again) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
                        .setInputData(
                            androidx.work.Data.Builder().putString(KEY_ROOM, recordKey)
                                .putBoolean(KEY_QUICK, true).putBoolean(KEY_BOOKS, true).putBoolean(KEY_REFS, true).build(),
                        )
                        .build(),
                )
                RunLog.note(context, "eureferences' ask | a run for its PDF queued" + (if (again) ", the next pieces" else ", starts now"))
            }
        }
        private const val VAULT_WORK = "eusync-vault"

        /**
         * EUSAFE'S VAULT, NOW (VaultDoor): its person just chose "Keep it with eusync", or wants it brought to this phone
         * and is waiting on that page. The record is left alone; one waiting at most.
         */
        fun vaultNow(context: Context, recordKey: String) {
            // SAID IN THE RUN LOG, both ways (2026-12-23): whether eusafe's asks reached eusync at all could not be
            // told from this phone when a hand-over waited on every step (docs/EUSAFE.md §14.36).
            if (hasWaiting(context, VAULT_WORK)) { RunLog.note(context, "eusafe's ask | not queued: one is already waiting to start"); return }
            RunLog.note(context, "eusafe's ask | a run for its vault queued")
            WorkManager.getInstance(context).enqueueUniqueWork(
                VAULT_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<EusyncWorker>()
                    .addTag(ONESHOT_TAG).setConstraints(NET).gentleRetry()
                    .setInputData(androidx.work.Data.Builder().putString(KEY_ROOM, recordKey).putBoolean(KEY_QUICK, true).putBoolean(KEY_VAULT, true).build())
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build(),
            )
        }

        /** A run of one room that somebody asked for ([syncRoomNow]) waits or runs. */
        fun roomPending(context: Context, roomKey: String): Boolean = runCatching {
            WorkManager.getInstance(context).getWorkInfosForUniqueWork("eusync-room-$roomKey").get().any { !it.state.isFinished }
        }.getOrDefault(false)

        /** An ask of eusafe's waits or runs. */
        fun vaultPending(context: Context): Boolean = runCatching {
            WorkManager.getInstance(context).getWorkInfosForUniqueWork(VAULT_WORK).get().any { !it.state.isFinished }
        }.getOrDefault(false)

        /** Journals only, both ways — cheap enough to run often. */
        const val KEY_QUICK = "quick"

        /**
         * Set ONLY by the two periodic schedules.
         *
         * Inferring "is this a timer?" from the other flags does not work:
         * the 15-minute quick pass sets KEY_QUICK and so does a one-shot
         * someone asked for, and those two need opposite treatment. The
         * frequent quiet pass is precisely the one that must ask eumeter for
         * new rows, so it has to be told apart by name.
         */
        const val KEY_PERIODIC = "periodic"
        /** Set on runs enqueued for eumeter's AUTOMATIC asks — see Looking. */
        const val KEY_FROM_EUMETER = "fromEumeter"

        /** Input flag: ask Drive's feed first and run only if another device has written ([lookNow]). */
        const val KEY_PEEK = "peek"

        /** Does a look go on to a run? [moved]: what the feed said, null where it cannot say; [sinceLook]: ms since the folders were last looked into. */
        internal fun peekGoesOn(moved: Boolean?, sinceLook: Long): Boolean = moved ?: (sinceLook >= 170_000L)

        /** eumeter's question while a session runs there: its own lane, so it never takes the place of a push. */
        fun lookNow(context: Context) {
            if (hasWaiting(context, LOOK_WORK)) return
            WorkManager.getInstance(context).enqueueUniqueWork(
                LOOK_WORK, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<EusyncWorker>().addTag(ONESHOT_TAG).setConstraints(NET).gentleRetry()
                    .setInputData(androidx.work.Data.Builder().putBoolean(KEY_QUICK, true).putBoolean(KEY_FROM_EUMETER, true).putBoolean(KEY_PEEK, true).build())
                    .build(),
            )
        }
        private const val LOOK_WORK = "eusync-session-look"
        /** The grace before one of those runs may start: long enough for
         *  the switch eumeter → launcher → eusync, so the screen is up
         *  before the worker looks (Looking). */
        const val EUMETER_ASK_GRACE_MS = 12_000L
        /** How long a run holds for an open screen before giving its slot back. */
        const val LOOK_HOLD_MAX_MS = 8 * 60_000L

        private const val CHANNEL = "eusync-sync"
        private const val NOTE_ID = 4711

        /** The "syncing has stopped and needs you" channel — see
         *  notifyNeedsAttention. Separate from the transient carrying line so
         *  a user can silence one without losing the other. */
        private const val ATTENTION_CHANNEL = "eusync-attention"
        private const val ATTENTION_ID = 4712

        /** How long a silence is long enough to be worth mentioning. */
        private const val STALE_DAYS = 3L

        /** A run older than this is promoted to a foreground job (see the
         *  watchdog in doWork): long before the ten-minute limit, and
         *  long after the quick tick has finished. */
        // 90 s, not 20: the foreground line exists to keep a run alive past
        // Android's ten-minute limit, so only a run that is plainly long
        // needs it. At 20 s every boot-time walk and every slow quick tick
        // put a "Syncing" line in the shade until it finished (Jim,
        // 2026-09-23: "persistent notif until first sync done? Not needed").
        private const val FOREGROUND_AFTER_MS = 90_000L

        /** A real failure (server down, half-finished transfer) IS worth
         *  retrying on a timer — unlike being offline, which the network
         *  constraint handles for free. Start gently and back off. */
        private fun <B : androidx.work.WorkRequest.Builder<B, *>> B.gentleRetry(): B =
            setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)

        /**
         * True when BOTH periodic schedules are actually registered and not
         * cancelled — the question a "have we set this up?" check should ask.
         *
         * A timestamp cannot answer it. A schedule can be cleared by a
         * force-stop or lost with an app-data wipe long after it was last
         * asserted, and any check that trusts its own note about the past
         * will happily report health while nothing is enqueued.
         */
        /** Take down the "needs attention" notification — the thing it
         *  asked for has happened. */
        fun clearAttention(context: Context) = runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(ATTENTION_ID)
        }

        fun scheduled(context: Context): Boolean = runCatching {
            val wm = WorkManager.getInstance(context)
            listOf("eusync-periodic", "eusync-quick-periodic").all { name ->
                wm.getWorkInfosForUniqueWork(name).get().any { !it.state.isFinished }
            }
        }.getOrDefault(false)

        // UPDATE, not KEEP. KEEP never touches a request already enqueued,
        // so a phone whose schedule predates KEY_PERIODIC (v1.3) — and was
        // never force-stopped — ran its timers WITHOUT the flag for good:
        // no flush ask to eumeter (the "quiet phone carried stale" case),
        // no staleness check, timers queueing behind walks, and a declined
        // quick exchange thrown as a failure every tick. UPDATE rewrites
        // the request in place and keeps its period.
        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                "eusync-periodic",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<EusyncWorker>(6, TimeUnit.HOURS)
                    .setConstraints(NET_IDLE).gentleRetry()
                    .setInputData(
                        androidx.work.Data.Builder().putBoolean(KEY_PERIODIC, true).build(),
                    )
                    .build(),
            )
            // A FREQUENT CHEAP EXCHANGE alongside the thorough one. Two
            // requests against a single folder, so running it every 15
            // minutes costs almost nothing — and it is what makes a note
            // taken on the phone turn up here on its own, rather than
            // whenever the next 6-hourly pass happens to land.
            //
            // 15 minutes is WorkManager's floor for periodic work; the
            // OS batches these with other wakeups anyway.
            wm.enqueueUniquePeriodicWork(
                "eusync-quick-periodic",
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<EusyncWorker>(15, TimeUnit.MINUTES)
                    // NOT held back by a low battery (2026-12-21): under about 15 to 20 % and off the charger
                    // the phone made no timed look at all, Unrestricted or not, and what the computer had
                    // recorded waited for a press. Two small requests; the six-hourly pass and books still wait.
                    .setConstraints(NET)
                    .gentleRetry()
                    .setInputData(
                        androidx.work.Data.Builder()
                            .putBoolean(KEY_QUICK, true)
                            .putBoolean(KEY_PERIODIC, true)
                            .build(),
                    )
                    .build(),
            )
        }

        // THERE IS NO "ON OPEN" PASS, deliberately. Opening the app used to
        // enqueue a full walk, which meant the screen could not be read
        // without one running and every button queued behind it. The timers
        // above carry changes, and the buttons carry them NOW; opening is
        // just looking. Anything re-adding this should read MainActivity's
        // onCreate first.

        /** eumeter just finished writing — carry as soon as network allows.
         *
         *  THOROUGH: eumeter has just rewritten the record, so there IS a
         *  change to carry by construction. Letting the metadata check veto
         *  that is how an edit sat unsynced until some later full walk
         *  happened to pick it up.
         *
         *  APPEND_OR_REPLACE, not KEEP and no longer REPLACE. KEEP meant
         *  the second edit in a row could be dropped: a request queued
         *  from an earlier write swallowed the newer one. REPLACE cancels
         *  a run IN FLIGHT — harmless while a cancel changed nothing (the
         *  engine's blocking call ran to the end regardless), but the
         *  watchdog now honours a cancel by stopping at the next safe
         *  point, so REPLACE would cut a record upload short every time
         *  eumeter finished two passes in a row and then redo it. Queue
         *  behind the run in flight instead: it costs one extra cheap
         *  pass, and nothing is ever abandoned or dropped. */
        fun requestNow(context: Context, changedPath: String? = null, fromEumeter: Boolean = false) {
            // ONE WAITING RUN AT MOST. A run that has not started yet will
            // carry everything written before it starts, so a second
            // queued behind it can only repeat it. Appending without this
            // built a chain of 13+ runs overnight that played out back to
            // back when the network returned (2026-09-26).
            if (hasWaiting(context, "eusync-requested")) { RunLog.note(context, "ask (after a backup) not queued: one is already waiting to start"); return }
            WorkManager.getInstance(context).enqueueUniqueWork(
                "eusync-requested",
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<EusyncWorker>()
                    .addTag(ONESHOT_TAG)
                    .setConstraints(NET).gentleRetry()
                    .setInputData(
                        androidx.work.Data.Builder()
                            // NEVER thorough from an automatic trigger. The
                            // rewritten record still travels — data.json
                            // changed, so the cheap signature check cannot
                            // skip it — and forcing a full listing walk here
                            // is what parked hour-long reconciliations in
                            // front of people's quick syncs in the middle of
                            // the day. Full-walk timing belongs to the
                            // night-gated backstop (WalkSchedule); the
                            // hand-pressed Full check stays immediate.
                            .putBoolean(KEY_THOROUGH, false)
                            .putString(KEY_CHANGED_PATH, changedPath ?: "")
                            .putBoolean(KEY_FROM_EUMETER, fromEumeter)
                            .build(),
                    )
                    .apply { if (fromEumeter) setInitialDelay(EUMETER_ASK_GRACE_MS, TimeUnit.MILLISECONDS) }
                    .build(),
            )
        }

        /** Tag on every one-time run, so Stop can clear the queue too. */
        const val ONESHOT_TAG = "eusync-oneshot"

        /** A run under [name] that has not started yet (waiting on its
         *  turn, the network, or the OS). */
        private fun hasWaiting(context: Context, name: String): Boolean = runCatching {
            WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get()
                .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
        }.getOrDefault(false)

        /**
         * STOP MEANS STOP. The button used to only interrupt the run in
         * flight; the next queued run then started and cleared the stop,
         * so each press cost exactly one run (2026-09-26: ten runs, Stop
         * "did nothing"). Now the run stops at its next safe point AND
         * every queued one-time run is dropped. The periodic timers stay.
         */
        fun stopAll(context: Context) {
            com.eumeter.eusync.core.SyncInterrupt.request()
            runCatching { WorkManager.getInstance(context).cancelAllWorkByTag(ONESHOT_TAG) }
        }

        /** True while a hand-asked sync is enqueued or running — the UI
         *  uses this to stay honest in the gap before the worker starts
         *  (waiting on network, or on the OS to schedule it). */
        fun manualPending(context: Context): Boolean = runCatching {
            WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(MANUAL_WORK).get()
                .any { !it.state.isFinished }
        }.getOrDefault(false)

        /**
         * A sync the user ASKED for, by hand, in the app.
         *
         * It runs here rather than in the screen's own coroutine scope for
         * one reason: that scope dies with the screen. Tapping sync and
         * pocketing the phone used to cancel the transfer mid-file — the
         * exact moment a big first carry needs to keep going. WorkManager
         * holds a wakelock for the whole run, so screen-off, app swiped
         * away, even the process being killed no longer interrupt it.
         *
         * REPLACE, not KEEP: the user asking again means "go now", and a
         * stale queued request must not swallow that.
         */
        /**
         * QUICK SYNC — journals both ways and nothing else.
         *
         * Separate work from the full pass on purpose: someone tapping this
         * wants the note they just wrote to leave now, and a full
         * reconciliation queued behind it would defeat that. Cheap enough
         * to be worth offering as its own button.
         */
        /**
         * THE LAST LOOK IN THE FOLDER IS OLDER THAN TWICE THE TIMED PASS'S PERIOD (Jim, 2026-12-21). The timed pass is
         * Android's to run, and when Android does not run it nothing in eusync is awake to notice. Whatever does wake
         * the app (any word from eumeter) asks this, and an overdue look goes now: expedited, without the grace.
         */
        fun lookOverdueMs(context: Context): Long = runCatching {
            val store = EusyncStore.get(context)
            if (store.paused) return@runCatching 0L
            val main = store.rooms().firstOrNull { it.kind == "main" && it.mirrored } ?: return@runCatching 0L
            val last = store.lookedAt(main.key)
            val gap = System.currentTimeMillis() - last
            if (last > 0L && gap > com.eumeter.eusync.core.SyncNote.GAP_WORTH_SAYING_MS) gap else 0L
        }.getOrDefault(0L)

        fun quickSyncNow(
            context: Context, changedPath: String? = null, append: Boolean = false,
            /** eumeter's automatic ask: a short grace, and it holds while the screen is up (Looking). */
            fromEumeter: Boolean = false,
            /** The last look is overdue ([lookOverdueMs]): eumeter's ask starts now, as a press does. */
            overdue: Boolean = false,
            /** Written in a session of the person's own: no grace either, another device may be in the same session. It still holds while the screen is up. */
            session: Boolean = false,
        ) {
            // NEVER REPLACE A RUN IN FLIGHT — and one waiting at most.
            // This used REPLACE for every quick ask that was not a late
            // flush, and eumeter sends a quick ask the moment it leaves the
            // screen ("on-close"), which is exactly the moment someone
            // switches to eusync to look. The run they came to look at was
            // cancelled and a fresh one started: "every time I open eusync
            // it starts a new sync… I want to know where it was" (Jim,
            // 2026-10-09, "dozens of times"). A quick ask now queues
            // behind whatever is running (APPEND_OR_REPLACE), and a second
            // ask while one already waits is dropped — the waiting one will
            // carry everything written before it starts.
            // THE BUTTON GOES NOW. A press is the person asking, and the
            // run it must not cancel is one that is CARRYING. One of
            // eumeter's automatic asks that is still in its grace, or
            // holding because this very screen is up (Looking), is not
            // carrying anything — and queueing the press behind it meant
            // the press waited for the person to leave the screen they
            // pressed it on: "sync, nothing happens" (2026-10-12). So:
            // nothing carrying = the press REPLACES whatever waits or
            // holds (its rows are still in the journal; the press carries
            // them); a run carrying = the press queues behind it, and a
            // second press while one already waits is dropped as before.
            val carrying = RoomSync.runningSince != 0L
            if ((fromEumeter || carrying) && hasWaiting(context, QUICK_WORK)) {
                RunLog.note(context, (if (fromEumeter) "eumeter's ask" else "press") + " | not queued: a quick sync is already waiting to start" + (if (carrying) " behind the run that is going" else ""))
                return
            }
            RunLog.note(context, (if (fromEumeter) "eumeter's ask" else "press") + " | quick sync queued" + (if (carrying) " behind the run that is going (${RoomSync.currentOp.take(60)})" else if (fromEumeter && !overdue && !session) ", starts in 12 s" else if (session && !overdue) ", starts now: written in a running session" else if (overdue) ", starts now: the last look in the folder was ${lookOverdueMs(context) / 60_000L} min ago" else ", starts now"))
            WorkManager.getInstance(context).enqueueUniqueWork(
                QUICK_WORK,
                if (!fromEumeter && !carrying) ExistingWorkPolicy.REPLACE
                else ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<EusyncWorker>()
                    .addTag(ONESHOT_TAG)
                    .setConstraints(NET)
                    .gentleRetry()
                    .setInputData(
                        androidx.work.Data.Builder()
                            .putBoolean(KEY_QUICK, true)
                            .putString(KEY_CHANGED_PATH, changedPath ?: "")
                            .putBoolean(KEY_FROM_EUMETER, fromEumeter)
                            .build(),
                    )
                    // Expedited work cannot carry a delay: eumeter's asks
                    // take the grace instead; a press stays expedited.
                    .apply {
                        if (fromEumeter && !overdue && !session) setInitialDelay(EUMETER_ASK_GRACE_MS, TimeUnit.MILLISECONDS)
                        else setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    }
                    .build(),
            )
        }

        /**
         * ONE ROOM, NOW — the room's own sync button, in eusync or in
         * eumeter's room header. Not all-or-nothing: the other surfaces
         * are left alone, so a shared room someone is waiting on goes in
         * seconds whatever the personal record is doing.
         *
         * Its own unique work name per room, expedited, and it QUEUES
         * behind a run in flight (waitIfBusy for hand-asked runs) — the
         * person can press Stop on that run to let this one through
         * immediately, which is what "priority" means here without
         * killing a transfer mid-file.
         */
        fun syncRoomNow(
            context: Context,
            roomKey: String,
            thorough: Boolean = false,
            /** One file eumeter just wrote and named — carried first. */
            changedPath: String? = null,
            /** One subtree of the room's mirror (`rooms/Gym`) — see MirrorSync.scope. */
            scope: String? = null,
        ) {
            val roomWork = "eusync-room-$roomKey" + (scope?.let { ":$it" } ?: "")
            if (!thorough && hasWaiting(context, roomWork)) { RunLog.note(context, "press | not queued: one for this surface is already waiting to start"); return }
            RunLog.note(context, "press | " + (if (thorough) "full check" else "quick sync") + " of one surface queued" + (scope?.let { " ($it)" } ?: ""))
            WorkManager.getInstance(context).enqueueUniqueWork(
                roomWork,
                // A press queues behind one still going rather than
                // cancelling it: the earlier press's file must still land.
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<EusyncWorker>()
                    .addTag(ONESHOT_TAG)
                    .setConstraints(NET)
                    .gentleRetry()
                    .setInputData(
                        androidx.work.Data.Builder()
                            .putString(KEY_ROOM, roomKey)
                            .putString(KEY_SCOPE, scope ?: "")
                            .putBoolean(KEY_QUICK, !thorough)
                            .putBoolean(KEY_THOROUGH, thorough)
                            .putString(KEY_CHANGED_PATH, changedPath ?: "")
                            .build(),
                    )
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build(),
            )
        }

        fun syncNow(context: Context) {
            RunLog.note(context, "press | full check queued")
            WorkManager.getInstance(context).enqueueUniqueWork(
                MANUAL_WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<EusyncWorker>()
                    .addTag(ONESHOT_TAG)
                    .setConstraints(NET)
                    .gentleRetry()
                    // Hand-asked = thorough. Never let the cheap metadata
                    // check answer "nothing changed" to a direct request.
                    .setInputData(
                        androidx.work.Data.Builder().putBoolean(KEY_THOROUGH, true).build(),
                    )
                    // Expedited: a hand-asked sync should start now, not at
                    // Doze's convenience. Quota exhaustion silently demotes
                    // it to a normal job rather than failing.
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build(),
            )
        }
    }
}
