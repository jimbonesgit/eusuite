package com.fsck.k9.ui.messageview

import android.content.Context
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.fsck.k9.message.html.EumailQuoteFoldCore
import com.fsck.k9.ui.R

/**
 * eumail (layer file, laid by eumail/android/apply.py; docs/EUMAIL.md §22; Jim, 2026-12-22: "it would be nice if
 * quoted parts were collapsed and expandable instead as the view so its not always forced on you like that").
 *
 * A mail that ends in the earlier mail quoted is shown with that quote closed behind one quiet control, "Show
 * quoted text"; a tap opens it in place, another closes it. The rules are EumailQuoteFoldCore's (legacy/core,
 * where jsoup is); this file gives it the words in the phone's language and keeps the setting: Settings ›
 * Display › "Quoted text starts closed", on by default, kept in eumail's own preferences.
 *
 * Only what is SHOWN is changed: the mail itself, what Reply and Forward quote, and what is searched or sent are
 * untouched. Which pictures a mail may fetch is decided before and after exactly as it was.
 */
object EumailQuoteFold {
    private const val PREFS = "eumail-quotes"
    private const val KEY = "fold"

    @JvmStatic
    fun enabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    @JvmStatic
    fun set(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }

    /** Patch "the quote at a mail's end starts closed" (MessageContainerView): the page to show for [html]. */
    @JvmStatic
    fun fold(context: Context, html: String): String {
        if (!enabled(context)) return html
        return try {
            EumailQuoteFoldCore.fold(
                html,
                EumailQuoteFoldCore.Words(
                    showQuote = context.getString(R.string.eumail_quotes_show),
                    hideQuote = context.getString(R.string.eumail_quotes_hide),
                    showForward = context.getString(R.string.eumail_quotes_show_forward),
                    hideForward = context.getString(R.string.eumail_quotes_hide_forward),
                ),
            )
        } catch (e: Exception) {
            html   // a mail this cannot read is shown as it is
        }
    }

    /** Patch "the setting: quoted text" (GeneralSettingsFragment): the switch, with the mail view's other choices. */
    @JvmStatic
    fun settings(fragment: PreferenceFragmentCompat) {
        val group = fragment.findPreference<PreferenceCategory>("messageview_preferences") ?: return
        val context = group.context
        group.addPreference(
            SwitchPreferenceCompat(context).apply {
                key = "eumail_quotes_fold"
                isPersistent = false
                isIconSpaceReserved = false
                setTitle(R.string.eumail_quotes_setting)
                setSummary(R.string.eumail_quotes_setting_summary)
                isChecked = enabled(context)
                onPreferenceChangeListener = Preference.OnPreferenceChangeListener { _, chosen ->
                    set(context, chosen as Boolean)
                    true
                }
            },
        )
    }
}
