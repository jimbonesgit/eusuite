// SPDX-License-Identifier: GPL-3.0-only
// habits_bench: a stand-in with only what the bench asks of the real class (see ../habits_bench.sh)
package com.android.inputmethod.latin;

import com.android.inputmethod.latin.utils.WordInputEventForPersonalization;
import helium314.keyboard.latin.define.DecoderSpecificConstants;
import helium314.keyboard.latin.utils.JniUtils;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/** HeliBoard's BinaryDictionary cut down to asking: the native calls are its own, and so is what is handed to them. */
public final class BinaryDictionary {
    static { JniUtils.loadNativeLibrary(); }
    private static native long openNative(String sourceDir, long dictOffset, long dictSize, boolean isUpdatable);
    private static native long createOnMemoryNative(long formatVersion, String locale, String[] k, String[] v);
    private static native void getHeaderInfoNative(long dict, int[] outHeaderSize, int[] outFormatVersion, ArrayList<int[]> k, ArrayList<int[]> v);
    private static native boolean flushNative(long dict, String filePath);
    private static native boolean needsToRunGCNative(long dict, boolean mindsBlockByGC);
    private static native boolean flushWithGCNative(long dict, String filePath);
    private static native void closeNative(long dict);
    private static native int getFormatVersionNative(long dict);
    private static native int getProbabilityNative(long dict, int[] word);
    private static native int getMaxProbabilityOfExactMatchesNative(long dict, int[] word);
    private static native int getNgramProbabilityNative(long dict, int[][] prev, boolean[] bos, int[] word);
    private static native void getWordPropertyNative(long dict, int[] word, boolean isBeginningOfSentence, int[] outCodePoints, boolean[] outFlags,
            int[] outProbabilityInfo, ArrayList<int[][]> a, ArrayList<boolean[]> b, ArrayList<int[]> c, ArrayList<int[]> d, ArrayList<int[]> e, ArrayList<Integer> f);
    private static native int getNextWordNative(long dict, int token, int[] outCodePoints, boolean[] outIsBeginningOfSentence);
    private static native void getSuggestionsNative(long dict, long proximityInfo, long traverseSession, int[] xCoordinates, int[] yCoordinates, int[] times,
            int[] pointerIds, int[] inputCodePoints, int inputSize, int[] suggestOptions, int[][] prevWordCodePointArrays, boolean[] isBeginningOfSentenceArray,
            int prevWordCount, int[] outputSuggestionCount, int[] outputCodePoints, int[] outputScores, int[] outputIndices, int[] outputTypes,
            int[] outputAutoCommitFirstWordConfidence, float[] inOutWeightOfLangModelVsSpatialModel);
    private static native boolean addUnigramEntryNative(long dict, int[] word, int probability, int[] shortcutTarget, int shortcutProbability,
            boolean isBeginningOfSentence, boolean isNotAWord, boolean isPossiblyOffensive, int timestamp);
    private static native boolean removeUnigramEntryNative(long dict, int[] word);
    private static native boolean addNgramEntryNative(long dict, int[][] prev, boolean[] bos, int[] word, int probability, int timestamp);
    private static native boolean removeNgramEntryNative(long dict, int[][] prev, boolean[] bos, int[] word);
    private static native boolean updateEntriesForWordWithNgramContextNative(long dict, int[][] prev, boolean[] bos, int[] word, boolean isValidWord, int count, int timestamp);
    private static native int updateEntriesForInputEventsNative(long dict, WordInputEventForPersonalization[] inputEvents, int startIndex);
    private static native String getPropertyNative(long dict, String query);
    private static native boolean isCorruptedNative(long dict);
    private static native boolean migrateNative(long dict, String dictFilePath, long newFormatVersion);

    public static final class Info {
        public final String word; public final int score, type;
        public Info(String w, int s, int t) { word = w; score = s; type = t; }
    }

    /** What HeliBoard gives a language that shares the keyboard with another (DictionaryGroup.getWeightForLocale); 1: alone. */
    public float weight = 1f;
    private final long dict;
    private final DicTraverseSession session;

    public BinaryDictionary(String file, Locale locale) {
        final long size = new java.io.File(file).length();
        dict = openNative(file, 0, size, false);
        if (dict == 0) throw new IllegalStateException("cannot open " + file);
        session = new DicTraverseSession(locale, dict, size);
    }

    public int probability(String word) { return getProbabilityNative(dict, word.codePoints().toArray()); }

    /** [before]: the word before, null: none known. An empty [typed] asks for the next word. */
    public ArrayList<Info> suggestions(String typed, int[] xs, int[] ys, String before, long proximityInfo) {
        final int[] code = typed.codePoints().toArray();
        Arrays.fill(session.mInputCodePoints, -1);
        System.arraycopy(code, 0, session.mInputCodePoints, 0, code.length);
        final int n = DecoderSpecificConstants.DICTIONARY_MAX_WORD_LENGTH;
        final int[] x = Arrays.copyOf(xs, n), y = Arrays.copyOf(ys, n);
        session.mPrevWordCodePointArrays[0] = before == null ? new int[0] : before.codePoints().toArray();
        session.mIsBeginningOfSentenceArray[0] = false;
        session.mNativeSuggestOptions.setUseFullEditDistance(false);
        session.mNativeSuggestOptions.setIsGesture(false);
        session.mNativeSuggestOptions.setBlockOffensiveWords(true);
        session.mNativeSuggestOptions.setWeightForLocale(weight);
        session.mInputOutputWeightOfLangModelVsSpatialModel[0] = -1f;
        getSuggestionsNative(dict, proximityInfo, session.getSession(), x, y, new int[n], new int[n], session.mInputCodePoints, code.length,
                session.mNativeSuggestOptions.getOptions(), session.mPrevWordCodePointArrays, session.mIsBeginningOfSentenceArray, before == null ? 0 : 1,
                session.mOutputSuggestionCount, session.mOutputCodePoints, session.mOutputScores, session.mSpaceIndices, session.mOutputTypes,
                session.mOutputAutoCommitFirstWordConfidence, session.mInputOutputWeightOfLangModelVsSpatialModel);
        final ArrayList<Info> out = new ArrayList<>();
        for (int j = 0; j < session.mOutputSuggestionCount[0]; j++) {
            int len = 0;
            while (len < n && session.mOutputCodePoints[j * n + len] != 0) len++;
            if (len > 0) out.add(new Info(new String(session.mOutputCodePoints, j * n, len), session.mOutputScores[j], session.mOutputTypes[j]));
        }
        return out;
    }

    /** Every word of the dictionary. */
    public ArrayList<String> words() {
        final ArrayList<String> out = new ArrayList<>();
        int token = 0;
        do {
            final int[] code = new int[DecoderSpecificConstants.DICTIONARY_MAX_WORD_LENGTH];
            token = getNextWordNative(dict, token, code, new boolean[1]);
            int len = 0;
            while (len < code.length && code[len] != 0) len++;
            if (len > 0) out.add(new String(code, 0, len));
        } while (token != 0);
        return out;
    }
}
