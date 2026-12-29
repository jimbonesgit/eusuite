package com.eumeter.eumusic

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import com.eumeter.eumusic.core.Player
import com.eumeter.eumusic.core.WidgetPlan
import com.eumeter.widgetkit.EuFace
import com.eumeter.widgetkit.EuWidgetProvider

/**
 * THE PLAYERS ON A HOME SCREEN: each with its buttons, so back and forth between two of them is one tap without
 * opening anything. What sounds comes first, then what was shown before. A real app widget, so eumeter's home takes
 * it as a tile too.
 *
 * A LAYOUT PER SIZE (Jim, 2026-12-27; core [WidgetPlan] says which). The family face (eu-widget-kit) tells this widget
 * the room it has and draws it again when that changes, on a launcher and on eumeter's home alike.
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
        val plan = WidgetPlan.of(face.size.w, face.size.h, face.tile, all.size)
        if (plan.shape == WidgetPlan.Shape.CELL) {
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
        fun add(layout: Int, fill: RemoteViews.() -> Unit) = v.addView(body, RemoteViews(ctx.packageName, layout).apply(fill))
        fun RemoteViews.toggle(p: Player) {
            setImageViewResource(R.id.toggle, if (p.on) R.drawable.ic_pause else R.drawable.ic_play)
            setContentDescription(R.id.toggle, if (p.on) "Pause ${p.app}" else "Play ${p.app}")
            setOnClickPendingIntent(R.id.toggle, press(ctx, p.id, "toggle"))
            setInt(R.id.toggle, "setColorFilter", t.accent)
            setOnClickPendingIntent(R.id.row, EuFace.open(ctx, MainActivity::class.java, key = p.id.hashCode()) { putExtra(MainActivity.PLAYER, p.id) })
        }
        if (plan.shape == WidgetPlan.Shape.COLUMN) {
            for (p in all.take(plan.players)) add(R.layout.player_cell) {
                toggle(p); setTextViewText(R.id.title, p.app); setTextColor(R.id.title, t.muted)
            }
            return
        }
        all.take(plan.players).forEachIndexed { i, p ->
            val card = if (i == 0) plan.card else WidgetPlan.Card.NONE
            add(when (card) {
                WidgetPlan.Card.TALL -> R.layout.player_card_tall
                WidgetPlan.Card.BESIDE -> R.layout.player_card_beside
                WidgetPlan.Card.STACKED -> R.layout.player_card_stacked
                WidgetPlan.Card.NONE -> if (plan.card == WidgetPlan.Card.NONE) R.layout.player_fill else R.layout.player_line
            }) {
                toggle(p)
                setTextViewText(R.id.title, p.line.ifBlank { p.app }); setTextColor(R.id.title, t.text)
                setTextViewText(R.id.under, if (p.line.isBlank()) "Tap play to start it" else p.app); setTextColor(R.id.under, t.muted)
                val artDp = when (card) { WidgetPlan.Card.TALL -> 240; WidgetPlan.Card.BESIDE -> 150; WidgetPlan.Card.STACKED -> 44; WidgetPlan.Card.NONE -> 36 }
                if (plan.art) players.art.value[p.id]?.let { b ->
                    setImageViewBitmap(R.id.art, small(b, (artDp * face.density).toInt())); setViewVisibility(R.id.art, View.VISIBLE)
                }
                if (plan.skip || card != WidgetPlan.Card.NONE) for ((view, can, what) in listOf(Triple(R.id.previous, Player.Can.PREVIOUS, "previous"), Triple(R.id.next, Player.Can.NEXT, "next"))) {
                    if (can !in p.can) continue
                    setViewVisibility(view, View.VISIBLE); setInt(view, "setColorFilter", t.text)
                    setOnClickPendingIntent(view, press(ctx, p.id, what))
                }
            }
        }
    }

    private fun small(b: Bitmap, px: Int): Bitmap {
        val side = minOf(b.width, b.height)
        val square = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        return if (side <= px) square else Bitmap.createScaledBitmap(square, px, px, true)   // the view makes a small one larger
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
