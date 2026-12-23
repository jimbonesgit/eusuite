package com.eumeter.eusync

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import java.net.HttpURLConnection
import java.net.URL

/**
 * WHERE A TEST PUTS A STAND-IN FOR GOOGLE (Jim, 2026-12-23, decisions B19.3): the phone's eusync had never been run
 * against anything, because carrying needs a Google sign-in and Google's own address, and no test may use either.
 *
 * [base] is null, always, in a release build: nothing in `src/main` sets it. The one thing that does is
 * `src/debug`'s TestDrive (a receiver only the shell may call, and only for the emulator's name for its own
 * computer, `http://10.0.2.2:`), and `src/debug` is not compiled into a release. With it set, the worker's runs take
 * a made-up account in place of the signed-in one and every Drive request goes to the stand-in, at the same path,
 * with a made-up token; Google is asked nothing (not even who is signed in). eusync's own screens are not part of
 * it: they still show Google's sign-in.
 */
object GoogleStandIn {
    @Volatile var base: String? = null
    val on: Boolean get() = base != null
    const val TOKEN = "a-made-up-token"
    private val made = Account("stand-in@made-up.invalid", "com.google")

    /** The account the worker's runs carry with: the signed-in one, or the made-up one while a stand-in is set. */
    fun account(context: Context): Account? = if (on) made else GoogleSignIn.getLastSignedInAccount(context)?.account

    /** The same request at the stand-in; null when none is set. */
    fun open(url: URL): HttpURLConnection? = base?.let { URL(it + url.file).openConnection() as HttpURLConnection }
}
