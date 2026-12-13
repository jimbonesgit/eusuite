package com.eumeter.euweather

import android.Manifest
import android.annotation.SuppressLint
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
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import com.eumeter.euweather.core.Forecast
import com.eumeter.euweather.core.History
import com.eumeter.euweather.core.OpenMeteo
import com.eumeter.euweather.core.alertsDue
import com.eumeter.euweather.core.parseForecast
import com.eumeter.euweather.core.roundCoord
import kotlin.concurrent.thread

/**
 * THE BACKGROUND REFRESH. It exists only while there is a reason for it:
 * something asked to be told (More › Tell me, or a condition that tells
 * you), a widget on a home screen, or the weather history being kept.
 * Otherwise euweather fetches nothing unless it is open.
 *
 * About hourly, when there is a network, for telling and widgets — the
 * models move no faster. History alone needs far less: each of its asks
 * brings back every hour since the last one kept, so every six hours is
 * plenty and costs a quarter of the requests. The job is persisted so that
 * what was asked for survives a restart of the phone (that is what
 * RECEIVE_BOOT_COMPLETED is for, and all it is for).
 */
object Refresher {
    private const val JOB = 1
    private const val HOUR = 60 * 60_000L
    private const val HISTORY_EVERY = 6 * HOUR

    /** Telling or a widget: the reasons that want the HOME place's forecast about hourly. */
    private fun hourlyReason(app: Context, store: Store) = store.home != null && (store.anyTelling || WeatherWidget.count(app) > 0)

    /** Keeping history: a reason of its own, every few hours. */
    private fun historyReason(store: Store) = store.keepingHistory && store.historyPlace != null

    /** Starts or stops the hourly job to match what is wanted now. Cheap; call freely. */
    fun arm(ctx: Context) {
        // Called from screens and from the widget: whatever the system says to it, it must never take the app down.
        runCatching { armOrThrow(ctx) }
    }

    private fun armOrThrow(ctx: Context) {
        val app = ctx.applicationContext
        val jobs = app.getSystemService(JobScheduler::class.java) ?: return
        val store = Store(app)
        val every = when {
            hourlyReason(app, store) -> HOUR
            historyReason(store) -> HISTORY_EVERY
            else -> 0L
        }
        val pending = jobs.getPendingJob(JOB)
        // Re-armed when the cadence it wants has changed (a widget placed while only history ran, or the last one removed):
        // scheduling under the same id replaces the old job.
        if (every > 0 && pending?.intervalMillis != every) {
            jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(app, RefreshJob::class.java))
                    .setPeriodic(every).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build(),
            )
        } else if (every == 0L && pending != null) jobs.cancel(JOB)
    }

    /** Is the shown place's forecast wanted in the background (telling, widgets)? */
    fun wantsForecast(ctx: Context, store: Store): Boolean = runCatching { hourlyReason(ctx.applicationContext, store) }.getOrDefault(false)

    /**
     * WEATHER HISTORY's background ask: everything since the newest kept hour,
     * from the service's own recent past (History.pastDays: whole days, up to
     * 92), for the history place, from the same model the forecast is from —
     * into the history files only. Skipped when an hour from the last few is
     * already kept (a forecast of that place, in the app or this refresh,
     * just did the work). Blocking; throws on a failed ask.
     */
    fun recordHistory(store: Store, now: Long = System.currentTimeMillis()) {
        if (!store.keepingHistory) return
        val p = store.historyPlace ?: return
        val newest = store.newestKeptHour()
        if (newest != null && now - newest < 3 * HOUR) return
        val src = store.source
        store.keepHistory(OpenMeteo.get(OpenMeteo.historyUrl(p, src, History.pastDays(newest, now))), src)
    }

    /**
     * Before recording, "here" follows the phone — only when the person
     * switched that on (Weather history › Follow the phone in the background),
     * "here" is still following, and location may be read with the app
     * closed. Reads the newest fix the phone ALREADY has (coarse: the
     * permission held is coarse); never asks for a new one, so no location
     * hardware is woken for this. A fix older than half a day is passed over:
     * the app opened since may have placed "here" more freshly than that.
     */
    @SuppressLint("MissingPermission")
    fun followHere(ctx: Context, store: Store) {
        if (!store.keepingHistory || !store.historyFollows || !store.hereFollows) return
        if (store.places.none { it.here } || !backgroundLocationAllowed(ctx)) return
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        val last: Location = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } ?: return
        if (System.currentTimeMillis() - last.time > 12 * HOUR) return
        store.moveHere(roundCoord(last.latitude), roundCoord(last.longitude))
    }


    /** Fetches and keeps the HOME place's forecast (what the widgets and the notices are about). Blocking; null when it can't be had. */
    fun fetch(store: Store): Forecast? {
        val p = store.home ?: return null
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

/**
 * May the location be read while euweather is closed? Below Android 10 the
 * ordinary (coarse) permission covers it; from 10 on it takes "Allow all the
 * time" (ACCESS_BACKGROUND_LOCATION) as well.
 */
internal fun backgroundLocationAllowed(ctx: Context): Boolean {
    fun has(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    if (!has(Manifest.permission.ACCESS_COARSE_LOCATION)) return false
    return Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
}

class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "euweather-refresh") {
            try {
                val store = Store(applicationContext)
                // First where "here" is (when it may follow in the background), so all that follows is for that spot.
                runCatching { Refresher.followHere(applicationContext, store) }
                val place = store.home
                // A pass armed for history alone leaves the shown forecast to the app.
                if (place != null && Refresher.wantsForecast(applicationContext, store)) {
                    val kept = store.cached(place)
                    // The app itself may have fetched a moment ago; don't ask twice.
                    val fresh = kept != null && System.currentTimeMillis() - kept.fetchedAt < 20 * 60_000L
                    val f = if (fresh) kept else Refresher.fetch(store) ?: kept
                    if (f != null) Telling.tell(applicationContext, store, f)
                }
                // After the forecast: if that was of the history place, it has already filled today and this asks nothing.
                runCatching { Refresher.recordHistory(store) }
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
        val h24 = store.h24(DateFormat.is24HourFormat(ctx))
        val due = alertsDue(f, nowF.toInt(), store.tellRain, store.tellFrost, store.conditions, store.units) { clockText(it.hour, it.minute, h24) }
            .filterNot { store.told(it) }
        if (due.isEmpty()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Weather you asked about", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val place = store.home?.name.orEmpty()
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
            // eumeter's routines may start on a notice (docs/ROUTINES.md §11.1b): told only when one uses it, off this thread
            runCatching { com.eumeter.seam.EuTriggers.fire(ctx, com.eumeter.euweather.core.WeatherTriggerOffers.fire(a, System.currentTimeMillis())) }
        }
    }
}
