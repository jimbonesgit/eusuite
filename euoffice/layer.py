"""What euoffice's two apply scripts share (euoffice/CLAUDE.md: the one rule).

Not run by itself: android/apply.py and desktop/apply.py import it.

  - IDENTITY: the name, app id and vendor line handed to Collabora's own
    configure switches (--with-app-name, --with-app-package-name,
    --with-vendor, --with-info-url, --with-app-branding). Those switches are
    upstream's supported way to brand a build, so most of euoffice's layer is
    configure arguments and the branding folder, not edits.
  - Tree: a named edit of an upstream file always starts from upstream's own
    text (git HEAD of the tree at its release tag), never from whatever is on
    disk, so laying the layer twice is the same as laying it once, and a file
    is only rewritten when its content changes (no needless rebuild).
  - Every edit names the exact text it expects and stops the whole run when a
    release moved it: mend that one edit, nothing else.
"""
import os, shutil, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
BRANDING = os.path.join(HERE, "branding")

NAME = "euoffice"
APP_ID = "com.eumeter.euoffice"
# What About says ("This release was supplied by …"): true, and naming what it is built on
# is the descriptive use both trademark policies allow (docs/EUOFFICE.md §Trademarks).
VENDOR = "the eu family (built on Collabora Office, LibreOffice technology)"
INFO_URL = "https://www.collaboraoffice.com/"

# The interface languages built (Jim, 2026-11-20: "English, French, Japanese, German").
# To add one: put its code here (LibreOffice's codes: "es", "pt-BR", "zh-CN" …), rerun fetch.sh
# (it adds the language's translations), rebuild. Spelling, hyphenation and thesaurus follow
# docs/EUOFFICE.md §9.
LANGS = ["en-US", "fr", "ja", "de"]
# Collabora's translations (a separate repository), the branch matching the pinned release.
TRANSLATIONS = "https://gerrit.collaboraoffice.com/translations"
TRANSLATIONS_BRANCH = "distro/collabora/co-26.04"
# The engine's layer files and the fonts euoffice adds (docs/EUOFFICE.md §5).
ENGINE_XCD = os.path.join(HERE, "engine", "euoffice.xcd")
FONT_FILES = ["Gelasio-Regular.ttf", "Gelasio-Bold.ttf", "Gelasio-Italic.ttf", "Gelasio-BoldItalic.ttf",
              "selawk.ttf", "selawkb.ttf", "selawkl.ttf", "selawksb.ttf", "selawksl.ttf"]

# "The preferred font first; when it isn't installed, the closest" (Jim 2026-11-21): fontconfig
# aliases appended to the engine's own fc_local.snippet (docs/EUOFFICE.md §5.3). The engine's
# replacement table cannot do it in the apps: it is read only by the full office's start-up (not
# by the apps' engine kit), and only its "Always" rows are ever applied.
FONT_ALIASES = os.path.join(HERE, "engine", "fc_euoffice.snippet")
ENGINE_FC_SNIPPET = "engine/postprocess/fontconfig/fc_local.snippet"


def lay_font_aliases(t):
    """PATCH (both trees): euoffice's font aliases after upstream's fontconfig snippet."""
    t.write(ENGINE_FC_SNIPPET, t.upstream(ENGINE_FC_SNIPPET).rstrip("\n") + "\n\n"
            + open(FONT_ALIASES, encoding="utf-8").read())


