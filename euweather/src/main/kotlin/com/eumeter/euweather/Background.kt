package com.eumeter.euweather

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.alertsDue
import com.eumeter.euweather.core.parseForecast
import kotlin.concurrent.thread

/**
 * THE BACKGROUND REFRESH. It exists only while there is a reason for it:
 * something asked to be told (More › Tell me, or a condition that tells
 * you) or a widget on a home screen. Otherwise euweather fetches nothing
 * unless it is open.
 *
 * About hourly, when there is a network — the models move no faster. The
 * job is persisted so that what was asked to be told survives a restart of
 * the phone (that is what RECEIVE_BOOT_COMPLETED is for, and all it is for).
 */
object Refresher {
    private const val JOB = 1
    private const val HOUR = 60 * 60_000L

    /** Starts or stops the hourly job to match what is wanted now. Cheap; call freely. */
    fun arm(ctx: Context) {
        // Called from screens and from the widget: whatever the system says to it, it must never take the app down.
        runCatching { armOrThrow(ctx) }
    }

    private fun armOrThrow(ctx: Context) {
        val app = ctx.applicationContext
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        val wanted = Store(app).let { it.selected != null && (it.anyTelling || WeatherWidget.count(app) > 0) }
        val pending = jobs.getPendingJob(JOB) != null
        if (wanted && !pending) {
            jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(app, RefreshJob::class.java))
                    .setPeriodic(HOUR).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build(),
            )
        } else if (!wanted && pending) jobs.cancel(JOB)
    }

    /** Fetches and keeps the shown place's forecast. Blocking; null when it can't be had. */
    fun fetch(store: Store): Forecast? {
        val p = store.selected ?: return null
        return try {
            val src = store.source
            val json = OpenMeteo.get(OpenMeteo.forecastUrl(p, src))
            val f = parseForecast(json, System.currentTimeMillis(), src)
            store.keep(p, json, src)
            f
        } catch (e: Exception) {
            null
        }
    }
}

class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "euweather-refresh") {
            try {
                val store = Store(applicationContext)
                val place = store.selected
                if (place != null) {
                    val kept = store.cached(place)
                    // The app itself may have fetched a moment ago; don't ask twice.
                    val fresh = kept != null && System.currentTimeMillis() - kept.fetchedAt < 20 * 60_000L
                    val f = if (fresh) kept else Refresher.fetch(store) ?: kept
                    if (f != null) Telling.tell(applicationContext, store, f)
                }
                WeatherWidget.updateAll(applicationContext)
            } catch (e: Exception) {
                // A failed look is not an event; the next hour looks again.
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}

/** Turns what is due ([alertsDue]) into notifications, once per event. */
object Telling {
    private const val CHANNEL = "weather"

    fun tell(ctx: Context, store: Store, f: Forecast) {
        if (!store.anyTelling) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        val nowF = f.indexAt(System.currentTimeMillis())
        if (nowF.isNaN()) return
        val h24 = DateFormat.is24HourFormat(ctx)
        val due = alertsDue(f, nowF.toInt(), store.tellRain, store.tellFrost, store.conditions, store.units) { clockText(it.hour, it.minute, h24) }
            .filterNot { store.told(it) }
        if (due.isEmpty()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Weather you asked about", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val place = store.selected?.name.orEmpty()
        for (a in due) {
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_weather)
                .setContentTitle(a.title)
                .setContentText(listOf(a.text.trimEnd('.'), place).filter { it.isNotBlank() }.joinToString(" · "))
                .setContentIntent(open).setAutoCancel(true)
                .setWhen(System.currentTimeMillis())
                .build()
            // One slot per kind (per condition for conditions): newer news replaces older.
            nm.notify((a.kind + a.key.substringBefore('@')).hashCode().takeIf { a.kind == "condition" } ?: a.kind.hashCode(), n)
            store.markTold(a)
        }
    }
}
