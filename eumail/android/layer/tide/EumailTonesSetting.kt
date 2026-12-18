package com.fsck.k9.ui.settings.general

import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.fsck.k9.ui.R
import com.fsck.k9.ui.base.EumailTones

/**
 * eumail (layer file, laid by eumail/android/apply.py): Settings › Display › "Tones follow the day and seasons"
 * (the family's words, eu-look EuTones.LABEL), on by default, right under the themes. Turned, the screen is made
 * again so its own grounds show the choice at once (as Thunderbird does for a new theme).
 */
object EumailTonesSetting {
    fun settings(fragment: PreferenceFragmentCompat) {
        val group = fragment.findPreference<PreferenceCategory>("global_preferences") ?: return
        val context = group.context
        // Right after the last theme setting: the ones after it move down one.
        val after = group.findPreference<Preference>("message_compose_theme")?.order
        if (after != null) {
            for (i in 0 until group.preferenceCount) {
                val p = group.getPreference(i)
                if (p.order > after) p.order = p.order + 1
            }
        }
        group.addPreference(
            SwitchPreferenceCompat(context).apply {
                key = "eumail_tones"
                isPersistent = false
                isIconSpaceReserved = false
                setTitle(R.string.eumail_tones_setting)
                if (after != null) order = after + 1
                isChecked = EumailTones.enabled(context)
                onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, chosen ->
                    EumailTones.set(context, chosen as Boolean)
                    fragment.activity?.recreate()
                    true
                }
            },
        )
    }
}
