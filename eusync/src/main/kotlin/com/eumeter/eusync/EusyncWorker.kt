package com.eumeter.eusync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.NetworkType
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

    override suspend fun doWork(): Result {
        val store = EusyncStore(applicationContext)
        // The CONNECTED constraint is satisfied by networks that still can't
        // carry this app's traffic — unvalidated Wi-Fi, Data Saver blocking
        // background data, a background-restricted app. Running anyway just
        // manufactures "unable to resolve host" failures. Check first, tell
        // eumeter WHY nothing was carried, and let WorkManager retry.
        Net.problem(applicationContext, background = true)?.let { why ->
            if (store.rooms().any { it.mirrored && it.kind == "main" }) {
                reportToEumeter(
                    applicationContext, false,
                    "waiting to sync — $why (retries by itself)",
                )
            }
            return Result.retry()
        }
        val account = GoogleSignIn.getLastSignedInAccount(applicationContext)?.account
        var networkFailed = false
        for (room in store.rooms()) {
            if (!room.mirrored) continue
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
                val result =
                    RoomSync(applicationContext, endpoint, store, background = true).sync(room)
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

        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                "eusync-periodic",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<EusyncWorker>(6, TimeUnit.HOURS)
                    .setConstraints(NET).build(),
            )
            wm.enqueueUniqueWork(
                "eusync-on-open",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<EusyncWorker>().setConstraints(NET).build(),
            )
        }

        /** eumeter just finished writing — carry as soon as network allows. */
        fun requestNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "eusync-requested",
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<EusyncWorker>().setConstraints(NET).build(),
            )
        }
    }
}
