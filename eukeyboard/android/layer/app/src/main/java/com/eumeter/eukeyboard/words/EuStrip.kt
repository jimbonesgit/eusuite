// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.words

import android.annotation.SuppressLint
import android.text.TextUtils
import android.view.MotionEvent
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
 * "KEEP THIS WORD FOR GOOD" IN ONE PRESS, and its undo.
 *
 * When what is being typed is a word nobody knows (no dictionary, not kept, not learnt), the strip above the keys
 * shows that word ONCE, with a + before it:
 *  - where HeliBoard already shows the typed word (it does when it is about to correct it: the typed word sits
 *    left of the correction), the + is put on that same word. Pressing the + keeps the word for good and puts it
 *    in the text as typed; pressing the word itself does what it always did (typed as it is, this once);
 *  - where HeliBoard does not show it, the strip begins with a button of ours, the + and the word, which keeps.
 *
 * THE + IS QUIET (the colour of the keys' own text, dimmed), because an unknown word is not news: every half-typed
 * word is unknown. It is the family's amber only when the keyboard has seen this very word before and still does
 * not know it: "you have typed this before; keep it?" is the one piece of news the strip has.
 *
 * After the bin (HeliBoard's long-press on a suggestion) the strip begins, for a few seconds, with "Undo" and the
 * word: one press and it is as it was.
 *
 * Nothing is shown in a password field, an incognito field or a field that asks not to be learnt from, nor while
 * swiping. Whatever goes wrong here, the strip is left as HeliBoard laid it: typing never depends on this.
 */
object EuStrip {
    @JvmStatic
    fun mark(strip: SuggestionStripView, row: ViewGroup, wordViews: List<TextView>, words: SuggestedWords, listener: SuggestionStripView.Listener?) {
        try {
            if (listener == null) return
            val settings = Settings.getValues()
            if (settings.mIncognitoModeEnabled) return
            EuWords.undoable()?.let { word -> undo(strip, row, word); return }
            if (words.isPunctuationSuggestions) return
            if (words.mInputStyle != SuggestedWords.INPUT_STYLE_TYPING) return
            val info: SuggestedWordInfo = words.typedWordInfo ?: return
            // A word nobody knows; or one WE have seen and not yet learnt, which HeliBoard's own typing history may
            // already believe after two typings (it then calls the word valid and shows it nowhere: seen on the
            // emulator, the + vanished at the third typing, just when it should turn amber).
            val seen = EuWords.seenBefore(info.mWord)
            if (!seen && (words.mTypedWordValid || info.mSourceDict !== Dictionary.DICTIONARY_USER_TYPED)) return
            if (!EuWords.canKeep(info.mWord)) return
            val density = strip.resources.displayMetrics.density
            val side = (18 * density).toInt()
            val icon = ContextCompat.getDrawable(strip.context, R.drawable.ic_plus)?.mutate() ?: return
            val text = settings.mColors.get(ColorType.KEY_TEXT)
            // quiet unless this word has been typed before and is still unknown
            icon.setTint(if (EuWords.seenBefore(info.mWord)) EuScheme.News else (text and 0x00FFFFFF) or (0x99 shl 24))
            icon.setBounds(0, 0, side, side)
            val keep = {
                EuWords.keep(strip.context, info.mWord)
                runCatching { KeyboardSwitcher.getInstance().showToast(strip.resources.getString(R.string.eu_words_kept_toast, info.mWord), true) }
                listener.pickSuggestionManually(info)
            }
            val spoken = strip.resources.getString(R.string.eu_words_keep_spoken) + ": " + info.mWord
            val shown = wordViews.firstOrNull { v ->
                val i = v.tag as? Int ?: return@firstOrNull false
                v.parent != null && i < words.size() && words.getInfo(i).let { it === info || (it.isKindOf(SuggestedWordInfo.KIND_TYPED) && it.mWord == info.mWord) }
            }
            if (shown != null) onShownWord(shown, icon, side, (10 * density).toInt(), spoken, keep)
            else row.addView(button(strip, info.mWord, icon, text, density, spoken) { keep() }, 0)
            // HeliBoard fitted each word to its column before the + took its room: fitted again, or words are cut
            row.post { runCatching { wordViews.forEach { if (it.parent === row) fit(it) } } }
        } catch (e: Throwable) {
            helium314.keyboard.latin.utils.Log.w("EuStrip", "the strip is left as it was: ${e.javaClass.simpleName}")
        }
    }

    /** The + on the word HeliBoard already shows: the + and a finger's width around it keeps; the rest is the word. */
    @SuppressLint("ClickableViewAccessibility")
    private fun onShownWord(view: TextView, icon: android.graphics.drawable.Drawable, side: Int, slop: Int, spoken: String, keep: () -> Unit) {
        val old = view.compoundDrawables
        view.setCompoundDrawables(icon, old[1], old[2], old[3])
        view.compoundDrawablePadding = slop / 3
        view.contentDescription = spoken
        val reach = view.paddingLeft + side + slop
        var down = false
        view.setOnTouchListener { v, e ->
            val on = e.x <= reach
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { down = on; false }
                MotionEvent.ACTION_UP -> if (down && on) { down = false; v.cancelLongPress(); v.isPressed = false; keep(); true } else false
                else -> false
            }
        }
    }

    private fun button(strip: SuggestionStripView, word: String, icon: android.graphics.drawable.Drawable?, color: Int, density: Float, spoken: String, press: () -> Unit): TextView =
        TextView(strip.context, null, R.attr.suggestionWordStyle).apply {
            text = word
            setTextColor(color)
            setCompoundDrawables(icon, null, null, null)
            compoundDrawablePadding = (4 * density).toInt()
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = (strip.width / 3).coerceAtLeast((96 * density).toInt())
            minWidth = 0
            contentDescription = spoken
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { press() }
            Settings.getValues().mColors.setBackground(this, ColorType.STRIP_BACKGROUND)
        }

    /** Narrows a word's letters, as HeliBoard itself does, until it fits the room its column now has. */
    private fun fit(v: TextView) {
        val left = v.compoundDrawables[0]?.let { it.bounds.width() + v.compoundDrawablePadding } ?: 0
        val room = v.width - v.paddingLeft - v.paddingRight - left
        val word = v.text?.toString().orEmpty()
        if (room <= 0 || word.isEmpty()) return
        val wide = v.paint.measureText(word)
        if (wide <= room) return
        v.textScaleX = (v.textScaleX * room / wide).coerceAtLeast(0.6f)
        if (v.paint.measureText(word) > room) v.ellipsize = TextUtils.TruncateAt.END
    }

    private fun undo(strip: SuggestionStripView, row: ViewGroup, word: String) {
        val density = strip.resources.displayMetrics.density
        val label = strip.resources.getString(R.string.eu_words_undo, word)
        lateinit var b: TextView
        b = button(strip, label, null, Settings.getValues().mColors.get(ColorType.KEY_TEXT), density, label) {
            EuWords.undoForget(strip.context)
            row.removeView(b)
        }
        b.maxWidth = strip.width * 3 / 5
        row.addView(b, 0)
        // gone by itself when its time is up, if nothing has redrawn the strip meanwhile
        b.postDelayed({ if (b.parent === row && EuWords.undoable() == null) row.removeView(b) }, EuWords.UNDO_MS + 200)
    }
}
