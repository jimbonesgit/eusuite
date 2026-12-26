package com.eumeter.eusync.nearby

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * THE COMPUTER KNOCKED, or the phone started. eusync's helper on the computer
 * opens this phone's service directory for a moment while it waits; Android
 * calls that ACL_CONNECTED (one of the few broadcasts still delivered to a
 * sleeping app, and one that may start a connected-device service). Only the
 * chosen computer counts.
 */
class NearbyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val home = runCatching { NearbyLink.home(context) }.getOrNull() ?: return
        if (!home.on) return
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val d = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                if (d?.address == home.deviceAddr) NearbyLink.knocked(context)
            }
            // one try; what comes of it raises the broadcast above, and out of range nothing is started or shown
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> NearbyLink.begin(context)
        }
    }
}
