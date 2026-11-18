package com.eumeter.eumessages

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.eumeter.common.FamilyContext

/**
 * eumeter's word on where the person is (room, session, house rules),
 * received only from apps signed alike (FAMILY_SEAM, manifest). Acted on
 * only while "Follow eumeter's rooms" is on (Later.follow).
 */
class FamilyContextReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != FamilyContext.ACTION) return
        val now = FamilyContext.parse(intent.getStringExtra(FamilyContext.EXTRA_JSON))
        val pending = goAsync()
        Thread {
            runCatching { Later.follow(context, Store.get(context), now) }
            pending.finish()
        }.start()
    }

    companion object {
        /** Asks eumeter where the person is now (when the switch is turned on, or eumessages starts). */
        fun askNow(context: Context) {
            Thread {
                val reply = com.eumeter.seam.EuSeam.call(context, com.eumeter.common.EuApps.EUMETER, "context")
                val now = FamilyContext.parse(reply?.getString(FamilyContext.EXTRA_JSON))
                runCatching { Later.follow(context, Store.get(context), now) }
            }.start()
        }
    }
}
