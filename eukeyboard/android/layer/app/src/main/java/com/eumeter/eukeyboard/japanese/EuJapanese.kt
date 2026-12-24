// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.UnderlineSpan
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.keyboard.KeyboardMode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.RichInputConnection
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log

/**
 * JAPANESE: the keyboard's side of the conversation with Mozc (docs/EUKEYBOARD.md §10).
 *
 * While a Japanese keyboard is shown, the keys that write are taken here before HeliBoard's own typing sees them:
 * a letter (or, on the 12 keys, a kana) goes to Mozc, Mozc answers with the text being composed and its
 * candidates, and this puts the composing text into the field, underlined, and the candidates on the strip above
 * the keys. Space converts and walks through the candidates, Enter puts the text in for good, the delete key takes
 * a kana back, a press on a candidate chooses it. Everything else (shift, the symbols page, the emoji key, the
 * language key) is HeliBoard's as before.
 *
 * WHERE IT IS OFF, and the keys write as they are: a password field (never Mozc: nothing typed there reaches it);
 * on a letters layout, an e-mail or web-address field; a build without Mozc; a phone not yet unlocked.
 *
 * NOTHING LEARNT IN A PRIVATE FIELD: where HeliBoard learns nothing (its incognito switch, or a field that asks
 * not to be learnt from), Mozc is told the same with each request (Request.is_incognito_mode): it neither learns
 * from what is chosen nor offers what it learnt before.
 *
 * All of it runs on the thread that draws, one exchange per key (a few milliseconds). Whatever fails, the
 * composing text is left in the field as it reads and the key is handed to HeliBoard: typing never stops here.
 */
object EuJapanese {
    private const val TAG = "EuJapanese"
    private const val TWELVE = "japanese_12"
    /** How long a kana on the 12 keys can still be turned over by pressing its key again. */
    private const val TOGGLE_MS = 1000L

    // the keyboard on the screen
    @Volatile private var japanese = false      // a Japanese keyboard is shown
    @Volatile private var twelve = false        // and it is the 12 keys
    @Volatile private var plain = false         // the field takes its letters as they are (see above)

    // the conversation
    private var session = 0L
    private var asked: Pair<MozcMessages.Table, Boolean>? = null   // the request Mozc holds: table, incognito
    private var composing = ""                  // what the field shows underlined
    private var start = -1                      // where it begins in the field, when known
    private var caretInside = false             // the caret was put inside it, not after it
    private var toggling = false
    private var parts: List<MozcMessages.Segment> = emptyList()   // the pieces of a conversion being chosen, else none
    @Volatile private var showing = false       // our candidates are on the strip
    private var connection: RichInputConnection? = null
    private var ime: LatinIME? = null
    private val handler = Handler(Looper.getMainLooper())
    private val stopToggling = Runnable { command(MozcMessages.Session.STOP_KEY_TOGGLING) }

    /** True while keys are composed by Mozc: HeliBoard's own word composing, capitals and swiping stand back. */
    @JvmStatic
    fun typing(): Boolean = japanese && !plain && MozcEngine.state == MozcEngine.State.READY

    /**
     * True while the language chosen is Japanese and Mozc composes or is about to (ready, being read in, or not
     * yet started): the keyboard does not put a capital on by itself. A capital reaches Mozc as "this word is
     * Latin", so a keyboard shown shifted turned the whole first word into Latin letters (seen on the emulator
     * three times). Asked of the language chosen and not of the keyboard on the screen: HeliBoard decides about
     * the capital BEFORE it puts a keyboard up, so at the first show after a change of language, or after the
     * keyboard's process started, the keyboard on the screen is still the one before (the first mending asked
     * that, and the capital came all the same). Where Mozc is not used (a password, an e-mail or web address on
     * the letters) no field asks for a capital by itself, so nothing is lost there.
     */
    @JvmStatic
    fun noCapitals(): Boolean = chosenIsJapanese() && MozcEngine.state.let {
        it == MozcEngine.State.READY || it == MozcEngine.State.LOADING || it == MozcEngine.State.IDLE
    }

    /** The language chosen now, whatever keyboard is still on the screen; that keyboard's, if it cannot be asked. */
    private fun chosenIsJapanese(): Boolean = runCatching {
        helium314.keyboard.latin.RichInputMethodManager.getInstance().currentSubtypeLocale.language == "ja"
    }.getOrDefault(japanese)

