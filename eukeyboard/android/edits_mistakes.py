"""eukeyboard: the named edits for the mistakes a person often corrects (Jim, 2026-12-23: "might be cool for
eukeyboard to learn common typos that I correct, certain mistakes are more common than others certainly").

Called by apply.py after its own edits and before the layer's files are laid:

    import edits_mistakes; edits_mistakes.edits(edit, must, read, J, R)

What is added lives in files of ours: layer/.../words/MistakeStore.kt (the rules and the plain files, tested on the
JVM), EuMistakes.kt (the keyboard's side) and MistakesSection.kt (the list on Your words). The edits below are the
five lines of HeliBoard's that tell EuMistakes what happened. They only tell: every statement of HeliBoard's stays
and runs as it did, and EuMistakes catches whatever goes wrong inside itself.

A pair is only ever MADE in the fourth edit, inside DictionaryFacilitatorImpl.addToUserHistory: the place where
HeliBoard itself learns a word, which InputLogic.performAdditionToUserHistoryDictionary does not reach for a
password field, an incognito field, a field without suggestions, or over a slow connection. The other edits only
say what was taken back just before, and EuMistakes holds that in memory for a minute at most (and not at all
while the incognito flag is up). Keep it so.

Offering what was meant, and correcting to it, is not wired: nothing here touches Suggest.kt.
"""


def edits(edit, must, read, J, R):
    IL = J + "latin/inputlogic/InputLogic.java"
    F = J + "latin/DictionaryFacilitatorImpl.kt"
    M = "com.eumeter.eukeyboard.words.EuMistakes"

    # what the edits stand on: if HeliBoard changes one of these, EuMistakes.kt's class comment has to be read again
    must(IL, "learning is still skipped where suggestions are off",
         "        if ((!settingsValues.needsToLookupSuggestions() && !mWordComposer.isBatchMode()) || TextUtils.isEmpty(suggestion))\n            return;\n")
    must(IL, "learning is still skipped for an incognito or password field",
         "        if (settingsValues.mIncognitoModeEnabled) {\n            // don't add to history, but still adjust confidences\n")
    must(IL, "learning is still skipped over a slow connection",
         '            Log.w(TAG, "Skipping learning due to slow InputConnection.");\n')
    must(J + "latin/settings/SettingsValues.java", "incognito still covers password fields and fields that ask not to be learnt from",
         "        mIncognitoModeEnabled = prefs.getBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, Defaults.PREF_ALWAYS_INCOGNITO_MODE) || mInputAttributes.mNoLearning\n"
         "                || mInputAttributes.mIsPasswordField;\n")
    must(IL, "a reverted correction still knows what was typed",
         "    private void revertCommit(final InputTransaction inputTransaction) {\n"
         "        final CharSequence originallyTypedWord = mLastComposedWord.mTypedWord;\n")
    must(IL, "the input logic still holds the keyboard", "    final LatinIME mLatinIME;\n")

    # 1 ── a word on the strip chosen over what was typed
    edit(IL, "a word chosen on the strip over what was typed is told to the mistakes",
         "        commitChosenWord(settingsValues, suggestion, LastComposedWord.COMMIT_TYPE_MANUAL_PICK, LastComposedWord.NOT_A_SEPARATOR);\n",
         "        if (mWordComposer.isComposingWord() && !mWordComposer.isBatchMode()) // eukeyboard: typed, not swiped\n"
         f"            {M}.picked(mWordComposer.getTypedWord(), suggestion);\n"
         "        commitChosenWord(settingsValues, suggestion, LastComposedWord.COMMIT_TYPE_MANUAL_PICK, LastComposedWord.NOT_A_SEPARATOR);\n")

    # 2 ── backspace in a word being typed (the word as it stood before this press)
    edit(IL, "backspace in a word being typed is told to the mistakes",
         "                    BackgroundGatheringCache.INSTANCE.removeLast(mWordComposer.getTypedWord());\n"
         "                mWordComposer.applyProcessedEvent(event);\n",
         "                    BackgroundGatheringCache.INSTANCE.removeLast(mWordComposer.getTypedWord());\n"
         f"                {M}.takenBack(mWordComposer.getTypedWord()); // eukeyboard\n"
         "                mWordComposer.applyProcessedEvent(event);\n")

    # 3 ── the keyboard's correction taken back with backspace: one against the pair
    edit(IL, "a correction taken back counts against the pair",
         "            unlearnWord(committedWordString, inputTransaction.getSettingsValues(), DictionaryFacilitator.UnlearnEvent.REVERT);\n",
         "            unlearnWord(committedWordString, inputTransaction.getSettingsValues(), DictionaryFacilitator.UnlearnEvent.REVERT);\n"
         f"            {M}.reverted(mLatinIME, String.valueOf(originallyTypedWord), committedWordString); // eukeyboard\n")

    # 4 ── the one place a pair is made: where HeliBoard learns the word that was committed.
    # The anchor is HeliBoard's own text, just under the lines apply.py adds for EuWords.used.
    edit(F, "a word committed after one was taken back may make a pair",
         "        // Add word to user dictionary if it is in no other dictionary except user history dictionary (i.e. typed again).\n"
         "        val sv = Settings.getValues()\n",
         "        // eukeyboard: the mistakes a person often corrects. As for the words above: only where the keyboard learns\n"
         "        // at all, and with no context (nothing counted) when personalised suggestions are off.\n"
         "        if (words.size == 1) currentlyPreferredDictionaryGroup.let { g ->\n"
         "            val main = g.getDict(Dictionary.TYPE_MAIN)\n"
         f"            {M}.committed(g.getSubDict(Dictionary.TYPE_USER_HISTORY)?.mContext, suggestion, g.locale, wasAutoCapitalized) {{ w ->\n"
         "                main?.let { it.isValidWord(w) || it.isValidWord(w.lowercase(g.locale)) }\n"
         "            }\n"
         f"        }} else {M}.committed(null, null, null, false) {{ null }}\n"
         "\n"
         "        // Add word to user dictionary if it is in no other dictionary except user history dictionary (i.e. typed again).\n"
         "        val sv = Settings.getValues()\n")

    # 5 ── backspace into a word already in the text. The anchor is HeliBoard's own comment; apply.py's edit
    # "a word taken back counts against it" puts its two lines above the same comment and leaves it in place, once.
    edit(F, "backspace into a word in the text is told to the mistakes",
         "        // TODO: Decide whether or not to remove the word on BACKSPACE.\n",
         f"        if (event == DictionaryFacilitator.UnlearnEvent.BACKSPACE) {M}.takenBack(word) // eukeyboard\n"
         "        // TODO: Decide whether or not to remove the word on BACKSPACE.\n")
