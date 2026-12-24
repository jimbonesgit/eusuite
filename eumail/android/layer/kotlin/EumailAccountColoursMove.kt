package com.fsck.k9.activity

import android.content.Context
import com.fsck.k9.Preferences
import com.fsck.k9.mail.EumailAccountColours

/**
 * eumail (layer file; docs/EUMAIL.md §24): ONCE per ACCOUNT, the first time the mail screen opens with it there, an
 * account wearing one of upstream's three amber-like colours takes one of the family's (EumailAccountColours.moved).
 * Every other colour stays. A person who had picked one of those three by hand cannot be told from one who was given
 * it, so theirs moves too, this once; whatever they pick afterwards is never touched. Once per account and not once
 * per install: an account brought in later from a settings file (seen on the emulator, 2026/12/24: it came in orange
 * and stayed so) is looked at when it arrives. Called from EumailDeleteSnackbar.attach (the mail screen).
 */
internal object EumailAccountColoursMove {
    private const val FILE = "eumail-home"
    private const val SEEN = "colours-seen"

    @Suppress("TooGenericExceptionCaught")
    fun once(context: Context) {
        val kept = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        Thread {
            try {
                val preferences = Preferences.getPreferences()
                val accounts = preferences.getAccounts()
                val seen = kept.getStringSet(SEEN, emptySet()).orEmpty()
                if (accounts.all { it.uuid in seen }) return@Thread
                val now = EumailAccountColours.moved(accounts.map { it.chipColor })
                accounts.forEachIndexed { i, account ->
                    if (account.uuid !in seen && account.chipColor != now[i]) {
                        account.chipColor = now[i]
                        preferences.saveAccount(account)
                    }
                }
                kept.edit().putStringSet(SEEN, seen + accounts.map { it.uuid }).apply()
            } catch (e: Exception) {
                // not noted as seen: tried again the next time the mail screen opens
            }
        }.start()
    }
}
