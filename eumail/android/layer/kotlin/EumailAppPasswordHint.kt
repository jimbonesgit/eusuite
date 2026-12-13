package app.k9mail.feature.account.server.settings.ui.common

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.k9mail.feature.account.server.settings.R
import com.fsck.k9.mail.EumailSignInFacts
import com.fsck.k9.mail.EumailSignInFacts.Provider
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.theme.BoltTheme

/**
 * eumail (layer file, laid by eumail/android/apply.py into feature/account/server/settings; docs/EUMAIL.md §17):
 * the line right under a password field when the server is one that does not take the account's usual password
 * (Google: an app password, and where it is made; Yahoo, AOL, iCloud, Fastmail: an app password; Microsoft: no
 * password at all). Shown in account setup's password step and in the incoming / outgoing server settings.
 * Nothing for any other server. No link: the path is written out.
 */
@Composable
fun EumailAppPasswordHint(
    host: String?,
    modifier: Modifier = Modifier,
    address: String? = null,
    contentPadding: PaddingValues = PaddingValues(),
) {
    val text = when (EumailSignInFacts.provider(host, address)) {
        Provider.GOOGLE -> R.string.account_server_settings_eumail_hint_google
        Provider.MICROSOFT -> R.string.account_server_settings_eumail_hint_microsoft
        Provider.APP_PASSWORD -> R.string.account_server_settings_eumail_hint_app_password
        null -> return
    }
    TextBodySmall(
        text = stringResource(text),
        color = BoltTheme.colors.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding),
    )
}
