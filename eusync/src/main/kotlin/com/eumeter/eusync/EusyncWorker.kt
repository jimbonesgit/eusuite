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
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.eumeter.eusync.core.DriveEndpoint
import com.eumeter.eusync.core.Endpoint
import com.eumeter.eusync.core.WebDavClient
import com.google.android.gms.auth.api.signin.GoogleSignIn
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
            .setSmallIcon(R.drawable.ic_plane)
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
        val store = EusyncStore(applicationContext)
        // A run the USER asked for, or one following eumeter's own write,
        // never takes the fast path. The cheap check trusts SAF's size+mtime
        // metadata, which is exactly what an explicit "sync now" cannot
        // afford to trust: the one moment someone taps sync is the moment
        // they KNOW they changed something. Walking is the whole point.
        val thorough = inputData.getBoolean(KEY_THOROUGH, false)
        val changedPath = inputData.getString(KEY_CHANGED_PATH)?.takeIf { it.isNotBlank() }
        val quick = inputData.getBoolean(KEY_QUICK, false)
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
            if (store.rooms().any { it.mirrored && it.kind == "main" }) {
                reportToEumeter(
                    applicationContext, false,
                    "waiting to sync — $why (carries itself when the network is back)",
                )
            }
            return Result.success()
        }
        val account = GoogleSignIn.getLastSignedInAccount(applicationContext)?.account
        var networkFailed = false
        for (room in store.rooms()) {
            if (!room.mirrored) continue
            // Already stood down for this record: don't touch the network
            // at all, and don't log a "failure" every cycle. The notice on
            // screen is the standing explanation.
            if (store.revoked(room.key) != null) continue
            val endpoint: Endpoint = when (room.recipe) {
                "webdav" -> WebDavClient(
                    baseUrl = room.endpoint.optString("url"),
                    user = room.endpoint.optString("user").takeIf { it.isNotBlank() },
                    secret = room.endpoint.optString("secret").takeIf { it.isNotBlank() },
                )
                else -> {
                    val acct = account ?: continue
                    DriveEndpoint(
                        DriveClient(applicationContext, acct, background = true).rest,
                        room.endpoint.optString("folderId"),
                    )
                }
            }
            runCatching {
                val result = RoomSync(applicationContext, endpoint, store, background = true)
                    .sync(
                        room, thorough = thorough, changedPath = changedPath, quick = quick,
                    )
                store.putRoom(
                    room.copy(
                        lastSyncAt = System.currentTimeMillis(),
                        lastSyncNote = result.note(),
                    ),
                )
            }.onFailure { e ->
                // Colliding with a running sync is normal — skip quietly.
                // A REAL failure must not leave the previous "up to date"
                // note standing as if this run had worked.
                if (e !is IllegalStateException) {
                    store.putRoom(
                        room.copy(
                            lastSyncNote =
                                "failed: " + Net.describeFailure(applicationContext, e, true),
                        ),
                    )
                }
                if (isNetworkTrouble(e)) networkFailed = true
            }
        }
        return if (networkFailed) Result.retry() else Result.success()
    }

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

        /** Input flag: skip the cheap unchanged-check and walk properly. */
        const val KEY_THOROUGH = "thorough"

        /** One file eumeter just wrote and named — carried without a walk. */
        const val KEY_CHANGED_PATH = "changedPath"

        /** Journals only, both ways — cheap enough to run often. */
        const val KEY_QUICK = "quick"

        private const val CHANNEL = "eusync-sync"
        private const val NOTE_ID = 4711

        /** A real failure (server down, half-finished transfer) IS worth
         *  retrying on a timer — unlike being offline, which the network
         *  constraint handles for free. Start gently and back off. */
        private fun <B : androidx.work.WorkRequest.Builder<B, *>> B.gentleRetry(): B =
            setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)

        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                "eusync-periodic",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<EusyncWorker>(6, TimeUnit.HOURS)
                    .setConstraints(NET_IDLE).gentleRetry().build(),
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
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<EusyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(NET_IDLE)
                    .gentleRetry()
                    .setInputData(
                        androidx.work.Data.Builder().putBoolean(KEY_QUICK, true).build(),
                    )
                    .build(),
            )
        }

        /**
         * The one-shot full pass that belongs to OPENING the app.
         *
         * Split out of [schedule] on purpose. The periodic work above is
         * idempotent under KEEP and is worth re-asserting from anywhere,
         * including the broadcast receiver; this is not the same kind of
         * thing. Enqueuing a THOROUGH pass every time eumeter poked us would
         * turn each cheap quick exchange into a walk of the whole record —
         * the exact cost quick sync exists to avoid.
         */
        fun scheduleOnOpen(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "eusync-on-open",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<EusyncWorker>()
                    .setConstraints(NET).gentleRetry().build(),
            )
        }

        /** eumeter just finished writing — carry as soon as network allows.
         *
         *  THOROUGH: eumeter has just rewritten the record, so there IS a
         *  change to carry by construction. Letting the metadata check veto
         *  that is how an edit sat unsynced until some later full walk
         *  happened to pick it up.
         *
         *  REPLACE, not KEEP: a queued request from an earlier write must
         *  not swallow this one — the newer write is the one that matters,
         *  and KEEP meant the second edit in a row could be dropped. */
        fun requestNow(context: Context, changedPath: String? = null) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "eusync-requested",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<EusyncWorker>()
                    .setConstraints(NET).gentleRetry()
                    .setInputData(
                        androidx.work.Data.Builder()
                            // A named single file does NOT need a thorough
                            // walk — that is the whole point of naming it.
                            .putBoolean(KEY_THOROUGH, changedPath == null)
                            .putString(KEY_CHANGED_PATH, changedPath ?: "")
                            .build(),
                    )
                    .build(),
            )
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
        fun quickSyncNow(context: Context, changedPath: String? = null) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                QUICK_WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<EusyncWorker>()
                    .setConstraints(NET)
                    .gentleRetry()
                    .setInputData(
                        androidx.work.Data.Builder()
                            .putBoolean(KEY_QUICK, true)
                            .putString(KEY_CHANGED_PATH, changedPath ?: "")
                            .build(),
                    )
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build(),
            )
        }

        fun syncNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                MANUAL_WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<EusyncWorker>()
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
