package app.k9mail.feature.account.server.settings.ui.common

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.k9mail.feature.account.server.settings.R
import com.fsck.k9.mail.EumailSignInFacts
import com.fsck.k9.mail.EumailSignInFacts.Provider
import net.thunderbird.components.ui.bolt.atom.button.ButtonText
import net.thunderbird.components.ui.bolt.atom.text.TextBodySmall
import net.thunderbird.components.ui.bolt.molecule.input.TextInput
import net.thunderbird.components.ui.bolt.theme.BoltTheme

/**
 * eumail (layer file, laid by eumail/android/apply.py into feature/account/server/settings; docs/EUMAIL.md §17):
 * the line right under a password field when the server is one that does not take the account's usual password
 * (Google: an app password, and where it is made; Yahoo, AOL, iCloud, Fastmail: an app password; Microsoft: no
 * password at all). Shown in account setup's password step and in the incoming / outgoing server settings.
 * Nothing for any other server. Google's page is written out, and one touch opens it (2026-12-20).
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
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxWidth().padding(contentPadding)) {
        SelectionContainer {
            TextBodySmall(text = stringResource(text), color = BoltTheme.colors.onSurfaceVariant)
        }
        if (text == R.string.account_server_settings_eumail_hint_google) {
            ButtonText(
                text = stringResource(R.string.account_server_settings_eumail_open_google),
                onClick = {
                    // the person's own browser; with none, the address above can be typed on another device
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(APP_PASSWORDS))) }
                },
            )
        }
    }
}

private const val APP_PASSWORDS = "https://myaccount.google.com/apppasswords"

/**
 * eumail: under setup's address field while it is empty (docs/EUMAIL.md §17.4): what comes next, for whoever it is,
 * and the way over from a computer. What a QR code can and cannot bring is said BEFORE the camera opens.
 */
@Composable
fun EumailBeforeAddress(onScan: () -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth().padding(top = BoltTheme.spacings.double)) {
        TextBodySmall(
            text = stringResource(R.string.account_server_settings_eumail_before),
            color = BoltTheme.colors.onSurfaceVariant,
        )
        ButtonText(
            text = stringResource(R.string.account_server_settings_eumail_scan_open),
            onClick = { open = !open },
        )
        if (open) {
            TextBodySmall(
                text = stringResource(R.string.account_server_settings_eumail_scan_about),
                color = BoltTheme.colors.onSurfaceVariant,
            )
            ButtonText(text = stringResource(R.string.account_server_settings_eumail_scan_go), onClick = onScan)
        }
    }
}

private fun codes(context: Context) =
    context.getSharedPreferences(EumailSignInFacts.CODE_PREFS, Context.MODE_PRIVATE)

/**
 * eumail: under setup's password field for a Google account, the other way in: "Sign in with Google" with a sign-in
 * code (EumailSignInFacts.googleCode). Pasted and found good, it is kept on this phone and [onCode] has setup look the
 * server up again, which now offers Google's own sign-in.
 */
@Composable
fun EumailSignInCode(host: String?, address: String?, onCode: () -> Unit, modifier: Modifier = Modifier) {
    if (EumailSignInFacts.provider(host, address) != Provider.GOOGLE) return
    val context = LocalContext.current.applicationContext
    var open by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    Column(modifier = modifier.fillMaxWidth()) {
        if (!open) {
            ButtonText(
                text = stringResource(R.string.account_server_settings_eumail_code_open),
                onClick = { open = true },
            )
        } else {
            TextInput(
                text = text,
                onTextChange = { typed ->
                    text = typed
                    EumailSignInFacts.googleCode(typed)?.let { code ->
                        codes(context).edit().putString(EumailSignInFacts.CODE_GOOGLE, code).apply()
                        onCode()
                    }
                },
                label = stringResource(R.string.account_server_settings_eumail_code_label),
                errorMessage = if (text.isBlank()) null else stringResource(R.string.account_server_settings_eumail_code_wrong),
                contentPadding = PaddingValues(),
            )
            TextBodySmall(
                text = stringResource(R.string.account_server_settings_eumail_code_about),
                color = BoltTheme.colors.onSurfaceVariant,
            )
        }
    }
}

/** eumail: beside "Sign in with Google", the way back to an app password or another code. Only where a code was pasted. */
@Composable
fun EumailSignInCodeForget(host: String?, address: String?, onForgotten: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    if (EumailSignInFacts.provider(host, address) != Provider.GOOGLE) return
    if (codes(context).getString(EumailSignInFacts.CODE_GOOGLE, null) == null) return
    ButtonText(
        text = stringResource(R.string.account_server_settings_eumail_code_forget),
        onClick = {
            codes(context).edit().remove(EumailSignInFacts.CODE_GOOGLE).apply()
            onForgotten()
        },
        modifier = modifier,
    )
}
