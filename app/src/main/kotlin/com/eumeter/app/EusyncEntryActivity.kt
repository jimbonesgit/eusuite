package com.eumeter.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import java.util.UUID

/**
 * THE DOOR eusync's companion taps come in by (leave a room, stop sharing,
 * restore a door, purge a writer, start the move).
 *
 * Until 2026-11-18 these extras were read straight off MainActivity, which
 * is exported as the launcher entry — so ANY app on the phone could send
 * "purge this writer" or "leave this room". An activity can't learn its
 * caller reliably, so the guard is the manifest: this activity requires
 * SYNC_SEAM (signature-level, our own apps only), and it hands the extras
 * on to MainActivity with a token that lives only in this process.
 * MainActivity ignores eusync's extras without that token, whoever named it.
 *
 * eusync needs no change: it addresses `com.eumeter.app.action.EUSYNC` by
 * package, and the action now resolves here.
 */
class EusyncEntryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val src = intent
        val fwd = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        for (key in KEYS) src?.getStringExtra(key)?.let { fwd.putExtra(key, it) }
        fwd.putExtra(EXTRA_TOKEN, TOKEN)
        runCatching { startActivity(fwd) }
        finish()
    }

    companion object {
        /** The extras eusync may send. Nothing else is passed on. */
        val KEYS = listOf(
            "eusync_add_door_room_uid",
            "eusync_leave_room_uid",
            "eusync_unshare_room_uid",
            "eusync_unshare_room_name",
            "eusync_purge_writer_id",
            "eumeter_start_move",
        )
        const val EXTRA_TOKEN = "eusync_entry_token"

        /** Per process; never written anywhere, so no other app can know it. */
        private val TOKEN: String = UUID.randomUUID().toString()

        fun isGenuine(intent: Intent?): Boolean =
            intent?.getStringExtra(EXTRA_TOKEN) == TOKEN
    }
}