# "Simple Markup" (Jim 2026-11-21: yes to trying it; docs/EUOFFICE.md §14.1): the engine's hidden
# view of tracked changes ("View Changes › Hidden": the final text, editable, recording on) keeps
# its change bars in the margin, the way Word's Simple Markup does. Upstream switches the bars off
# whenever the changes are hidden — that one condition in SwTextFrame::PaintExtraData. Dropping it
# alone would draw nothing: in the hidden view the line layout never records a change
# (SwRedlineItr::CheckLine answers only when changes are shown), so the bar asks the change table
# itself which lines a change touches. A deletion is not laid out in that view; it is a point
# between two characters, and its bar lands on the line whose text it followed (a deletion between
# two lines: the upper one; at a paragraph's start: its first line; at its end: its last).
# Printing and PDF export of the hidden view stay clean, as upstream's.
ENGINE_FRMPAINT = "engine/sw/source/core/text/frmpaint.cxx"
SIMPLE_MARKUP_HELPER = '''// euoffice (Simple Markup, docs/EUOFFICE.md §14.1): in the hidden view the line layout records no
// change (SwRedlineItr::CheckLine answers only when changes are shown), so the change bar asks the
// change table: does a change touch this line's text? A deletion is not laid out there; it counts
// on the line whose text it followed, on the first line at a paragraph's start, the last at its end.
static bool lcl_EuofficeLineHasChange(const SwTextFrame& rFrame, const IDocumentRedlineAccess& rIDRA,
                                      TextFrameIndex const nLineStart, TextFrameIndex const nLineEnd)
{
    SwPosition const aStart(rFrame.MapViewToModelPos(nLineStart));
    SwPosition const aEnd(rFrame.MapViewToModelPos(nLineEnd));
    SwRedlineTable::size_type n = rIDRA.GetRedlinePos(aStart.GetNode(), RedlineType::Any);
    if (n == SwRedlineTable::npos)
        n = rIDRA.GetRedlinePos(aEnd.GetNode(), RedlineType::Any);
    if (n == SwRedlineTable::npos)
        return false;
    bool const bFirst = !rFrame.IsFollow() && nLineStart == TextFrameIndex(0);
    bool const bLast = !rFrame.HasFollow() && sal_Int32(nLineEnd) >= rFrame.GetText().getLength();
    const SwRedlineTable& rTable = rIDRA.GetRedlineTable();
    for (; n < rTable.size(); ++n)
    {
        auto const [pStart, pEnd] = rTable[n]->StartEnd();
        if (bLast ? aEnd < *pStart : aEnd <= *pStart)
            break; // sorted by start: no later change touches this line
        if (bFirst ? aStart <= *pEnd : aStart < *pEnd)
            return true;
    }
    return false;
}

'''


def lay_simple_markup(t):
    """PATCH (both trees, an engine change): the hidden view of tracked changes keeps its change bars."""
    t.patch(ENGINE_FRMPAINT, [
        ("simple markup: the line test",
         "void SwTextFrame::PaintExtraData( const SwRect &rRect ) const\n{\n",
         SIMPLE_MARKUP_HELPER + "void SwTextFrame::PaintExtraData( const SwRect &rRect ) const\n{\n"),
        ("simple markup: bars stay on in the hidden view (on screen)",
         "    if (eHor != text::HoriOrientation::NONE\n"
         "        && !bWordSpacingIndicator\n"
         "        && (!IDocumentRedlineAccess::IsShowChanges(rIDRA.GetRedlineFlags())\n"
         "            || getRootFrame()->IsHideRedlines()))\n",
         "    // euoffice (Simple Markup): the hidden view keeps its change bars on screen; printed or\n"
         "    // exported as PDF it stays clean, as upstream's\n"
         "    bool const bEuofficeBars = getRootFrame()->IsHideRedlines()\n"
         "        && !pSh->GetViewOptions()->IsPDFExport() && !pSh->GetViewOptions()->IsPrinting();\n"
         "    if (eHor != text::HoriOrientation::NONE\n"
         "        && !bWordSpacingIndicator\n"
         "        && (!IDocumentRedlineAccess::IsShowChanges(rIDRA.GetRedlineFlags())\n"
         "            || (getRootFrame()->IsHideRedlines() && !bEuofficeBars)))\n"),
        ("simple markup: which lines carry a bar in the hidden view",
         "                bool bRed = bRedLine && aLine.GetCurr()->HasRedline();\n",
         "                bool bRed = bRedLine && (aLine.GetCurr()->HasRedline() // euoffice: Simple Markup\n"
         "                    || (bEuofficeBars && lcl_EuofficeLineHasChange(*this, rIDRA,\n"
         "                                                                  aLine.GetStart(), aLine.GetEnd())));\n"),
    ])


ENGINE_BUILD_TOOLS = "engine/solenv/gbuild/extensions/pre_BuildTools.mk"


