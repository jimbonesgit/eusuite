package com.eumeter.euhome

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.eumeter.common.FamilyContext

/**
 * EUMETER'S WORD ON WHERE THE PERSON IS (room, session, house rules),
 * received from signed-alike apps only (FAMILY_SEAM, manifest). A room
 * whose "notifications only in the bell" is in force gets it from euhome's
 * listener ([Bell.follow]) — the room's own switch is the consent; there is
 * no "follow rooms" switch here (Jim, 2026-11-19/20).
 *
 * History: 2026-11-07..18 euhome turned do-not-disturb on for a room
 * ("quiet"); 2026-11-18..20 eumessages carried the room's rule; since
 * 2026-11-20 euhome does again, with the bell. A do-not-disturb the first
 * rule left on is handed over to the bell ([Bell.adoptEarlierQuiet]).
 */
class FamilyContextReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != FamilyContext.ACTION) return
        val now = FamilyContext.parse(intent.getStringExtra(FamilyContext.EXTRA_JSON))
        val pending = goAsync()
        Thread {
            runCatching { Bell.adoptEarlierQuiet(context); Bell.follow(context, now) }
            pending.finish()
        }.start()
    }
}
