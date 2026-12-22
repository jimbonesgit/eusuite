// euoffice's layer (copied into Collabora's editor module, android/lib, by euoffice/android/apply.py).
package com.eumeter.euoffice;

import android.content.Context;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * DARK UNLESS THE PERSON CHOSE OTHERWISE, FROM THE FIRST SCREEN ON (Jim: dark by
 * default, always; docs/FAMILY_UI.md). The choice is upstream's own setting
 * (Settings › Theme, kept in EXPLORER_PREFS / NIGHT_MODE); what is ours is the
 * default, Dark, and WHEN it is told to the screens.
 *
 * Upstream tells it in onCreate. That is too late for the first screen of a
 * process: by then its context is made, in the phone's own mode, and the choice is
 * only written over its resources, which Android writes back whenever it hands the
 * screen its configuration again. The editor started straight from another app
 * (euview's Edit, a link, "Open with") on a phone in light mode then drew its
 * dialogs light: "Your name", the loading bar, the save questions.
 *
 * Told before the context is attached, the choice is part of the context itself
 * and stays. Called from attachBaseContext of the two screens a process can start
 * with (LOActivity, LibreOfficeUIActivity).
 */
public final class EuofficeTheme {
    private EuofficeTheme() { }

    public static void before(Context base) {
        try {
            AppCompatDelegate.setDefaultNightMode(base
                    .getSharedPreferences("EXPLORER_PREFS", Context.MODE_PRIVATE)   // LOActivity.EXPLORER_PREFS_KEY
                    .getInt("NIGHT_MODE", AppCompatDelegate.MODE_NIGHT_YES));       // LOActivity.NIGHT_MODE_KEY
        } catch (RuntimeException e) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        }
    }
}
