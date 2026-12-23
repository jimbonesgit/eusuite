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
