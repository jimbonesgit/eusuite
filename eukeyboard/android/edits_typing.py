"""eukeyboard: the named edits for four plain rules of correcting (Jim, 2026-12-28, from typing on his phone;
docs/TESTING_2026-12-28.md T5, T8, T13, T16; docs/EUKEYBOARD.md §27).

Called by apply.py after edits_mistakes.py (two of the anchors are lines that file writes):

    import edits_typing; edits_typing.edits(edit, must, J)

The rules are files of ours, layer/.../typing/EuCorrect.kt (no Android in it, tested on the JVM) and EuTyping.kt (the
keyboard's side). The edits below are the lines of HeliBoard's that ask them.
"""


def edits(edit, must, J):
    IL = J + "latin/inputlogic/InputLogic.java"
    S = J + "latin/Suggest.kt"
    L = J + "latin/LatinIME.java"
    T = "com.eumeter.eukeyboard.typing.EuTyping"
    C = "com.eumeter.eukeyboard.typing.EuCorrect"

    # ── T5, T13: "dont" is "don't", "thisbis" is "this is" ──
    # Asked after HeliBoard's own decision and before the person's own pairs (edits_mistakes.py), under the same
    # "may a correction happen here at all" that the pairs are given.
    edit(S, "a missing apostrophe and a letter typed for the space are put right",
         "        val hasAutoCorrection = com.eumeter.eukeyboard.words.EuMistakes.place(suggestionsContainer, typedWordString, capitalizedTypedWord,\n"
         "            mDictionaryFacilitator.currentLocale, euOwnAutoCorrection,\n",
         f"        val euAutoCorrection = {T}.place(suggestionsContainer, typedWordString, euOwnAutoCorrection, // eukeyboard\n"
         "            isCorrectionEnabled && wordComposer.isComposingWord && !wordComposer.isResumed && !wordComposer.hasDigits()\n"
         "                && !(wordComposer.isMostlyCaps && !wordComposer.isAllUpperCase) && trailingSingleQuotesCount == 0\n"
         "                && mDictionaryFacilitator.hasAtLeastOneInitializedMainDictionary(),\n"
         "            typedWordFirstOccurrenceWordInfo != null || mDictionaryFacilitator.isValidSpellingWord(typedWordString)\n"
         "                || mDictionaryFacilitator.isValidSpellingWord(typedWordString.lowercase(mDictionaryFacilitator.currentLocale)),\n"
         "            keyboard, mDictionaryFacilitator.currentLocale,\n"
         "            { mDictionaryFacilitator.isValidSpellingWord(it) || mDictionaryFacilitator.isValidSpellingWord(it.lowercase(mDictionaryFacilitator.currentLocale)) },\n"
         "            { part -> mDictionaryFacilitator.getSuggestionResults(com.eumeter.eukeyboard.typing.EuTyping.data(part, keyboard, wordComposer), ngramContext, keyboard,\n"
         "                settingsValuesForSuggestion, SESSION_ID_TYPING, inputStyleIfNotPrediction).firstOrNull()\n"
         "                ?.takeIf { AutoCorrectionUtils.suggestionExceedsThreshold(it, part, mAutoCorrectionThreshold) }?.mWord })\n"
         "        val hasAutoCorrection = com.eumeter.eukeyboard.words.EuMistakes.place(suggestionsContainer, typedWordString, capitalizedTypedWord,\n"
         "            mDictionaryFacilitator.currentLocale, euAutoCorrection,\n")

    # ── T16: back on a word the keyboard corrected, the strip offers what was really typed, and words near THAT ──
    must(IL, "a word gone back into is still marked as resumed",
         "        mWordComposer.setComposingWord(codePoints, mLatinIME.getCoordinatesForCurrentKeyboard(codePoints));\n")
    edit(S, "the word under the caret was written by the keyboard: what was really typed is looked up",
         "        val resultsArePredictions = !wordComposer.isComposingWord\n",
         "        val resultsArePredictions = !wordComposer.isComposingWord\n"
         f"        val euReally = {T}.really(wordComposer) // eukeyboard\n")
    edit(S, "and the engine is asked about that",
         "com.eumeter.eukeyboard.words.EuHabits.touches(wordComposer.composedDataSnapshot, keyboard) {",
         f"com.eumeter.eukeyboard.words.EuHabits.touches({T}.data(euReally, keyboard, wordComposer), keyboard) {{")
    edit(S, "it stands first on the strip, word for word",
         "        if (typedWordString.isNotEmpty()) {\n            suggestionsContainer.add(0, typedWordInfo)\n",
         f"        {T}.first(suggestionsContainer, euReally) // eukeyboard\n"
         "        if (typedWordString.isNotEmpty()) {\n            suggestionsContainer.add(0, typedWordInfo)\n")
    # HeliBoard shows the words it kept on the corrected word itself (a span in the text) when it has them, without
    # asking Suggest: for a word the keyboard corrected, Suggest is asked
    edit(IL, "a corrected word gone back into asks for suggestions afresh",
         "        if (suggestions.size() <= 1) {\n",
         f"        if (suggestions.size() <= 1 || {T}.back.typed(typedWordString) != null) {{ // eukeyboard\n")
    edit(L, "another field: nothing typed in the last one is remembered",
         "        com.eumeter.eukeyboard.japanese.EuJapanese.fieldStarted(mInputLogic.mConnection); // eukeyboard\n",
         "        com.eumeter.eukeyboard.japanese.EuJapanese.fieldStarted(mInputLogic.mConnection); // eukeyboard\n"
         f"        if (!restarting) {T}.back.clear(); // eukeyboard\n")

    # ── T8: every sign that is no letter ends the word as a space does ──
    must(IL, "the signs HeliBoard takes for separators still correct the word before them",
         "                commitCurrentAutoCorrection(settingsValues, separator, handler);\n                inputTransaction.setDidAutoCorrect();\n")
    edit(IL, "a sign that is no separator of HeliBoard's corrects the word before it too",
         "            handleSeparatorEvent(event, inputTransaction, handler);\n"
         "            addToHistoryIfEmoji(StringUtils.newSingleCodePointString(codePoint), sv);\n"
         "        } else {\n",
         "            handleSeparatorEvent(event, inputTransaction, handler);\n"
         "            addToHistoryIfEmoji(StringUtils.newSingleCodePointString(codePoint), sv);\n"
         "        } else {\n"
         "            if (mWordComposer.isComposingWord() && !mWordComposer.isCursorFrontOrMiddleOfComposingWord() // eukeyboard\n"
         "                    && sv.mAutoCorrectEnabled && !isInlineEmojiSearchAction()\n"
         f"                    && {C}.endsWord(codePoint, sv.isWordSeparator(codePoint), sv.isWordCodePoint(codePoint))) {{\n"
         "                commitCurrentAutoCorrection(sv, StringUtils.newSingleCodePointString(codePoint), handler);\n"
         "                inputTransaction.setDidAutoCorrect();\n"
         "            }\n")

    # ── T11 (Jim, 2026-12-28: "hyphenated words are not checked: check the whole and each part"): the spell
    # checker (the red line under a word in an app) took "blue-green" for a mistake when the whole is in no
    # dictionary. The whole first, as before; then each part. Typing is EuTyping.place, above. ──
    edit(J + "latin/spellcheck/AndroidWordLevelSpellCheckerSession.kt", "a word with hyphens is right when each part is",
         "            // Handle normal words.\n            if (isInDictForAnyCapitalization(text, capitalizeType)) {\n",
         "            // Handle normal words.\n            if (isInDictForAnyCapitalization(text, capitalizeType)\n"
         "                || (text.contains('-') && text.split('-').all { it.isNotEmpty() && isInDictForAnyCapitalization(it, StringUtils.getCapitalizationType(it)) })) { // eukeyboard\n")

    # ── T7 (Jim, 2026-12-28: "a suggestion that you're like yes always this typo please fix to that"): a held word
    # that is not what was typed shows a sign at its end; pressed, that correction is made every time
    # (words/EuStrip.kt alwaysSign, MistakeStore.always). ──
    SV = J + "latin/suggestions/SuggestionStripView.kt"
    edit(SV, "a held suggestion shows the sign for 'always correct to this'",
         "            com.eumeter.eukeyboard.words.EuStrip.held(wordView, w) // eukeyboard\n",
         "            com.eumeter.eukeyboard.words.EuStrip.held(wordView, w) // eukeyboard\n"
         "            com.eumeter.eukeyboard.words.EuStrip.alwaysSign(this, wordView, suggestedWords, if (::listener.isInitialized) listener else null) // eukeyboard\n")
    edit(SV, "and a press on that sign is ours",
         "                if (com.eumeter.eukeyboard.words.EuStrip.drag(motionEvent, this, true, { removeSuggestion(it) }, {})) return@setOnTouchListener true // eukeyboard\n",
         "                if (com.eumeter.eukeyboard.words.EuStrip.drag(motionEvent, this, true, { removeSuggestion(it) }, {})) return@setOnTouchListener true // eukeyboard\n"
         "                if (com.eumeter.eukeyboard.words.EuStrip.alwaysTouch(wordView, motionEvent)) return@setOnTouchListener true // eukeyboard\n")
