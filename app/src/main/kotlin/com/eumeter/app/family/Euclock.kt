package com.eumeter.app.family

import android.content.Context
import com.eumeter.app.domain.model.Metric
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.seam.EuSeam
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * BASICS ALONE, RICHER TOGETHER (INTEGRATION.md §10.1, Jim 2026-11-20):
 * eumeter's alarms, timers and reminders work as they always have with
 * nothing else installed. With euclock installed, the same items open in
 * euclock — its richer editor and its home for everything that rings —
 * from a tile's double-tap and from eumeter's own editor ("In euclock").
 * The record and the ringing engine stay eumeter's (ClockDoor). Without
 * euclock, or with "Open in euclock" off, everything is exactly as before.
 */
object Euclock {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val TYPES = setOf(Metric.InputType.ALARM, Metric.InputType.TIMER, Metric.InputType.REMINDER)

    /** euclock's link kind for one of eumeter's items: eu://euclock/item/<uid>. */
    const val LINK_ITEM = "item"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("family-clock", Context.MODE_PRIVATE)

    /** Settings › Family: "Open alarms, timers and reminders in euclock" (on: installing euclock is the choice). */
    fun openInEuclock(ctx: Context): Boolean = prefs(ctx).getBoolean("open", true)
    fun setOpenInEuclock(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("open", on).apply()

    fun installed(ctx: Context): Boolean = EuSeam.installed(ctx, EuApps.EUCLOCK)

    fun isClockType(type: Metric.InputType): Boolean = type in TYPES

    /** Opens euclock at the item [uid]; false when euclock is absent or doesn't take it. */
    fun open(ctx: Context, uid: String, label: String? = null): Boolean =
        EuSeam.open(ctx, EuLink(EuApps.EUCLOCK.name, LINK_ITEM, uid, label))

    /**
     * A tile's double-tap on [metricId]: an alarm, timer or reminder opens
     * in euclock when it is installed (and the person hasn't turned that
     * off); anything else, or no euclock, does [otherwise] — eumeter's own
     * data page, as before.
     */
    fun openOr(ctx: Context, metricId: Long, otherwise: () -> Unit) {
        if (!openInEuclock(ctx) || !installed(ctx)) { otherwise(); return }
        val app = ctx.applicationContext
        scope.launch {
            val opened = runCatching {
                val d = EntryPointAccessors.fromApplication(app, ClockDoorEntryPoint::class.java)
                val m = d.metricRepository().getMetricById(metricId) ?: return@runCatching false
                if (!isClockType(m.inputType)) return@runCatching false
                val uid = d.metricRepository().getMetricUid(m.id) ?: return@runCatching false
                open(app, uid, m.name)
            }.getOrDefault(false)
            if (!opened) withContext(Dispatchers.Main) { otherwise() }
        }
    }
}
