package com.eumeter.euhome

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The moments the book must be settled again: a reboot, an update of
 * euhome, the clock or zone changed, a block's end time. Not exported: only
 * Android reaches it.
 *
 * It no longer ends a block: the notification's End was one tap round a
 * gentle block's pause (U48). End now opens euhome's page on the running
 * block, where it asks first and takes the same pause (MainActivity.EXTRA_END).
 */
class BlockActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // (an End pressed on a notification posted before this update lands here too, and only settles)
        runCatching { Blocks.reconcile(context) }
    }

    companion object {
        /** A block's end came (Blocks.wakeAtNextEnd): settle the book, let the quiet go, say what was held. */
        const val ACTION_SETTLE = "com.eumeter.euhome.action.BLOCK_SETTLE"
    }
}
