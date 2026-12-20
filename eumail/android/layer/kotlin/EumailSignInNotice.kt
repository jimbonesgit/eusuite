package com.fsck.k9.activity

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.k9mail.feature.launcher.FeatureLauncherActivity
import app.k9mail.feature.launcher.FeatureLauncherTarget
import app.k9mail.legacy.di.DI
import com.fsck.k9.Preferences
import com.fsck.k9.controller.EumailSignIn
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mail.EumailSignInFacts
import com.fsck.k9.mail.EumailSignInFacts.Provider
import com.fsck.k9.mail.EumailSignInFacts.Record
import com.fsck.k9.ui.R
import net.thunderbird.core.android.account.LegacyAccountDto

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy; docs/EUMAIL.md §17): the mail screen
 * never sits on a lone Outbox without saying why. While an account cannot sign in, or has never fetched its
 * folders, a plain line stands under the top bar: what happened in the server's own words, "Check password"
 * (that account's incoming-server settings, upstream's own screen), "Try again", and for the providers that do
 * not take the usual password, once, what they take instead. No link is opened; the texts can be selected.
 * Attached from EumailDeleteSnackbar.attach (the one line MessageHomeActivity.onCreate already has).
 */
internal object EumailSignInNotice {
    private val hiddenUntilRestart = HashSet<String>() // account uuid + kind the person put aside ("Not now")

    fun attach(activity: AppCompatActivity) {
        activity.lifecycle.addObserver(Shown(activity))
    }

    /** What to say about [account], or null when it is well. */
    private fun trouble(account: LegacyAccountDto): Record? {
        val record = EumailSignIn.of(account.uuid)
        val neverFetched = account.inboxFolderId == null && account.lastFolderListRefreshTime == 0L
        return when {
            record?.kind == EumailSignInFacts.KIND_AUTH || record?.kind == EumailSignInFacts.KIND_MISSING -> record
            neverFetched -> record ?: Record(EumailSignInFacts.KIND_OTHER, 0L, null)
            else -> null
        }
    }

    private class Shown(private val activity: AppCompatActivity) : DefaultLifecycleObserver {
        private var view: View? = null
        private var trying: String? = null // the account a "Try again" is running for
        private val changed = Runnable { activity.runOnUiThread { trying = null; update() } }

        override fun onStart(owner: LifecycleOwner) {
            EumailSignIn.addListener(changed)
            update()
        }

        override fun onStop(owner: LifecycleOwner) {
            EumailSignIn.removeListener(changed)
        }

        private fun update() {
            if (activity.isFinishing || activity.isDestroyed) return
            val accounts = runCatching { DI.get(Preferences::class.java).getAccounts() }.getOrNull().orEmpty()
            val found = accounts.firstNotNullOfOrNull { account ->
                trouble(account)?.takeIf { (account.uuid + it.kind) !in hiddenUntilRestart }?.let { account to it }
            }
            if (found == null) {
                view?.isVisible = false
                return
            }
            val bar = view ?: place() ?: return
            val (account, record) = found
            val name = account.displayName
            val noFolders = account.inboxFolderId == null
            val text = bar.findViewById<TextView>(R.id.eumail_signin_text)
            val hint = bar.findViewById<TextView>(R.id.eumail_signin_hint)
            val retry = bar.findViewById<TextView>(R.id.eumail_signin_retry)

            var line = when (record.kind) {
                EumailSignInFacts.KIND_AUTH ->
                    record.words?.let { activity.getString(R.string.eumail_signin_failed, name, it) }
                        ?: activity.getString(R.string.eumail_signin_failed_plain, name)
                EumailSignInFacts.KIND_MISSING -> activity.getString(R.string.eumail_signin_missing, name)
                else ->
                    record.words?.let { activity.getString(R.string.eumail_signin_never_words, name, it) }
                        ?: activity.getString(R.string.eumail_signin_never, name)
            }
            if (noFolders && record.kind != EumailSignInFacts.KIND_OTHER) {
                line += "\n" + activity.getString(R.string.eumail_signin_no_folders)
            }
            text.text = line

            // What the provider takes instead of the usual password: said once, here, only for a sign-in trouble.
            val incoming = account.incomingServerSettings
            val advice = when {
                record.kind == EumailSignInFacts.KIND_OTHER -> null
                incoming.authenticationType == AuthType.XOAUTH2 -> R.string.eumail_signin_oauth
                else -> when (EumailSignInFacts.provider(incoming.host, account.email)) {
                    Provider.GOOGLE -> R.string.eumail_signin_gmail
                    Provider.MICROSOFT -> R.string.eumail_signin_microsoft
                    Provider.APP_PASSWORD -> R.string.eumail_signin_app_password
                    null -> null
                }
            }
            var hintText = advice?.let { activity.getString(it) }
            if (advice == R.string.eumail_signin_oauth &&
                EumailSignInFacts.provider(incoming.host, account.email) == Provider.GOOGLE
            ) {
                hintText += "\n" + activity.getString(R.string.eumail_signin_again_google)
            }
            hint.text = hintText
            hint.isVisible = hintText != null

            val isTrying = trying == account.uuid
            retry.isEnabled = !isTrying
            retry.setText(if (isTrying) R.string.eumail_signin_trying else R.string.eumail_signin_retry)
            retry.setOnClickListener {
                trying = account.uuid
                update()
                // Upstream's own two steps: ask for the folder list, then check the account's mail. Each tells
                // EumailSignIn how it went, which brings this line up to date (or takes it away).
                val controller = DI.get(MessagingController::class.java)
                controller.refreshFolderList(account)
                controller.checkMail(account, true, true, false, null)
            }
            bar.findViewById<View>(R.id.eumail_signin_check).setOnClickListener {
                FeatureLauncherActivity.launch(activity, FeatureLauncherTarget.AccountEditIncomingSettings(account.uuid))
            }
            bar.findViewById<View>(R.id.eumail_signin_hide).setOnClickListener {
                hiddenUntilRestart.add(account.uuid + record.kind)
                update()
            }
            bar.isVisible = true
        }

        /**
         * Under the top bar, above the mail: upstream's screen is a RelativeLayout whose content sits "below" the
         * bar; the line goes between the two (gone, RelativeLayout lays the content below the bar as before).
         */
        private fun place(): View? {
            val root = activity.findViewById<View>(R.id.coordinator_layout) as? RelativeLayout ?: return null
            val top = root.findViewById<View>(R.id.app_bar_layout) ?: return null
            val content = root.findViewById<View>(R.id.content_container) ?: return null
            val contentParams = content.layoutParams as? RelativeLayout.LayoutParams ?: return null
            if (content.parent !== root || top.parent !== root) return null
            val bar = LayoutInflater.from(activity).inflate(R.layout.eumail_signin_notice, root, false)
            bar.id = View.generateViewId()
            val params = RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            params.addRule(RelativeLayout.BELOW, top.id)
            root.addView(bar, params)
            contentParams.addRule(RelativeLayout.BELOW, bar.id)
            content.layoutParams = contentParams
            view = bar
            return bar
        }
    }
}
