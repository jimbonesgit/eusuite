// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.fit

import android.content.SharedPreferences

/**
 * The settings as HeliBoard and its pages read them: the person's, and where they never set one, the start they chose
 * ([EuFrom]), before HeliBoard's own default. One place (DeviceProtectedUtils hands it out, apply.py), so every page shows
 * what every reader gets. Only an ANSWER: nothing is stored, [contains] and [getAll] speak of the person's own settings
 * alone (so HeliBoard's backup holds nothing but those), and writing goes straight through.
 */
class EuPrefs(private val own: SharedPreferences) : SharedPreferences by own {
    private inline fun <reified T> start(key: String?): T? =
        if (key == null || own.contains(key)) null else EuFrom.of(own.getString(EuStart.PREF, null)).settings[key] as? T

    override fun getBoolean(key: String?, defValue: Boolean): Boolean = start<Boolean>(key) ?: own.getBoolean(key, defValue)
    override fun getInt(key: String?, defValue: Int): Int = start<Int>(key) ?: own.getInt(key, defValue)
    override fun getLong(key: String?, defValue: Long): Long = start<Long>(key) ?: own.getLong(key, defValue)
    override fun getFloat(key: String?, defValue: Float): Float = start<Float>(key) ?: own.getFloat(key, defValue)
    override fun getString(key: String?, defValue: String?): String? = start<String>(key) ?: own.getString(key, defValue)

    companion object {
        @JvmStatic fun over(own: SharedPreferences): SharedPreferences = if (own is EuPrefs) own else EuPrefs(own)
    }
}
