"""eukeyboard: the named edits of HeliBoard's emoji page (Jim, 2026-12-23: "more like gboard would be better").

Called by apply.py after its own edits and before the layer's files are laid:

    import edits_emoji; edits_emoji.edits(edit, must, read, J, R)

What is added lives in two files of ours: layer/.../helium314/keyboard/keyboard/emoji/EuEmojiPage.kt (a search
field beside the category icons; every category in one list with headings, the recent ones first) and
layer/.../com/eumeter/eukeyboard/emoji/EmojiSections.kt (its arithmetic, tested on the JVM). The edits below are
the lines of HeliBoard's that point at them. Each keeps HeliBoard's own statement and runs it whenever ours is
absent or has failed, so the page per category is always there underneath, and is what "Emoji as one list" off
shows.
"""


def edits(edit, must, read, J, R):
    V = J + "keyboard/emoji/EmojiPalettesView.java"
    EU = "mEu"

    # what the layer stands on: if HeliBoard renames one of these, EuEmojiPage.kt has to be read again
    C = J + "keyboard/emoji/EmojiCategory.kt"
    must(C, "the emoji categories are still listed in HeliBoard's order", "    val shownCategories = listOfNotNull(\n        CategoryProperties(Category.RECENTS),\n")
    must(C, "a category's keyboards are still asked for by page", "    fun getKeyboardFromAdapterPosition(category: Category, position: Int): DynamicGridKeyboard {")
    must(C, "a category's size is still asked for", "    fun getCategoryPageCount(category: Category): Int {")
    must(J + "keyboard/emoji/EmojiPalettesAdapter.java", "an emoji page is still made from emoji_keyboard_page",
         "                R.layout.emoji_keyboard_page, parent, false);\n        keyboardView.setEmojiViewCallback(mEmojiViewCallback);\n")
    must(R + "values/config.xml", "eight emoji across on a phone held upright, as on Gboard",
         '    <fraction name="config_emoji_keyboard_key_width">12.5%p</fraction>')
    must("app/src/main/assets/layouts/emoji_bottom/emoji_bottom_row.json", "letters at the bottom left, delete at the bottom right",
         '    { "label": "alpha", "width": 0.15 },\n')
    must("app/src/main/assets/layouts/emoji_bottom/emoji_bottom_row.json", "letters at the bottom left, delete at the bottom right",
         '    { "label": "delete", "width": 0.15 }\n  ]\n]')

    edit(V, "the emoji page holds what is ours, and two ways in for it",
         "    private ViewPager2 mPager;\n",
         "    private ViewPager2 mPager;\n"
         f"    private EuEmojiPage {EU}; // eukeyboard: the search field and the one list; null = HeliBoard's page as it was\n"
         "    void euMark(EmojiCategory.Category category) { setCurrentCategory(category, false); } // eukeyboard: the mark follows the list\n"
         "    void euCode(int code) { mKeyboardActionListener.onCodeInput(code, NOT_A_COORDINATE, NOT_A_COORDINATE, false); } // eukeyboard\n")
    edit(V, "ours is added once HeliBoard's emoji page is made",
         "        mEmojiCategoryPageIndicatorView.setColors(mColors.get(ColorType.EMOJI_CATEGORY_SELECTED), mColors.get(ColorType.STRIP_BACKGROUND));\n"
         "        initialized = true;\n",
         "        mEmojiCategoryPageIndicatorView.setColors(mColors.get(ColorType.EMOJI_CATEGORY_SELECTED), mColors.get(ColorType.STRIP_BACKGROUND));\n"
         f"        {EU} = EuEmojiPage.attach(this, mPager, mEmojiCategory, mEmojiCategoryPageIndicatorView, mTabStrip); // eukeyboard\n"
         "        initialized = true;\n")
    edit(V, "a category chosen goes to its heading in the one list",
         "            if (mPager.getScrollState() != ViewPager2.SCROLL_STATE_DRAGGING) {\n"
         "                // Not swiping\n",
         f"            if ({EU} != null && {EU}.show(category, initial)) {{\n"
         "                // eukeyboard: the one list has gone to this category's heading\n"
         "            } else if (mPager.getScrollState() != ViewPager2.SCROLL_STATE_DRAGGING) {\n"
         "                // Not swiping\n")
    edit(V, "the one list shows the recent emoji as they change",
         "        mPager.getAdapter().notifyItemChanged(mEmojiCategory.getRecentTabId());\n",
         f"        if ({EU} == null || !{EU}.recentsChanged()) // eukeyboard\n"
         "            mPager.getAdapter().notifyItemChanged(mEmojiCategory.getRecentTabId());\n", count=2)
    edit(V, "the one list forgets its sizes when HeliBoard throws its emoji keyboards away",
         "        mEmojiCategory.clearKeyboardCache();\n"
         "        mPager.getAdapter().notifyDataSetChanged();\n",
         "        mEmojiCategory.clearKeyboardCache();\n"
         "        mPager.getAdapter().notifyDataSetChanged();\n"
         f"        if ({EU} != null) {EU}.reset(); // eukeyboard\n")
    edit(V, "the emoji page opens at the top of the one list, on what was used lately",
         "        setupSidePadding();\n"
         "        initDictionaryFacilitator();\n"
         "    }\n",
         "        setupSidePadding();\n"
         "        initDictionaryFacilitator();\n"
         f"        if ({EU} != null) {EU}.opened(); // eukeyboard\n"
         "    }\n")

    # ── the room (Jim, 2026-12-28: "The emoji page's space bar is huge; use the room for emoji"): the bottom row is
    # lower (EuEmoji.BOTTOM), what it gives up goes to the emoji, and the space bar is three tenths of the row ──
    for layout in ("emoji_bottom_row", "emoji_bottom_row_with_action"):
        edit(f"app/src/main/assets/layouts/emoji_bottom/{layout}.json", "the emoji page's space bar is small",
             '    { "label": "space", "width": -1 },\n',
             '    { "type": "placeholder", "width": -1 },\n    { "label": "space", "width": 0.3 },\n    { "type": "placeholder", "width": -1 },\n')
    edit(J + "keyboard/internal/keyboard_parser/KeyboardParser.kt", "the emoji page's bottom row is lower",
         "            params.mOccupiedHeight /= virtualRows\n            params.mBaseHeight /= virtualRows\n",
         "            params.mOccupiedHeight /= virtualRows\n            params.mBaseHeight /= virtualRows\n"
         "            if (params.mId.element == KeyboardElement.EMOJI_BOTTOM_ROW) { // eukeyboard\n"
         "                params.mOccupiedHeight = (params.mOccupiedHeight * com.eumeter.eukeyboard.emoji.EuEmoji.BOTTOM).toInt()\n"
         "                params.mBaseHeight = (params.mBaseHeight * com.eumeter.eukeyboard.emoji.EuEmoji.BOTTOM).toInt()\n"
         "            }\n")
    edit(J + "keyboard/emoji/EmojiLayoutParams.kt", "and the emoji take what it gives up",
         "        bottomRowKeyboardHeight = (defaultKeyboardHeight - bottomPadding - topPadding) / rowCount - keyVerticalGap / 2\n",
         "        bottomRowKeyboardHeight = (((defaultKeyboardHeight - bottomPadding - topPadding) / rowCount - keyVerticalGap / 2)\n"
         "            * com.eumeter.eukeyboard.emoji.EuEmoji.BOTTOM).toInt() // eukeyboard\n")

    # ── the one setting: Preferences, under "Show emoji description" ──
    P = J + "settings/screens/PreferencesScreen.kt"
    E = "com.eumeter.eukeyboard.emoji.EuEmoji"
    edit(P, "'Emoji as one list' is on the Preferences page",
         "        Settings.PREF_SHOW_EMOJI_DESCRIPTIONS,\n"
         "        R.string.settings_category_additional_keys,\n",
         "        Settings.PREF_SHOW_EMOJI_DESCRIPTIONS,\n"
         f"        {E}.PREF_ONE_LIST, // eukeyboard\n"
         "        R.string.settings_category_additional_keys,\n")
    edit(P, "'Emoji as one list' is a switch, and the keyboard is made again when it changes",
         "    Setting(context, Settings.PREF_SHOW_EMOJI_DESCRIPTIONS, R.string.show_emoji_descriptions) {\n"
         "        SwitchPreferenceWithEmojiDictWarning(it, Defaults.PREF_SHOW_EMOJI_DESCRIPTIONS)\n"
         "    },\n",
         "    Setting(context, Settings.PREF_SHOW_EMOJI_DESCRIPTIONS, R.string.show_emoji_descriptions) {\n"
         "        SwitchPreferenceWithEmojiDictWarning(it, Defaults.PREF_SHOW_EMOJI_DESCRIPTIONS)\n"
         "    },\n"
         f"    Setting(context, {E}.PREF_ONE_LIST, R.string.eu_emoji_one_list, R.string.eu_emoji_one_list_summary) {{ // eukeyboard\n"
         f"        SwitchPreference(it, {E}.DEFAULT_ONE_LIST) {{ KeyboardSwitcher.getInstance().setThemeNeedsReload() }}\n"
         "    },\n")

    # ── the text emoticons (":-)", the last category) stood on top of one another: eight across, each drawn at the
    # size of an emoji, in a grid that gives every key one cell whatever its width (the grid is laid from the
    # recents template, so a wider key in the parser changed nothing). A key two cells wide now takes two cells,
    # in the list, on HeliBoard's page and among the recent ones alike: emoticons stand four across, the three long
    # ones (over seven signs) two across so that they are not drawn tiny, and a label
    # still too wide for its key is drawn smaller (HeliBoard's own flag). The file itself had three emoticons cut
    # into nine pieces and two written with the escapes of an older format, shown as typed: put right.
    P = J + "keyboard/internal/keyboard_parser/EmojiParser.kt"
    edit(P, "a text emoticon's key is two emoji wide",
         "            keyParams.mAbsoluteWidth = keyWidth\n",
         "            keyParams.mAbsoluteWidth = if (params.mId.element != KeyboardElement.EMOJI_EMOTICONS) keyWidth // eukeyboard\n"
         "                else if (emoji.codePointCount(0, emoji.length) > 7) keyWidth * 4 else keyWidth * 2 // a long one takes half the row\n")
    edit(P, "a text emoticon's label is made smaller to fit its key",
         "            Key.LABEL_FLAGS_FONT_NORMAL,\n            params\n",
         "            if (params.mId.element == KeyboardElement.EMOJI_EMOTICONS) Key.LABEL_FLAGS_FONT_NORMAL or Key.LABEL_FLAGS_AUTO_SCALE // eukeyboard\n"
         "            else Key.LABEL_FLAGS_FONT_NORMAL,\n            params\n")
    G = J + "keyboard/emoji/DynamicGridKeyboard.java"
    edit(G, "a key wider than a cell takes the cells it covers",
         "            int keyX0 = getKeyX0(index);\n"
         "            int keyY0 = getKeyY0(index);\n"
         "            int keyX1 = getKeyX1(index);\n"
         "            int keyY1 = getKeyY1(index);\n"
         "            gridKey.updateCoordinates(keyX0, keyY0, keyX1, keyY1);\n"
         "            index++;\n"
         "        }\n",
         "            // eukeyboard: a key wider than a cell (a text emoticon) takes the cells it covers, all in one row\n"
         "            int span = Math.min(Math.max(1, Math.round(gridKey.getWidth() / (float) mHorizontalStep)), Math.max(1, mColumnsNum));\n"
         "            if (span > 1) {\n"
         "                int tried = 0;\n"
         "                while (!euFits(index, span) && tried++ < 2 * mColumnsNum) index++;\n"
         "                if (!euFits(index, span)) span = 1;\n"
         "                else wide = true;\n"
         "            }\n"
         "            int keyX0 = getKeyX0(index);\n"
         "            int keyY0 = getKeyY0(index);\n"
         "            int keyX1 = getKeyX1(index + span - 1);\n"
         "            int keyY1 = getKeyY1(index);\n"
         "            gridKey.updateCoordinates(keyX0, keyY0, keyX1, keyY1);\n"
         "            index += span;\n"
         "        }\n"
         "        mEuRows = wide ? (index - 1) / mColumnsNum + 1 : 0;\n")
    edit(G, "the grid notes whether a wide key was placed",
         "    private void updateCoordinates() {\n        int index = 0;\n",
         "    private int mEuRows = 0; // eukeyboard: the rows in use when a wide key is among them, else 0\n\n"
         "    private boolean euFits(final int index, final int span) { // eukeyboard\n"
         "        final int column = index % mColumnsNum;\n"
         "        if (column + span > mColumnsNum) return false;\n"
         "        for (int i = 0; i < span; i++) if (mEmptyColumnIndices.contains(column + i)) return false;\n"
         "        return true;\n"
         "    }\n\n"
         "    private void updateCoordinates() {\n        int index = 0;\n        boolean wide = false; // eukeyboard\n")
    edit(G, "a grid with wide keys is as high as the rows they need",
         "        final int count = mFixedRowCount ? mMaxKeyCount : mGridKeys.size();\n",
         "        if (!mFixedRowCount && mEuRows > 0 && !mGridKeys.isEmpty()) return mEuRows * mVerticalStep; // eukeyboard\n"
         "        final int count = mFixedRowCount ? mMaxKeyCount : mGridKeys.size();\n")
    edit("app/src/main/assets/emoji/EMOTICONS.txt", "the text emoticons are whole, and written as they are typed",
         ":\\'(\n:-\\\\\nO:-)\n:-[\n(╯°\n□°）\n╯︵\n┻━┻\n¯\\\\_\n(ツ)\n_/¯\n┬─┬\n︵ /(\n.□.\\\\",
         ":'(\n:-\\\nO:-)\n:-[\n(╯°□°）╯︵ ┻━┻\n¯\\_(ツ)_/¯\n┬─┬ ︵ /(.□.\\)")

    # ── emoji search in a language without names of its own (Japanese here) uses the first language that has them,
    # in the person's order, instead of opening and closing at once ──
    A = J + "keyboard/emoji/EmojiSearchActivity.kt"
    edit(A, "emoji search falls back to the first language that has emoji names",
         "            val locale = RichInputMethodManager.getInstance().currentSubtype.locale\n"
         "            if (dictionaryFacilitator?.isForLocale(locale) != true) {\n",
         "            val euNow = RichInputMethodManager.getInstance().currentSubtype.locale\n"
         "            val locale = if (DictionaryInfoUtils.getCachedDictForLocaleAndType(euNow, Dictionary.TYPE_EMOJI, context) != null) euNow // eukeyboard\n"
         "                else DictionaryInfoUtils.getLocalesWithEmojiDicts(context).firstOrNull() ?: euNow\n"
         "            if (dictionaryFacilitator?.isForLocale(locale) != true) {\n")

    # ── a dictionary HeliBoard takes out of the app's own files is named "emoji.dict", one a person added
    # "emoji_user.dict"; HeliBoard looked for the type before the "_" and so never saw the first kind (it ships no
    # emoji dictionary of its own). Both are an emoji dictionary: the search finds it, and "Suggest emojis" off
    # leaves it out of typing. Seen on the emulator: the file was there and the search field was not. ──
    edit(J + "latin/utils/DictionaryInfoUtils.kt", "an emoji dictionary from the app's own files is found too",
         '        getCachedDictsForLocale(locale, context).firstOrNull { it.name.substringBefore("_") == type }\n',
         '        getCachedDictsForLocale(locale, context).firstOrNull { it.name.substringBefore("_").substringBefore(".") == type } // eukeyboard\n')
    edit(J + "latin/dictionary/DictionaryFactory.kt", "with emoji suggestions off, the app's own emoji dictionary is left out of typing too",
         '        if (!useEmojiDict) cachedDicts = cachedDicts.filter { it.name.substringBefore("_") != Dictionary.TYPE_EMOJI }.toTypedArray()\n',
         '        if (!useEmojiDict) cachedDicts = cachedDicts.filter { it.name.substringBefore("_").substringBefore(".") != Dictionary.TYPE_EMOJI }.toTypedArray() // eukeyboard\n')

    # ── HeliBoard keeps the letters of the last search for the next one. Once a search has written its emoji it is
    # done: the next starts empty, as in Gboard. A search left without choosing keeps its letters. ──
    edit(J + "keyboard/emoji/EmojiSearchActivity.kt", "a search that wrote its emoji starts empty the next time",
         '            RecentEmojis.add(emoji)\n        }\n        sendBroadcast(intent)\n',
         '            RecentEmojis.add(emoji)\n            searchText = "" // eukeyboard\n        }\n        sendBroadcast(intent)\n')

