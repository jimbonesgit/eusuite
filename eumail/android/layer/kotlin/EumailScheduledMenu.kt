package com.fsck.k9.activity

import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.MenuProvider
import androidx.lifecycle.lifecycleScope
import app.k9mail.legacy.di.DI
import com.fsck.k9.Preferences
import com.fsck.k9.controller.EumailDeleteUndo
import com.fsck.k9.controller.EumailSendLater
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.mail.Message.RecipientType
import com.fsck.k9.ui.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy): "Scheduled" in the mail list's menu,
 * shown only while mails wait to be sent later. Lists them by time ("Tue 25 Nov 08:00 · Subject · to Anna"); each
 * can be sent now, or brought back to Drafts and opened in compose (which cancels its sending).
 */
internal object EumailScheduledMenu {
    private const val ITEM_SCHEDULED = 0x0E0E0003

    private class Row(val entry: EumailSendLater.Entry, val text: String)

    fun attach(activity: AppCompatActivity) {
        activity.addMenuProvider(
            object : MenuProvider {
                override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                    menu.add(Menu.NONE, ITEM_SCHEDULED, 990, R.string.eumail_scheduled)
                }

                override fun onPrepareMenu(menu: Menu) {
                    menu.findItem(ITEM_SCHEDULED)?.isVisible = runCatching { EumailSendLater.all().isNotEmpty() }
                        .getOrDefault(false)
                }

                override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                    if (menuItem.itemId != ITEM_SCHEDULED) return false
                    showList(activity)
                    return true
                }
            },
        )
    }

    private fun showList(activity: AppCompatActivity) {
        activity.lifecycleScope.launch {
            val rows = withContext(Dispatchers.IO) { loadRows(activity) }
            activity.invalidateOptionsMenu()
            if (rows.isEmpty()) return@launch
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.eumail_scheduled)
                .setItems(rows.map { it.text }.toTypedArray()) { _, which -> showChoices(activity, rows[which]) }
                .setNegativeButton(R.string.eumail_close, null)
                .show()
        }
    }

    private fun showChoices(activity: AppCompatActivity, row: Row) {
        MaterialAlertDialogBuilder(activity)
            .setMessage(row.text)
            .setPositiveButton(R.string.eumail_scheduled_send_now) { _, _ -> sendNow(activity, row.entry) }
            .setNeutralButton(R.string.eumail_scheduled_to_drafts) { _, _ -> toDrafts(activity, row.entry) }
            .setNegativeButton(R.string.eumail_close, null)
            .show()
    }

    private fun loadRows(activity: AppCompatActivity): List<Row> {
        val controller = DI.get(MessagingController::class.java)
        val preferences = Preferences.getPreferences()
        val rows = ArrayList<Row>()
        val gone = HashSet<EumailSendLater.Entry>()
        for (entry in EumailSendLater.all()) {
            val account = preferences.getAccount(entry.accountUuid)
            if (account == null) {
                gone += entry
                continue
            }
            val message = try {
                controller.loadMessageMetadata(account, EumailSendLater.outboxFolderId(account), entry.uid)
            } catch (e: IllegalArgumentException) {
                gone += entry // upstream's "Message not found": no longer in the Outbox
                continue
            } catch (e: Exception) {
                continue // could not read it now: it stays on the list (taking it off would send it)
            }
            val to = message.getRecipients(RecipientType.TO).orEmpty()
                .joinToString(", ") { address -> address.personal?.takeIf { it.isNotBlank() } ?: address.address }
            val subject = message.subject?.takeIf { it.isNotBlank() } ?: activity.getString(R.string.eumail_no_subject)
            rows += Row(
                entry,
                activity.getString(
                    R.string.eumail_scheduled_row,
                    EumailComposeSendLater.whenText(activity, entry.at),
                    subject,
                    to,
                ),
            )
        }
        // Moved or deleted from the Outbox some other way: off the list.
        if (gone.isNotEmpty()) EumailSendLater.forgetMissing { it !in gone }
        return rows
    }

    private fun sendNow(activity: AppCompatActivity, entry: EumailSendLater.Entry) {
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val account = Preferences.getPreferences().getAccount(entry.accountUuid) ?: return@launch
            EumailSendLater.unschedule(entry.accountUuid, entry.uid)
            DI.get(MessagingController::class.java).sendPendingMessages(account, null)
            withContext(Dispatchers.Main) { activity.invalidateOptionsMenu() }
        }
    }

    private fun toDrafts(activity: AppCompatActivity, entry: EumailSendLater.Entry) {
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val account = Preferences.getPreferences().getAccount(entry.accountUuid) ?: return@launch
            val controller = DI.get(MessagingController::class.java)
            // Still on the list while it moves, so no send pass can take it meanwhile.
            val draft = EumailDeleteUndo.outboxToDrafts(controller, account, EumailSendLater.outboxFolderId(account), entry.uid)
            if (draft != null) EumailSendLater.unschedule(entry.accountUuid, entry.uid)
            withContext(Dispatchers.Main) {
                activity.invalidateOptionsMenu()
                EumailDeleteUndo.deliverReopen(draft)
            }
        }
    }
}
