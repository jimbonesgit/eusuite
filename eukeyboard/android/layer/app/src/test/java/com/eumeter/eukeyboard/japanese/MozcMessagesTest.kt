// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The keyboard's own writing and reading of Mozc's messages, against bytes made by the protocol-buffer compiler
 * (protoc --encode=mozc.commands.Command, from Mozc's commands.proto at the pinned commit) out of the text written
 * beside each. Made-up words only.
 */
class MozcMessagesTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    private fun bytes(hex: String) = ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    @Test fun `a session is asked for and ended`() {
        // input { type: CREATE_SESSION }
        assertEquals("0a020801", hex(MozcMessages.createSession()))
        // input { type: DELETE_SESSION id: 1234567890123 }
        assertEquals("0a09080210cb89ec8ff723", hex(MozcMessages.deleteSession(1234567890123L)))
    }

    @Test fun `the phone's request names the table and says when nothing may be learnt`() {
        // input { type: SET_REQUEST id: 7 request { zero_query_suggestion: true mixed_conversion: true
        //   special_romanji_table: QWERTY_MOBILE_TO_HIRAGANA space_on_alphanumeric: SPACE_OR_CONVERT_KEEPING_COMPOSITION
        //   update_input_mode_from_surrounding_text: false kana_modifier_insensitive_conversion: true
        //   auto_partial_suggestion: true language_aware_input: NO_LANGUAGE_AWARE_INPUT is_incognito_mode: true } }
        assertEquals("0a19081110074a1308011001201430004000480150017001b80101",
            hex(MozcMessages.setRequest(7, MozcMessages.Table.QWERTY_MOBILE_TO_HIRAGANA, incognito = true)))
        val open = hex(MozcMessages.setRequest(7, MozcMessages.Table.TOGGLE_FLICK_TO_HIRAGANA, incognito = false))
        assertTrue(open.endsWith("b80100"))      // is_incognito_mode: false
        assertTrue(open.contains("2010"))        // special_romanji_table: TOGGLE_FLICK_TO_HIRAGANA (16)
    }

    @Test fun `a key, a key that is no character, a candidate chosen, the mode`() {
        // input { type: SEND_KEY id: 7 key { key_code: 110 } }
        assertEquals("0a08080310071a02086e", hex(MozcMessages.key(7, 'n'.code)))
        // input { type: SEND_KEY id: 7 key { special_key: BACKSPACE } }
        assertEquals("0a08080310071a02180c", hex(MozcMessages.key(7, MozcMessages.Special.BACKSPACE)))
        // input { type: SEND_COMMAND id: 7 command { type: SUBMIT_CANDIDATE id: -3 } }
        assertEquals("0a1308051007220d080710fdffffffffffffffff01", hex(MozcMessages.session(7, MozcMessages.Session.SUBMIT_CANDIDATE, -3)))
        // input { type: SEND_COMMAND id: 7 command { type: SWITCH_COMPOSITION_MODE composition_mode: HIRAGANA } }
        assertEquals("0a0a08051007220408051801", hex(MozcMessages.session(7, MozcMessages.Session.SWITCH_COMPOSITION_MODE)))
    }

    // input { type: SEND_KEY id: 7 key { special_key: SPACE } }
    // output { id: 7 mode: HIRAGANA consumed: true result { type: STRING value: "今日は" key: "きょうは" }
    //   preedit { cursor: 5 Segment { annotation: HIGHLIGHT value: "いい" value_length: 2 key: "いい" }
    //             Segment { annotation: UNDERLINE value: "天気" value_length: 2 } highlighted_position: 0 }
    //   candidate_window { focused_index: 1 size: 2 Candidate { index: 0 value: "いい" id: 0 }
    //                      Candidate { index: 1 value: "良い" id: 1 annotation { description: "x" } } position: 0 }
    //   error_code: SESSION_SUCCESS status { activated: true mode: HIRAGANA }
    //   all_candidate_words { focused_index: 1 candidates { id: 0 index: 0 value: "いい" }
    //     candidates { id: 1 index: 1 key: "いい" value: "良い" annotation { description: "x" } }
    //     candidates { id: -2 index: 2 value: "イイ" } category: CONVERSION } }
    private val whole = "0a08080310071a02180412c401080710011801221b08011209e4bb8ae697a5e381af1a0ce3818de38287e38186e381af" +
        "2a2808051318022206e38184e3818428023206e38184e38184141318012206e5a4a9e6b09728021418003227080110021b20002a06e3" +
        "8184e3818448001c1b20012a06e889afe381843a031a017848011c300058006a040801100172440801120c080010002206e38184e381" +
        "841219080110011a06e38184e381842206e889afe381842a031a0178121508feffffffffffffffff0110022206e382a4e382a41800"

    @Test fun `the part being converted is made longer with Shift held`() {
        // input { type: SEND_KEY id: 7 key { special_key: RIGHT modifier_keys: SHIFT } }
        assertEquals("0a0a080310071a0418072004", hex(MozcMessages.key(7, MozcMessages.Special.RIGHT, shift = true)))
        // and without Shift nothing of it is written
        assertEquals("0a08080310071a021807", hex(MozcMessages.key(7, MozcMessages.Special.RIGHT)))
    }

    @Test fun `an answer is read whole, past everything the keyboard has no use for`() {
        val a = MozcMessages.answer(bytes(whole))
        assertEquals(7L, a.session)
        assertTrue(a.ok); assertTrue(a.consumed)
        assertEquals("今日は", a.result)
        assertEquals("きょうは", a.resultKey)
        assertEquals(listOf(MozcMessages.Segment("いい", true, "いい"), MozcMessages.Segment("天気", false)), a.segments)
        assertTrue(a.converting)
        assertEquals("いい天気", a.composing)
        assertEquals(5, a.caret)
        assertEquals(listOf(MozcMessages.Candidate(0, "いい"), MozcMessages.Candidate(1, "良い"), MozcMessages.Candidate(-2, "イイ")), a.candidates)
        assertEquals(1, a.focused)
    }

    @Test fun `Mozc's settings are asked for and given back with a phone's keys`() {
        // input { type: GET_CONFIG }
        assertEquals("0a020806", hex(MozcMessages.getConfig()))
        // output { id: 3 config { general_config { config_version: 1 upload_usage_stats: true } session_keymap: MSIME
        //   use_emoji_conversion: true } preedit { cursor: 1 Segment { annotation: UNDERLINE value: "あ" value_length: 1 }
        //   is_toggleable: true } }
        val a = MozcMessages.answer(bytes("122108032a0f08011318012203e3818228011420014a0c0a0408013001c80202c80501"))
        assertEquals("0a0408013001c80202c80501", hex(a.config!!))
        assertTrue(a.toggling); assertEquals("あ", a.composing); assertEquals(1, a.caret)
        // what is sent back: the settings as held, then ours. The protocol-buffer compiler reads these very bytes as
        // input { type: SET_CONFIG config { general_config { config_version: 1 upload_usage_stats: false }
        //   session_keymap: MOBILE selection_shortcut: NO_SHORTCUT use_emoji_conversion: true } }
        assertEquals("0a1a08072a160a0408013001c80202c805010a023000c80204a00300", hex(MozcMessages.setConfig(a.config!!)))
        // and with nothing held, ours alone
        assertEquals("0a0e08072a0a0a023000c80204a00300", hex(MozcMessages.setConfig(ByteArray(0))))
    }

    @Test fun `an answer with nothing in it is nothing`() {
        // input { type: CREATE_SESSION }  (no output at all)
        val none = MozcMessages.answer(bytes("0a020801"))
        assertFalse(none.ok); assertNull(none.result); assertTrue(none.candidates.isEmpty())
        // output { id: 9 }
        val bare = MozcMessages.answer(bytes("0a02080112020809"))
        assertEquals(9L, bare.session); assertTrue(bare.ok); assertFalse(bare.consumed)
        assertNull(bare.result); assertEquals("", bare.composing); assertEquals(-1, bare.focused)
        assertFalse(bare.toggling); assertNull(bare.config)
    }

    @Test fun `bytes cut short are refused, never read past their end`() {
        val full = bytes(whole)
        var refused = 0
        for (n in 1 until full.size) {
            try { MozcMessages.answer(full.copyOf(n)) } catch (e: ProtoReader.Malformed) { refused++ }
        }
        // cut inside a field: refused. Cut exactly between two fields of the outer message it would read as a
        // shorter message, which only happens at the one boundary between input and output.
        assertTrue("refused $refused of ${full.size - 1}", refused >= full.size - 3)
        try { MozcMessages.answer(bytes("12050a03ffffff")); fail("a length past the end was read") } catch (e: ProtoReader.Malformed) { }
        try { MozcMessages.answer(bytes("12032a011c")); fail("a group end by itself was read") } catch (e: ProtoReader.Malformed) { }
    }
}
