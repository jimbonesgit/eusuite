package org.mozilla.fenix.settings

import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import org.mozilla.fenix.R
import org.mozilla.fenix.theme.EubrowserTones

/**
 * eubrowser (layer file, laid by eubrowser/android/apply.py): Settings › Customize › "Tones follow the day and seasons"
 * (the family's words, eu-look EuTones.LABEL), on by default, last under the themes. Turned, the screen is made again
 * so its own grounds show the choice at once (as Firefox does for a new theme).
 */
object EubrowserTonesSetting {
    fun settings(fragment: PreferenceFragmentCompat) {
        val group = fragment.findPreference<androidx.preference.Preference>(fragment.getString(R.string.pref_key_follow_device_theme))
            ?.parent as? PreferenceCategory ?: return
        val context = group.context
        group.addPreference(
            SwitchPreferenceCompat(context).apply {
                key = "eubrowser_tones"
                isPersistent = false
                isIconSpaceReserved = false
                setTitle(R.string.eubrowser_tones_setting)
                isChecked = EubrowserTones.enabled(context)
                setOnPreferenceChangeListener { _, chosen ->
                    EubrowserTones.set(context, chosen as Boolean)
                    fragment.activity?.recreate()
                    true
                }
            },
        )
    }
}
