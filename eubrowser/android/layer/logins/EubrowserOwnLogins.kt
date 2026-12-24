package org.mozilla.fenix.settings.logins

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.view.autofill.AutofillManager
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.fenix.R
import org.mozilla.fenix.ext.components

/**
 * eubrowser (layer file, laid by eubrowser/android/apply.py): the phone's side of "eubrowser's own password manager
 * stands down while eusafe fills" ([EubrowserOwnLoginsRule]), and its page.
 *
 * Settings › Passwords gets, first, one switch: "Save and fill passwords in eubrowser itself". Off (and Firefox's own
 * rows under it greyed) where eusafe is the phone's autofill service and the person never chose; theirs once touched.
 * What eubrowser already keeps is never removed by this: a row says how many passwords are still kept here, and
 * offers to export them (the file Firefox's own export writes, which eusafe's "Bring in passwords" reads) and,
 * separately and only when asked, to remove them from eubrowser.
 *
 * NO RESTART IS NEEDED for the rule to take hold (2026-12-24): what Firefox acts on is asked each time, of
 * [on], which asks Android who the phone's autofill service is. The engine's own switch (Core.kt sets
 * loginAutofillEnabled once, at start) may still stand at "on" until eubrowser is started again, but it has nothing
 * to fill with: GeckoLoginStorageDelegate.onLoginFetch answers with no login, the prompt for a saved login is not
 * shown, and nothing is offered to save, each behind a question asked at that moment (apply.py holds those three
 * lines of Firefox's to their text, so a change upstream stops the build instead of passing unseen).
 * A Mozilla account's password sync is not touched by any of this: its passwords still arrive and show in
 * Firefox's list; the page says so.
 */
object EubrowserOwnLogins {
    private const val KEY = "eubrowser_own_logins"