    /** True while a Japanese keyboard is shown, with or without Mozc: nothing is swiped on it. */
    @JvmStatic
    fun shown(): Boolean = japanese

    /** True while Mozc's candidates are on the strip: HeliBoard does not lay its own over them. */
    @JvmStatic
    fun keepsStrip(): Boolean = showing

    /** A keyboard was put on the screen (KeyboardSwitcher). */
    @JvmStatic
    fun keyboardShown(ime: LatinIME, keyboard: Keyboard) {
        try {
            this.ime = ime
            val id = keyboard.mId
            val nowJapanese = id.subtype.locale.language == "ja"
            val nowTwelve = nowJapanese && id.subtype.mainLayoutName == TWELVE
            val nowPlain = id.isPasswordInput || (!nowTwelve && (id.mode == KeyboardMode.EMAIL || id.mode == KeyboardMode.URL))
            if (nowJapanese != japanese || nowTwelve != twelve || nowPlain != plain) {
                leave()
                japanese = nowJapanese; twelve = nowTwelve; plain = nowPlain
                // the other language's suggestions are not this keyboard's: an empty row until Mozc has candidates
                if (japanese && !plain) handler.post { if (japanese && !plain && !showing) runCatching { ime.setNeutralSuggestionStrip() } }
            }
            if (japanese && !plain) MozcEngine.start(ime)
        } catch (t: Throwable) { failed("keyboardShown", t) }
    }

    /** A field took the keyboard (LatinIME): what was being composed elsewhere is not this field's. */
    @JvmStatic
    fun fieldStarted(connection: RichInputConnection) {
        this.connection = connection
        forgetComposition()
        showing = false
    }

    /** The field let go of the keyboard: what was being composed stays as it reads; what was learnt is written. */
    @JvmStatic
    fun fieldFinished(connection: RichInputConnection) {
        this.connection = connection
        if (composing.isNotEmpty()) runCatching { connection.finishComposingText() }
        forgetComposition()
        showing = false
        if (session != 0L) MozcEngine.later(MozcMessages.sync())
    }

    /**
     * A key was pressed (KeyboardActionListenerImpl). True when it was dealt with here; false hands it to HeliBoard.
     */
    @JvmStatic
    fun key(ime: LatinIME, connection: RichInputConnection, code: Int): Boolean {
        if (!japanese || plain) return false
        this.ime = ime; this.connection = connection
        try {
            if (!ready(ime)) return false
            return handle(connection, code)
        } catch (t: Throwable) {
            failed("key", t)
            runCatching { connection.finishComposingText() }
            forgetComposition(); hide()
            return false
        }
    }

    /** Text is about to be put in whole (an emoji, a pasted clip, ".com"): what is being composed goes in first. */
    @JvmStatic
    fun beforeText(connection: RichInputConnection) {
        if (!japanese) return
        this.connection = connection
        try { settle(connection) } catch (t: Throwable) { failed("beforeText", t) }
    }

    /**
     * The field said where its caret is (LatinIME.onUpdateSelection). When that is not where this put it (a touch
     * elsewhere in the text, the app changing its own field), what was being composed stays as it reads and Mozc
     * starts afresh.
     */
    @JvmStatic
    fun selection(connection: RichInputConnection, oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int, spanStart: Int, spanEnd: Int) {
        if (composing.isEmpty() && !showing) return
        this.connection = connection
        try {
            if (composing.isNotEmpty()) {
                if (connection.isBelatedExpectedUpdate(oldStart, newStart, oldEnd, newEnd, spanStart, spanEnd)) return
                connection.finishComposingText()
            } else if (connection.isBelatedExpectedUpdate(oldStart, newStart, oldEnd, newEnd, spanStart, spanEnd)) return
            forgetComposition(); hide()
        } catch (t: Throwable) { failed("selection", t) }
    }

    // ── the 12 keys' flick (PointerTracker) ──

    /** True when the key showing [code] is one of the 12 that a flick turns. */
    @JvmStatic
    fun flickKey(code: Int): Boolean = japanese && twelve && EuFlick.flicks(code)

    private fun slop(width: Int, height: Int) = minOf(width, height) * 2 / 5

