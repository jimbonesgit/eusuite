#!/usr/bin/env python3
"""docs/PERMISSIONS.md, made from the written lists, so the page cannot say something the lists do not.

   permissions-doc.py           writes docs/PERMISSIONS.md from every phone app's <app>/permissions.allow
   permissions-doc.py --check   writes nothing: exits 1 if the page is not what the lists make, if a phone app has no
                                list, if a line gives no reason, or if an app that never has internet names it
                                (scripts/release/test-apk-permissions.sh and scripts/publish-release.sh run this)

The lists are what the install and the release read a BUILT app against (scripts/release/check-apk-permissions.py);
this page is only their words in one place. Change a list, then run this.
"""
import importlib.util
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("gate", os.path.join(HERE, "check-apk-permissions.py"))
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)
PAGE = os.path.join(gate.ROOT, "docs", "PERMISSIONS.md")


def cell(text):
    return text.replace("|", "\\|")


def page():
    out = ["# What every phone app of the family asks Android for",
           "",
           "MADE BY `scripts/release/permissions-doc.py` from each app's `permissions.allow`: do not edit this page, change",
           "the app's list and run the script (`--check` fails when the two differ, and a release is not gathered then).",
           "",
           "Jim, 2026-12-25: \"written permissions list for every phone app\". Each app has one file, `<app>/permissions.allow`",
           "(eumeter's is `app/permissions.allow`), naming every permission its built APK may list and why it holds it.",
           "`install-phone.sh` and `scripts/publish-release.sh` read the BUILT file against it",
           "(`scripts/release/check-apk-permissions.py`): an APK that lists one more is not installed and not published.",
           "The source's manifest is not enough to go by: libraries add permissions of their own when an app is built,",
           "which is how eusafe carried four that nobody had asked for (docs/EUSAFE.md §14.43).",
           "",
           "- A permission is added to a list only on Jim's word. A library's that the app does not need is taken out in",
           "  the app's manifest (`tools:node=\"remove\"`).",
           "- " + ", ".join(a for a in gate.PHONE_APPS if a in gate.NO_INTERNET) + " never hold the internet",
           "  permission: the check refuses it for them whatever a list says.",
           "- A name that starts `com.eumeter.` is the family's own or the app's own: Android gives it only to apps signed",
           "  with the family's key, never asks a person for it, and it reaches nothing of the phone's.",
           "- \"IN QUESTION\" marks a permission that came with the program a layer app is built on (Firefox, SmartTube,",
           "  Collabora Office) and that Jim has not yet said to keep or take out.",
           "",
           "## In short",
           "",
           "| App | Internet | Android's permissions | The family's and its own |",
           "|---|---|---|---|"]
    lists = {app: gate.allowed(gate.list_of(app)) for app in gate.PHONE_APPS}
    for app, allow in lists.items():
        own = [n for n in allow if n.startswith("com.eumeter.")]
        out.append(f"| {app} | {'yes' if gate.INTERNET in allow else 'no'} | {len(allow) - len(own)} | {len(own)} |")
    for app, allow in lists.items():
        out += ["", f"## {app}", "", f"`{os.path.relpath(gate.list_of(app), gate.ROOT)}`", "", "| Permission | Why |", "|---|---|"]
        out += [f"| `{name}` | {cell(why)} |" for name, why in allow.items()]
    return "\n".join(out) + "\n"


def main(argv):
    if argv not in ([], ["--check"]):
        print(__doc__)
        return 2
    if not gate.check_lists():
        return 1
    text = page()
    if argv == ["--check"]:
        have = open(PAGE, encoding="utf-8").read() if os.path.isfile(PAGE) else ""
        if have != text:
            print("docs/PERMISSIONS.md is not what the lists make: run scripts/release/permissions-doc.py and commit the page.")
            return 1
        print("docs/PERMISSIONS.md says what the lists say.")
        return 0
    open(PAGE, "w", encoding="utf-8").write(text)
    print(f"wrote docs/PERMISSIONS.md ({len(gate.PHONE_APPS)} apps).")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
