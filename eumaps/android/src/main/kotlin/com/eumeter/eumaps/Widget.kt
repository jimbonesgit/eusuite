package com.eumeter.eumaps

import android.content.Context
import android.content.Intent
import com.eumeter.widgetkit.EuFace
import com.eumeter.widgetkit.EuGlyph
import com.eumeter.widgetkit.EuWidgetProvider

/**
 * THE HOME-SCREEN WIDGET — a real Android app widget on the family's shared
 * face (:eu-widget-kit): one door, "food open now". A tap opens eumaps
 * where the map last was with Open now switched on and the nearest first
 * (MainActivity.ACTION_OPEN_NOW — the page's own filters, set through its
 * URL as a link would). The widget itself does nothing in the background:
 * no network, no location; "around me" stays the ◎ in the app, on a tap.
 */
class FoodWidget : EuWidgetProvider() {
    override fun draw(ctx: Context, face: EuFace) {
        face.tap(EuFace.open(ctx, MainActivity::class.java) { action = MainActivity.ACTION_OPEN_NOW })
        face.glyph(EuGlyph.PIN)
        if (face.tile) { face.title("Food"); return }
        face.title("eumaps")
        face.side("Food open now")
        if (face.size.h >= 100) face.detail("Nearest first, where the map was")
    }
}
