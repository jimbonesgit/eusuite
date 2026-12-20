package com.fsck.k9.preferences

import app.k9mail.legacy.di.DI
import com.fsck.k9.preferences.ServerSettingsDescriptions.AUTHENTICATION_TYPE
import com.fsck.k9.preferences.ServerSettingsDescriptions.HOST
import com.fsck.k9.preferences.ServerSettingsDescriptions.PASSWORD
import net.thunderbird.core.common.oauth.OAuthConfigurationProvider

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/core; docs/EUMAIL.md §17.4): an account brought in by
 * QR code or from a file must be one the person can sign in to.
 *
 * An account that signs in on the provider's own web page (OAuth) brings no sign-in with it. Where this eumail has no
 * client for that provider (no sign-in code was pasted), upstream's "Sign in" can only fail, and the account stayed on
 * a lone Outbox for good. Such an account is brought in with a password instead, so the import itself asks for one,
 * and says which (EumailImportNotes). With a client, nothing changes: the provider's own page opens.
 */
internal object EumailImportSignIn {
    fun usable(account: ValidatedSettings.Account): ValidatedSettings.Account =
        usable(account) { host ->
            runCatching { DI.get(OAuthConfigurationProvider::class.java).getConfiguration(host) != null }.getOrDefault(true)
        }

    fun usable(account: ValidatedSettings.Account, hasPage: (String) -> Boolean): ValidatedSettings.Account =
        account.copy(incoming = usable(account.incoming, hasPage), outgoing = usable(account.outgoing, hasPage))

    private fun usable(server: ValidatedSettings.Server, hasPage: (String) -> Boolean): ValidatedSettings.Server {
        val host = server.settings[HOST] as? String ?: return server
        if (server.settings[AUTHENTICATION_TYPE] != "XOAUTH2" || hasPage(host)) return server
        return server.copy(settings = server.settings + mapOf(AUTHENTICATION_TYPE to "PLAIN", PASSWORD to null))
    }
}
