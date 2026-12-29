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
 * WHAT THE KEYBOARD SAYS, IT SAYS IN THE STRIP (Jim, 2026-12-23: "the pop up for saved word goes over text and
 * should just stay in toolbar area"): after the + the strip begins, for eight seconds, with "Kept: word" and Undo
 * ([EuUndo]); after the bin (a hold on a suggestion, then a press on it) with "Forgotten: word" and Undo. One short line, the
 * strip's own height, gone by itself. Nothing of ours is ever drawn over the text field or the app.
 *
 * Nothing is shown in a password field, an incognito field or a field that asks not to be learnt from, nor while
 * swiping. Whatever goes wrong here, the strip is left as HeliBoard laid it: typing never depends on this.
 */
object EuStrip {
    // ── a held word dragged onto its bin (Jim, 2026-12-23: "dragging the suggestion to trash or hold it and deleting") ──
    // HeliBoard puts a bin at the left of a word that is held, and opens the further suggestions above it; from
    // there any slide of the finger, sideways along the strip too, chose whichever of those further words was
    // nearest (seen on the emulator: sliding toward the bin put "zone" into the text). Here, for the one gesture
    // that began with the hold and while the finger has not gone up out of the strip: nothing is chosen by sliding
    // along the strip; letting go on the bin, having come to it from elsewhere, forgets the word (the strip then
    // says so, with Undo); letting go anywhere else in the strip closes the further suggestions and changes
    // nothing. A finger that goes up into the further suggestions chooses there as it always did.
    private var heldWord: TextView? = null
    private var binWidth = 0
    private var cameFromOutside = false
    private var wentUp = false

    /** A word is being held and shows its bin ([bin] px wide); null: the held thing has no bin. */
    @JvmStatic fun held(word: TextView?, bin: Int) { heldWord = word; binWidth = bin; cameFromOutside = false; wentUp = false }

    /**
     * A touch during the hold, seen by the word ([fromWord]) or, once HeliBoard has taken the gesture for its
     * sliding, by the strip. True: it is dealt with here and goes no further. [remove] forgets the word; [close]
     * closes the further suggestions.
     */
    @JvmStatic fun drag(e: MotionEvent, strip: android.view.View, fromWord: Boolean, remove: (TextView) -> Unit, close: () -> Unit): Boolean {
        try {
            val word = heldWord ?: return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { heldWord = null; return false }          // a new touch: the hold is over
                MotionEvent.ACTION_CANCEL -> { if (!fromWord) heldWord = null; return false }   // to the word, a cancel only says the strip took the gesture
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> Unit
                else -> return false
            }
            if (wentUp || !word.isAttachedToWindow) { if (e.actionMasked == MotionEvent.ACTION_UP) heldWord = null; return false }
            val at = IntArray(2)
            strip.getLocationOnScreen(at)
            if (e.rawY < at[1]) { wentUp = true; return false }                      // up into the further suggestions: theirs from here on
            word.getLocationOnScreen(at)
            val slop = 8 * word.resources.displayMetrics.density
            val onBin = e.rawX >= at[0] - slop && e.rawX <= at[0] + word.paddingLeft + binWidth + word.compoundDrawablePadding + slop
            if (e.actionMasked == MotionEvent.ACTION_MOVE) { if (!onBin) cameFromOutside = true; return true }
            heldWord = null
            if (onBin && cameFromOutside) { word.isPressed = false; remove(word) } else if (!fromWord) close()
            // let go on the word without having moved off it: HeliBoard's own way (the bin stays, to be pressed)
            return !fromWord || (onBin && cameFromOutside)
        } catch (e: Throwable) {
            heldWord = null
            return false
        }
    }

    /**
     * A press at [x] on a held [word] is on its bin ([bin] px wide) or within a finger of it. Only that forgets the
     * word (Jim, 2026-12-28: "too easy to hit by mistake"); a press on the word's letters is the word's, as ever.
     */
    @JvmStatic fun onBin(word: TextView, x: Float, bin: Int): Boolean =
        x > 0 && x <= word.paddingLeft + bin + word.compoundDrawablePadding + 12 * word.resources.displayMetrics.density

    // ── "always correct this to that" (Jim, 2026-12-28): a held word that is not what was typed shows a sign at its
    // end, beside the bin at its start. Pressed, the pair is the person's own from then on, the word goes into the
    // text, and the strip says so with Undo. ──
    private var alwaysOn: TextView? = null
    private var alwaysDo: (() -> Unit)? = null
    private var alwaysReach = 0
    private var alwaysDown = false

    /** [word] is held: it gets the sign when a word is being typed and [word] is another word. */
    @JvmStatic fun alwaysSign(strip: SuggestionStripView, word: TextView, words: SuggestedWords, listener: SuggestionStripView.Listener?) {
        alwaysOn = null; alwaysDo = null
        try {
            val i = word.tag as? Int ?: return
            if (listener == null || i >= words.size() || words.mInputStyle != SuggestedWords.INPUT_STYLE_TYPING) return
            if (Settings.getValues().mIncognitoModeEnabled) return
            val typed = words.typedWordInfo?.mWord ?: return
            val info = words.getInfo(i)
            if (MistakeStore.taught(typed, info.mWord) == null) return
            val density = strip.resources.displayMetrics.density
            val side = (20 * density).toInt()
            val icon = ContextCompat.getDrawable(strip.context, R.drawable.ic_autocorrect)?.mutate() ?: return
            icon.setTint(Settings.getValues().mColors.get(ColorType.KEY_TEXT))
            icon.setBounds(0, 0, side, side)
            val old = word.compoundDrawables
            word.setCompoundDrawables(old[0], old[1], icon, old[3])
            alwaysReach = word.paddingRight + side + (12 * density).toInt()
            alwaysOn = word
            alwaysDo = {
                EuMistakes.always(strip.context, typed, info.mWord) { strip.post { runCatching { strip.euNote() } } }
                listener.pickSuggestionManually(info)
            }
        } catch (e: Throwable) {
            helium314.keyboard.latin.utils.Log.w("EuStrip", "no always sign: ${e.javaClass.simpleName}")
        }
    }

    /** A touch on a held word: true when it was a press on the sign at its end, which is then done. */
    @JvmStatic fun alwaysTouch(word: TextView, e: MotionEvent): Boolean {
        if (alwaysOn !== word) return false
        val on = e.x >= word.width - alwaysReach
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> alwaysDown = on
            MotionEvent.ACTION_UP -> if (alwaysDown && on) {
                alwaysDown = false
                word.cancelLongPress(); word.isPressed = false
                val act = alwaysDo
                alwaysOn = null; alwaysDo = null
                act?.invoke()
                return true
            }
        }
        return false
    }

    @JvmStatic
    fun mark(strip: SuggestionStripView, row: ViewGroup, wordViews: List<TextView>, words: SuggestedWords, listener: SuggestionStripView.Listener?) {
        try {
            if (listener == null) return
            val settings = Settings.getValues()
            if (settings.mIncognitoModeEnabled) return
            EuUndo.onStrip()?.let { act -> note(strip, row, act); return }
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
            val keep: () -> Unit = {
                // typed where a sentence begins, the capital is the sentence's: the word is kept without it
                val ime = listener as? helium314.keyboard.latin.LatinIME
                val word = if (runCatching { ime?.euSentenceStart() }.getOrNull() == true) WordStore.sentence(info.mWord) else info.mWord
                EuWords.keepFromStrip(strip.context, word) { listener.pickSuggestionManually(info) }
                // Undo also takes the caret back into the word, if nothing was typed since: a + touched by mistake in
                // the middle of a word then costs nothing, the next letter goes on with it
                EuUndo.onStrip()?.also { it.after = { (listener as? helium314.keyboard.latin.LatinIME)?.euBackInto(info.mWord) } }
                strip.post { runCatching { strip.euNote() } }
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

    /** One line at the strip's start: what was done, and Undo. */
    private fun note(strip: SuggestionStripView, row: ViewGroup, act: EuUndo.Act) {
        val said = act.said(strip.resources)
        if (row.findViewWithTag<android.view.View>(NOTE) != null) return
        val density = strip.resources.displayMetrics.density
        val color = Settings.getValues().mColors.get(ColorType.KEY_TEXT)
        val line = LinearLayout(strip.context).apply {
            orientation = LinearLayout.HORIZONTAL
            tag = NOTE
            // a fixed share of the strip: Undo then stands past the middle, where the toolbar that follows has its
            // select and copy keys and not its own undo (a press a moment too late used to undo typed text: seen on
            // the emulator), and the words that may stand beside it keep the rest
            layoutParams = LinearLayout.LayoutParams((strip.width * 0.62f).toInt(), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val text = button(strip, said, null, (color and 0x00FFFFFF) or (0xB3 shl 24), density, said) {}
        text.isClickable = false
        text.maxWidth = Int.MAX_VALUE
        text.gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
        text.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        val press = button(strip, strip.resources.getString(R.string.eu_words_undo_plain), null, color, density,
            strip.resources.getString(R.string.eu_words_undo_plain) + ": " + said) {
            EuUndo.press(act)
            row.removeView(line)
            runCatching { strip.euRest() }
        }
        press.paint.isUnderlineText = true
        line.addView(text); line.addView(press)
        row.addView(line, 0)
        shown = java.lang.ref.WeakReference(line); shownOn = java.lang.ref.WeakReference(strip)
        // beside the line there is room for one word, not three stubs ("Zo", "z…", "so": seen on the emulator): the
        // first suggestion stays, which HeliBoard puts in the middle, and takes the room. The others are back at
        // the next redraw, when HeliBoard lays the row again from nothing.
        runCatching {
            val rest = (1 until row.childCount).map { row.getChildAt(it) }
            val words = rest.filterIsInstance<TextView>().filter { it.visibility == android.view.View.VISIBLE && !it.text.isNullOrEmpty() }
            if (words.size > 1) {
                val keep = words[words.size / 2]
                for (v in rest) if (v !== keep) row.removeView(v)
                keep.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }
        }
        // gone by itself when its time is up, if nothing has redrawn the strip meanwhile
        line.postDelayed({ if (line.parent === row && EuUndo.onStrip() == null) { row.removeView(line); runCatching { strip.euRest() } } }, EuUndo.STRIP_MS + 200)
    }

    private var shown: java.lang.ref.WeakReference<android.view.View>? = null
    private var shownOn: java.lang.ref.WeakReference<SuggestionStripView>? = null

    /** The line is taken off the strip now ([EuUndo.typingWentOn]). */
    internal fun drop() {
        runCatching {
            val line = shown?.get(); shown = null
            (line?.parent as? ViewGroup)?.removeView(line)
            shownOn?.get()?.euRest()
        }
    }

    /** Whether a line of ours stands in the strip now (the toolbar then waits). */
    @JvmStatic fun noting(): Boolean = EuUndo.onStrip() != null

    private const val NOTE = "eu-note"
}
