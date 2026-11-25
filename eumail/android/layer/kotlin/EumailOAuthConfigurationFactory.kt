// eumail's layer (copied into Thunderbird's app module by eumail/android/apply.py).
package net.thunderbird.android.eumail

import net.thunderbird.core.common.oauth.OAuthConfiguration
import net.thunderbird.core.common.oauth.OAuthConfigurationFactory

/**
 * SIGNING IN WITH GOOGLE, MICROSOFT, YAHOO… (MAIL-1, 2026-11-23).
 *
 * Each provider knows an app by an OAuth client registered with it, and sends the person back
 * only to the address that client names. Thunderbird's clients name Thunderbird's app id
 * (net.thunderbird.android); eumail's app id is com.eumeter.eumail, so with Thunderbird's
 * client Google answers "Error 400: redirect_uri_mismatch" (and Microsoft, Yahoo, AOL and
 * Fastmail fail the same way, or hand the answer to Thunderbird if it is installed).
 *
 * So eumail uses its OWN clients, listed in eumail/android/oauth-clients.properties (public
 * values, laid into [EumailOAuthClients] by apply.py). Upstream's list stays the source of the
 * servers, endpoints and scopes; only the client and the return address are eumail's. A provider
 * with no eumail client is left out: account setup then asks for a password (for Gmail: an app
 * password), as it does for any server without sign-in — never a dead end at Google.
 */
class EumailOAuthConfigurationFactory(
    private val upstream: OAuthConfigurationFactory,
) : OAuthConfigurationFactory {
    override fun createConfigurations(): Map<List<String>, OAuthConfiguration> {
        val out = LinkedHashMap<List<String>, OAuthConfiguration>()
        for ((hosts, config) in upstream.createConfigurations()) {
            val provider = PROVIDER_BY_HOST.entries.firstOrNull { it.key in hosts }?.value ?: continue
            val client = EumailOAuthClients.ALL[provider] ?: continue
            if (client.first.isBlank() || client.second.isBlank()) continue
            out[hosts] = config.copy(clientId = client.first, redirectUri = client.second)
        }
        return out
    }

    private companion object {
        /** One server of each provider's list names it (upstream's lists can grow; this needs one). */
        val PROVIDER_BY_HOST = mapOf(
            "imap.gmail.com" to "google",
            "outlook.office365.com" to "microsoft",
            "imap.mail.yahoo.com" to "yahoo",
            "imap.aol.com" to "aol",
            "imap.fastmail.com" to "fastmail",
            "mail.tb.pro" to "thundermail",
        )
    }
}
