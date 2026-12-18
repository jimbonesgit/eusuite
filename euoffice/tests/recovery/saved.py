#!/usr/bin/env python3
"""A recovery copy is never offered for a document saved since (Jim 2026-12-18: "when i specifically saved
where i wanted it to be the untitled version isnt an unsaved thing to ask about").
1. euSameContent (layer_use.RECOVERY_SAME), compiled alone against QtCore and run on made-up files: the same
   document saved twice (other dates, other packing) is the same; any change of content is not.
2. The Save As edit (desktop/apply.py): the old appDocId's copy goes before the new appDocId is taken, in the
   loaddocument that follows a Save As; checked on upstream's text and, if laid, on the tree.
Seconds, no build, nothing started that stays. Run: python3 euoffice/tests/recovery/saved.py"""
import os, shutil, subprocess, sys, tempfile, zipfile

sys.dont_write_bytecode = True
here = os.path.dirname(os.path.abspath(__file__))
root = os.path.dirname(os.path.dirname(here))
sys.path.insert(0, root)
import layer_use  # noqa: E402

failed = []


def check(what, ok):
    print(("ok    " if ok else "FAIL  ") + what)
    if not ok:
        failed.append(what)


def office(path, body, core="2026-12-18T10:00:00Z", extra=None, method=zipfile.ZIP_DEFLATED, when=(2026, 12, 18, 10, 0, 0)):
    with zipfile.ZipFile(path, "w", method) as z:
        parts = {"[Content_Types].xml": "<Types/>", "word/document.xml": body,
                 "docProps/core.xml": f"<core><modified>{core}</modified></core>",
                 "docProps/app.xml": f"<app><TotalTime>{len(core)}</TotalTime></app>"}
        parts.update(extra or {})
        for name, text in parts.items():
            z.writestr(zipfile.ZipInfo(name, when), text, method)


work = tempfile.mkdtemp(prefix="eu-recovery-test-")
try:
    # 1. the comparison, alone
    flags = subprocess.run(["pkg-config", "--cflags", "--libs", "Qt6Core"], capture_output=True, text=True)
    if flags.returncode != 0:
        sys.exit("no Qt6Core for the compiler (pkg-config Qt6Core)")
    src = os.path.join(work, "same.cpp")
    with open(src, "w") as f:
        f.write("#include <QFile>\n#include <QMap>\n#include <QPair>\n#include <QRegularExpression>\n#include <cstdio>\n"
                "namespace {\n" + layer_use.RECOVERY_SAME + "}\n"
                "int main(int argc, char** argv) { if (argc != 3) return 2;"
                " std::puts(euSameContent(QString::fromLocal8Bit(argv[1]), QString::fromLocal8Bit(argv[2])) ? \"same\" : \"other\"); return 0; }\n")
    exe = os.path.join(work, "same")
    cc = subprocess.run(["g++", "-std=c++17", "-fPIC", "-Wall", "-Werror", src, "-o", exe] + flags.stdout.split(),
                        capture_output=True, text=True)
    if cc.returncode != 0:
        sys.exit("RECOVERY_SAME does not compile alone:\n" + cc.stderr)

    def same(a, b):
        return subprocess.run([exe, a, b], capture_output=True, text=True, timeout=30).stdout.strip() == "same"

    p = lambda n: os.path.join(work, n)
    office(p("copy.docx"), "<w:body>Dear Jim</w:body>")
    office(p("saved.docx"), "<w:body>Dear Jim</w:body>", core="2026-12-18T10:05:00Z", when=(2026, 12, 18, 10, 5, 0),
           extra={"docProps/thumbnail.jpeg": "picture"})
    office(p("stored.docx"), "<w:body>Dear Jim</w:body>", method=zipfile.ZIP_STORED, when=(2026, 12, 18, 11, 0, 0))
    office(p("more.docx"), "<w:body>Dear Jim, and more</w:body>", core="2026-12-18T10:05:00Z")
    office(p("part.docx"), "<w:body>Dear Jim</w:body>", extra={"word/media/image1.png": "png"})
    office(p("odf.odt"), "x", extra={"content.xml": "<text>hello</text>", "meta.xml": "<m>1</m>", "settings.xml": "<s>view 1</s>"})
    office(p("odf2.odt"), "x", extra={"content.xml": "<text>hello</text>", "meta.xml": "<m>2</m>", "settings.xml": "<s>view 2</s>"})
    with open(p("a.txt"), "w") as f: f.write("one line\n")
    with open(p("b.txt"), "w") as f: f.write("one line\n")
    with open(p("c.txt"), "w") as f: f.write("one line, changed\n")
    with open(p("copy.docx"), "rb") as f: whole = f.read()
    with open(p("cut.docx"), "wb") as f: f.write(whole[: len(whole) - 30])

    check("the same document saved again (new dates, a picture of its page) is the same", same(p("copy.docx"), p("saved.docx")))
    check("… packed another way, at another time", same(p("copy.docx"), p("stored.docx")))
    check("text typed after the copy: not the same", not same(p("copy.docx"), p("more.docx")))
    check("a part added (a picture): not the same", not same(p("copy.docx"), p("part.docx")))
    check("OpenDocument: its meta and view settings left out", same(p("odf.odt"), p("odf2.odt")))
    check("plain text, byte for byte: equal", same(p("a.txt"), p("b.txt")))
    check("plain text changed: not the same", not same(p("a.txt"), p("c.txt")))
    check("a zip and a plain file: not the same", not same(p("copy.docx"), p("a.txt")))
    check("a broken zip is never the same", not same(p("cut.docx"), p("copy.docx")))
    check("a file that is not there is never the same", not same(p("copy.docx"), p("gone.docx")))

    # 2. the Save As edit
    with open(os.path.join(root, "desktop", "apply.py")) as f:
        text = f.read()
    anchor = "        // Generate a new appDocId\\n        _document._appDocId = coda::generateNewAppDocId();\\n"
    check("desktop/apply.py removes the old appDocId's copy before the new appDocId",
          ('"        euRecoveryRemove(euRecoveryId(_document._appDocId)); // euoffice: saved as, nothing left unsaved\\n"\n'
           '         "' + anchor + '"') in text)
    tree = os.environ.get("EUOFFICE_DESKTOP_TREE", os.path.join(os.path.dirname(os.path.dirname(root)), "euoffice-collabora", "src"))
    if os.path.isdir(os.path.join(tree, "qt")):
        up = subprocess.run(["git", "-C", tree, "show", "HEAD:qt/Bridge.cpp"], capture_output=True, text=True).stdout
        block = up[up.find('tokens.equals(0, "loaddocument")'):]
        block = block[: block.find("else if (tokens.equals(0,")]
        real = anchor.replace("\\n", "\n")
        check("upstream: the new appDocId is taken once, in loaddocument (the step after a Save As)",
              up.count(real) == 1 and real in block and "saveas" in open(os.path.join(tree, "browser/src/app/Socket.ts")).read())
        laid = open(os.path.join(tree, "qt/Bridge.cpp")).read()
        if laid != up:
            i = laid.find("euRecoveryRemove(euRecoveryId(_document._appDocId)); // euoffice: saved as")
            check("the laid tree: the copy goes just before the new appDocId", i >= 0 and laid.find("generateNewAppDocId()", i) - i < 200)
            check("the laid tree: the list lets go of a copy a saved file holds", "if (euRecoverySaved(copy," in laid)
    else:
        print("skip  no desktop tree beside the repo: upstream's text not checked")
finally:
    shutil.rmtree(work, ignore_errors=True)

if failed:
    sys.exit(f"{len(failed)} failed")
print("all passed")
