package com.eumeter.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A WIDGET IS REDRAWN AT ITS METRIC'S RESET, even with eumeter's process gone.
 *
 * A widget is a still picture. While the process lives, EumeterApplication
 * looks once a minute for a reset that has passed and redraws; with the
 * process gone nothing did, and a widget showed yesterday's value until the
 * launcher's half-hourly redraw came round (found 2026-12-08, left then).
 *
 * So the next reset among the live metrics is handed to Android as an ordinary
 * INEXACT alarm (setWindow, a minute wide, not a wake-up: it lands when the
 * phone is next awake, which is the first moment anyone can see the widget).
 * That needs no permission and uses none of eumeter's exact-alarm allowance.
 * When it lands the widgets are redrawn and the next one is set. It is set
 * again whenever a widget is drawn, at start, and after a restart of the
 * phone; with no widget on any home screen nothing is set at all.
 */
class WidgetResetTick : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                refreshAllWidgets(context)
                arm(context)
            } finally { pending.finish() }
        }
    }

    companion object {
        /** A moment after the boundary, so the redraw reads the new period and not the last instant of the old. */
        private const val AFTER_MS = 5_000L
        private const val WINDOW_MS = 60_000L

        /** The first reset after [now] among [anchors] ("04:00", "MON 04:00", …); null when none has one. Pure. */
        fun nextReset(anchors: Collection<String>, now: Long): Long? =
            anchors.mapNotNull { runCatching { com.eumeter.ui.time.nextAnchorMs(it, now) }.getOrNull() }.filter { it > now }.minOrNull()

        private fun anyWidget(context: Context): Boolean = runCatching {
            val m = AppWidgetManager.getInstance(context)
            m.getAppWidgetIds(ComponentName(context, PanelWidgetReceiver::class.java)).isNotEmpty() ||
                m.getAppWidgetIds(ComponentName(context, MetricWidgetReceiver::class.java)).isNotEmpty()
        }.getOrDefault(false)

        private fun intent(context: Context) = PendingIntent.getBroadcast(
            context, 0, Intent(context, WidgetResetTick::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        /** Sets (or moves) the one alarm for the next reset; takes it away when there is nothing to redraw. Never throws. */
        suspend fun arm(context: Context) {
            runCatching {
                val app = context.applicationContext
                val alarms = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val now = System.currentTimeMillis()
                val next = if (!anyWidget(app)) null else nextReset(
                    widgetEntryPoint(app).metricRepository().observeActive().first().mapNotNullTo(HashSet()) { m ->
                        val cfg = com.eumeter.ui.model.ConfigCache.parse(m.config)
                        if (com.eumeter.app.domain.effectiveResetMode(cfg, m.inputType) == "fixed") cfg.optString("periodResetAnchor", "04:00") else null
                    }, now)
                if (next == null) alarms.cancel(intent(app))
                else alarms.setWindow(AlarmManager.RTC, next + AFTER_MS, WINDOW_MS, intent(app))
            }
        }

        fun armSoon(context: Context) {
            val app = context.applicationContext
            CoroutineScope(Dispatchers.Default).launch { arm(app) }
        }
    }
}
