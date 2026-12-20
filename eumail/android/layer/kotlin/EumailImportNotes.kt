package app.k9mail.feature.settings.import.ui

import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.widget.TextView
import app.k9mail.feature.settings.importing.R
import com.fsck.k9.mail.EumailSignInFacts
import com.fsck.k9.mail.EumailSignInFacts.Provider

/**
 * eumail (layer file, laid by eumail/android/apply.py into feature/settings/import; docs/EUMAIL.md §17.4): the
 * password question after an import says which password the provider takes, and where it is made.
 */
internal object EumailImportNotes {
    fun password(intro: TextView, incomingHost: String?, outgoingHost: String?) {
        val text = when (EumailSignInFacts.provider(incomingHost) ?: EumailSignInFacts.provider(outgoingHost)) {
            Provider.GOOGLE -> R.string.settings_import_eumail_password_google
            Provider.APP_PASSWORD -> R.string.settings_import_eumail_password_app
            Provider.MICROSOFT -> R.string.settings_import_eumail_password_microsoft
            null -> return
        }
        intro.append("\n\n" + intro.context.getString(text))
        Linkify.addLinks(intro, Linkify.WEB_URLS)
        intro.movementMethod = LinkMovementMethod.getInstance()
    }
}
