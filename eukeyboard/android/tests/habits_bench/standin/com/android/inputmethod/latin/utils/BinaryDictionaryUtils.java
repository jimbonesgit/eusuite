// SPDX-License-Identifier: GPL-3.0-only
// habits_bench: a stand-in with only what the bench asks of the real class (see ../habits_bench.sh)
package com.android.inputmethod.latin.utils;
import helium314.keyboard.latin.utils.JniUtils;
public final class BinaryDictionaryUtils {
    static { JniUtils.loadNativeLibrary(); }
    private static native boolean createEmptyDictFileNative(String filePath, long dictVersion, String locale, String[] keys, String[] values);
    private static native float calcNormalizedScoreNative(int[] before, int[] after, int score);
    private static native int setCurrentTimeForTestNative(int currentTime);
    public static float calcNormalizedScore(String before, String after, int score) {
        return calcNormalizedScoreNative(before.codePoints().toArray(), after.codePoints().toArray(), score);
    }
}