    /** A finger came down on the key of the 12 showing [code], which stands at ([x], [y]): its five kana are drawn around it. */
    @JvmStatic
    fun flickDown(code: Int, x: Int, y: Int, width: Int, height: Int) {
        runCatching { FlickGuide.show(code, x, y, width, height) }
    }

    /** The finger moved to ([dx], [dy]) from where it came down. True once that is a flick. */
    @JvmStatic
    fun flickBegun(dx: Int, dy: Int, width: Int, height: Int): Boolean {
        val way = EuFlick.way(0, 0, dx, dy, slop(width, height))
        runCatching { FlickGuide.turn(way) }
        return way != EuFlick.Way.CENTRE
    }

    /** What the key showing [code] gives when the finger was lifted ([dx], [dy]) from where it came down. */
    @JvmStatic
    fun flicked(code: Int, dx: Int, dy: Int, width: Int, height: Int): Int {
        runCatching { FlickGuide.hide() }
        return EuFlick.flick(code, EuFlick.way(0, 0, dx, dy, slop(width, height)))
    }

    /** The finger's press ended some other way (taken by another finger, the keyboard changed). */
    @JvmStatic
    fun flickEnded() {
        runCatching { FlickGuide.hide() }
    }

    // ── inside ──

    private fun failed(where: String, t: Throwable) { Log.w(TAG, "$where: ${t.javaClass.simpleName}: ${t.message}") }

    private fun ready(ime: LatinIME): Boolean {
        when (MozcEngine.state) {
            MozcEngine.State.READY -> return true
            MozcEngine.State.IDLE -> MozcEngine.start(ime)
            MozcEngine.State.LOADING -> { }
            else -> return false
        }
        // the first key after the app starts may come before Mozc stands: better a short wait, once, than letters
        return MozcEngine.await(2500)
    }

    private fun incognito() = Settings.getValues().mIncognitoModeEnabled

    /** A session that holds the request for this layout and this field's privacy, or false. */
    private fun converse(): Boolean {
        if (session == 0L) {
            val made = MozcEngine.eval(MozcMessages.createSession()) ?: return false
            if (!made.ok || made.session == 0L) return false
            session = made.session; asked = null
            MozcEngine.eval(MozcMessages.key(session, MozcMessages.Special.ON))
        }
        val want = (if (twelve) MozcMessages.Table.TOGGLE_FLICK_TO_HIRAGANA else MozcMessages.Table.QWERTY_MOBILE_TO_HIRAGANA) to incognito()
        if (asked != want) {
            MozcEngine.eval(MozcMessages.setRequest(session, want.first, want.second)) ?: return false
            MozcEngine.eval(MozcMessages.session(session, MozcMessages.Session.SWITCH_COMPOSITION_MODE))
            asked = want
        }
        return true
    }

    private fun handle(connection: RichInputConnection, code: Int): Boolean {
        when {
            code == Constants.CODE_SPACE -> {
                if (!converse()) return false
                val a = MozcEngine.eval(MozcMessages.key(session, MozcMessages.Special.SPACE)) ?: return lost(connection)
                if (!a.consumed && a.result == null) { direct(connection, " "); return true }
                show(connection, a); return true
            }
            code == Constants.CODE_ENTER -> {
                if (composing.isEmpty()) { quiet(); return false }
                if (!converse()) return lost(connection)
                show(connection, MozcEngine.eval(MozcMessages.key(session, MozcMessages.Special.ENTER)) ?: return lost(connection))
                return true
            }
            code > 0 -> {
                val sent = JapaneseKeys.sent(code, twelve, composing.isNotEmpty())
                if (sent == null) {
                    settle(connection)
                    direct(connection, String(Character.toChars(code)))
                    return true
                }
                if (!converse()) return false
                val a = MozcEngine.eval(MozcMessages.key(session, sent)) ?: return lost(connection)
                if (!a.consumed && a.result == null && a.composing.isEmpty()) { direct(connection, String(Character.toChars(code))); return true }
                show(connection, a); return true
            }
            code == KeyCode.DELETE -> {
                if (session == 0L && composing.isEmpty()) return false
                if (!converse()) return lost(connection)
                // with nothing being composed Mozc takes back what it learnt from the last choice and leaves the
                // key to the field (its "Revert"): the kanji just chosen and deleted is not learnt as wanted
                val a = MozcEngine.eval(MozcMessages.key(session, MozcMessages.Special.BACKSPACE)) ?: return lost(connection)
                if (!a.consumed) { if (composing.isNotEmpty()) lost(connection) else hide(); return false }
                show(connection, a); return true
            }
            code == KeyCode.ARROW_LEFT || code == KeyCode.ARROW_RIGHT -> {
                if (composing.isEmpty()) { quiet(); return false }
                if (!converse()) return lost(connection)
                // on the 12 keys the right arrow after a kana says "this kana is done": あ, right, あ writes ああ
                if (code == KeyCode.ARROW_RIGHT && toggling) { command(MozcMessages.Session.STOP_KEY_TOGGLING); return true }
                val key = if (code == KeyCode.ARROW_LEFT) MozcMessages.Special.LEFT else MozcMessages.Special.RIGHT
                show(connection, MozcEngine.eval(MozcMessages.key(session, key)) ?: return lost(connection))
                return true
            }
            // keys that change what the keyboard shows and nothing in the text
            code == KeyCode.SHIFT || code == KeyCode.CAPS_LOCK || code == KeyCode.SYMBOL_ALPHA || code == KeyCode.ALPHA
                || code == KeyCode.SYMBOL || code == KeyCode.CTRL || code == KeyCode.ALT || code == KeyCode.FN || code == KeyCode.META -> return false
            else -> { settle(connection); return false }   // anything else may write: what is composed goes in first
        }
    }

