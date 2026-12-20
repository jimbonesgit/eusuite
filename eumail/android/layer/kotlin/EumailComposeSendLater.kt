package com.fsck.k9.activity

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.MenuProvider
import com.fsck.k9.controller.EumailSendLater
import com.fsck.k9.ui.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy): "Send later" in compose's menu, with
 * Gmail's choices (tomorrow morning, tomorrow afternoon, Monday morning, a date and time of one's own). It then
 * presses compose's own Send, so every check upstream makes (no subject, recipients, attachments) still runs; when
 * one stops the send, nothing is scheduled and the next Send is an ordinary one. EumailSendLater does the rest.
 */
internal object EumailComposeSendLater {
    private const val ITEM_SEND_LATER = 0x0E0E0002

    @JvmStatic
    fun attach(activity: AppCompatActivity) {
        com.fsck.k9.activity.compose.EumailPeople.warm(activity) // who To suggests, read before the first letter (docs/EUMAIL.md §19)
        activity.addMenuProvider(
            object : MenuProvider {
                private var options: Menu? = null

                override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                    options = menu
                    // In the overflow; upstream's own items keep their places.
                    menu.add(Menu.NONE, ITEM_SEND_LATER, 150, R.string.eumail_send_later)
                }

                override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                    if (menuItem.itemId != ITEM_SEND_LATER) return false
                    choose(activity) { at -> sendAt(activity, options?.findItem(R.id.send), at) }
                    return true
                }
            },
        )
    }

    private fun choose(activity: AppCompatActivity, onChosen: (Long) -> Unit) {
        val tomorrowMorning = at(daysAhead = 1, hour = 8)
        val tomorrowAfternoon = at(daysAhead = 1, hour = 13)
        val mondayMorning = nextMonday(hour = 8)
        val labels = arrayOf(
            activity.getString(R.string.eumail_send_later_tomorrow_morning, whenText(activity, tomorrowMorning)),
            activity.getString(R.string.eumail_send_later_tomorrow_afternoon, whenText(activity, tomorrowAfternoon)),
            activity.getString(R.string.eumail_send_later_monday_morning, whenText(activity, mondayMorning)),
            activity.getString(R.string.eumail_send_later_pick),
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.eumail_send_later)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> onChosen(tomorrowMorning)
                    1 -> onChosen(tomorrowAfternoon)
                    2 -> onChosen(mondayMorning)
                    else -> pick(activity, onChosen)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pick(activity: AppCompatActivity, onChosen: (Long) -> Unit) {
        val now = Calendar.getInstance()
        val dialog = DatePickerDialog(
            activity,
            { _, year, month, day ->
                TimePickerDialog(
                    activity,
                    { _, hour, minute ->
                        val chosen = Calendar.getInstance().apply {
                            set(year, month, day, hour, minute, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                        if (chosen <= System.currentTimeMillis() + 60_000L) {
                            Toast.makeText(activity, R.string.eumail_send_later_past, Toast.LENGTH_LONG).show()
                        } else {
                            onChosen(chosen)
                        }
                    },
                    now.get(Calendar.HOUR_OF_DAY),
                    now.get(Calendar.MINUTE),
                    DateFormat.is24HourFormat(activity),
                ).show()
            },
            now.get(Calendar.YEAR),
            now.get(Calendar.MONTH),
            now.get(Calendar.DAY_OF_MONTH),
        )
        dialog.datePicker.minDate = now.timeInMillis - 1_000L
        dialog.show()
    }

    private fun sendAt(activity: AppCompatActivity, sendItem: MenuItem?, at: Long) {
        EumailSendLater.isConfirmed(activity) // forget an earlier attempt's mark
        EumailSendLater.choose(activity, at)
        // Compose's own Send (upstream's menu item R.id.send), with all its checks.
        if (sendItem != null) activity.onOptionsItemSelected(sendItem)
        if (sendItem == null || !EumailSendLater.isConfirmed(activity)) {
            // A check stopped it (and said why); nothing is scheduled.
            EumailSendLater.drop(activity)
            return
        }
        val text = activity.getString(
            if (EumailSendLater.canBeOnTime(activity)) R.string.eumail_send_later_done else R.string.eumail_send_later_done_late,
            whenText(activity, at),
        )
        Toast.makeText(activity.applicationContext, text, Toast.LENGTH_LONG).show()
    }

    private fun at(daysAhead: Int, hour: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, daysAhead)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun nextMonday(hour: Int): Long = Calendar.getInstance().apply {
        do { add(Calendar.DAY_OF_YEAR, 1) } while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** "Tue 08:00" / "Tue 8:00 AM", as the phone writes times. */
    fun whenText(activity: android.content.Context, at: Long): String = DateUtils.formatDateTime(
        activity,
        at,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_TIME or
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR,
    )
}
