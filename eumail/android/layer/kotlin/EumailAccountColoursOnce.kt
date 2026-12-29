package com.fsck.k9.activity

import android.content.Context
import com.fsck.k9.Preferences
import com.fsck.k9.mail.EumailAccountColours

/**
 * eumail (layer file; docs/EUMAIL.md §24): ONCE, at the first start of this eumail, every account takes the colour
 * its address gives ([EumailAccountColours.of], the computer's rule too). Jim, 2026-12-28: "have existing accounts
 * brought into line, then can customize from there… set once now and let followup specific choices follow".
 * [DONE] is the mark that it was done: it is kept with the app's own settings, so a restart or an update finds it
 * and nothing here ever touches a colour again; one the person chooses afterwards stands. A new account takes its
 * colour when it is made (apply.py, AccountCreator). Called from EumailDeleteSnackbar.attach (the mail screen).
 */
internal object EumailAccountColoursOnce {
    private const val FILE = "eumail-home"
    private const val DONE = "colours-set"

    @Suppress("TooGenericExceptionCaught")
    fun once(context: Context) {
        val kept = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (kept.getBoolean(DONE, false)) return
        Thread {
            try {
                val preferences = Preferences.getPreferences()
                val accounts = preferences.getAccounts()
                if (accounts.isEmpty()) return@Thread // nothing to bring into line yet: looked at again when there is an account
                for (account in accounts) {
                    val colour = EumailAccountColours.of(account.email)
                    if (account.chipColor != colour) {
                        account.chipColor = colour
                        preferences.saveAccount(account)
                    }
                }
                kept.edit().putBoolean(DONE, true).apply()
            } catch (e: Exception) {
                // not marked: tried again the next time the mail screen opens
            }
        }.start()
    }
}