    /** A command that is no key (a candidate chosen, the toggling stopped). */
    private fun command(what: MozcMessages.Session, candidate: Int? = null) {
        val connection = connection ?: return
        try {
            if (session == 0L) return
            show(connection, MozcEngine.eval(MozcMessages.session(session, what, candidate)) ?: return, picked = what == MozcMessages.Session.SUBMIT_CANDIDATE)
        } catch (t: Throwable) { failed("command", t) }
    }

    /** What is being composed goes into the text as Mozc has it now (its first reading of it), and is learnt. */
    private fun settle(connection: RichInputConnection) {
        if (composing.isNotEmpty() && session != 0L) {
            val a = MozcEngine.eval(MozcMessages.session(session, MozcMessages.Session.SUBMIT))
            if (a != null) show(connection, a) else { connection.finishComposingText(); forgetComposition() }
        }
        quiet()
    }

    /** Mozc could not be asked: the composing text stays as it reads, the key is HeliBoard's. */
    private fun lost(connection: RichInputConnection): Boolean {
        runCatching { connection.finishComposingText() }
        session = 0L; asked = null
        composing = ""; start = -1; caretInside = false; toggling = false
        handler.removeCallbacks(stopToggling)
        hide()
        return false
    }

    /** Text that is not Mozc's goes straight into the field; Mozc is told the words before it are no longer its. */
    private fun direct(connection: RichInputConnection, text: String) {
        connection.beginBatchEdit()
        connection.commitText(text, 1)
        connection.endBatchEdit()
        quiet()
    }

    /** No candidates left over from the last choice, and Mozc forgets what came before the caret. */
    private fun quiet() {
        if (showing) hide()
        if (session != 0L && composing.isEmpty()) MozcEngine.eval(MozcMessages.session(session, MozcMessages.Session.RESET_CONTEXT))
    }

    /** Mozc drops what it was composing, without learning from it. The field is not touched. */
    private fun forgetComposition() {
        handler.removeCallbacks(stopToggling)
        if (session != 0L && (composing.isNotEmpty() || showing)) {
            // only for a composition: with nothing composed Mozc's Revert takes back what it learnt from the last
            // choice (session.cc, Session::Revert), and a choice made is not unmade by leaving the field
            if (composing.isNotEmpty()) MozcEngine.eval(MozcMessages.session(session, MozcMessages.Session.REVERT))
            MozcEngine.eval(MozcMessages.session(session, MozcMessages.Session.RESET_CONTEXT))
        }
        composing = ""; start = -1; caretInside = false; toggling = false; parts = emptyList()
    }

    /** The keyboard on the screen is no longer the one this was composing on. */
    private fun leave() {
        val connection = connection
        if (composing.isNotEmpty() && connection != null) runCatching { connection.finishComposingText() }
        forgetComposition()
        hide()
        if (session != 0L) MozcEngine.later(MozcMessages.sync())
    }