    private fun filler(context: Context): String? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) null else runCatching {
        context.getSystemService(AutofillManager::class.java)?.autofillServiceComponentName?.packageName
    }.getOrNull()

    private fun choice(prefs: SharedPreferences): Boolean? = if (prefs.contains(KEY)) prefs.getBoolean(KEY, true) else null

    /** Whether Firefox's own saving, filling and suggesting of passwords may run at all. */
    @JvmStatic
    fun on(context: Context, prefs: SharedPreferences): Boolean = EubrowserOwnLoginsRule.on(choice(prefs), filler(context))

    /** Called once from SavedLoginsAuthFragment.onCreatePreferences. */
    fun settings(fragment: PreferenceFragmentCompat) {
        val context = fragment.requireContext()
        val settings = context.components.settings
        val prefs = settings.preferences
        val screen = fragment.preferenceScreen
        val save = fragment.findPreference<Preference>(fragment.getString(R.string.pref_key_save_logins_settings))
        val fill = fragment.findPreference<SwitchPreferenceCompat>(fragment.getString(R.string.pref_key_autofill_logins))
        // (shown as it stands, written only when the person turns it: SavedLoginsAuthFragment's own listener writes it)
        fill?.isPersistent = false
        val master = SwitchPreferenceCompat(context).apply {
            key = KEY
            isPersistent = false
            isIconSpaceReserved = false
            order = -2
            setTitle(R.string.eubrowser_own_logins)
        }
        fun show() {
            val on = on(context, prefs)
            master.isChecked = on
            master.setSummary(
                when {
                    on -> R.string.eubrowser_own_logins_on
                    choice(prefs) == null -> R.string.eubrowser_own_logins_off_eusafe
                    else -> R.string.eubrowser_own_logins_off
                },
            )
            save?.isEnabled = on
            // (Firefox writes this line when the page comes up; turned here, it must follow at once)
            save?.setSummary(
                if (settings.shouldPromptToSaveLogins) R.string.preferences_passwords_save_logins_ask_to_save
                else R.string.preferences_passwords_save_logins_never_save,
            )
            fill?.isEnabled = on
            fill?.isChecked = settings.shouldAutofillLogins
        }
        master.setOnPreferenceChangeListener { _, chosen ->
            prefs.edit().putBoolean(KEY, chosen as Boolean).apply()
            context.components.core.engine.settings.loginAutofillEnabled = settings.shouldAutofillLogins
            android.os.Handler(android.os.Looper.getMainLooper()).post { show() }
            true
        }
        screen.addPreference(master)

        // WHAT IS STILL KEPT HERE: said, never removed unasked.
        val kept = Preference(context).apply {
            key = "eubrowser_own_logins_kept"
            isPersistent = false
            isIconSpaceReserved = false
            order = -1
            isVisible = false
            setSummary(R.string.eubrowser_own_logins_kept_about)
        }
        screen.addPreference(kept)
        val storage = context.components.core.passwordsStorage
        fun count() {
            fragment.lifecycleScope.launch {
                // (counted, which fails aloud; the list answers "none" for a store that cannot be read: a failure is said, never shown as nothing kept)
                val n = runCatching { withContext(Dispatchers.IO) { storage.count().toInt() } }.getOrDefault(-1)
                kept.isVisible = n != 0
                kept.title = if (n < 0) context.getString(R.string.eubrowser_own_logins_unread) else context.resources.getQuantityString(R.plurals.eubrowser_own_logins_kept, n, n)
            }
        }
        val export: ActivityResultLauncher<String> = fragment.registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
            if (uri == null) return@registerForActivityResult
            fragment.lifecycleScope.launch {
                val done = runCatching {
                    withContext(Dispatchers.IO) {
                        // BEFORE ANYTHING IS WRITTEN: the store is asked how many it holds, and the list must be all of them.
                        val counted = storage.count()
                        val logins = storage.list()
                        check(EubrowserOwnLoginsRule.whole(counted, logins.size)) { "the store did not give every password" }
                        val text = StringBuilder(EubrowserOwnLoginsRule.line(EubrowserOwnLoginsRule.HEADER)).append("\r\n")
                        for (l in logins) {
                            text.append(
                                EubrowserOwnLoginsRule.line(
                                    listOf(
                                        l.origin, l.username, l.password, l.httpRealm.orEmpty(), l.formActionOrigin.orEmpty(), "{${l.guid}}",
                                        l.timeCreated.toString(), l.timeLastUsed.toString(), l.timePasswordChanged.toString(),
                                    ),
                                ),
                            ).append("\r\n")
                        }
                        // "wt": what the file held before is cut off, never left behind the new text
                        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toString().toByteArray(Charsets.UTF_8)) }
                        logins.size
                    }
                }
                Toast.makeText(
                    context,
                    done.fold({ context.resources.getQuantityString(R.plurals.eubrowser_own_logins_exported, it, it) }, { context.getString(R.string.eubrowser_own_logins_export_failed) }),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
        // The phone's own lock is asked before the passwords leave as a readable file, or go (as before Firefox's list of them).
        var after: (() -> Unit)? = null
        val proof = fragment.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val go = after; after = null
            if (r.resultCode == Activity.RESULT_OK) go?.invoke()
        }
        fun proven(then: () -> Unit) {
            val guard = context.getSystemService(KeyguardManager::class.java)
            @Suppress("DEPRECATION")
            val ask: Intent? = if (guard?.isDeviceSecure == true) guard.createConfirmDeviceCredentialIntent(context.getString(R.string.app_name), null) else null
            if (ask == null) then() else { after = then; proof.launch(ask) }
        }
        kept.setOnPreferenceClickListener {
            AlertDialog.Builder(context)
                .setTitle(kept.title)
                .setMessage(R.string.eubrowser_own_logins_kept_dialog)
                .setPositiveButton(R.string.eubrowser_own_logins_export) { _, _ -> proven { export.launch("eubrowser-passwords.csv") } }
                .setNeutralButton(R.string.eubrowser_own_logins_remove) { _, _ ->
                    proven {
                        AlertDialog.Builder(context)
                            .setTitle(R.string.eubrowser_own_logins_remove)
                            .setMessage(R.string.eubrowser_own_logins_remove_sure)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.eubrowser_own_logins_remove) { _, _ ->
                                fragment.lifecycleScope.launch {
                                    // (a removal that did not happen is said: until 2026-12-24 it failed without a word)
                                    // (asked of the count, which fails aloud: an empty list is also what a failing store answers)
                                    val gone = runCatching { withContext(Dispatchers.IO) { storage.wipeLocal(); storage.count() == 0L } }.getOrDefault(false)
                                    if (!gone) Toast.makeText(context, R.string.eubrowser_own_logins_remove_failed, Toast.LENGTH_LONG).show()
                                    count()
                                }
                            }
                            .show()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }
        fragment.lifecycle.addObserver(
            object : androidx.lifecycle.DefaultLifecycleObserver {
                // (after the fragment's own onResume, which sets Firefox's rows)
                override fun onResume(owner: androidx.lifecycle.LifecycleOwner) { show(); count() }
            },
        )
        show()
    }
}
