// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

/**
 * What the keyboard says to Mozc and what it reads of the answer, in Mozc's own protocol
 * (src/protocol/commands.proto and candidate_window.proto at the pinned commit; the field numbers below are theirs).
 * Every exchange is one `Command { input = 1; output = 2 }`. Pure Kotlin; tested against bytes made by the
 * protocol-buffer compiler from those files.
 */
object MozcMessages {
    // Input.CommandType
    private const val CREATE_SESSION = 1
    private const val DELETE_SESSION = 2
    private const val SEND_KEY = 3
    private const val SEND_COMMAND = 5
    private const val GET_CONFIG = 6
    private const val SET_CONFIG = 7
    private const val SET_REQUEST = 17
    private const val SYNC_DATA = 8
    private const val CLEAR_USER_HISTORY = 11
    private const val CLEAR_USER_PREDICTION = 12

    /** KeyEvent.SpecialKey: the keys that are not a character. */
    enum class Special(val number: Int) {
        ON(2), SPACE(4), ENTER(5), LEFT(6), RIGHT(7), BACKSPACE(12), VIRTUAL_LEFT(72), VIRTUAL_RIGHT(73), VIRTUAL_ENTER(74)
    }

    /** SessionCommand.CommandType */
    enum class Session(val number: Int) {
        REVERT(1), SUBMIT(2), SUBMIT_CANDIDATE(7), RESET_CONTEXT(10), SWITCH_COMPOSITION_MODE(5), UNDO_OR_REWIND(14), STOP_KEY_TOGGLING(25)
    }

    /** Request.SpecialRomanjiTable: which of Mozc's tables turns keys into kana. */
    enum class Table(val number: Int) { QWERTY_MOBILE_TO_HIRAGANA(20), TOGGLE_FLICK_TO_HIRAGANA(16) }

    private const val HIRAGANA = 1                 // CompositionMode
    private const val SHIFT = 4                    // KeyEvent.ModifierKey
    private const val NO_LANGUAGE_AWARE_INPUT = 1  // Request.LanguageAwareInputBehavior

    private fun command(input: ProtoWriter): ByteArray = ProtoWriter().message(1, input).toBytes()
    private fun input(type: Int, session: Long?): ProtoWriter =
        ProtoWriter().number(1, type).also { if (session != null) it.number(2, session) }

    fun createSession(): ByteArray = command(input(CREATE_SESSION, null))
    fun deleteSession(session: Long): ByteArray = command(input(DELETE_SESSION, session))

    /**
     * What Mozc calls the mobile request (request/request_test_util.cc FillMobileRequest), with the table for the
     * layout in use. [incognito]: nothing typed is learnt or kept (Request.is_incognito_mode), for an incognito field.
     */
    fun setRequest(session: Long, table: Table, incognito: Boolean): ByteArray = command(
        input(SET_REQUEST, session).message(9, ProtoWriter()
            .flag(1, true)                      // zero_query_suggestion
            .flag(2, true)                      // mixed_conversion
            .number(4, table.number)            // special_romanji_table
            .number(6, 0)                       // space_on_alphanumeric: SPACE_OR_CONVERT_KEEPING_COMPOSITION
            .flag(8, false)                     // update_input_mode_from_surrounding_text
            .flag(9, true)                      // kana_modifier_insensitive_conversion
            .flag(10, true)                     // auto_partial_suggestion
            .number(14, NO_LANGUAGE_AWARE_INPUT)
            .flag(23, incognito)))                // is_incognito_mode

    fun key(session: Long, codePoint: Int): ByteArray =
        command(input(SEND_KEY, session).message(3, ProtoWriter().number(1, codePoint)))
    /** [shift]: with Shift held (KeyEvent.modifier_keys: SHIFT), which in a phone's keymap changes the length of the part being converted. */
    fun key(session: Long, special: Special, shift: Boolean = false): ByteArray =
        command(input(SEND_KEY, session).message(3, ProtoWriter().number(3, special.number).also { if (shift) it.number(4, SHIFT) }))

    /** [candidate] only for SUBMIT_CANDIDATE: the id Mozc gave the candidate. */
    fun session(session: Long, what: Session, candidate: Int? = null): ByteArray = command(
        input(SEND_COMMAND, session).message(4, ProtoWriter().number(1, what.number).also {
            if (candidate != null) it.number(2, candidate)
            if (what == Session.SWITCH_COMPOSITION_MODE) it.number(3, HIRAGANA)
        }))

    /** Mozc's settings as it holds them (the answer's [Answer.config]). */
    fun getConfig(): ByteArray = command(input(GET_CONFIG, null))

