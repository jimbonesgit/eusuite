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
         "            typedWordFirstOccurrenceWordInfo?.mSourceDict?.mDictType == Dictionary.TYPE_USER_HISTORY && !mDictionaryFacilitator.isValidSpellingWord(typedWordString)\n"
         "                && !mDictionaryFacilitator.isValidSpellingWord(typedWordString.lowercase(mDictionaryFacilitator.currentLocale)),\n"
         "            typedWordString.drop(1).any { it.isUpperCase() } || typedWordString.firstOrNull()?.isUpperCase() == true && !wordComposer.wasAutoCapitalized(),\n"
         "            mAutoCorrectionThreshold, mDictionaryFacilitator.currentLocale, (mDictionaryFacilitator as? DictionaryFacilitatorImpl)?.euLocales().orEmpty(),\n"
         "            { (mDictionaryFacilitator as? DictionaryFacilitatorImpl)?.euOften(it) ?: -1 },\n"
         "            keyboard, { (mDictionaryFacilitator as? DictionaryFacilitatorImpl)?.euMain(it) == true },\n"
         "            { mDictionaryFacilitator.isValidSpellingWord(it) || mDictionaryFacilitator.isValidSpellingWord(it.lowercase(mDictionaryFacilitator.currentLocale)) },\n"
         "            { part -> mDictionaryFacilitator.getSuggestionResults(com.eumeter.eukeyboard.typing.EuTyping.data(part, keyboard, wordComposer), ngramContext, keyboard,\n"
         "                settingsValuesForSuggestion, SESSION_ID_TYPING, inputStyleIfNotPrediction).firstOrNull()\n"
         "                ?.takeIf { AutoCorrectionUtils.suggestionExceedsThreshold(it, part, mAutoCorrectionThreshold) }?.mWord })\n"
         "        val hasAutoCorrection = com.eumeter.eukeyboard.words.EuMistakes.place(suggestionsContainer, typedWordString, capitalizedTypedWord,\n"
         "            mDictionaryFacilitator.currentLocale, euAutoCorrection,\n")

    edit(J + "latin/DictionaryFacilitatorImpl.kt", "the dictionary of the language being typed can be asked alone",
         "    private fun isBlacklisted(word: String): Boolean = dictionaryGroups.any { it.isBlacklisted(word) }\n",
         "    private fun isBlacklisted(word: String): Boolean = dictionaryGroups.any { it.isBlacklisted(word) }\n\n"
         "    /** eukeyboard: the main dictionary of the language being typed has [word] (not the history, not another language). */\n"
         "    fun euMain(word: String): Boolean = isValidWord(word, arrayOf(Dictionary.TYPE_MAIN), currentlyPreferredDictionaryGroup)\n\n"
         "    /** eukeyboard: how common [word] is in the dictionaries in use (0 to 255), below 0: in none; a word of the person's counts as a common one. */\n"
         "    fun euOften(word: String): Int = dictionaryGroups.maxOf { g -> val main = g.getDict(Dictionary.TYPE_MAIN)\n"
         "        maxOf(main?.getFrequency(word) ?: -1, main?.getFrequency(word.lowercase(g.locale)) ?: -1) }.let { if (it < 0 && isValidSpellingWord(word)) 100 else it }\n\n"
         "    fun euLocales(): List<Locale> = dictionaryGroups.map { it.locale }\n")

    # ── T66 (Jim, 2027-01-01): a letter hit for the space was put right at the desk and not in his typing. HeliBoard's
    # engine only looks for two words in one where its language has the full weight (typing_traversal.h, 0.99), and
    # HeliBoard gave two dictionaries on one keyboard 0.85 to 0.925 each as long as neither was ahead: English and
    # French, and English (Canada), which reads two since T15, never had it, and searched a third as far for every
    # slip. The language being typed has its full weight, and so has each of two that are level or the same language. ──
    edit(J + "latin/DictionaryFacilitatorImpl.kt", "the language being typed has the engine's full weight",
         "        if (groups.size == 1) return 1f\n",
         "        if (groups.size == 1) return 1f\n"
         "        val mine = groups.filter { it.locale.language == locale.language }.maxOf { it.confidence } // eukeyboard\n"
         "        if (groups.all { it.locale.language == locale.language || it.confidence <= mine }) return 1f // eukeyboard\n")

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

    # ── T41 (Jim, 2026-12-28: "its WAYY too easy to accidentally be on french"; "bringing up fresh context go back
    # to default keyboard") ──
    # The one way to change language without seeing it was a slide to the language key under the comma's hold, two
    # keys from the emoji that hold is used for. It is no longer there: the language is changed by holding the
    # space bar (a list), or with the language key when that is switched on.
    edit(J + "keyboard/internal/keyboard_parser/floris/TextKeyData.kt", "no language switch under the comma's hold",
         "            if (!params.mId.languageSwitchKeyEnabled && !params.mId.element.isNumberLayout && RichInputMethodManager.canSwitchLanguage())\n"
         "                keys.add(\"!icon/language_switch_key|!code/key_language_switch\")\n",
         "            // eukeyboard: no language switch here (a slide from the emoji changed the language unseen)\n")
    # The keyboard gone, it is back in the person's first language: the next time it comes up it starts there.
    edit(L, "the keyboard hidden goes back to the first language",
         "        super.onWindowHidden();\n",
         "        super.onWindowHidden();\n"
         "        { final android.view.inputmethod.InputMethodSubtype euBase = com.eumeter.eukeyboard.fit.EuBase.subtype(); // eukeyboard\n"
         "          if (euBase != null) switchToSubtype(euBase); }\n")

    # T41, the cause (seen on the emulator, 2026-12-29): while the swipe engine for a language is still being made it
    # has no answer, and the swipe went on to HeliBoard's own code for swipes. That needs Google's closed library,
    # which is not here and never will be: it read through nothing and the whole keyboard died. Come back, it began
    # reading the language's words again, and the next swipe killed it again. In French, the longest list, read anew
    # after every update, that was every swipe for a good while. Where our engine is in the app that code is not asked.
    edit(J + "latin/DictionaryFacilitatorImpl.kt", "a swipe never reaches the closed library's code",
         "            }?.let { return it }\n",
         "            }?.let { return it }\n"
         "        if (composedData.mIsBatchMode && com.eumeter.eukeyboard.swipe.EuSwipe.available()) // eukeyboard: no answer yet is no answer\n"
         "            return SuggestionResults(SuggestedWords.MAX_SUGGESTIONS, ngramContext.isBeginningOfSentenceContext, false)\n")
    # A dictionary is copied out of the APK the first time its language is used after an install or an update. Two
    # copies can be asked for at once (the keyboard and Android's spell checker, which runs in the same process), and
    # HeliBoard writes straight into the file: the second reader then found it half written and threw it away. With no
    # main dictionary there is no swipe typing, no correcting and no suggestion, all three, until the language is
    # changed again. Now it is written beside the folder and put in place whole, one at a time.
    edit(J + "latin/utils/DictionaryInfoUtils.kt", "a dictionary is put in place whole",
         "        try {\n"
         "            FileUtils.copyStreamToNewFile(\n"
         "                context.assets.open(ASSETS_DICTIONARY_FOLDER + File.separator + dictionaryFileName),\n"
         "                targetFile\n"
         "            )\n",
         "        try {\n"
         "            synchronized(this) { // eukeyboard\n"
         "                if (targetFile.isFile) return targetFile\n"
         "                val part = File.createTempFile(\"dict\", \".part\", context.cacheDir)\n"
         "                try {\n"
         "                    context.assets.open(ASSETS_DICTIONARY_FOLDER + File.separator + dictionaryFileName).use { FileUtils.copyStreamToNewFile(it, part) }\n"
         "                    if (!part.renameTo(targetFile)) throw IOException(\"could not put $targetFile in place\")\n"
         "                } finally { part.delete() }\n"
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

    # ── T15 (Jim, 2026-12-28: "Canadian spelling but with z (analyze): an easy way to have that"). The app carries
    # two English dictionaries, British and American, and English (Canada) read the British one alone: "colour"
    # stood and "analyze" was corrected to "analyse". English (Canada) now reads both, so a word either of them
    # has is a word: colour, centre, analyze, organize. ──
    edit(J + "latin/DictionaryFacilitatorImpl.kt", "English (Canada) reads the British and the American dictionary",
         "                        locales.addAll(getSecondaryLocales(it.extraValue))\n                }\n            }\n            return locales\n",
         "                        locales.addAll(getSecondaryLocales(it.extraValue))\n                }\n            }\n"
         "            locales.addAll(com.eumeter.eukeyboard.fit.EuBase.also(mainLocale)) // eukeyboard\n"
         "            return locales\n")
    # the language itself stays the first of them (HeliBoard's set had no order of its own)
    edit(J + "latin/DictionaryFacilitatorImpl.kt", "the language itself is the first of its dictionaries",
         "            val locales = hashSetOf(mainLocale)\n",
         "            val locales = linkedSetOf(mainLocale) // eukeyboard (was hashSetOf: no order)\n")
    # without this the dictionaries would be laid anew at every field, one language being asked for and two there
    edit(L, "and the keyboard knows it asked for both",
         "        locales.addAll(mSettings.getCurrent().mSecondaryLocales);\n",
         "        locales.addAll(mSettings.getCurrent().mSecondaryLocales);\n"
         "        for (final Locale also : com.eumeter.eukeyboard.fit.EuBase.also(subtypeLocale)) if (!locales.contains(also)) locales.add(also); // eukeyboard\n")
