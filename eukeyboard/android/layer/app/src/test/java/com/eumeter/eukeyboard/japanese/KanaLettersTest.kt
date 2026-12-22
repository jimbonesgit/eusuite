// SPDX-License-Identifier: GPL-3.0-only
package com.eumeter.eukeyboard.japanese

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A reading as the letters that type it. The two pairs of strings are the very ones tests/mozc/kana_by_letters.txt
 * types into Mozc itself (tests/mozc_desk.sh), which turns these letters back into these kana.
 */
class KanaLettersTest {
    @Test fun `every kana has its letters, one kana at a time`() {
        assertEquals("あいうえおかきくけこがぎぐげごさしすせそざじずぜぞたちつてとだぢづでどなにぬねのはひふへほばびぶべぼぱぴぷぺぽまみむめもやゆよらりるれろわをんぁぃぅぇぉゃゅょっゎゔー", KanaLetters.ALL)
        assertEquals(
            "aiueokakikukekogagigugegosasisusesozazizuzezotatitutetodadidudedonaninunenohahihuhehobabibubebopapipupepomamimumemoyayuyorarirurerowawonnxaxixuxexoxyaxyuxyoxtuxwavu-",
            KanaLetters.of(KanaLetters.ALL))
    }

    @Test fun `kana that could run together are typed apart`() {
        assertEquals("honnyanoannnainihakonnnitihatokixyanndexi-gaarimasitayoxtukaitisennenn",
            KanaLetters.of("ほんやのあんないにはこんにちはときゃんでぃーがありましたよっかいちせんえん"))
        assertEquals("koka", KanaLetters.of("こか"))
    }

    @Test fun `what is not a reading has no letters`() {
        for (no in listOf("", "日本", "コカ", "abc", "こ か", "だい2かい", "こか。", "ゐ"))
            assertNull(no, KanaLetters.of(no))
    }
}
