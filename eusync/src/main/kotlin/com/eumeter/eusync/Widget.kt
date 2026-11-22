package com.eumeter.eusync

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import com.eumeter.widgetkit.EuFace
import com.eumeter.widgetkit.EuGlyph
import com.eumeter.widgetkit.EuWidgetProvider
import com.eumeter.widgetkit.EuWidgets

/**
 * THE HOME-SCREEN WIDGET — a real Android app widget on the family's shared
 * face (:eu-widget-kit): when the record last synced and what that run
 * said, and one thing to do — Sync now, the same thorough run as the
 * button in eusync. A tap anywhere else opens eusync.
 *
 * It reads what eusync already keeps (the main record's last run) and
 * starts eusync's own worker; it has no network path of its own.
 */
class SyncWidget : EuWidgetProvider() {
    override fun draw(ctx: Context, face: EuFace) {
        face.tap(EuFace.open(ctx, MainActivity::class.java))
        val main = EusyncStore.get(ctx).rooms().firstOrNull { it.kind == "main" }
        val failed = main?.lastSyncNote?.startsWith("failed") == true
        face.glyph(if (failed) EuGlyph.WARN else EuGlyph.SYNC)
        if (face.tile) { face.title("Sync"); return }
        face.title("eusync")
        if (main == null) { face.side("Open to set up"); return }
        val whenText = if (main.lastSyncAt <= 0L) "Not synced yet"
            // the clock hidden (eu-common HiddenClock): under a day, "today"
            else if (com.eumeter.common.HiddenClock.hidden && System.currentTimeMillis() - main.lastSyncAt < DateUtils.DAY_IN_MILLIS) "Synced today"
            else DateUtils.getRelativeTimeSpanString(main.lastSyncAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
        face.side(whenText)
        if (face.size.h >= 100) face.detail(main.lastSyncNote)
        if (!face.size.short) face.action(
            "Sync now",
            PendingIntent.getBroadcast(ctx, 0, Intent(ctx, WidgetSyncReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    companion object {
        /** The record's last run changed (EusyncStore.putRoom): placed widgets say so. */
        fun refresh(ctx: Context) = EuWidgets.refresh(ctx, SyncWidget::class.java)
    }
}

/** "Sync now" on the widget: eusync's own hand-asked run. Reachable only from this app's own widget. */
class WidgetSyncReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching { EusyncWorker.syncNow(context.applicationContext) }
    }
}