def lay_cross_pocheck(t):
    """PATCH (the phone tree, a build-system line): a cross build with translations runs the engine's
    `pocheck` over the .po files, but upstream's list of tools built for the build machine leaves it
    out, so the first phone build stopped at "pocheck: not found" (2026-11-22, coda-26.04.5.3-1)."""
    t.patch(ENGINE_BUILD_TOOLS, [
        ("pocheck is a build-side tool too",
         "\t\tmakedepend \\\n",
         "\t\tmakedepend \\\n\t\tpocheck \\\n"),
    ])


# The family's apps, for the phone's <queries> (eu-seam's list; euoffice may call them).
FAMILY = ["com.eumeter.app", "com.eumeter.eufiles", "com.eumeter.euview", "com.eumeter.eumessages",
          "com.eumeter.keys", "com.eumeter.eulock", "com.eumeter.eumail"]


class Tree:
    def __init__(self, src):
        self.src = os.path.abspath(src)
        if not os.path.isdir(os.path.join(self.src, ".git")) and not os.path.isfile(os.path.join(self.src, ".git")):
            sys.exit(f"no git tree at {self.src} (run euoffice/fetch.sh)")
        self.changed = 0

    def upstream(self, rel):
        r = subprocess.run(["git", "-C", self.src, "show", f"HEAD:{rel}"], capture_output=True)
        if r.returncode != 0:
            sys.exit(f"upstream has no {rel} at this release: mend the layer (euoffice/CLAUDE.md)")
        return r.stdout.decode("utf-8")

    def write(self, rel, text):
        path = os.path.join(self.src, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        if os.path.exists(path) and open(path, encoding="utf-8").read() == text:
            return
        open(path, "w", encoding="utf-8").write(text)
        self.changed += 1

    def patch(self, rel, edits):
        """edits: [(name, old, new[, count])] applied in order to upstream's text of rel."""
        text = self.upstream(rel)
        for e in edits:
            name, old, new = e[:3]
            count = e[3] if len(e) > 3 else 1
            n = text.count(old)
            if n != count:
                sys.exit(f"edit '{name}': expected {count} of the text in {rel}, found {n}. Upstream moved it; mend this edit.")
            text = text.replace(old, new)
        self.write(rel, text)

    def overlay(self, rel, source):
        """A layer-only file of ours, laid beside upstream's (never over one of theirs)."""
        r = subprocess.run(["git", "-C", self.src, "cat-file", "-e", f"HEAD:{rel}"], capture_output=True)
        if r.returncode == 0:
            sys.exit(f"overlay '{rel}' would replace an upstream file: that is a patch, not an overlay")
        self.write(rel, open(source, encoding="utf-8").read())

    def lay(self, rel, text):
        """A layer-only file whose content the layer makes (from layer.py's lists), laid beside upstream's."""
        r = subprocess.run(["git", "-C", self.src, "cat-file", "-e", f"HEAD:{rel}"], capture_output=True)
        if r.returncode == 0:
            sys.exit(f"'{rel}' would replace an upstream file: that is a patch, not an overlay")
        self.write(rel, text)

    def copy_upstream(self, src_rel, rel):
        """A layer-only file whose content is another upstream file (binary-safe), laid beside theirs."""
        r = subprocess.run(["git", "-C", self.src, "cat-file", "-e", f"HEAD:{rel}"], capture_output=True)
        if r.returncode == 0:
            sys.exit(f"copy '{rel}' would replace an upstream file: that is a patch, not an overlay")
        data = subprocess.run(["git", "-C", self.src, "show", f"HEAD:{src_rel}"], capture_output=True)
        if data.returncode != 0:
            sys.exit(f"upstream has no {src_rel} at this release: mend the layer (euoffice/CLAUDE.md)")
        path = os.path.join(self.src, rel)
        if os.path.exists(path) and open(path, "rb").read() == data.stdout:
            return
        open(path, "wb").write(data.stdout)
        self.changed += 1

    def remove(self, rel):
        """Takes away a layer-only file an older layer laid and this one no longer does."""
        path = os.path.join(self.src, rel)
        if os.path.exists(path):
            os.remove(path); self.changed += 1
