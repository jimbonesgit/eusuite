// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import helium314.keyboard.keyboard.PointerTracker
import helium314.keyboard.keyboard.internal.AbstractDrawingPreview
import helium314.keyboard.keyboard.internal.DrawingPreviewPlacerView
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

/**
 * THE 12 KEYS' FLICK, SHOWN: while a finger is down on one of the 12, the key's five kana are drawn around it, the
 * key's own in the middle and the other four on the side the finger must go for each, and the one the finger's
 * place stands for now is marked. Lifting the finger writes the marked one.
 *
 * It is drawn on HeliBoard's own layer for such things (the one swipe trails are drawn on), which lies over the
 * whole keyboard and the row above it, in the keyboard's own coordinates. HeliBoard makes three keyboard views
 * (the keys, the emoji, the clipboard), each with a layer of its own: every one gets a [Layer] here, and only the
 * one whose keyboard is on the screen draws. The marked kana stands on a quiet ground of the keys' own text
 * colour: it is not news, so it is not amber. HeliBoard's own picture of the pressed key is not shown for these
 * keys ([owns]): it would lie over the kana above.
 */
object FlickGuide {
    private var code = 0
    private val key = RectF()
    private var way = EuFlick.Way.CENTRE
    private var shown = false
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val cell = RectF()
    private val layers = ArrayList<java.lang.ref.WeakReference<Layer>>()

    /** One keyboard view's layer. Its view's layer holds it; this object only knows of it while it lives. */
    private class Layer(val keyboard: View, view: DrawingPreviewPlacerView) : AbstractDrawingPreview() {
        init { setDrawingView(view); setPreviewEnabled(true) }
        fun again() = invalidateDrawingView()
        override fun onDeallocateMemory() { }
        override fun setPreviewPosition(tracker: PointerTracker) { }
        override fun drawPreview(canvas: Canvas) { if (isPreviewEnabled && keyboard.isShown) draw(canvas) }
    }

    /** Called once for each keyboard view made (MainKeyboardView): the view, and the layer to draw on. */
    @JvmStatic
    fun install(keyboard: View, view: DrawingPreviewPlacerView) {
        shown = false
        layers.removeAll { it.get() == null }
        layers.add(java.lang.ref.WeakReference(Layer(keyboard, view)))
    }

    /** True for a key the guide is drawn for: HeliBoard's own picture of the pressed key is left out. */
    @JvmStatic
    fun owns(code: Int): Boolean = EuFlick.flicks(code)

    private fun invalidateDrawingView() { for (l in layers) l.get()?.again() }

    fun show(code: Int, x: Int, y: Int, width: Int, height: Int) {
        if (!EuFlick.flicks(code)) { hide(); return }
        this.code = code
        key.set(x.toFloat(), y.toFloat(), (x + width).toFloat(), (y + height).toFloat())
        way = EuFlick.Way.CENTRE
        shown = true
        invalidateDrawingView()
    }

    fun turn(way: EuFlick.Way) {
        if (!shown || way == this.way) return
        this.way = way
        invalidateDrawingView()
    }

    fun hide() {
        if (!shown) return
        shown = false
        invalidateDrawingView()
    }

    private fun draw(canvas: Canvas) {
        if (!shown) return
        val colors = Settings.getValues().mColors
        val back = colors.get(ColorType.KEY_PREVIEW_BACKGROUND) or (0xFF shl 24)
        val text = colors.get(ColorType.KEY_TEXT)
        val w = key.width(); val h = key.height()
        val round = minOf(w, h) * 0.18f
        letter.textSize = h * 0.42f
        for (each in EuFlick.Way.values()) {
            val shownHere = EuFlick.flick(code, each)
            if (each != EuFlick.Way.CENTRE && shownHere == code) continue      // a way this key does not have
            val dx = when (each) { EuFlick.Way.LEFT -> -w; EuFlick.Way.RIGHT -> w; else -> 0f }
            val dy = when (each) { EuFlick.Way.UP -> -h; EuFlick.Way.DOWN -> h; else -> 0f }
            cell.set(key.left + dx + 3f, key.top + dy + 3f, key.right + dx - 3f, key.bottom + dy - 3f)
            ground.color = back
            canvas.drawRoundRect(cell, round, round, ground)
            val held = each == way
            if (held) {
                ground.color = (text and 0x00FFFFFF) or (0x3A shl 24)
                canvas.drawRoundRect(cell, round, round, ground)
            }
            letter.color = if (held) text else (text and 0x00FFFFFF) or (0xB0 shl 24)
            letter.typeface = if (held) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val baseline = cell.centerY() - (letter.descent() + letter.ascent()) / 2
            canvas.drawText(String(Character.toChars(shownHere)), cell.centerX(), baseline, letter)
        }
    }
}
