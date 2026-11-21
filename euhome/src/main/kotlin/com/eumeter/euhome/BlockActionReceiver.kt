package com.eumeter.euhome

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * A block's notification's End (gentle blocks only — a firm one has no
 * such button), and the moments the book must be settled again: a reboot,
 * an update of euhome, the clock or zone changed. Not exported: only
 * Android and euhome's own notification reach it.
 */
class BlockActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_END -> intent.getStringExtra(EXTRA_ID)?.let { id ->
                // a firm block refuses here as everywhere: only the block screen's emergency end
                runCatching { Blocks.stop(context, id) }
            }
            else -> runCatching { Blocks.reconcile(context) }
        }
    }

    companion object {
        const val ACTION_END = "com.eumeter.euhome.action.BLOCK_END"
        const val EXTRA_ID = "id"
    }
}
