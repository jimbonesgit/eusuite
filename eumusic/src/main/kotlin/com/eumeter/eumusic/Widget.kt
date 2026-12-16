package com.eumeter.eumusic

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import com.eumeter.eumusic.core.Player
import com.eumeter.widgetkit.EuFace
import com.eumeter.widgetkit.EuWidgetProvider

/**
 * THE PLAYERS ON A HOME SCREEN: a line each, with its buttons, so back and forth between two of them is one tap
 * without opening anything. What sounds comes first, then what was shown before; as many as the height holds. On one
 * cell: play or pause the first. A real app widget, so eumeter's home takes it as a tile too.
 */
class PlayersWidget : EuWidgetProvider() {
    override fun draw(ctx: Context, face: EuFace) {
        val players = Players.get(ctx)
        val all = players.shown.value.sortedBy { if (it.on) 0 else if (it.state == Player.State.PAUSED) 1 else 2 }
        val v = face.views; val t = face.tones
        val open = EuFace.open(ctx, MainActivity::class.java, key = 1)
        face.tap(open)
        if (!players.allowed.value || all.isEmpty()) {
            if (face.tile) { face.title("eumusic"); return }
            face.title("eumusic")
            face.side(if (players.allowed.value) "Nothing has played yet" else "Tap to let eumusic see your players")
            return
        }
        if (face.tile) {
            val p = all.first()
            v.setImageViewResource(com.eumeter.widgetkit.R.id.eu_glyph, if (p.on) R.drawable.ic_pause else R.drawable.ic_play)
            v.setInt(com.eumeter.widgetkit.R.id.eu_glyph, "setColorFilter", t.accent)
            v.setViewVisibility(com.eumeter.widgetkit.R.id.eu_glyph, View.VISIBLE)
            face.title(p.app)
            face.tap(press(ctx, p.id, "toggle"))
            return
        }
        val body = com.eumeter.widgetkit.R.id.eu_body
        v.removeAllViews(body)
        val count = ((face.size.h - 8) / 46).coerceIn(1, 8)
        val px = (36 * face.density).toInt()
        for (p in all.take(count)) {
            val row = RemoteViews(ctx.packageName, R.layout.player_row)
            row.setTextViewText(R.id.title, p.line.ifBlank { p.app }); row.setTextColor(R.id.title, t.text)
            row.setTextViewText(R.id.under, if (p.line.isBlank()) "Tap play to start it" else p.app); row.setTextColor(R.id.under, t.muted)
            players.art.value[p.id]?.let { b ->
                row.setImageViewBitmap(R.id.art, small(b, px)); row.setViewVisibility(R.id.art, View.VISIBLE)
            }
            row.setImageViewResource(R.id.toggle, if (p.on) R.drawable.ic_pause else R.drawable.ic_play)
            row.setContentDescription(R.id.toggle, if (p.on) "Pause ${p.app}" else "Play ${p.app}")
            row.setOnClickPendingIntent(R.id.toggle, press(ctx, p.id, "toggle"))
            row.setInt(R.id.toggle, "setColorFilter", t.accent)
            if (face.size.wide) for ((view, can, what) in listOf(Triple(R.id.previous, Player.Can.PREVIOUS, "previous"), Triple(R.id.next, Player.Can.NEXT, "next"))) {
                if (can !in p.can) continue
                row.setViewVisibility(view, View.VISIBLE); row.setInt(view, "setColorFilter", t.text)
                row.setOnClickPendingIntent(view, press(ctx, p.id, what))
            }
            row.setOnClickPendingIntent(R.id.row, EuFace.open(ctx, MainActivity::class.java, key = p.id.hashCode()) { putExtra(MainActivity.PLAYER, p.id) })
            v.addView(body, row)
        }
    }

    private fun small(b: Bitmap, px: Int): Bitmap {
        val side = minOf(b.width, b.height)
        val square = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        return Bitmap.createScaledBitmap(square, px, px, true)
    }

    private fun press(ctx: Context, id: String, what: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, (id + what).hashCode(), Intent(ctx, ButtonReceiver::class.java).setAction(what).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

class ButtonReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val players = Players.get(ctx)
        players.start()
        when (intent.action) { "toggle" -> players.toggle(id); "next" -> players.next(id); "previous" -> players.previous(id) }
    }
}
