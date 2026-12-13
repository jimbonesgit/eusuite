package com.eumeter.eutube.phone.data

import android.content.Context
import com.eumeter.eutube.phone.core.Accounts
import com.eumeter.eutube.phone.core.Cancel
import com.liskovsoft.mediaserviceinterfaces.SignInService
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager

/**
 * [Accounts] answered by SmartTube's own sign-in service, the one its TV interface uses
 * (YTSignInPresenter): the account, its keeping and its use in every request stay theirs and are
 * shared by both faces of the app. Nothing of theirs is changed.
 *
 * NEVER RUN: it compiles against their classes; the rules around it are core/SignIn.kt, tested.
 */
class SmartTubeAccounts(context: Context) : Accounts {
    init { SmartTubeData.boot(context.applicationContext) }

    private val service: SignInService get() = YouTubeServiceManager.instance().signInService

    override fun signedIn(): Boolean = try { service.isSigned } catch (e: Exception) { false }

    override fun name(): String? = try {
        service.selectedAccount?.let { account -> account.name?.takeIf { it.isNotBlank() } ?: account.email?.takeIf { it.isNotBlank() } }
    } catch (e: Exception) { null }

    /** Their observable gives the code, then completes when YouTube says the person entered it. */
    override fun signIn(onCode: (String) -> Unit, onDone: () -> Unit, onError: (String) -> Unit): Cancel =
        SmartTubeData.ask(service.signInObserve(), { code -> if (!code.isNullOrBlank()) onCode(code) }, { error -> onError(SmartTubeData.say(error)) }, onDone)

    override fun signOut() {
        try { service.selectedAccount?.let { service.removeAccount(it) } } catch (e: Exception) { }
    }
}
