package com.eumeter.euhome

import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telephony.TelephonyManager
import com.eumeter.eulock.LockService

/**
 * THE SHADE'S SWITCHES (Jim, 2026-11-03: "euhome yes exactly is the
 * place for the permissions"): read here, and — where Android lets any
 * app at all — SWITCHED here (Jim, 2026-11-07: "should be like tap to
 * turn on off"). Every permission this takes lives in this app, never in
 * eumeter, and each is granted by the person on euhome's own screen.
 * HOME_SEAM (signature) protected.
 *
 * call("state")  → a boolean per switch it could read ("wifi",
 *                  "bluetooth", "nfc", "data"); one it could not read is absent.
 * call("switch", "bluetooth" | "dnd") → flips it. Bluetooth: Android 13+
 *                  shows its own one-tap "turn on/off?" dialog (this app
 *                  needs Nearby devices, and its accessibility switch on so
 *                  it may raise a dialog from the background); older phones
 *                  switch at once. Do not disturb: priority-only ⇄ all
 *                  (needs Do not disturb access).
 * call("brightness", null, {value: 0..255}) → sets the screen brightness
 *                  (needs Modify system settings). Adaptive brightness is
 *                  left as it was; the level becomes its user point.
 * call("bar")     → {"wifi": 0..4} while Wi-Fi is the connected network, for
 *                  eumeter's own status bar while the clock is hidden.
 * call("grants")  → which of those this app holds: "bluetooth", "dnd", "settings".
 * A switch/brightness result: {"done": Boolean, "need": "bluetooth" |
 * "dnd" | "settings" | "service" | null} — "need" names the grant missing.
 *
 * Wi-Fi, mobile data, airplane mode, location, hotspot, battery saver and
 * NFC have no public switch for any app since Android 10; eumeter opens the
 * phone's own small sheet or page for those, and this says nothing about them.
 */
class QuickProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context ?: return null
        return when (method) {
            METHOD_STATE -> state(ctx)
            METHOD_GRANTS -> grants(ctx)
            // eumeter's own status bar while the clock is hidden (eu-seam PhoneBar): Wi-Fi's level, which
            // takes the network-state permission euhome already holds; absent while Wi-Fi isn't the network
            METHOD_BAR -> Bundle().apply { com.eumeter.seam.PhoneBar.wifi(ctx)?.let { putInt("wifi", it) } }
            METHOD_SWITCH -> when (arg) {
                "bluetooth" -> bluetooth(ctx)
                "dnd" -> dnd(ctx)
                else -> null
            }
            METHOD_BRIGHTNESS -> brightness(ctx, extras?.getInt("value", -1) ?: -1)
            else -> null
        }
    }

    private fun state(ctx: Context) = Bundle().apply {
        read { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled }
            ?.let { putBoolean("wifi", it) }
        read { (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.isEnabled }
            ?.let { putBoolean("bluetooth", it) }
        read { NfcAdapter.getDefaultAdapter(ctx)?.isEnabled }
            ?.let { putBoolean("nfc", it) }
        read {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) null
            else (ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).isDataEnabled
        }?.let { putBoolean("data", it) }
    }

    private fun grants(ctx: Context) = Bundle().apply {
        putBoolean("bluetooth", hasBluetoothConnect(ctx))
        putBoolean("dnd", (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted)
        putBoolean("settings", Settings.System.canWrite(ctx))
        putBoolean("service", LockService.enabled(ctx))
    }

    private fun result(done: Boolean, need: String? = null) = Bundle().apply {
        putBoolean("done", done)
        if (need != null) putString("need", need)
    }

    private fun bluetooth(ctx: Context): Bundle {
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return result(false)
        if (!hasBluetoothConnect(ctx)) return result(false, "bluetooth")
        val on = runCatching { adapter.isEnabled }.getOrDefault(false)
        // Switch it outright: euhome TARGETS Android 12L (build.gradle.kts
        // says why), and Android lets an app at that target keep
        // enable()/disable() with the "Nearby devices" grant, whatever the
        // phone's own version — no "euhome is asking to turn off
        // Bluetooth, allow?" every tap (Jim, 2026-11-07).
        @Suppress("DEPRECATION")
        val direct = runCatching { if (on) adapter.disable() else adapter.enable() }.getOrDefault(false)
        if (direct) return result(true)
        // Should a future Android refuse even that, fall back to its own
        // one-tap dialog; a dialog from the background is allowed only
        // while this app's accessibility service is bound.
        if (!LockService.enabled(ctx)) return result(false, "service")
        val action = if (on) "android.bluetooth.adapter.action.REQUEST_DISABLE" else BluetoothAdapter.ACTION_REQUEST_ENABLE
        val ok = runCatching {
            ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        }.getOrDefault(false)
        return result(ok)
    }

    private fun dnd(ctx: Context): Bundle {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) return result(false, "dnd")
        val f = nm.currentInterruptionFilter
        val quiet = f != NotificationManager.INTERRUPTION_FILTER_ALL && f != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        val ok = runCatching {
            nm.setInterruptionFilter(if (quiet) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            true
        }.getOrDefault(false)
        return result(ok)
    }

    private fun brightness(ctx: Context, value: Int): Bundle {
        if (value < 0) return result(false)
        if (!Settings.System.canWrite(ctx)) return result(false, "settings")
        val cr = ctx.contentResolver
        // ADAPTIVE BRIGHTNESS STAYS AS IT WAS (Jim, 2026-11-08: the slider
        // "silently turns off auto adaptive brightness with no signs it went
        // off"). This used to force MANUAL mode first, on the assumption the
        // level only applies by hand. It does not: since Android 9 (our
        // minSdk) the system takes a new level while adaptive is on as the
        // user's own point on the adaptive curve and bends the curve to it —
        // exactly what the notification shade's slider does. So only the
        // level is written; the mode is never touched.
        val ok = runCatching {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, value.coerceIn(0, 255))
        }.getOrDefault(false)
        return result(ok)
    }

    private fun hasBluetoothConnect(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** One switch's state, or null when this phone won't say. */
    private inline fun read(block: () -> Boolean?): Boolean? = runCatching(block).getOrNull()

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0

    companion object {
        const val METHOD_STATE = "state"
        const val METHOD_GRANTS = "grants"
        const val METHOD_BAR = "bar"
        const val METHOD_SWITCH = "switch"
        const val METHOD_BRIGHTNESS = "brightness"
    }
}
