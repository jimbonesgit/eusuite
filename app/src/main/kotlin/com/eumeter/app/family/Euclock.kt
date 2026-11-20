package com.eumeter.app.family

import android.content.Context
import com.eumeter.app.domain.model.Metric
import com.eumeter.common.EuApps
import com.eumeter.common.EuLink
import com.eumeter.seam.EuSeam

/**
 * BASICS ALONE, RICHER TOGETHER (INTEGRATION.md §10.1, Jim 2026-11-20):
 * eumeter's alarms, timers and reminders work as they always have with
 * nothing else installed. With euclock installed, the same items open in
 * euclock — its richer editor and its home for everything that rings —
 * from eumeter's own editor ("In euclock"). A tile's double-tap still
 * opens the item's history, as it always has (Jim, 2026-11-20).
 * The record and the ringing engine stay eumeter's (ClockDoor). Without
 * euclock, everything is exactly as before.
 */
object Euclock {
    private val TYPES = setOf(Metric.InputType.ALARM, Metric.InputType.TIMER, Metric.InputType.REMINDER)

    /** euclock's link kind for one of eumeter's items: eu://euclock/item/<uid>. */
    const val LINK_ITEM = "item"

    fun installed(ctx: Context): Boolean = EuSeam.installed(ctx, EuApps.EUCLOCK)

    fun isClockType(type: Metric.InputType): Boolean = type in TYPES

    /** Opens euclock at the item [uid]; false when euclock is absent or doesn't take it. */
    fun open(ctx: Context, uid: String, label: String? = null): Boolean =
        EuSeam.open(ctx, EuLink(EuApps.EUCLOCK.name, LINK_ITEM, uid, label))
}
