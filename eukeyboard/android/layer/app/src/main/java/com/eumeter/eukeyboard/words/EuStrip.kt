// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eumeter.eukeyboard.look.EuScheme
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.SuggestedWords
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView

/**
 * "KEEP THIS WORD FOR GOOD" IN ONE PRESS. When what is being typed is a word nobody knows (no dictionary, not
 * kept, not learnt), the strip above the keys shows it with a + beside it. Pressing the + keeps the word for good
 * ([EuWords.keep]) and puts it in the text as typed, uncorrected. Pressing the word itself does what it always did.
 *
 * The + is the family's amber: it is the one piece of news the keyboard has ("this is new to me"), and it is gone
 * as soon as the word is known. It is not shown in a password field, an incognito field or while swiping.
 */
object EuStrip {
    @SuppressLint("ClickableViewAccessibility")
    @JvmStatic
    fun mark(strip: SuggestionStripView, wordViews: List<TextView>, words: SuggestedWords, listener: SuggestionStripView.Listener?) {
        if (listener == null || words.mTypedWordValid || words.isPunctuationSuggestions) return
        if (words.mInputStyle != SuggestedWords.INPUT_STYLE_TYPING) return
        if (Settings.getValues().mIncognitoModeEnabled) return
        val info: SuggestedWordInfo = words.typedWordInfo ?: return
        if (info.mSourceDict !== Dictionary.DICTIONARY_USER_TYPED || !EuWords.canKeep(info.mWord)) return
        val view = wordViews.firstOrNull { v ->
            val i = v.tag as? Int ?: return@firstOrNull false
            v.parent != null && i < words.size() && words.getInfo(i).let { it === info || (it.isKindOf(SuggestedWordInfo.KIND_TYPED) && it.mWord == info.mWord) }
        } ?: return
        val icon = ContextCompat.getDrawable(strip.context, R.drawable.ic_plus)?.mutate() ?: return
        icon.setTint(EuScheme.News)
        val side = (20 * strip.resources.displayMetrics.density).toInt()
        icon.setBounds(0, 0, side, side)
        val old = view.compoundDrawables
        view.setCompoundDrawables(old[0], old[1], icon, old[3])
        view.contentDescription = view.text.toString() + ". " + strip.resources.getString(R.string.eu_words_keep_spoken)
        // the + and a finger's width around it; the rest of the word stays the word
        val reach = side + view.paddingRight + (12 * strip.resources.displayMetrics.density).toInt()
        var downOnPlus = false
        view.setOnTouchListener { v, e ->
            val onPlus = e.x >= v.width - reach
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downOnPlus = onPlus; false }
                MotionEvent.ACTION_UP -> if (downOnPlus && onPlus) {
                    downOnPlus = false
                    v.cancelLongPress(); v.isPressed = false
                    EuWords.keep(strip.context, info.mWord)
                    runCatching { KeyboardSwitcher.getInstance().showToast(strip.resources.getString(R.string.eu_words_kept_toast, info.mWord), true) }
                    listener.pickSuggestionManually(info)
                    true
                } else false
                else -> false
            }
        }
    }
}
