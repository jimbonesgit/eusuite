package com.eumeter.euhome

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.eumeter.common.FamilyContext

/**
 * FOLLOWING EUMETER'S ROOMS — RETIRED 2026-11-18: eumessages now owns a
 * room's quiet (with "notifications only in the bell"). What is left puts
 * back a do-not-disturb euhome turned on under the earlier rule. Was: a room whose house
 * rules ask for quiet turns do-not-disturb on while its session runs (or,
 * in a room without sessions, while the person is in it), and the end puts
 * back exactly what was there — only if euhome was the
 * one that changed it. Only while "Follow eumeter's rooms" is on here, and
 * only with Android's do-not-disturb access the person already gave euhome.
 * Received from signed-alike apps only (FAMILY_SEAM, manifest).
 */
class FamilyContextReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != FamilyContext.ACTION) return
        follow(context, FamilyContext.parse(intent.getStringExtra(FamilyContext.EXTRA_JSON)))
    }

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("family", Context.MODE_PRIVATE)

        fun following(ctx: Context) = prefs(ctx).getBoolean("followRooms", false)
        fun setFollowing(ctx: Context, on: Boolean) {
            prefs(ctx).edit().putBoolean("followRooms", on).apply()
            if (!on) follow(ctx, FamilyContext.NONE, force = true)
        }

        fun follow(ctx: Context, now: FamilyContext, force: Boolean = false) {
            val p = prefs(ctx)
            if (!force && !p.getBoolean("followRooms", false)) return
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (!nm.isNotificationPolicyAccessGranted) return
            // Since 2026-11-18 eumessages keeps the phone quiet for a room ("only in
            // the bell"); euhome only puts back a do-not-disturb it turned on before.
            val want = false
            val ours = p.getBoolean("quietOurs", false)
            runCatching {
                if (want && !ours) {
                    val before = nm.currentInterruptionFilter
                    if (before == NotificationManager.INTERRUPTION_FILTER_ALL) {
                        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                        p.edit().putBoolean("quietOurs", true).apply()
                    }
                } else if (!want && ours) {
                    // put back only what we changed: if the person changed it meanwhile, leave theirs
                    if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                    p.edit().putBoolean("quietOurs", false).apply()
                }
            }
        }
    }
}
