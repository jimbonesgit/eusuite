package com.eumeter.eusync

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.eumeter.eusync.core.DriveRest
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException

/**
 * The Android half of the Drive recipe: AUTH ONLY. All Drive REST lives in
 * the shared core ([DriveRest]); this class supplies tokens from the
 * signed-in Google account and turns Google's "user must consent" signal
 * into [NeedsConsent] for the UI to bounce through.
 */
class DriveClient(
    private val context: Context,
    private val account: Account,
    /** True for worker runs — background-only network blocks (Data Saver,
     *  app restrictions) then count as explainable conditions. */
    background: Boolean = false,
) {

    class NeedsConsent(val intent: Intent) : Exception("user consent required")

    companion object {
        const val DRIVE_SCOPE = DriveRest.DRIVE_SCOPE
        fun folderIdFrom(text: String): String? = DriveRest.folderIdFrom(text)
    }

    val rest = DriveRest(
        tokenProvider = { token() },
        invalidateToken = { if (!GoogleStandIn.on) GoogleAuthUtil.clearToken(context, it) },
        // Bind onto a network validated to reach the internet — the default
        // network can be a dead Wi-Fi while mobile data is fine.
        // (a debug build told to: the same request at a stand-in on the test computer, [GoogleStandIn])
        openConnection = { url ->
            GoogleStandIn.open(url) ?: (Net.viableNetwork(context)?.openConnection(url) ?: url.openConnection())
                as java.net.HttpURLConnection
        },
        networkProblem = { if (GoogleStandIn.on) null else Net.problem(context, background) },
    )

    private fun token(): String = try {
        if (GoogleStandIn.on) GoogleStandIn.TOKEN else GoogleAuthUtil.getToken(context, account, "oauth2:$DRIVE_SCOPE")
    } catch (e: UserRecoverableAuthException) {
        throw NeedsConsent(e.intent!!)
    }

    /** Force the consent bounce (if any) to happen NOW, while an activity
     *  is on screen to host it. The background carry that follows can then
     *  run token-in-hand — a worker has no way to show Google's screen. */
    fun warmToken() {
        token()
    }

    /** The raw OAuth access token, for Google's own picker to authenticate
     *  with. Already limited to [DRIVE_SCOPE], so handing it to the picker
     *  cannot widen what eusync is able to reach. */
    fun accessToken(): String = token()

    fun listChildren(folderId: String) = rest.listChildren(folderId)
    fun getMeta(fileId: String) = rest.getMeta(fileId)
    fun listGrants(fileId: String) = rest.listGrants(fileId)
    fun grantWriter(fileId: String, email: String) = rest.grantWriter(fileId, email)
    fun setLinkAccess(fileId: String, on: Boolean) = rest.setLinkAccess(fileId, on)
    fun revoke(fileId: String, permissionId: String) = rest.revoke(fileId, permissionId)
}