    /**
     * Mozc's settings for a phone: [held] (what [getConfig] answered) with the phone's keys (Config.session_keymap:
     * MOBILE), no "press 1 to 9 to choose" (selection_shortcut: NO_SHORTCUT) and no usage statistics
     * (general_config.upload_usage_stats: false; there is no network to send them over either). Written after
     * [held], because in this wire form a field written again replaces the one before it: the rest stays as held.
     */
    fun setConfig(held: ByteArray): ByteArray {
        val ours = ProtoWriter().message(1, ProtoWriter().flag(6, false)).number(41, 4).number(52, 0).toBytes()
        return command(input(SET_CONFIG, null).bytes(5, held + ours))
    }

    /** Mozc writes what it has learnt to its files now. */
    fun sync(): ByteArray = command(input(SYNC_DATA, null))
    /** Mozc forgets everything it has learnt from what was typed and chosen. */
    fun clearHistory(): ByteArray = command(input(CLEAR_USER_HISTORY, null))
    fun clearPrediction(): ByteArray = command(input(CLEAR_USER_PREDICTION, null))

    /** One piece of the text being composed; [focused] is the piece the candidates are for. */
    data class Segment(val text: String, val focused: Boolean, /** What was typed for this piece: its reading. */ val key: String = "")
    data class Candidate(val id: Int, val text: String)
    data class Answer(
        val session: Long = 0,
        val ok: Boolean = true,
        /** False when Mozc had no use for the key: the keyboard then does what it would have done without Mozc. */
        val consumed: Boolean = false,
        /** Text to put into the field for good, or null. */
        val result: String? = null,
        /** What was typed for [result]: its reading (Result.key), when Mozc says. */
        val resultKey: String? = null,
        val segments: List<Segment> = emptyList(),
        /** Where the caret stands in the composing text, in characters. */
        val caret: Int = 0,
        val candidates: List<Candidate> = emptyList(),
        /** The place in [candidates] of the one in use, or -1. */
        val focused: Int = -1,
        /** True while the last key pressed again would turn the kana over (あ, then い): the 12 keys. */
        val toggling: Boolean = false,
        /** Mozc's settings, when they were asked for. */
        val config: ByteArray? = null
    ) {
        val composing: String get() = segments.joinToString("") { it.text }
        /** True while a conversion is being chosen: one piece is the one the candidates are for. */
        val converting: Boolean get() = segments.any { it.focused }
    }

    /** Reads a whole `Command` as Mozc gave it back. */
    @Throws(ProtoReader.Malformed::class)
    fun answer(bytes: ByteArray): Answer {
        val command = ProtoReader(bytes)
        while (command.next()) {
            if (command.field == 2) return output(command.message()) else command.skip()
        }
        return Answer(ok = false)
    }

    private fun output(r: ProtoReader): Answer {
        var session = 0L; var ok = true; var consumed = false; var result: String? = null; var resultKey: String? = null
        val segments = ArrayList<Segment>(); var caret = 0
        val candidates = ArrayList<Candidate>(); var focused = -1; var toggling = false; var config: ByteArray? = null
        while (r.next()) when (r.field) {
            1 -> session = r.number()
            3 -> consumed = r.flag()
            4 -> { // Result { type = 1 (STRING = 1); value = 2; key = 3 }
                val m = r.message(); var type = 0; var value = ""; var key: String? = null
                while (m.next()) when (m.field) { 1 -> type = m.number().toInt(); 2 -> value = m.text(); 3 -> key = m.text(); else -> m.skip() }
                if (type == 1) { result = value; resultKey = key }
            }
            5 -> { // Preedit { cursor = 1; group Segment = 2 { annotation = 3 (HIGHLIGHT = 2); value = 4; key = 6 }; is_toggleable = 4 }
                val m = r.message()
                while (m.next()) when (m.field) {
                    1 -> caret = m.number().toInt()
                    4 -> toggling = m.flag()
                    2 -> {
                        val g = m.group(); var annotation = 0; var value = ""; var key = ""
                        while (g.next()) when (g.field) { 3 -> annotation = g.number().toInt(); 4 -> value = g.text(); 6 -> key = g.text(); else -> g.skip() }
                        segments.add(Segment(value, annotation == 2, key))
                    }
                    else -> m.skip()
                }
            }
            9 -> config = r.bytes()
            11 -> ok = r.number() == 0L   // error_code: SESSION_SUCCESS = 0
            14 -> { // CandidateList { focused_index = 1; candidates = 2 { id = 1; value = 4 } }
                val m = r.message(); var hasFocus = false; var index = 0
                while (m.next()) when (m.field) {
                    1 -> { index = m.number().toInt(); hasFocus = true }
                    2 -> {
                        val c = m.message(); var id = 0; var value = ""
                        while (c.next()) when (c.field) { 1 -> id = c.number().toInt(); 4 -> value = c.text(); else -> c.skip() }
                        if (value.isNotEmpty()) candidates.add(Candidate(id, value))
                    }
                    else -> m.skip()
                }
                if (hasFocus) focused = index
            }
            else -> r.skip()
        }
        return Answer(session, ok, consumed, result, resultKey, segments, caret, candidates, focused, toggling, config)
    }
}
