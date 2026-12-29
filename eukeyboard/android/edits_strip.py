"""eukeyboard: Undo and Redo keep the strip as it is until something else is used (Jim, 2026-12-27: "undo/redo
presses should keep taskbar open until something else used"; docs/EUKEYBOARD.md §27).

Called by apply.py after its own edits and before the layer's files are laid:

    import edits_strip; edits_strip.edits(edit, must, J)

The rule is a file of ours, layer/.../strip/EuToolbarHold.kt (tested on the JVM). The edits below are the lines of
HeliBoard's that tell it what the person did, and the one line that asks it: SuggestionStripView.setToolbarVisibility
changes nothing while the hold stands. Every statement of HeliBoard's stays and runs as it did.
"""


def edits(edit, must, J):
    A = J + "keyboard/KeyboardActionListenerImpl.kt"
    L = J + "latin/LatinIME.java"
    S = J + "latin/suggestions/SuggestionStripView.kt"
    H = "com.eumeter.eukeyboard.strip.EuToolbarHold"

    # what the edits stand on: a toolbar key's press and a key's press arrive at the same place
    must(S, "a toolbar key's press is still given as a key code",
         "            onClickToolbarKey(view) { listener.onCodeInput(it, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false) }\n")
    must(L, "the strip's key codes still go to the key listener",
         "        mKeyboardActionListener.onCodeInput(codePoint, x, y, isKeyRepeat);\n")

    # ── the one question ──
    edit(S, "the toolbar is neither opened nor closed by the keyboard while Undo or Redo hold it",
         "    fun setToolbarVisibility(toolbarVisible: Boolean) {\n",
         "    fun setToolbarVisibility(toolbarVisible: Boolean) {\n"
         f"        if ({H}.holds() && toolbarVisible != toolbarContainer.isVisible) return // eukeyboard\n")

    # ── what tells it ──
    edit(A, "every key says whether it is Undo or Redo",
         "    override fun onCodeInput(primaryCode: Int, x: Int, y: Int, isKeyRepeat: Boolean) {\n        when (primaryCode) {\n",
         "    override fun onCodeInput(primaryCode: Int, x: Int, y: Int, isKeyRepeat: Boolean) {\n"
         f"        {H}.key(primaryCode, KeyCode.UNDO, KeyCode.REDO, android.os.SystemClock.uptimeMillis()) // eukeyboard\n"
         "        when (primaryCode) {\n")
    # the line "Kept: word, Undo" goes as soon as typing goes on (Jim, 2026-12-28)
    edit(A, "a key ends the strip's line of ours",
         f"        {H}.key(primaryCode, KeyCode.UNDO, KeyCode.REDO, android.os.SystemClock.uptimeMillis()) // eukeyboard\n",
         f"        {H}.key(primaryCode, KeyCode.UNDO, KeyCode.REDO, android.os.SystemClock.uptimeMillis()) // eukeyboard\n"
         "        com.eumeter.eukeyboard.words.EuUndo.typingWentOn() // eukeyboard\n")
    edit(L, "and so does a swipe",
         "    public void onStartBatchInput() {\n",
         "    public void onStartBatchInput() {\n        com.eumeter.eukeyboard.words.EuUndo.typingWentOn(); // eukeyboard\n")
    edit(A, "text given at once ends the hold",
         "    override fun onTextInput(text: String?) {\n",
         f"    override fun onTextInput(text: String?) {{\n        {H}.other() // eukeyboard\n")
    edit(A, "a key of a keyboard plugged in ends the hold",
         "        if (event.isHandled) {\n            inputLogic.onCodeInput(\n",
         f"        if (event.isHandled) {{\n            {H}.other() // eukeyboard\n            inputLogic.onCodeInput(\n")
    edit(L, "a swipe ends the hold",
         "    public void onStartBatchInput() {\n",
         f"    public void onStartBatchInput() {{\n        {H}.other(); // eukeyboard\n")
    edit(L, "a word picked ends the hold",
         "    public void pickSuggestionManually(final SuggestedWordInfo suggestionInfo) {\n",
         f"    public void pickSuggestionManually(final SuggestedWordInfo suggestionInfo) {{\n        {H}.other(); // eukeyboard\n")
    edit(L, "the keyboard going away ends the hold",
         '        Log.i(TAG, "hideWindow");\n',
         f'        Log.i(TAG, "hideWindow");\n        {H}.other(); // eukeyboard\n')
    edit(L, "another field ends the hold",
         "        super.onStartInputView(editorInfo, restarting);\n",
         "        super.onStartInputView(editorInfo, restarting);\n"
         f"        if (!restarting) {H}.other(); // eukeyboard: the same field started again is the undo's own doing\n")
    edit(L, "the field left ends the hold",
         "        super.onFinishInputView(finishingInput);\n",
         f"        super.onFinishInputView(finishingInput);\n        {H}.other(); // eukeyboard\n")
    edit(L, "a caret moved by a finger ends the hold, the undo's own move does not",
         "        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,\n                composingSpanStart, composingSpanEnd);\n",
         "        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,\n                composingSpanStart, composingSpanEnd);\n"
         f"        {H}.moved(android.os.SystemClock.uptimeMillis()); // eukeyboard\n")
    edit(S, "the arrow that opens and closes the toolbar ends the hold",
         "        if (view === toolbarExpandKey) {\n            setToolbarVisibility(toolbarContainer.visibility != VISIBLE)\n",
         f"        if (view === toolbarExpandKey) {{\n            {H}.other() // eukeyboard\n"
         "            setToolbarVisibility(toolbarContainer.visibility != VISIBLE)\n")
    edit(S, "a line of ours on the strip ends the hold",
         "EuStrip.noting()) return\n        setToolbarVisibility(false)\n",
         f"EuStrip.noting()) return\n        {H}.other() // eukeyboard\n        setToolbarVisibility(false)\n")
    edit(S, "a strip made anew starts unheld",
         "        if (mToolbarMode == ToolbarMode.TOOLBAR_KEYS) {\n            setToolbarVisibility(true)\n",
         f"        {H}.other() // eukeyboard\n"
         "        if (mToolbarMode == ToolbarMode.TOOLBAR_KEYS) {\n            setToolbarVisibility(true)\n")
