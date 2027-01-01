"""eukeyboard: an email address is no word, and the next word learns from the person (Jim, 2027-01-01; T67 and T73 of
docs/TESTING_2026-12-28.md; docs/EUKEYBOARD.md §27.3, §27.4).

Called by apply.py after edits_typing.py:

    import edits_address; edits_address.edits(edit, must, J)

The rules are files of ours: layer/.../typing/EuAddress.kt and words/NextWords.kt (no Android in them, tested on the
JVM) and words/EuNext.kt (the keyboard's side). Learning is asked for only inside HeliBoard's own learning, which a
password or private field does not reach.
"""


def edits(edit, must, J):
    IL = J + "latin/inputlogic/InputLogic.java"
    S = J + "latin/Suggest.kt"
    F = J + "latin/DictionaryFacilitatorImpl.kt"
    A = "com.eumeter.eukeyboard.typing.EuAddress"
    N = "com.eumeter.eukeyboard.words.EuNext"

    # ── T67: from the @ on the whole address is one word being typed ──
    edit(IL, "an @ after a name begins an address: the name is put back to what was typed",
         "        mSpaceState = SpaceState.NONE;\n"
         "        final SettingsValues sv = inputTransaction.getSettingsValues();\n\n"
         "        // wrap / unwrap selected text in codepoint pairs\n",
         "        mSpaceState = SpaceState.NONE;\n"
         "        final SettingsValues sv = inputTransaction.getSettingsValues();\n"
         "        final boolean euAddress = codePoint == '@' && euAddressBegins(sv); // eukeyboard\n\n"
         "        // wrap / unwrap selected text in codepoint pairs\n")
    edit(IL, "a full stop in an address goes on with it",
         "        if (Character.getType(codePoint) == Character.OTHER_SYMBOL\n",
         f"        if (!{A}.goesOn(mWordComposer.getTypedWord(), codePoint) && ( // eukeyboard\n"
         "                Character.getType(codePoint) == Character.OTHER_SYMBOL\n")
    edit(IL, "(the end of that condition)",
         "                        || (codePoint == '/' && mWordComposer.lastChar() == '/') // break composing at 2 consecutive slashes\n"
         "                    )\n                )\n        ) {\n",
         "                        || (codePoint == '/' && mWordComposer.lastChar() == '/') // break composing at 2 consecutive slashes\n"
         "                    )\n                ))\n        ) {\n")
    edit(IL, "the @ of an address after a swiped word does not end the word",
         "            if (SpaceState.PHANTOM == inputTransaction.getSpaceState()) {\n"
         "                if (mWordComposer.isCursorFrontOrMiddleOfComposingWord()) {\n",
         "            if (SpaceState.PHANTOM == inputTransaction.getSpaceState() && !euAddress) { // eukeyboard\n"
         "                if (mWordComposer.isCursorFrontOrMiddleOfComposingWord()) {\n")
    edit(IL, "nor does it get a space before it",
         "                && !settingsValues.isUsuallyFollowedBySpace(codePoint) // only relevant in rare cases\n",
         "                && !settingsValues.isUsuallyFollowedBySpace(codePoint) // only relevant in rare cases\n"
         "                && !(codePoint == '@' && isComposingWord) // eukeyboard: the @ of an address\n")
    edit(IL, "how a name becomes the beginning of an address",
         "    private void restartSuggestions(final TextRange range) {\n",
         "    /** eukeyboard: an @ comes after a name ({@link " + A + "#name}): the whole of it is the word being typed again. */\n"
         "    private boolean euAddressBegins(final SettingsValues sv) {\n"
         "        if (!sv.needsToLookupSuggestions() || mConnection.hasSelection() || mWordComposer.isCursorFrontOrMiddleOfComposingWord()) return false;\n"
         "        final String typed = mWordComposer.getTypedWord();\n"
         "        final String before = mConnection.textBeforeCursorUntilLastWhitespaceOrDoubleSlash() + typed;\n"
         f"        final String name = {A}.name(before, com.eumeter.eukeyboard.typing.EuTyping.back::typed);\n"
         "        if (name == null) return false;\n"
         "        if (!name.equals(typed)) {\n"
         f"            {N}.partOfAddress(mLatinIME, name);\n"
         "            euTypeInstead(before.length(), name);\n"
         "        }\n"
         "        return true;\n"
         "    }\n\n"
         "    /** eukeyboard: [length] characters before the caret become [word], which is then the word being typed. */\n"
         "    private void euTypeInstead(final int length, final String word) {\n"
         "        mConnection.finishComposingText();\n"
         "        mConnection.deleteTextBeforeCursor(length);\n"
         "        resetComposingState(true);\n"
         "        final int[] codePoints = StringUtils.toCodePointArray(word);\n"
         "        mWordComposer.setComposingWord(codePoints, mLatinIME.getCoordinatesForCurrentKeyboard(codePoints));\n"
         "        setComposingTextInternal(getTextWithUnderline(word), 1);\n"
         "    }\n\n"
         "    private void restartSuggestions(final TextRange range) {\n")
    edit(IL, "the .com key goes on with an address",
         "        mConnection.beginBatchEdit();\n"
         "        if (GestureDataGatheringKt.useBackgroundGathering && mConnection.hasSelection())\n"
         "            BackgroundGatheringCache.INSTANCE.onEditSelection(mConnection.getSelectedText(0), mConnection.getTextBeforeCursor(40, 0), mConnection.getTextAfterCursor(40, 0));\n"
         "        if (mWordComposer.isComposingWord()) {\n"
         "            if (mWordComposer.isCursorFrontOrMiddleOfComposingWord()) {\n"
         "                if (GestureDataGatheringKt.useBackgroundGathering)\n"
         "                    BackgroundGatheringCache.INSTANCE.onEditWord(mWordComposer.getTypedWord());\n\n"
         "                // stop composing, otherwise the text will end up at the end of the current word\n",
         "        mConnection.beginBatchEdit();\n"
         f"        if ({A}.typing(mWordComposer.getTypedWord()) && rawText.startsWith(\".\") && !mWordComposer.isCursorFrontOrMiddleOfComposingWord()) {{ // eukeyboard\n"
         "            final String euTyped = mWordComposer.getTypedWord();\n"
         "            euTypeInstead(euTyped.length(), euTyped + rawText);\n"
         "            handler.postUpdateSuggestionStrip(SuggestedWords.INPUT_STYLE_TYPING);\n"
         "            mConnection.endBatchEdit();\n"
         "            mSpaceState = SpaceState.NONE;\n"
         "            inputTransaction.setDidAffectContents();\n"
         "            inputTransaction.requireShiftUpdate(InputTransaction.SHIFT_UPDATE_NOW);\n"
         "            return inputTransaction;\n"
         "        }\n"
         "        if (GestureDataGatheringKt.useBackgroundGathering && mConnection.hasSelection())\n"
         "            BackgroundGatheringCache.INSTANCE.onEditSelection(mConnection.getSelectedText(0), mConnection.getTextBeforeCursor(40, 0), mConnection.getTextAfterCursor(40, 0));\n"
         "        if (mWordComposer.isComposingWord()) {\n"
         "            if (mWordComposer.isCursorFrontOrMiddleOfComposingWord()) {\n"
         "                if (GestureDataGatheringKt.useBackgroundGathering)\n"
         "                    BackgroundGatheringCache.INSTANCE.onEditWord(mWordComposer.getTypedWord());\n\n"
         "                // stop composing, otherwise the text will end up at the end of the current word\n")
    edit(IL, "nothing in an address is corrected",
         "                    settingsValues.mAutoCorrectEnabled,\n                    inputStyle, sequenceNumber);\n",
         f"                    settingsValues.mAutoCorrectEnabled && !{N}.isAddress(mConnection.textBeforeCursorUntilLastWhitespaceOrDoubleSlash() + mWordComposer.getTypedWord()), // eukeyboard\n"
         "                    inputStyle, sequenceNumber);\n")
    # learnt where HeliBoard learns a word, and never by HeliBoard's own history
    edit(IL, "an address typed is kept as an address, not as a word",
         "        if (settingsValues.mIncognitoModeEnabled) {\n            // don't add to history, but still adjust confidences\n",
         f"        if ({N}.address(mLatinIME, suggestion)) return; // eukeyboard\n"
         "        if (settingsValues.mIncognitoModeEnabled) {\n            // don't add to history, but still adjust confidences\n")
    edit(IL, "an address the field was left with is kept too",
         "        if (mWordComposer.isComposingWord()) {\n            mConnection.finishComposingText();\n"
         "            StatsUtils.onWordCommitUserTyped(",
         "        if (mWordComposer.isComposingWord()) {\n"
         f"            if (Settings.getValues().needsToLookupSuggestions()) {N}.address(mLatinIME, mWordComposer.getTypedWord()); // eukeyboard\n"
         "            mConnection.finishComposingText();\n"
         "            StatsUtils.onWordCommitUserTyped(")
    edit(IL, "with nothing to offer for an address, the words offered before its @ do not stay",
         "                if (suggestedWords.size() > 1 || typedWordString.length() <= 1) {\n",
         f"                if (suggestedWords.size() > 1 || typedWordString.length() <= 1 || {N}.isAddress(typedWordString)) {{ // eukeyboard\n")
    edit(S, "addresses typed before are offered",
         "        val typedWordInfo = SuggestedWordInfo(typedWordString, \"\", SuggestedWordInfo.MAX_SCORE,\n",
         f"        {N}.addresses(suggestionsContainer, typedWordString) // eukeyboard\n"
         "        val typedWordInfo = SuggestedWordInfo(typedWordString, \"\", SuggestedWordInfo.MAX_SCORE,\n")

    # ── T73: the next word from what the person types ──
    edit(S, "the person's own next words go first",
         "        capitalizeAndAddTrailingSingleQuotes(suggestionsContainer, capsMode, trailingSingleQuotesCount, mDictionaryFacilitator.mainLocale)\n"
         "        val capitalizedTypedWord = ",
         f"        if (typedWordString.isEmpty()) {N}.offer(suggestionsContainer, ngramContext) // eukeyboard\n"
         "        capitalizeAndAddTrailingSingleQuotes(suggestionsContainer, capsMode, trailingSingleQuotesCount, mDictionaryFacilitator.mainLocale)\n"
         "        val capitalizedTypedWord = ")
    edit(F, "HeliBoard learnt a word: what it followed is counted",
         "        UserHistoryDictionary.addToDictionary(userHistoryDictionary, ngramContext, wordToUse, isValid, timeStampInSeconds)\n",
         "        UserHistoryDictionary.addToDictionary(userHistoryDictionary, ngramContext, wordToUse, isValid, timeStampInSeconds)\n"
         f"        {N}.followed(userHistoryDictionary.mContext, ngramContext, wordToUse) // eukeyboard\n")
    edit(F, "a word taken back is counted no more",
         "        // TODO: Decide whether or not to remove the word on BACKSPACE.\n",
         f"        {N}.undone(currentlyPreferredDictionaryGroup.getSubDict(Dictionary.TYPE_USER_HISTORY)?.mContext, word) // eukeyboard\n"
         "        // TODO: Decide whether or not to remove the word on BACKSPACE.\n")
