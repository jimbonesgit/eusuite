package com.eumeter.app.data.routine

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.eumeter.app.MainActivity
import com.eumeter.app.data.time.REMINDER_CHANNEL_ID
import com.eumeter.app.data.time.ensureTimeChannel

/**
 * A routine's ASK, as a notification ("Evening: Mood"): a routine firing in
 * the background cannot put a screen in front of the person, so it asks the
 * way a reminder does — on the Reminders channel, the device's own sound
 * and Do-Not-Disturb rules deciding the rest. A tap opens eumeter straight
 * at the input ([route]); opening it clears the notification.
 */
fun postRoutineAsk(context: Context, id: Int, routineName: String, what: String, route: String) {
    ensureTimeChannel(context)
    val open = PendingIntent.getActivity(
        context, id, routineAskIntent(context, id, route),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val n = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
        .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
        .setContentTitle("$routineName: $what")
        .setContentText("Tap to answer")
        .setContentIntent(open)
        // the clock hidden (ui-core ClockHide): no time on eumeter's own notifications
        .setShowWhen(!com.eumeter.ui.time.ClockHide.hidden)
        .setAutoCancel(true)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(id, n) }
}

/** eumeter, opened at [route]; signed (OwnIntents) so no other app can steer it. */
fun routineAskIntent(context: Context, id: Int, route: String): Intent =
    com.eumeter.app.OwnIntents.sign(
        context,
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_ROUTINE_ROUTE, route)
            .putExtra(MainActivity.EXTRA_ROUTINE_NOTIFICATION, id),
    )

/**
 * A routine's plain word ("Evening: apps not blocked — needs euhome"): a
 * tap opens eumeter at Settings › Routines. Quiet: the Reminders channel,
 * like an Ask.
 */
fun postRoutineNote(context: Context, id: Int, title: String, text: String) {
    ensureTimeChannel(context)
    val open = PendingIntent.getActivity(
        context, id, routineAskIntent(context, id, com.eumeter.app.ui.navigation.Screen.Routines.route),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val n = NotificationCompat.Builder(context, REMINDER_CHANNEL_ID)
        .setSmallIcon(com.eumeter.app.R.drawable.ic_stat_eumeter).setColor(0xFFF6B73C.toInt())
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setContentIntent(open)
        // the clock hidden (ui-core ClockHide): no time on eumeter's own notifications
        .setShowWhen(!com.eumeter.ui.time.ClockHide.hidden)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true)
        .build()
    runCatching { NotificationManagerCompat.from(context).notify(id, n) }
}

fun cancelRoutineAsk(context: Context, id: Int) {
    runCatching { NotificationManagerCompat.from(context).cancel(id) }
}
