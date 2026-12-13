package com.eumeter.eutube.phone.core

/**
 * The account, as the phone interface needs it. The real one (data/SmartTubeAccounts) is
 * SmartTube's own sign-in, the one its TV interface uses, so both faces of the app share one
 * account: YouTube gives a code, the person enters it on YouTube's page, and the wait ends.
 */
interface Accounts {
    fun signedIn(): Boolean
    /** The signed-in account's name, when it is known. */
    fun name(): String?
    /** Asks for a code. [onCode] once; then [onDone] when the person entered it, or [onError]. Cancelling stops the wait. */
    fun signIn(onCode: (String) -> Unit, onDone: () -> Unit, onError: (String) -> Unit): Cancel
    fun signOut()
}

sealed class SignInState {
    /** [failed]: why the last try ended, in the service's words. */
    data class SignedOut(val failed: String? = null) : SignInState()
    /** A code was asked for and has not come yet. */
    object Asking : SignInState()
    /** The code to enter at [SignInModel.ADDRESS]; the service is waiting for the person to do so. */
    data class Code(val code: String) : SignInState()
    data class SignedIn(val name: String?) : SignInState()
}

/**
 * Signing in on a phone: nothing is asked of the service until the person asks for a code, the
 * wait lasts only while the screen is up, and an answer to a try that was given up is dropped.
 */
class SignInModel(private val accounts: Accounts, private val onChange: (SignInState) -> Unit) {
    var state: SignInState = now()
        private set
    private var asked = 0
    private var waiting: Cancel = Cancel.NONE

    private fun now(): SignInState = if (accounts.signedIn()) SignInState.SignedIn(accounts.name()) else SignInState.SignedOut()

    /** "Get a code". Nothing happens when signed in or already asking. */
    fun start() {
        if (state is SignInState.SignedIn || state is SignInState.Asking || state is SignInState.Code) return
        val mine = ++asked
        set(SignInState.Asking)
        waiting = accounts.signIn(
            onCode = { code -> if (mine == asked && code.isNotBlank()) set(SignInState.Code(code.trim())) },
            onDone = {
                if (mine == asked) {
                    waiting = Cancel.NONE
                    // The service says done; only its own word that an account is there makes it so.
                    set(if (accounts.signedIn()) SignInState.SignedIn(accounts.name()) else SignInState.SignedOut(""))
                }
            },
            onError = { message -> if (mine == asked) { waiting = Cancel.NONE; set(SignInState.SignedOut(message)) } })
    }

    /** The person gave up on the code shown. */
    fun cancel() {
        if (state !is SignInState.Asking && state !is SignInState.Code) return
        stop()
        set(SignInState.SignedOut())
    }

    fun signOut() {
        if (state !is SignInState.SignedIn) return
        accounts.signOut()
        set(now())
    }

    /** The screen is going away: the wait for the code ends with it. */
    fun close() = stop()

    private fun stop() { asked++; waiting.cancel(); waiting = Cancel.NONE }

    private fun set(next: SignInState) { state = next; onChange(next) }

    companion object {
        /** Where YouTube takes a TV's code: SmartTube's own address for it (YTSignInPresenter.SIGN_IN_URL; apply.py checks it is still theirs). */
        const val ADDRESS = "https://yt.be/activate"
    }
}
