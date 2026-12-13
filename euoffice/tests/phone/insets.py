#!/usr/bin/env python3
"""The editor clear of the system's bars (android/apply.py 5g), read in the LAID LOActivity.java.

    insets.py TREE        (TREE: the phone tree's root)

Not a run: nothing here can show Android handing the bars' sizes out. It checks what the fix rests
on, in the file the APK is compiled from: the web view's listener turns the status bar, the
navigation bar and the keyboard into margins, and the sizes are asked for again right after the
listener is set, inside the set-up that may come after Android's first hand-out (the document
copied off the main thread, the unpacking after an update). Exits 1 when one does not hold.
"""
import os, re, sys

tree = sys.argv[1]
text = open(os.path.join(tree, "android/lib/src/main/java/org/libreoffice/androidlib/LOActivity.java")).read()
bad = 0


def say(ok, name):
    global bad
    bad += not ok
    print(("ok   " if ok else "FAIL ") + name)


body = text[text.index("private void initUI()"):]
listener = body.find("mWebView.setOnApplyWindowInsetsListener(")
ask = body.find("mWebView.requestApplyInsets();")
load = body.find("mWebView.setWebChromeClient(")
say(listener >= 0, "the web view has upstream's listener for the bars' sizes")
block = body[listener:ask] if 0 <= listener < ask else ""
say("WindowInsets.Type.systemBars()" in block and "WindowInsets.Type.ime()" in block,
    "it counts the status bar, the navigation bar and the keyboard")
say(all(f"mlp.{m}Margin = insets.{m};" in block for m in ("left", "top", "right", "bottom")),
    "and keeps the page out from under each of them, on all four sides")
say(0 <= listener < ask and (load < 0 or ask < load), "the sizes are asked for again once the listener is set")
on_create = text[text.index("protected void onCreate("):text.index("public void onConfigurationChanged(")]
late = "EuofficeOpen.start(" in text and "onPostExecute" in text[text.index("private void init()"):text.index("private void initUI()")]
say("init();" in on_create and late and not re.search(r"setOnApplyWindowInsetsListener", on_create),
    "(why: the set-up can come after onCreate, when the first hand-out has gone by)")
sys.exit(1 if bad else 0)
