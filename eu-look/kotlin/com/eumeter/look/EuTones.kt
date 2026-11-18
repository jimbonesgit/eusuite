package com.eumeter.look

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * EACH APP'S OWN "TONES FOLLOW THE DAY AND SEASONS" (Jim, 2026-11-18:
 * "each app deserves them, with a master key in eumeter").
 *
 * The look ([EuTide.enabled], read by [EuFamily]) is here; WHERE the switch
 * is kept is the platform's, plugged in once at start-up:
 *
 *     // phone (eu-seam), before setContent
 *     EuTones.save = com.eumeter.seam.TonesPref.bind(this) { EuTide.enabled = it }
 *     // desktop (eu-desk), in main
 *     EuTones.save = com.eumeter.desk.TonesPref.bind("eufiles") { EuTide.enabled = it }
 *
 * `bind` shows the stored choice at once and again whenever eumeter's
 * "Apply to all family apps" sets it over the family door. The settings row
 * is [EuTonesRow]; with nothing bound it still turns the tones for this run.
 */
object EuTones {
    const val LABEL = "Tones follow the day and seasons"

    /** Keeps the choice where this app keeps it (set at start-up; null: this run only). */
    @Volatile var save: ((Boolean) -> Unit)? = null

    /** The person turned the switch: show it now, keep it. */
    fun set(on: Boolean) {
        EuTide.enabled = on
        save?.invoke(on)
    }
}

/** The family's tones switch, for any app's appearance settings. */
@Composable
fun EuTonesRow(modifier: Modifier = Modifier, about: String? = null) {
    EuSwitchRow(EuTones.LABEL, EuTide.enabled, { EuTones.set(it) }, modifier, about = about)
}
