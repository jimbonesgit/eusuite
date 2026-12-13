package com.eumeter.eutube.phone.data

import android.content.Context
import com.eumeter.eutube.phone.core.Hidden
import com.eumeter.eutube.phone.core.PhoneSettings

/**
 * What every screen of the phone interface shares and none owns: the videos the person hid
 * (every list of cards leaves them out) and the phone interface's own settings. One of each for
 * the app, over the one preferences file (data/PhoneStore).
 */
object PhoneHub {
    private var hiddenHeld: Hidden? = null
    private var settingsHeld: PhoneSettings? = null

    fun hidden(context: Context): Hidden = hiddenHeld ?: Hidden(PhoneStore(context)).also { hiddenHeld = it }
    /** For a list drawn before any screen asked: nothing hidden is known yet, so nothing is left out. */
    fun hiddenOrNull(): Hidden? = hiddenHeld

    fun settings(context: Context): PhoneSettings = settingsHeld ?: PhoneSettings(PhoneStore(context)).also { settingsHeld = it }
}
