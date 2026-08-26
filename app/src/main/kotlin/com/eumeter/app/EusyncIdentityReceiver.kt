package com.eumeter.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.eumeter.app.data.local.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Names come FROM eusync (Jim: identity belongs in eusync, not eumeter):
 * the default person/device names, and the per-room "you in this room"
 * choices — pseudonym here, identity there. A quiet broadcast, so saving a
 * name never yanks eumeter into the foreground. Values land straight in
 * [SettingsDataStore] (constructed directly — no Hilt in a receiver; the
 * underlying DataStore is a process-wide singleton either way).
 */
class EusyncIdentityReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val at = intent.getLongExtra("at", System.currentTimeMillis())
        val userName = intent.getStringExtra("user_name")
        val deviceName = intent.getStringExtra("device_name")
        val roomUid = intent.getStringExtra("room_uid")
        val roomName = intent.getStringExtra("room_name")
        val roomDisplay = intent.getStringExtra("room_display_name")
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = SettingsDataStore(context.applicationContext)
                userName?.let { settings.setUserName(it.trim(), at) }
                deviceName?.takeIf { it.isNotBlank() }
                    ?.let { settings.setDeviceName(it.trim(), at) }
                if (roomDisplay != null) {
                    when {
                        !roomUid.isNullOrBlank() ->
                            settings.setRoomUserName("uid:$roomUid", roomDisplay.trim(), at)
                        !roomName.isNullOrBlank() ->
                            settings.setRoomUserName(
                                "name:${roomName.trim().lowercase()}", roomDisplay.trim(), at,
                            )
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
