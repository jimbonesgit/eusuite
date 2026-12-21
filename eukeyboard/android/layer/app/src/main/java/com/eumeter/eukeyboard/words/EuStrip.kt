// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.text.TextUtils
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.eumeter.eukeyboard.look.EuScheme
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.SuggestedWords
import helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView

/**
 * "KEEP THIS WORD FOR GOOD" IN ONE PRESS. When what is being typed is a word nobody knows (no dictionary, not
 * kept, not learnt), the strip above the keys begins with a button of its own: an amber + and the word as typed.
 * Pressing it keeps the word for good ([EuWords.keep]) and puts it in the text as typed, uncorrected. The
 * suggestions beside it do what they always did. (HeliBoard shows the typed word among its suggestions only when it
 * is about to correct it, so the button carries the word itself.)
 *
 * The + is the family's amber: it is the one piece of news the keyboard has ("this is new to me"), and it is gone
 * as soon as the word is known. It is not shown in a password field, an incognito field or while swiping.
 */
object EuStrip {
    @JvmStatic
    fun mark(strip: SuggestionStripView, row: ViewGroup, words: SuggestedWords, listener: SuggestionStripView.Listener?) {
        if (listener == null || words.mTypedWordValid || words.isPunctuationSuggestions) return
        if (words.mInputStyle != SuggestedWords.INPUT_STYLE_TYPING) return
        val settings = Settings.getValues()
        if (settings.mIncognitoModeEnabled) return
        val info: SuggestedWordInfo = words.typedWordInfo ?: return
        if (info.mSourceDict !== Dictionary.DICTIONARY_USER_TYPED || !EuWords.canKeep(info.mWord)) return
        val icon = ContextCompat.getDrawable(strip.context, R.drawable.ic_plus)?.mutate() ?: return
        val density = strip.resources.displayMetrics.density
        val side = (20 * density).toInt()
        icon.setTint(EuScheme.News)
        icon.setBounds(0, 0, side, side)
        val button = TextView(strip.context, null, R.attr.suggestionWordStyle).apply {
            text = info.mWord
            setTextColor(settings.mColors.get(ColorType.KEY_TEXT))
            setCompoundDrawables(icon, null, null, null)
            compoundDrawablePadding = (4 * density).toInt()
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = (strip.width * 2 / 5).coerceAtLeast((96 * density).toInt())
            minWidth = 0
            contentDescription = strip.resources.getString(R.string.eu_words_keep_spoken) + ": " + info.mWord
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener {
                EuWords.keep(strip.context, info.mWord)
                runCatching { KeyboardSwitcher.getInstance().showToast(strip.resources.getString(R.string.eu_words_kept_toast, info.mWord), true) }
                listener.pickSuggestionManually(info)
            }
        }
        settings.mColors.setBackground(button, ColorType.STRIP_BACKGROUND)
        row.addView(button, 0)
    }
}
