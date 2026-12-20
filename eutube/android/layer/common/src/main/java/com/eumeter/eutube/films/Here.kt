package com.eumeter.eutube.films

import android.content.Context
import android.os.Build
import android.telephony.TelephonyManager
import java.util.TimeZone

/**
 * The country this device is in: the mobile network it is on, else its SIM's, else the place of
 * its clock ("Europe/Berlin"). Never its language: English (United States) is what many devices
 * speak wherever they are (Jim, 2026-12-20: "never force users into the us"). "" when none of
 * them says. No permission is needed for any of it.
 */
object Here {
    fun country(context: Context): String {
        val phone = runCatching { context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager }.getOrNull()
        val said = listOf({ phone?.networkCountryIso }, { phone?.simCountryIso }, { if (Build.VERSION.SDK_INT >= 24) android.icu.util.TimeZone.getRegion(TimeZone.getDefault().id) else null })
        return said.firstNotNullOfOrNull { ask -> runCatching { ask() }.getOrNull()?.takeIf(Films::isCountry) }.orEmpty().lowercase()
    }
}
