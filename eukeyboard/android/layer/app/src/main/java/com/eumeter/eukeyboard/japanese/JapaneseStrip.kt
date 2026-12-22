// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

/**
 * Mozc's candidates as one row above the keys: every candidate at its own width, the row moved sideways by the
 * finger to reach the ones past the edge. A press puts that candidate into the text. The candidate Mozc is
 * holding (after Space) stands on a quiet ground of the keys' own text colour: it is not news, so it is not amber.
 * While a conversion is being chosen two buttons stand before the candidates, ‹ and ›: they make the part being
 * converted (marked in the text) one kana shorter or longer, and the candidates follow.
 */
internal object JapaneseStrip {
    /** More than this many are not laid out: the row is for choosing at a glance, Space walks through the rest. */
    private const val MOST = 60

    fun row(
        context: Context, candidates: List<MozcMessages.Candidate>, focused: Int,
        /** Given while a conversion is being chosen: makes the part being converted longer (true) or shorter. */
        width: ((Boolean) -> Unit)?,
        pick: (MozcMessages.Candidate) -> Unit
    ): View {
        val density = context.resources.displayMetrics.density
        val text = Settings.getValues().mColors.get(ColorType.KEY_TEXT)
        val side = (14 * density).toInt()
        val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        var held: View? = null
        candidates.take(MOST).forEachIndexed { i, candidate ->
            val view = TextView(context).apply {
                this.text = candidate.text
                setTextColor(text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(side, 0, side, 0)
                minWidth = (44 * density).toInt()
                isClickable = true; isFocusable = false
                setOnClickListener { pick(candidate) }
                if (i == focused) {
                    typeface = Typeface.DEFAULT_BOLD
                    background = GradientDrawable().apply {
                        cornerRadius = 8 * density
                        setColor((text and 0x00FFFFFF) or (0x2A shl 24))
                    }
                    held = this
                }
            }
            line.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = (4 * density).toInt(); bottomMargin = (4 * density).toInt()
            })
        }
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(line, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            // the candidate being held is brought into sight
            held?.let { h -> post { runCatching { scrollTo((h.left - this.width / 3).coerceAtLeast(0), 0) } } }
        }
        if (width == null) return scroll
        // the two buttons stand still at the row's beginning, where a thumb finds them; the candidates move beside them
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            for ((longer, sign, says) in listOf(
                Triple(false, "\u2039", helium314.keyboard.latin.R.string.eu_japanese_part_shorter),
                Triple(true, "\u203A", helium314.keyboard.latin.R.string.eu_japanese_part_longer))) {
                addView(TextView(context).apply {
                    this.text = sign
                    contentDescription = context.getString(says)
                    setTextColor(text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    minWidth = (40 * density).toInt()
                    isClickable = true; isFocusable = false
                    background = GradientDrawable().apply {
                        cornerRadius = 8 * density
                        setColor((text and 0x00FFFFFF) or (0x1A shl 24))
                    }
                    setOnClickListener { width(longer) }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    topMargin = (6 * density).toInt(); bottomMargin = (6 * density).toInt(); marginStart = (4 * density).toInt()
                })
            }
            addView(scroll)
        }
    }
}
