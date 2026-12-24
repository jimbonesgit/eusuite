package com.fsck.k9.activity

import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.fsck.k9.activity.compose.MessageActions
import com.fsck.k9.controller.EumailDeleteUndo
import com.fsck.k9.ui.R
import com.google.android.material.snackbar.BaseTransientBottomBar.BaseCallback
import com.google.android.material.snackbar.Snackbar

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy): the mail screen's
 * "Deleted · Undo" (EumailDeleteUndo holds the delete itself). One line in MessageHomeActivity.onCreate
 * attaches it. While the screen is started it is the undo's listener; when it stops for real (eumail left,
 * screen off, another screen on top) every waiting delete is done at once.
 */
internal object EumailDeleteSnackbar {
    fun attach(activity: AppCompatActivity) {
        activity.lifecycle.addObserver(Shown(activity))
        EumailScheduledMenu.attach(activity) // "Scheduled" (send later) in the same screen's menu
        com.fsck.k9.activity.compose.EumailPeople.warm(activity) // who one writes to, before the first letter (docs/EUMAIL.md §19)
        EumailSignInNotice.attach(activity) // "Couldn't sign in to …" under the top bar (docs/EUMAIL.md §17)
        // an account never wears the amber of news (docs/EUMAIL.md §24); looked at each time the mail screen comes
        // forward, so an account brought in from Settings is seen on the way back and not at the next start
        activity.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = EumailAccountColoursMove.once(activity)
            },
        )
    }

    private class Shown(private val activity: AppCompatActivity) : DefaultLifecycleObserver, EumailDeleteUndo.Listener {
        private var bar: Snackbar? = null
        private var barBatch: EumailDeleteUndo.Batch? = null

        override fun onStart(owner: LifecycleOwner) {
            EumailDeleteUndo.setListener(this)
            // Undo send: the mail comes back as a draft, opened in compose.
            EumailDeleteUndo.setReopener { draft ->
                if (draft != null) {
                    MessageActions.actionEditDraft(activity, draft)
                } else {
                    Toast.makeText(activity, R.string.eumail_send_kept_in_outbox, Toast.LENGTH_LONG).show()
                }
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            EumailDeleteUndo.setReopener(null)
            EumailDeleteUndo.clearListener(this, commit = !activity.isChangingConfigurations)
            bar?.dismiss()
            bar = null
            barBatch = null
        }

        override fun onHeld(batch: EumailDeleteUndo.Batch) {
            val remaining = batch.remainingMs()
            if (remaining <= 0L) return
            bar?.dismiss()
            val text = when {
                batch.sending && batch.count == 1 -> activity.getString(R.string.eumail_sending_one)
                batch.sending -> activity.resources.getQuantityString(R.plurals.eumail_sending_many, batch.count, batch.count)
                batch.count == 1 -> activity.getString(R.string.eumail_deleted_one)
                else -> activity.resources.getQuantityString(R.plurals.eumail_deleted_many, batch.count, batch.count)
            }
            // Over the mail list when it is on screen (the write button moves up out of the way), else the window.
            val host = activity.findViewById<View>(R.id.message_list_coordinator)?.takeIf { it.isShown }
                ?: activity.findViewById(android.R.id.content)
            bar = Snackbar.make(host, text, remaining.toInt())
                .setAction(R.string.eumail_undo) { EumailDeleteUndo.undo(batch) }
                .addCallback(
                    object : BaseCallback<Snackbar>() {
                        override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                            // Swiped away: the person is done with it, so the delete is done now.
                            if (event == DISMISS_EVENT_SWIPE) EumailDeleteUndo.commit(batch)
                        }
                    },
                )
                .also { it.show() }
            barBatch = batch
        }

        override fun onDone(batch: EumailDeleteUndo.Batch) {
            if (barBatch !== batch) return
            bar?.dismiss()
            bar = null
            barBatch = null
        }
    }
}
