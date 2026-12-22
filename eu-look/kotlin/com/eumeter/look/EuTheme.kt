package com.eumeter.look

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * DARK BY DEFAULT, LIGHT A CHOICE (Jim, 2026-11-23: "defaults for
 * everything always is in the dark mode style"; docs/FAMILY_UI.md §19).
 *
 * For the apps that had no theme setting of their own and followed the
 * system: one shared choice, Dark first and the default. Like [EuTones], the
 * choice is here and WHERE it is kept is the platform's, plugged in once at
 * start-up:
 *
 *     // phone (eu-seam), before setContent
 *     EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
 *     // desktop (eu-desk), in main
 *     EuTheme.keptIn(com.eumeter.desk.ThemePref.get("eufiles")) { com.eumeter.desk.ThemePref.set("eufiles", it) }
 *
 * The app then draws with `EuFamily(euDark())`, and puts [EuThemeRow] in its
 * appearance settings. Apps with a theme setting of their own keep it (its
 * default is Dark too).
 */
enum class EuThemeChoice(val key: String) {
    DARK("dark"), LIGHT("light"), SYSTEM("system");

    /**
     * The one wording, in every app and on every device (docs/SWEEP_2026-12-20.md E1; Jim, 2026-12-20:
     * "a lot of lingering inconsistencies"): Dark, Light, As the device. It was "As the phone", "As the
     * computer", "As the desktop", "As the system" and "System" by app; [device] is no longer read and
     * stays only so that older callers compile.
     */
    val label: String get() = when (this) { DARK -> "Dark"; LIGHT -> "Light"; SYSTEM -> "As the device" }
    @Suppress("UNUSED_PARAMETER")
    fun label(device: String): String = label

    companion object {
        val DEFAULT = DARK
        /** A stored word back to a choice; anything else (nothing kept, an old or broken value) is the default. */
        fun of(key: String?): EuThemeChoice = entries.firstOrNull { it.key == key?.trim() } ?: DEFAULT
    }
}

object EuTheme {
    var choice by mutableStateOf(EuThemeChoice.DEFAULT)

    /** Keeps the choice where this app keeps it (set at start-up; null: this run only). */
    @Volatile var save: ((EuThemeChoice) -> Unit)? = null

    /** At start-up: [kept] is the stored word (null: none kept, so Dark); [keep] stores a new one. */
    fun keptIn(kept: String?, keep: (String) -> Unit) {
        choice = EuThemeChoice.of(kept)
        save = { keep(it.key) }
    }

    /** The person chose: show it now, keep it. */
    fun set(c: EuThemeChoice) {
        choice = c
        save?.invoke(c)
    }
}

/** Whether to draw dark, from [EuTheme.choice]. */
@Composable
fun euDark(): Boolean = when (EuTheme.choice) {
    EuThemeChoice.DARK -> true
    EuThemeChoice.LIGHT -> false
    EuThemeChoice.SYSTEM -> isSystemInDarkTheme()
}

/**
 * The family's theme choice for an app's appearance settings: Dark · Light · As the device. This one is
 * for the apps whose choice is [EuTheme]'s; an app that keeps its own gives it to the other [EuThemeRow].
 */
@Composable
fun EuThemeRow(modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") device: String = "device") =
    EuThemeRow(EuTheme.choice, { EuTheme.set(it) }, modifier)

/**
 * THE ONE THEME CONTROL (docs/SWEEP_2026-12-20.md E1), for an app that keeps the choice itself
 * (eumeter, eutime, euview, eumessages, euweather): the same heading, chips, words and order as everywhere.
 */
@Composable
fun EuThemeRow(choice: EuThemeChoice, onChoose: (EuThemeChoice) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text("Theme", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in EuThemeChoice.entries) {
                FilterChip(selected = choice == c, onClick = { onChoose(c) }, label = { EuLabel(c.label) })
            }
        }
    }
}
