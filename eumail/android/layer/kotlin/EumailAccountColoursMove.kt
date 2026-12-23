package com.fsck.k9.activity

import android.content.Context
import com.fsck.k9.Preferences
import com.fsck.k9.mail.EumailAccountColours

/**
 * eumail (layer file; docs/EUMAIL.md §24): ONCE per install, an account still wearing one of upstream's three
 * amber-like colours takes one of the family's (EumailAccountColours.moved). Every other colour stays. A person who
 * had picked one of those three by hand cannot be told from one who was given it, so theirs moves too, this once;
 * whatever they pick afterwards is never touched. Called from EumailDeleteSnackbar.attach (the mail screen).
 */
internal object EumailAccountColoursMove {
    private const val FILE = "eumail-home"
    private const val DONE = "colours-moved"

    @Suppress("TooGenericExceptionCaught")
    fun once(context: Context) {
        val kept = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (kept.getBoolean(DONE, false)) return
        Thread {
            try {
                val preferences = Preferences.getPreferences()
                val accounts = preferences.getAccounts()
                val now = EumailAccountColours.moved(accounts.map { it.chipColor })
                accounts.forEachIndexed { i, account ->
                    if (account.chipColor != now[i]) {
                        account.chipColor = now[i]
                        preferences.saveAccount(account)
                    }
                }
                kept.edit().putBoolean(DONE, true).apply()
            } catch (e: Exception) {
                // not noted as done: tried again the next time the mail screen opens
            }
        }.start()
    }
}