    /** Puts Mozc's answer on the screen: text for good, the text being composed, the candidates. */
    private fun show(connection: RichInputConnection, a: MozcMessages.Answer, picked: Boolean = false) {
        if (!a.ok) { lost(connection); return }
        a.result?.let { noted(it, a.resultKey, picked) }
        parts = if (a.converting) a.segments else emptyList()
        val text = a.composing
        if (a.result != null || text.isNotEmpty() || composing.isNotEmpty()) {
            connection.beginBatchEdit()
            try {
                // the caret was left inside the composing text: back to its beginning, so that HeliBoard's count of
                // where the caret is stays right through what follows
                if (caretInside && start >= 0) connection.setSelection(start, start)
                caretInside = false
                a.result?.let { connection.commitText(it, 1); composing = "" }
                if (text.isNotEmpty()) {
                    if (composing.isEmpty()) start = connection.expectedSelectionStart
                    connection.setComposingText(marked(a.segments), 1)
                    val caret = JapaneseKeys.caret(text, a.caret)
                    if (caret != text.length && start >= 0) {
                        connection.setSelection(start + caret, start + caret)
                        caretInside = true
                    }
                } else if (composing.isNotEmpty()) {
                    connection.setComposingText("", 1)
                    connection.finishComposingText()
                }
                if (text.isEmpty()) start = -1
                composing = text
            } finally { connection.endBatchEdit() }
        }
        toggling = twelve && a.toggling
        handler.removeCallbacks(stopToggling)
        if (toggling) handler.postDelayed(stopToggling, TOGGLE_MS)
        // while a conversion is being chosen the row stays, if only for its two buttons
        if (a.candidates.isEmpty() && !a.converting) hide() else candidates(a)
    }

    /**
     * A choice went into the text: it is noted for the other devices (JapaneseCarry), unless the field is private.
     * What counts as a choice: a conversion committed (each of its pieces, by its reading), or a candidate pressed.
     * Kana committed as typed is no choice, and a piece that reads as it is written (は, です) says nothing.
     */
    private fun noted(result: String, key: String?, picked: Boolean) {
        try {
            if (incognito() || plain) return
            val was = parts
            val pairs = when {
                was.size > 1 && was.joinToString("") { it.text } == result -> was.map { it.key to it.text }
                (was.isNotEmpty() || picked) && key != null -> listOf(key to result)
                else -> return
            }.filter { it.first != it.second }
            JapaneseCarry.chosen(ime, pairs)
        } catch (t: Throwable) { failed("noted", t) }
    }

    /** The part being converted is made shorter or longer (the two buttons before the candidates). */
    private fun width(longer: Boolean) {
        val connection = connection ?: return
        try {
            if (session == 0L || parts.isEmpty()) return
            val key = if (longer) MozcMessages.Special.RIGHT else MozcMessages.Special.LEFT
            show(connection, MozcEngine.eval(MozcMessages.key(session, key, shift = true)) ?: return)
        } catch (t: Throwable) { failed("width", t) }
    }

    /** The composing text as the field shows it: underlined, the piece the candidates are for on a quiet ground. */
    private fun marked(segments: List<MozcMessages.Segment>): CharSequence {
        val whole = segments.joinToString("") { it.text }
        val out = SpannableString(whole)
        out.setSpan(UnderlineSpan(), 0, whole.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or Spanned.SPAN_COMPOSING)
        var at = 0
        for (s in segments) {
            if (s.focused && s.text.isNotEmpty())
                out.setSpan(BackgroundColorSpan(0x558A8A8A), at, at + s.text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE or Spanned.SPAN_COMPOSING)
            at += s.text.length
        }
        return out
    }

    private fun candidates(a: MozcMessages.Answer) {
        val ime = ime ?: return
        val strip = runCatching { ime.euStrip() }.getOrNull() ?: return
        try {
            val row = JapaneseStrip.row(strip.context, a.candidates, a.focused, if (a.converting) ::width else null) { c -> command(MozcMessages.Session.SUBMIT_CANDIDATE, c.id) }
            showing = false                       // so that the strip takes the row
            strip.setExternalSuggestionView(row, false)
            strip.setToolbarVisibility(false)
            showing = true
        } catch (t: Throwable) { failed("candidates", t); showing = false }
    }

    private fun hide() {
        if (!showing) return
        showing = false
        runCatching { ime?.setNeutralSuggestionStrip() }
    }
}
