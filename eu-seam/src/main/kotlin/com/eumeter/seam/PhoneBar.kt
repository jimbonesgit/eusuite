package com.eumeter.seam

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager

/**
 * WHAT THE STATUS BAR SAYS BESIDES THE TIME, read for the family's own slim
 * bar (eu-look EuStatusStrip), which stands in for Android's status bar on
 * our screens while the clock is hidden (Jim, 2026-11-22: "status bar we
 * still want like battery and signal"; docs/ROUTINES.md §11.4).
 *
 * [read] needs NO permission at all, so eumeter may call it: the battery
 * (Android's sticky broadcast), airplane mode (a public setting), and the
 * mobile signal's level 0..4 (TelephonyManager.getSignalStrength, which asks
 * for none). [wifi] needs ACCESS_NETWORK_STATE and answers null without it:
 * euhome holds that and tells eumeter over the seam (QuickProvider "bar").
 * Nothing here says which network, which operator or which generation:
 * those take permissions nobody in the family holds for this.
 */
object PhoneBar {
    data class State(
        /** 0..100, or null when the phone doesn't say. */
        val battery: Int? = null,
        val charging: Boolean = false,
        val airplane: Boolean = false,
        /** Mobile signal 0..4; null = no SIM ready, or not told. */
        val mobile: Int? = null,
        /** Wi-Fi signal 0..4 while connected; null = not connected, or not known here. */
        val wifi: Int? = null,
    )

    fun read(ctx: Context): State {
        val app = ctx.applicationContext
        val b: Intent? = runCatching { app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val airplane = runCatching { Settings.Global.getInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0 }.getOrDefault(false)
        val mobile = if (airplane || Build.VERSION.SDK_INT < 28) null else runCatching {
            val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            if (tm == null || tm.simState != TelephonyManager.SIM_STATE_READY) null else tm.signalStrength?.level?.coerceIn(0, 4)
        }.getOrNull()
        return State(
            battery = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null,
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
            airplane = airplane,
            mobile = mobile,
            wifi = wifi(app),
        )
    }

    /** Wi-Fi's level 0..4 while it is the connected network; null otherwise, and null for an app without ACCESS_NETWORK_STATE. */
    fun wifi(ctx: Context): Int? = runCatching {
        if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) return null
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return null) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
        val rssi = if (Build.VERSION.SDK_INT >= 29) caps.signalStrength else Int.MIN_VALUE
        // connected, strength not told (before Android 10): shown as connected, full
        if (rssi == Int.MIN_VALUE) 4 else @Suppress("DEPRECATION") WifiManager.calculateSignalLevel(rssi, 5).coerceIn(0, 4)
    }.getOrNull()
}
