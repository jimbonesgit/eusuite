package com.fsck.k9.controller

import android.content.Context
import app.k9mail.legacy.di.DI
import com.fsck.k9.mail.AuthenticationFailedException
import com.fsck.k9.mail.EumailSignInFacts
import com.fsck.k9.mail.EumailSignInFacts.Record
import java.util.concurrent.CopyOnWriteArraySet

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/core; docs/EUMAIL.md §17): what went wrong the
 * last time an account's server was asked, kept so the mail screen can SAY it (EumailSignInNotice).
 *
 * Upstream's own handling: a refused sign-in becomes a system notification ("Authentication failed"), seen only
 * if notifications are allowed and never with the server's words; every other failure of the first folder fetch
 * (no network, server refusing the connection…) is written to the log and nowhere else. Either way the account
 * is left with its one local folder, the Outbox, and the mail list shows that with no word of why.
 *
 * MessagingController tells this object in five places (one line each, apply.py "3g"): the folder list could
 * not be asked for (nothing to sign in with), failed, or was fetched; a folder's sync failed; a sign-in worked.
 * Kept in memory and in this app's own small settings file, so it is still known after a restart.
 */
object EumailSignIn {
    private const val PREFS = "eumail_sign_in"
    private val lock = Any()
    private val known = HashMap<String, Record?>() // account uuid → trouble (null = read, none)
    private val listeners = CopyOnWriteArraySet<Runnable>()

    /** Patch "nothing to sign in with": no password kept, or the provider's own sign-in was never done. */
    @JvmStatic
    fun missing(accountUuid: String) = put(accountUuid, Record(EumailSignInFacts.KIND_MISSING, now(), null))

    /** Patch "the folder list failed": any failure counts, the account has no folders until this works. */
    @JvmStatic
    fun listFailed(accountUuid: String, failure: Exception?) {
        val auth = failure as? AuthenticationFailedException
        val kind = if (auth != null) EumailSignInFacts.KIND_AUTH else EumailSignInFacts.KIND_OTHER
        put(accountUuid, Record(kind, now(), EumailSignInFacts.words(auth?.messageFromServer, failure)))
    }

    /** Patch "a folder's sync failed": only a refused sign-in is kept (a network hiccup is not worth a banner). */
    @JvmStatic
    fun syncFailed(accountUuid: String, failure: Exception?) {
        val auth = failure as? AuthenticationFailedException ?: return
        put(accountUuid, Record(EumailSignInFacts.KIND_AUTH, now(), EumailSignInFacts.words(auth.messageFromServer, auth)))
    }

    /** Patches "the folder list was fetched" and "a sign-in worked". */
    @JvmStatic
    fun ok(accountUuid: String) = put(accountUuid, null)

    /** The account's trouble, or null. */
    @JvmStatic
    fun of(accountUuid: String): Record? = synchronized(lock) {
        if (!known.containsKey(accountUuid)) {
            known[accountUuid] = runCatching { EumailSignInFacts.decode(prefs()?.getString(accountUuid, null)) }.getOrNull()
        }
        known[accountUuid]
    }

    /** Called (on any thread) whenever something was recorded, also when it is the same trouble again. */
    fun addListener(listener: Runnable) = listeners.add(listener)
    fun removeListener(listener: Runnable) = listeners.remove(listener)

    private fun put(accountUuid: String, record: Record?) {
        synchronized(lock) {
            val before = if (known.containsKey(accountUuid)) known[accountUuid] else of(accountUuid)
            known[accountUuid] = record
            if (before != null || record != null) {
                // Never let keeping the note break the mail check itself (and upstream's own tests have no app).
                runCatching {
                    prefs()?.edit()?.apply {
                        if (record == null) remove(accountUuid) else putString(accountUuid, EumailSignInFacts.encode(record))
                    }?.apply()
                }
            }
        }
        for (listener in listeners) runCatching { listener.run() }
    }

    private fun now() = System.currentTimeMillis()

    private fun prefs() = runCatching { DI.get(Context::class.java) }.getOrNull()
        ?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
