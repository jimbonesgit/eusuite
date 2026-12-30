#!/usr/bin/env python3
"""The family's look, checked: corners first, then what else a machine can see (docs/FAMILY_UI.md §21).

  scripts/check-family-look.py              a table per app, then one line; exit 0 only when nothing is left
  scripts/check-family-look.py --list       every finding as  app  file:line  kind  what is there -> what the family has
  scripts/check-family-look.py --app eutime --kind corner --list      narrowed (both may be repeated)
  scripts/check-family-look.py --release    one line only (scripts/publish-release.sh): "family look good: …" or the count
  scripts/check-family-look.py --unused     the excuses in the allow-list that excuse nothing any more
  scripts/check-family-look.py --name-corners --app eusafe
                                            REWRITES that app's Kotlin: a corner already on the family's scale gets its
                                            name (RoundedCornerShape(12.dp) -> EuShapes.Card, the import added). Nothing
                                            a person can see changes; corners off the scale are left for a person.

Reads source only (Kotlin, the layers' CSS and XML, eumaps' web CSS): nothing is built, started or fetched. About
three seconds.

WHAT IS A FINDING
  corner   a corner written as a number where the family has a name: RoundedCornerShape(…), CutCornerShape(…),
           a drawn CornerRadius(n.dp) off the scale, border-radius in CSS, android:radius in XML.
           The family's corners are eu-look EuShapes: Square 0, Badge 4, Small 8, Card 12, Sheet 20, Full 28, Pill.
  amber    the accent or the mark's colours written as a literal. LISTED ONLY, never counted: whether amber is real
           news there cannot be judged by a machine, so a person reads the list (--list --kind amber)
  colour   any other colour written as a literal where a role of the theme (or EuPalette) is meant
  topbar   a bar drawn by hand (Material's TopAppBar, or a back arrow beside a titleLarge) where EuTopBar is the rule
  filled   a filled Button (the rule is tonal; filled is the weighty commit, §10) or an ElevatedButton (never used)
  emdash   an em dash in words a person reads, written as the character or as its escape (\\u2014). A string that is
           nothing but the dash is passed over: it is the mark of an empty cell (no value, no answer), not a
           sentence's dash
  font     a font size that is not one of the type scale's (45, 28, 22, 16, 14, 12, 11 sp)
  opening  a phone app whose opening screen (what Android shows with the mark before the app draws) is not the
           family's dark ground whatever the phone's mode (§19): a theme of a launcher screen that is not a child of
           eu-look's Theme.Eu.Opening, that names a ground of its own, or that has a night copy; a layer whose
           apply.py no longer names that ground in its upstream's opening theme
  select   words that can be selected (Compose's SelectionContainer) given a share of a row or a place in a column:
           SelectionContainer( with a modifier that holds .weight( or .align( (written there, or in a val of the same
           file), with a modifier the part was handed (its caller may give a weight), or with a weight on what
           stands directly inside it. Compose's container loses all of these, on the computer and on the phone, and
           what stands after the words in the row is then 0 wide and gone (2026-12-26). The form is eu-look's
           EuSelectable(Modifier.weight(1f)) { … }. Places in modules that are in another hand are in SELECT_WAITS
           below: they are PRINTED at every run until they are mended, and are not counted
  field    a box with a field in it that is Material's AlertDialog: AlertDialog( with a text field written inside it
           (TextField(, OutlinedTextField(, EuOutlinedTextField(, a SearchField(). On a phone on its side with its
           keyboard up 122 dp are left and such a box takes 190: its buttons lie under the keyboard (seen in eubooks,
           2026-12-27). The form is eu-look's EuFieldBox (§7), which every app took that day. Places in a module
           that is in another hand, or that is changed only through its layer, are in FIELD_WAITS below: PRINTED at
           every run until they are mended, and not counted. A field the box only reaches through a part it calls
           is not seen by this rule
  unseen   a program on the computer that can go on with no window (it starts with --hidden, it puts its window away
           when closed, it marks its window not wanted) in a module that has no tray icon to be seen and quit from
           (§22: closing the window closes the app; it goes on only in the tray, by the person's choice). Each such
           line where there is no tray is either a fault or excused with the reason nobody is left hunting
  scroll   a list or a column that scrolls up and down on a computer with no bar at its edge (eu-look EuScrollbar):
           a mouse has nothing to take hold of and a long list does not show where in it one stands. Held, so far,
           for the apps named in SCROLL_HELD (eufiles: Jim, 2026-12-26, "a scrollbar missing"). In screens the phone
           draws too (ui-core's file manager) a list is a BarLazyColumn and a scrolling column a BarColumn or has an
           EdgeBar over it (EdgeBars.kt); in a computer's own files the bar is EuScrollbar, in the same file

AN EXCUSE is a line of scripts/family-look-allow.txt:   kind | path (glob) | text on the line, or * | the reason
A reason is required. An excuse with no reason, or a kind that does not exist, stops the check.
"""
import bisect
import fnmatch
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ALLOW = os.path.join(ROOT, "scripts", "family-look-allow.txt")
KINDS = ["corner", "amber", "colour", "topbar", "filled", "emdash", "font", "select", "field", "opening", "unseen", "scroll"]

# The folders whose scrolling is held to the family's bar (kind `scroll`), each with how a bar is known to be there:
# "shared" (screens the phone draws too: only through EdgeBars.kt) or "desk" (a computer's own files: EuScrollbar).
# Another app is added here when its lists have their bars.
SCROLL_HELD = [
    ("ui-core/src/main/kotlin/com/eumeter/ui/filesmanager", "shared"),
    ("eufiles-desktop/src/main", "desk"),
]
RE_SCROLLS = re.compile(r"(?<![\w.])(LazyColumn|LazyVerticalGrid)\s*\(|\.(verticalScroll)\s*\(")

# app -> the folders that are its own. The longest matching folder decides, so ui-core's file manager is eufiles'.
APPS = [
    ("eumeter", ["app", "desktop", "ui-core", "core-sync", "eu-widget-kit"]),
    ("eu-look", ["eu-look", "eu-common", "eu-seam", "eu-desk"]),
    ("eusync", ["eusync", "eusync-desktop", "eusync-core"]),
    ("euhome", ["euhome", "euhome-desktop"]),
    ("euview", ["euview", "euview-desktop"]),
    ("eufiles", ["eufiles", "eufiles-desktop", "ui-core/src/main/kotlin/com/eumeter/ui/filesmanager"]),
    ("euweather", ["euweather", "euweather-desktop"]),
    ("eumessages", ["eumessages", "eumessages-desktop"]),
    ("eutime", ["eutime", "eutime-desktop"]),
    ("eusafe", ["eusafe", "eusafe-ui", "eusafe-desktop", "eusafe-core"]),
    ("eubooks", ["eubooks", "eubooks-desktop", "eubooks-core"]),
    ("eustudio", ["eustudio", "eustudio-desktop", "eustudio-core"]),
    ("eumusic", ["eumusic"]),
    ("euinstaller", ["euinstaller", "euinstaller-desktop"]),
    ("eureferences", ["eureferences", "eureferences-desktop", "eureferences-core"]),
    ("eucalendar", ["eucalendar", "eucalendar-desktop"]),
    ("eumaps", ["eumaps/web", "eumaps/android"]),
    ("eubrowser", ["eubrowser/desktop/layer", "eubrowser/android/layer"]),
    ("eumail", ["eumail/desktop/layer", "eumail/android/layer"]),
    ("eutube", ["eutube/desktop/layer", "eutube/android/layer"]),
    ("euoffice", ["euoffice/branding", "euoffice/android/layer"]),
    ("eukeyboard", ["eukeyboard/android/layer"]),
]
SKIP_DIRS = {"build", "out", "node_modules", ".gradle", ".git", "test", "androidTest", "tests", "__pycache__", ".venv",
             "art", "engine", "vendor", "dist", "debug", "preview"}

# Selectable words that lose their weight, in modules another hand is working in (2026-12-26): path, what is on the line.
# Printed at every run, never counted. Take a line out when its place is mended (the check says when it finds nothing).
SELECT_WAITS = [
]

# Boxes with a field that are still Material's AlertDialog (kind field), each with who holds it: path, what is on the
# line of its AlertDialog(, the holder and why it waits. Printed at every run, never counted; taken out when mended.
FIELD_WAITS = [
    ("eusafe-ui/kotlin/com/eumeter/keys/ui/KindScreens.kt", "AlertDialog(", "eusafe's helper: a round is open in eusafe-ui (2026-12-27)"),
    ("eusafe-ui/kotlin/com/eumeter/keys/ui/ShareScreens.kt", "AlertDialog(", "eusafe's helper: a round is open in eusafe-ui (2026-12-27)"),
    ("eubrowser/android/layer/home/EubrowserHomeGrid.kt", "AlertDialog(", "eubrowser: changed only through its layer (eubrowser/CLAUDE.md)"),
    ("eu-widget-kit/src/main/kotlin/com/eumeter/widgetkit/EuWidgetConfigActivity.kt", "AlertDialog(", "the kit has no eu-look (the apps that take it compile the look themselves, a second copy would collide): the box needs the look as a module, or to be handed in by the app"),
]

SCALE = [(4, "Badge"), (8, "Small"), (12, "Card"), (20, "Sheet"), (28, "Full")]
SCALE_DP = {n for n, _ in SCALE}
THEME_SLOT = {"extraSmall": 4, "small": 8, "medium": 12, "large": 20, "extraLarge": 28}
TYPE_SCALE = {45, 28, 22, 16, 14, 12, 11}  # display, headline, titleLarge, title/body, body/label, bodySmall, labelSmall
AMBER = {"D4860A": "EuPalette.AmberGlow (colorScheme.primary)", "8A5500": "EuPalette.AmberGlowDim",
         "E8B84B": "EuPalette.GoldBright", "FDD835": "EuPalette.ArcHigh", "FD5F3A": "EuPalette.LogoOrange (the mark only)",
         "FBB82E": "EuPalette.LogoAmber (the mark only)"}
TONES = {"14110E": "EuPalette.BackgroundDeep (colorScheme.background)", "1C1815": "EuPalette.SurfaceDark (surface)",
         "262119": "EuPalette.SurfaceElevated (surfaceVariant)", "2E2820": "EuPalette.SurfaceOverlay (surfaceContainerHigh)",
         "E4DACD": "EuPalette.OnSurfaceWarm (onSurface)", "9A8878": "EuPalette.OnSurfaceMuted (onSurfaceVariant)",
         "332C26": "EuPalette.OutlineSubtle (outline)", "CF4A35": "EuPalette.WarmError (error)",
         "F5EFE6": "EuPalette.LightPage", "E6DCCB": "EuPalette.LightTop", "1A130A": "EuPalette.LightInk"}


def nearest(dp):
    """The family's name(s) for a corner of dp: the step it is on, or the one or two it lies between."""
    if dp <= 0:
        return "EuShapes.Square"
    for n, name in SCALE:
        if abs(dp - n) < 0.01:
            return "EuShapes.%s (the same corner)" % name
    lower = [(n, s) for n, s in SCALE if n < dp]
    upper = [(n, s) for n, s in SCALE if n > dp]
    if dp < 4:
        return "EuShapes.Pill for a slim bar, else EuShapes.Badge (4 dp)"
    out = []
    if lower:
        out.append("EuShapes.%s (%d dp)" % (lower[-1][1], lower[-1][0]))
    if upper:
        out.append("EuShapes.%s (%d dp)" % (upper[0][1], upper[0][0]))
    return " or ".join(out) + ", by what the thing is"


RE_LEX = re.compile(r'//[^\n]*|/\*.*?\*/|"""(.*?)"""|"((?:\\.|[^"\\\n])*)"|\'(?:\\.|[^\'\\\n])*\'', re.S)


def lex(text):
    """Kotlin/Java source -> (the code with comments and string bodies blanked, {line: [string literal bodies]})."""
    strs = {}
    nl = [m.start() for m in re.finditer("\n", text)]

    def blank(m):
        t = m.group(0)
        if t[0] == "/":
            return re.sub(r"[^\n]", " ", t)
        if t[0] == "'":
            return "' '"
        body = m.group(1) if m.group(1) is not None else m.group(2)
        if "\u2014" in body or "\\u2014" in body:  # the character, or its escape as Kotlin writes it
            strs.setdefault(bisect.bisect_left(nl, m.start()) + 1, []).append(" ".join(body.split()))
        return '"' + "\n" * body.count("\n") + '"'

    return RE_LEX.sub(blank, text), strs


RE_SHAPE = re.compile(r"\b(RoundedCornerShape|AbsoluteRoundedCornerShape|CutCornerShape|AbsoluteCutCornerShape)\s*\(")
RE_THEME = re.compile(r"\b(extraSmall|small|medium|large|extraLarge)\s*=\s*RoundedCornerShape\(\s*([\d.]+)\.dp\s*\)")
RE_DRAWN = re.compile(r"\bCornerRadius\(\s*([\d.]+)\.dp")
RE_COLOR = re.compile(r"\bColor\(\s*0x([0-9A-Fa-f]{8}|[0-9A-Fa-f]{6})\s*\)")
RE_FONT = re.compile(r"\bfontSize\s*=\s*([\d.]+)\.sp\b")
RE_BUTTON = re.compile(r"(?:(?<=[^\w.])|^)(Button|ElevatedButton) ?\(", re.M)
RE_BAR = re.compile(r"\b(TopAppBar|CenterAlignedTopAppBar|MediumTopAppBar|LargeTopAppBar|SmallTopAppBar)\s*\(")
RE_LOG = re.compile(r"\b(Log\.[a-z]\(|println\(|print\(|logger?\.|Diag\w*\.|diag\(|trace\(|error\(|require\(|check\(|throw\b|TODO\(|System\.err)")


RE_SELECT = re.compile(r"\bSelectionContainer\s*(\(|\{)")
RE_PARENT_READS = re.compile(r"\.(weight|align|alignBy|alignByBaseline|matchParentSize|animateItem|animateItemPlacement)\s*\(")
SELECT_FORM = "eu-look EuSelectable(<the same modifier>) { … }: Compose's SelectionContainer loses it and what follows in the row is gone"


def select_findings(code):
    """(position, what is there) for each SelectionContainer that is given what only its parent reads (docstring, select)."""
    out = []
    for m in RE_SELECT.finditer(code):
        if re.search(r"\bfun\s+$", code[max(0, m.start() - 8):m.start()]):  # a part of that name of the file's own
            continue
        i, args = m.end(), ""
        if m.group(1) == "(":
            depth = 1
            while i < len(code) and depth:
                depth += code[i] == "("
                depth -= code[i] == ")"
                i += 1
            args = " ".join(code[m.end():i - 1].split())
            j = i
            while j < len(code) and code[j] in " \t\n":
                j += 1
            i = j + 1 if j < len(code) and code[j] == "{" else -1
        # the modifier: the argument named so, else the first one that is not named
        parts, depth, last = [], 0, 0
        for k, ch in enumerate(args):
            depth += ch in "([{"
            depth -= ch in ")]}"
            if ch == "," and depth == 0:
                parts.append(args[last:k].strip()); last = k + 1
        parts.append(args[last:].strip())
        named = [p.split("=", 1)[1].strip() for p in parts if re.match(r"modifier\s*=", p)]
        mod = named[0] if named else next((p for p in parts[:1] if p and not re.match(r"\w+\s*=[^=]", p)), "")
        if mod:
            reads = RE_PARENT_READS.search(mod)
            name = re.match(r"[A-Za-z_]\w*", mod)
            if reads:
                out.append((m.start(), "SelectionContainer given ." + reads.group(1) + "("))
            elif name and name.group(0) != "Modifier":
                n = re.escape(name.group(0))
                val = re.search(r"\bva[lr]\s+" + n + r"\b[^=\n]*=([^\n]*)", code)
                if re.search(r"\b" + n + r"\s*:\s*Modifier\b", code):
                    out.append((m.start(), "SelectionContainer given a modifier it was handed (%s): a caller's weight is lost" % name.group(0)))
                elif val is None:
                    out.append((m.start(), "SelectionContainer given a modifier the check cannot read (%s)" % name.group(0)))
                elif RE_PARENT_READS.search(val.group(1)):
                    out.append((m.start(), "SelectionContainer given %s, which holds .%s(" % (name.group(0), RE_PARENT_READS.search(val.group(1)).group(1))))
        if i > 0:  # what stands directly inside it: a weight there is read by the container, not by the row
            depth, k, direct = 1, i, []
            while k < len(code) and depth:
                ch = code[k]
                if ch == "{":
                    depth += 1
                elif ch == "}":
                    depth -= 1
                elif depth == 1:
                    direct.append(ch)
                k += 1
            reads = RE_PARENT_READS.search("".join(direct))
            if reads:
                out.append((m.start(), "." + reads.group(1) + "( on what stands directly inside a SelectionContainer"))
    return out


RE_BOX = re.compile(r"(?<![\w])AlertDialog\s*\(")
RE_FIELD = re.compile(r"(?<![\w])(?:\w*TextField|\w*SearchField)\s*\(")
FIELD_FORM = "eu-look EuFieldBox (§7): on a phone on its side with its keyboard up an AlertDialog's buttons lie under the keyboard"


def field_findings(code):
    """(position, what is there) for each AlertDialog( that has a text field written inside it (docstring, field)."""
    out = []
    for m in RE_BOX.finditer(code):
        if re.search(r"\bfun\s+$", code[max(0, m.start() - 8):m.start()]):  # a part of that name of the file's own
            continue
        i, depth = m.end(), 1
        while i < len(code) and depth:
            depth += code[i] in "([{"
            depth -= code[i] in ")]}"
            i += 1
        f = RE_FIELD.search(code, m.end(), i)
        if f:
            out.append((m.start(), "an AlertDialog with a field in it (%s)" % f.group(0).rstrip("( ")))
    return out


def args_of(code, start):
    """The text between the parenthesis at start-1 and its partner on this line (or the line's end)."""
    depth, j = 1, start
    while j < len(code) and depth:
        depth += code[j] == "("
        depth -= code[j] == ")"
        j += 1
    return code[start:j - 1 if depth == 0 else j].strip()


def shape_finding(name, args):
    a = args.replace(" ", "").replace(".dp2p()", ".dp")  # (eusync-desktop writes its dp through a helper of that name)
    if name.endswith("CutCornerShape"):
        return "%s(%s)" % (name, args), "the family cuts no corner: a named EuShapes shape"
    m = re.fullmatch(r"([\d.]+)\.dp", a)
    if m:
        return "%s dp" % m.group(1), nearest(float(m.group(1)))
    if re.fullmatch(r"(percent=)?(50|100)", a) or a in ("50.percent",):
        return "fully round, written out", "EuShapes.Pill (the same corner)"
    m = re.fullmatch(r"topStart=([\d.]+)\.dp,topEnd=([\d.]+)\.dp", a)
    if m and m.group(1) == m.group(2):
        v = float(m.group(1))
        if v == 28:
            return "top corners 28 dp", "EuShapes.SheetTop (the same corner)"
        return "top corners %s dp" % m.group(1), "EuShapes.SheetTop (28 dp) for a sheet at the foot, else EuShapes.top(…) of " + nearest(v)
    if re.search(r"(top|bottom)(Start|End)=", a):
        return "corners one by one: " + args[:60], "EuShapes.top / bottom / start / end of a named shape"
    return "a computed corner: " + args[:60], "a named EuShapes shape, or an excuse saying what it follows"


def scan_kotlin(rel, text, add, ui=True):
    if not any(w in text for w in ("Corner", "Color(", "fontSize", "Button", "TopAppBar", "\u2014", "\\u2014", "ArrowBack", "SelectionContainer", "AlertDialog")):
        return
    code, strs = lex(text)
    nl = [m.start() for m in re.finditer("\n", code)]

    def line(pos):
        return bisect.bisect_left(nl, pos) + 1

    def text_of(no):
        return code[(nl[no - 2] + 1) if no > 1 else 0:nl[no - 1] if no <= len(nl) else len(code)]

    def found(regex, word):
        return regex.finditer(code) if word in code else ()  # a plain search first: a regex over every file is slow

    if not rel.endswith("eu-look/kotlin/com/eumeter/look/EuShapes.kt") and "Corner" in code:
        theme_spans = [(t.start(), t.end(), t, THEME_SLOT[t.group(1)]) for t in found(RE_THEME, "Shapes(")]
        for m in found(RE_SHAPE, "CornerShape"):
            hit = next((x for x in theme_spans if x[0] <= m.start() < x[1]), None)
            if hit:
                t, want = hit[2], hit[3]
                if abs(float(t.group(2)) - want) > 0.01:
                    add("corner", rel, line(m.start()), "theme %s = %s dp" % (t.group(1), t.group(2)), "%d dp" % want)
                continue
            end = code.find("\n", m.end())
            was, should = shape_finding(m.group(1), args_of(code[:end if end >= 0 else len(code)], m.end()))
            add("corner", rel, line(m.start()), was, should)
        for m in found(RE_DRAWN, "CornerRadius("):
            v = float(m.group(1))
            if v not in SCALE_DP and v != 0:
                add("corner", rel, line(m.start()), "drawn corner %s dp" % m.group(1), nearest(v))
    for m in found(RE_COLOR, "Color("):
        h = m.group(1).upper()
        rgb = h[-6:]
        if rgb in AMBER:
            add("amber", rel, line(m.start()), "#" + h, AMBER[rgb])
        elif rgb in TONES:
            add("colour", rel, line(m.start()), "#" + h, TONES[rgb])
        else:
            add("colour", rel, line(m.start()), "#" + h, "a role of the theme (not a family tone)")
    if "SelectionContainer" in code and not rel.endswith("eu-look/kotlin/com/eumeter/look/EuSelectable.kt"):
        for pos, was in select_findings(code):
            add("select", rel, line(pos), was, SELECT_FORM)
    if "AlertDialog" in code:
        for pos, was in field_findings(code):
            add("field", rel, line(pos), was, FIELD_FORM)
    for m in found(RE_FONT, "fontSize"):
        if float(m.group(1)) not in TYPE_SCALE:
            add("font", rel, line(m.start()), "%s sp" % m.group(1), "a size of the type scale (45, 28, 22, 16, 14, 12, 11)")
    own_button = re.search(r"\bfun\s+Button\s*\(", code) is not None  # a file's own part of that name is not Material's
    for m in found(RE_BUTTON, "Button"):
        if own_button and m.group(1) == "Button":
            continue
        if m.group(1) == "ElevatedButton":
            add("filled", rel, line(m.start()), "ElevatedButton", "not used in the family: FilledTonalButton")
        elif not re.search(r"\bfun\s+$", code[max(0, m.start() - 12):m.start()]):
            add("filled", rel, line(m.start()), "a filled Button", "FilledTonalButton, unless it is a weighty commit (§10)")
    for m in found(RE_BAR, "TopAppBar"):
        add("topbar", rel, line(m.start()), m.group(1), "EuTopBar")
    if ui:
        for no in sorted(strs):
            if not RE_LOG.search(text_of(no)) and not (no > 1 and RE_LOG.search(text_of(no - 1)) and text_of(no - 1).rstrip().endswith(("(", ",", "+"))):
                for s in strs[no]:
                    if s.strip() in ("\u2014", "\\u2014"):  # the mark of an empty cell, alone: not a sentence's dash
                        continue
                    add("emdash", rel, no, '"%s"' % s.strip()[:70], "a colon, a comma or two sentences")
    if "EuTopBar" not in text and "titleLarge" in code and "/eu-look/" not in "/" + rel:
        m = re.search(r"^(?!import ).*\bArrowBack\b", code, re.M)
        if m:
            add("topbar", rel, line(m.start()), "a back arrow and a titleLarge, no EuTopBar in the file", "EuTopBar")


RE_RADIUS = re.compile(r"(?<![\w-])(border(?:-(?:top|bottom|start|end)-(?:left|right|start|end))?-radius)\s*:\s*([^;}]+)")
RE_HEX = re.compile(r"#([0-9A-Fa-f]{6})\b")


def scan_scroll(rel, text, add):
    how = next((h for r, h in SCROLL_HELD if rel.startswith(r + "/")), None)
    if how is None or rel.endswith("/filesmanager/EdgeBars.kt") or not ("LazyColumn" in text or "LazyVerticalGrid" in text or "verticalScroll" in text):
        return
    code, _ = lex(text)
    code = re.sub(r"(?m)^import .*$", "", code)
    for m in RE_SCROLLS.finditer(code):
        no = code.count("\n", 0, m.start()) + 1
        if how == "shared":
            if m.group(1):
                add("scroll", rel, no, m.group(1), "BarLazyColumn (the list with its bar, EdgeBars.kt)")
            elif "EdgeBar(" not in code:
                add("scroll", rel, no, "verticalScroll", "BarColumn, or an EdgeBar over it in a Box (EdgeBars.kt)")
        elif "EuScrollbar(" not in code and "euScrollbarStyle(" not in code:
            add("scroll", rel, no, m.group(1) or "verticalScroll", "the family's bar at its edge: EuScrollbar (eu-look/desktop)")


def scan_css(rel, text, add, has_vars):
    text = re.sub(r"/\*.*?\*/", lambda m: re.sub(r"[^\n]", " ", m.group(0)), text, flags=re.S)
    for m in RE_RADIUS.finditer(text):
        no = text.count("\n", 0, m.start()) + 1
        a, b = text.rfind("{", 0, m.start()), text.find("}", m.end())
        block = text[a + 1:b if b >= 0 else len(text)]
        heights = [float(h) for h in re.findall(r"(?<![\w-])(?:min-)?(?:height|width)\s*:\s*([\d.]+)px", block)]
        low = min(heights) if heights else None
        for tok in re.split(r"[\s/]+", m.group(2).replace("!important", "").strip()):
            if not tok or tok.startswith(("var(", "calc(", "env(", "min(", "max(")) or tok[-1] == ")" or tok[0] == "-":
                continue
            if tok in ("0", "0px", "50%", "100%", "inherit", "initial", "unset", "999px", "9999px", "99px", "100px", "50vh", "100vh"):
                continue
            px = re.fullmatch(r"([\d.]+)px", tok)
            if not px:
                add("corner", rel, no, "%s: %s" % (m.group(1), tok), "a family corner in px (4, 8, 12, 20, 28) or a pill")
                continue
            v = float(px.group(1))
            if low is not None and v * 2 >= low - 1:
                continue  # a pill: the corner is half the thing's height
            if v in SCALE_DP:
                if has_vars and v in has_vars:
                    add("corner", rel, no, "%s: %s" % (m.group(1), tok), "var(%s) (the same corner)" % has_vars[v])
                continue
            add("corner", rel, no, "%s: %s" % (m.group(1), tok), nearest(v).replace("EuShapes.", "").replace(" dp", " px"))
    for no, line in enumerate(text.split("\n"), 1):
        if re.match(r"\s*--[\w-]+\s*:", line):
            continue
        bare = re.sub(r"var\([^()]*\)", "", line)
        for m in RE_HEX.finditer(bare):
            if m.group(1).upper() in AMBER:
                add("amber", rel, no, "#" + m.group(1).upper(), "the page's accent variable")


RE_XML_RADIUS = re.compile(r"\b((?:android|app):(?:radius|cornerRadius|cardCornerRadius|(?:top|bottom)(?:Left|Right)Radius))\s*=\s*\"([\d.]+)(?:dp|dip)\"")
RE_XML_STRING = re.compile(r"<string\b[^>]*>(.*?)</string>", re.S)


def scan_xml(rel, text, add):
    for no, line in enumerate(text.split("\n"), 1):
        for m in RE_XML_RADIUS.finditer(line):
            v = float(m.group(2))
            if v not in SCALE_DP and v != 0:
                add("corner", rel, no, "%s %s dp" % (m.group(1), m.group(2)), nearest(v))
    if "/values" in rel:
        for m in RE_XML_STRING.finditer(text):
            if "\u2014" in m.group(1) or "\\u2014" in m.group(1) or "&#8212;" in m.group(1) or "&#x2014;" in m.group(1).lower():
                add("emdash", rel, text.count("\n", 0, m.start()) + 1, '"%s"' % " ".join(m.group(1).split())[:70],
                    "a colon, a comma or two sentences")


_Q = r"(?:androidx\.compose\.foundation\.shape\.)?RoundedCornerShape\(\s*"
NAME_SAME = [(re.compile(_Q + r"%d\.dp(?:2p\(\))?\s*\)" % n), "EuShapes." + name) for n, name in SCALE] + [
    (re.compile(_Q + r"(?:percent\s*=\s*)?50\s*\)"), "EuShapes.Pill"),
    (re.compile(_Q + r"topStart\s*=\s*28\.dp,\s*topEnd\s*=\s*28\.dp\s*\)"), "EuShapes.SheetTop")]


def name_corners(full):
    """Gives a file's on-scale corners their names. True when the file was changed."""
    with open(full, encoding="utf-8") as f:
        old = f.read()
    lines = old.split("\n")
    for i, l in enumerate(lines):
        if RE_THEME.search(l) or l.lstrip().startswith(("//", "*", "/*")):
            continue
        for pat, name in NAME_SAME:
            l = pat.sub(name, l)
        lines[i] = l
    new = "\n".join(lines)
    if new == old:
        return False
    imp = "import com.eumeter.look.EuShapes"
    if imp not in new and not re.search(r"^package com\.eumeter\.look\s*$", new, re.M):
        imps = list(re.finditer(r"^import .*$", new, re.M))
        if imps:
            at = next((m.start() for m in imps if m.group(0) > imp and not m.group(0).startswith(("import java", "import kotlin"))),
                      imps[-1].end() + 1)
            new = new[:at] + imp + "\n" + new[at:]
        else:
            m = re.search(r"^package .*$", new, re.M)
            new = new[:m.end()] + "\n\n" + imp + new[m.end():]
    if not re.search(r"(?<!import androidx\.compose\.foundation\.shape\.)\bRoundedCornerShape\b", new):
        new = re.sub(r"^import androidx\.compose\.foundation\.shape\.RoundedCornerShape\n", "", new, flags=re.M)
    with open(full, "w", encoding="utf-8") as f:
        f.write(new)
    return True


def load_allow():
    out, bad = [], []
    if not os.path.exists(ALLOW):
        return out, bad
    with open(ALLOW, encoding="utf-8") as f:
        for no, raw in enumerate(f, 1):
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            parts = [p.strip() for p in line.split("|", 3)]
            if len(parts) != 4:
                bad.append("%d: four parts are needed: kind | path | text or * | reason" % no); continue
            kind, path, needle, reason = parts
            if kind not in KINDS:
                bad.append("%d: no such kind: %s" % (no, kind)); continue
            if len(reason) < 12:
                bad.append("%d: an excuse needs its reason in words" % no); continue
            out.append({"kind": kind, "path": path, "needle": needle, "reason": reason, "no": no, "used": 0})
    return out, bad


# ── the opening screen: always dark, from one place (docs/FAMILY_UI.md §19; Jim, 2026-12-23) ──
OPENING_GROUND = "#0D0A08"
OPENING_PARENT = "@style/Theme.Eu.Opening"
OPENING_OWN = ("android:windowBackground", "android:windowSplashScreenBackground", "android:windowLightStatusBar",
               "android:windowLightNavigationBar")
# the layers: where each names the ground in its upstream's opening theme (apply.py's text; eutube's own XML)
OPENING_LAYERS = [
    ("eubrowser", "eubrowser/android/apply.py", r'windowSplashScreenBackground">\{GROUND\}<', r'^GROUND = "#0D0A08"'),
    ("eumail", "eumail/android/apply.py", r'android:windowSplashScreenBackground">\{GROUND\}<', r'^GROUND = "#0D0A08"'),
    ("eukeyboard", "eukeyboard/android/apply.py", r'android:windowSplashScreenBackground">\{OPENING\}<', r'^\s*OPENING = "#0D0A08"'),
    ("euoffice", "euoffice/android/apply.py", r'android:windowSplashScreenBackground">#0D0A08<', None),
    ("eutube", "eutube/android/layer/eutubephone/src/main/res/values/eutubephone_look.xml",
     r'android:windowSplashScreenBackground">#0D0A08<', None),
]
RE_STYLE = re.compile(r'<style\s+name="([^"]+)"(?:\s+parent="([^"]*)")?\s*(?:/>|>(.*?)</style>)', re.S)
RE_ANDROID = "{http://schemas.android.com/apk/res/android}"


def _read(rel):
    try:
        with open(os.path.join(ROOT, rel), encoding="utf-8", errors="replace") as f:
            return f.read()
    except OSError:
        return None


def _styles(res_rel):
    """Every <style> under a res folder's values* folders: (file, line, folder, name, parent, body, the line's text)."""
    out = []
    top = os.path.join(ROOT, res_rel)
    if not os.path.isdir(top):
        return out
    for folder in sorted(os.listdir(top)):
        if not folder.startswith("values"):
            continue
        for name in sorted(os.listdir(os.path.join(top, folder))):
            if not name.endswith(".xml"):
                continue
            rel = "%s/%s/%s" % (res_rel, folder, name)
            text = _read(rel) or ""
            bare = re.sub(r"<!--.*?-->", lambda m: re.sub(r"[^\n]", " ", m.group(0)), text, flags=re.S)
            for m in RE_STYLE.finditer(bare):
                no = bare.count("\n", 0, m.start()) + 1
                out.append((rel, no, folder, m.group(1), m.group(2), m.group(3) or "", text.split("\n")[no - 1]))
    return out


# ── never running out of sight (docs/FAMILY_UI.md §22; Jim, 2026-12-23) ──
# What puts a desktop program's window away, or starts it without one, as source can show it.
RE_UNSEEN = re.compile(r'"--hidden"|\.windowClosing\s*\{|\b(?:visible|[wW]indowVisible|shown\.value|[wW]indowWanted\.value|windowOpen\.value)\s*=\s*false\b')
# What shows a tray icon: the family's own (eu-desk), or Java's plain one where eusync falls back to it.
RE_TRAY = re.compile(r"\b(?:StayTray|FamilyTray)\s*\(")


def scan_unseen(app_of):
    """Yields (app, file, line, what is there, what the family has, the line's text)."""
    for mod in sorted(os.listdir(ROOT)):
        if mod != "desktop" and not mod.endswith("-desktop"):
            continue
        top = os.path.join(ROOT, mod, "src", "main")
        texts = {}
        for dirpath, dirs, names in os.walk(top):
            dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
            for n in names:
                if n.endswith(".kt"):
                    full = os.path.join(dirpath, n)
                    with open(full, encoding="utf-8", errors="replace") as f:
                        texts[os.path.relpath(full, ROOT)] = f.read()
        if any(RE_TRAY.search(t) for t in texts.values()):
            continue
        for rel, text in sorted(texts.items()):
            for no, line in enumerate(text.split("\n"), 1):
                code = line.strip()
                if code.startswith("//") or code.startswith("*") or code.startswith("/*"):
                    continue
                m = RE_UNSEEN.search(line)
                if m:
                    yield (app_of(rel) or mod, rel, no, m.group(0).strip(),
                           "a tray icon while it runs with no window (eu-desk StayTray), or closing quits (§22)", line)


def scan_opening(app_of):
    """Yields (app, file, line, what is there, what the family has, the line's text)."""
    import xml.etree.ElementTree as ET
    # 1 · the one shared style
    shared = _styles("eu-look/res")
    look = "eu-look/res/values/eu_opening.xml"
    text = _read(look)
    if text is None or '<color name="eu_opening_ground">%s</color>' % OPENING_GROUND not in text:
        yield "eu-look", look, 1, "no eu_opening_ground %s" % OPENING_GROUND, "the family's opening ground, defined once here", ""
    seam = _read("eu-seam/build.gradle.kts") or ""
    if 'res.srcDir("../eu-look/res")' not in seam:
        yield "eu-look", "eu-seam/build.gradle.kts", 1, "eu-look/res is not carried", 'sourceSets["main"].res.srcDir("../eu-look/res")', ""
    mine = [s for s in shared if s[3] == "Theme.Eu.Opening"]
    if not any(s[2] == "values" for s in mine) or not any(s[2] == "values-v31" for s in mine):
        yield "eu-look", look, 1, "Theme.Eu.Opening is not in values and values-v31", "both (Android 12 draws its own start screen)", ""
    for rel, no, folder, name, parent, body, line in shared:
        if "night" in folder:
            yield "eu-look", rel, no, "a night copy of %s" % name, "none: the opening never follows the phone's mode", line
    for rel, no, folder, name, parent, body, line in mine:
        need = ['"android:windowBackground">@color/eu_opening_ground<', '"android:windowLightStatusBar">false<']
        if folder == "values-v31":
            need.append('"android:windowSplashScreenBackground">@color/eu_opening_ground<')
        for n in need:
            if n not in body:
                yield "eu-look", rel, no, "Theme.Eu.Opening lacks %s" % n.strip('"<'), "the dark ground and light bar icons", line
    # 2 · every Gradle phone app: the theme of each screen a launcher (a phone's or a TV's) can start
    for r in sorted({r for _, rs in APPS for r in rs}):
        man = "%s/src/main/AndroidManifest.xml" % r
        text = _read(man)
        if text is None or "android.intent.category.LAUNCHER" not in text and "android.intent.category.LEANBACK_LAUNCHER" not in text:
            continue
        app = app_of(man)
        try:
            root = ET.fromstring(text)
        except ET.ParseError:
            yield app, man, 1, "the manifest does not parse", "a manifest the check can read", ""
            continue
        application = root.find("application")
        if application is None:
            continue
        themes = {}
        for act in list(application.findall("activity")) + list(application.findall("activity-alias")):
            cats = {c.get(RE_ANDROID + "name") for f in act.findall("intent-filter") for c in f.findall("category")}
            if not cats & {"android.intent.category.LAUNCHER", "android.intent.category.LEANBACK_LAUNCHER"}:
                continue
            target = act
            if act.tag == "activity-alias":
                want = act.get(RE_ANDROID + "targetActivity")
                target = next((a for a in application.findall("activity") if a.get(RE_ANDROID + "name") == want), act)
            theme = target.get(RE_ANDROID + "theme") or application.get(RE_ANDROID + "theme") or ""
            themes.setdefault(theme, act.get(RE_ANDROID + "name") or "?")
        styles = _styles("%s/src/main/res" % r)
        for theme, screen in sorted(themes.items()):
            if not theme.startswith("@style/"):
                yield app, man, 1, "%s opens with %s" % (screen, theme or "no theme"), "a theme whose parent is " + OPENING_PARENT, ""
                continue
            name = theme[len("@style/"):]
            defs = [s for s in styles if s[3] == name]
            if not defs:
                yield app, man, 1, "%s is not defined in this app's res" % theme, "a style whose parent is " + OPENING_PARENT, ""
            for rel, no, folder, _, parent, body, line in defs:
                if "night" in folder:
                    yield app, rel, no, "a night copy of %s" % name, "none: the opening never follows the phone's mode", line
                if parent != OPENING_PARENT:
                    yield app, rel, no, "%s parent=%s" % (name, parent or "none"), 'parent="%s"' % OPENING_PARENT, line
                for own in OPENING_OWN:
                    if '"%s"' % own in body:
                        yield app, rel, no, "%s names its own %s" % (name, own), "left to the parent (the one dark ground)", line
    # 3 · the layers
    for app, rel, needle, const in OPENING_LAYERS:
        text = _read(rel)
        if text is None:
            yield app, rel, 1, "not found", "the place that makes this app's opening dark", ""
            continue
        if not re.search(needle, text) or (const and not re.search(const, text, re.M)):
            yield app, rel, 1, "the opening screen's ground is not named %s here" % OPENING_GROUND, \
                "android:windowSplashScreenBackground %s in the opening theme" % OPENING_GROUND, ""
        if rel.endswith(".xml"):
            res = rel[:rel.index("/values")]
            for srel, no, folder, name, parent, body, line in _styles(res):
                if "night" in folder:
                    yield app, srel, no, "a night copy of %s" % name, "none: the opening never follows the phone's mode", line


def main(argv):
    want_apps, want_kinds = set(), set()
    listing = release = unused = naming = False
    it = iter(argv)
    for a in it:
        if a == "--list": listing = True
        elif a == "--release": release = True
        elif a == "--unused": unused = True
        elif a == "--name-corners": naming = True
        elif a == "--app": want_apps.add(next(it))
        elif a == "--kind": want_kinds.add(next(it))
        else:
            print(__doc__); return 2
    if naming and not want_apps:
        print("--name-corners rewrites source: say which app with --app"); return 2
    allow, bad = load_allow()
    if bad:
        print("family look NOT CHECKED: scripts/family-look-allow.txt line " + "; line ".join(bad)); return 2

    roots = sorted(((r, app) for app, rs in APPS for r in rs), key=lambda x: -len(x[0]))

    def app_of(rel):
        for r, app in roots:
            if rel == r or rel.startswith(r + "/"):
                return app
        return None

    findings, excused, files = [], 0, 0
    waits, waits_hit = [], set()  # places in a module another hand is in (SELECT_WAITS, FIELD_WAITS): printed, not counted
    seen = set()
    for r, _ in sorted(roots):
        top = os.path.join(ROOT, r)
        for dirpath, dirs, names in os.walk(top):
            dirs[:] = sorted(d for d in dirs if d not in SKIP_DIRS and not d.startswith("."))
            for name in sorted(names):
                ext = os.path.splitext(name)[1]
                if ext not in (".kt", ".java", ".css", ".xml"):
                    continue
                full = os.path.join(dirpath, name)
                rel = os.path.relpath(full, ROOT).replace(os.sep, "/")
                if rel in seen:
                    continue
                seen.add(rel)
                app = app_of(rel)
                if want_apps and app not in want_apps:
                    continue
                try:
                    with open(full, encoding="utf-8", errors="replace") as f:
                        text = f.read()
                except OSError:
                    continue
                if naming:
                    if ext == ".kt" and "RoundedCornerShape(" in text and not rel.endswith("look/EuShapes.kt") and name_corners(full):
                        print("named: " + rel)
                    continue
                files += 1
                src = text.split("\n")

                def add(kind, rel, no, was, should, app=app, src=src):
                    nonlocal excused
                    if want_kinds and kind not in want_kinds:
                        return
                    line = src[no - 1] if 0 < no <= len(src) else ""
                    if kind in ("select", "field"):
                        hit = next((w for w in (SELECT_WAITS if kind == "select" else FIELD_WAITS) if w[0] == rel and w[1] in line), None)
                        if hit:
                            waits.append((app, rel, no, kind, was + (" [%s]" % hit[2] if kind == "field" else ""), should)); waits_hit.add(hit)
                            return
                    for e in allow:
                        if e["kind"] == kind and fnmatch.fnmatch(rel, e["path"]) and (e["needle"] == "*" or e["needle"] in line):
                            e["used"] += 1; excused += 1
                            return
                    findings.append((app, rel, no, kind, was, should))

                if ext in (".kt", ".java"):
                    # a module with no screen (a core, a store, the sync engine) has no words on a screen to judge
                    ui = not re.search(r"(^|/)(core-sync|eu-common|eusync-core|eusafe-core|eubooks-core|eustudio-core|eureferences-core)/", rel)
                    scan_kotlin(rel, text, add, ui)
                    scan_scroll(rel, text, add)
                elif ext == ".css":
                    vars_ = {float(v): n for n, v in re.findall(r"(--r-[\w-]+)\s*:\s*([\d.]+)px", text)}
                    scan_css(rel, text, add, vars_)
                else:
                    scan_xml(rel, text, add)

    if not naming and (not want_kinds or "opening" in want_kinds):
        for app, rel, no, was, should, line in scan_opening(app_of):
            if want_apps and app not in want_apps:
                continue
            for e in allow:
                if e["kind"] == "opening" and fnmatch.fnmatch(rel, e["path"]) and (e["needle"] == "*" or e["needle"] in line):
                    e["used"] += 1; excused += 1
                    break
            else:
                findings.append((app, rel, no, "opening", was, should))
    if not naming and (not want_kinds or "unseen" in want_kinds):
        for app, rel, no, was, should, line in scan_unseen(app_of):
            if want_apps and app not in want_apps:
                continue
            for e in allow:
                if e["kind"] == "unseen" and fnmatch.fnmatch(rel, e["path"]) and (e["needle"] == "*" or e["needle"] in line):
                    e["used"] += 1; excused += 1
                    break
            else:
                findings.append((app, rel, no, "unseen", was, should))
    if not naming and files < (1 if want_apps else 500):
        print("family look NOT CHECKED: only %d source files were found under %s (the family has well over a thousand)" % (files, ROOT))
        return 2
    if naming:
        print("Corners on the scale now have their names. Compile the app, then run the check again for what is left.")
        return 0
    if unused:
        for e in allow:
            if not e["used"]:
                print("excuses nothing: line %d: %s | %s | %s" % (e["no"], e["kind"], e["path"], e["needle"]))
    waiting = ""
    if waits or ((SELECT_WAITS or FIELD_WAITS) and not want_apps):
        mended = [("SELECT_WAITS", w) for w in SELECT_WAITS if w not in waits_hit and (not want_kinds or "select" in want_kinds)] + \
                 [("FIELD_WAITS", w) for w in FIELD_WAITS if w not in waits_hit and (not want_kinds or "field" in want_kinds)] if not want_apps else []
        if not release:
            for app, rel, no, kind, was, should in sorted(waits):
                print("waits for its owner (not counted): %-12s %s:%d  %s  ->  %s" % (app, rel, no, was, should))
            for name, w in mended:
                print("mended, or moved: take it out of %s in scripts/check-family-look.py: %s | %s" % (name, w[0], w[1]))
        if waits:
            rows, boxes = sum(1 for w in waits if w[3] == "select"), sum(1 for w in waits if w[3] == "field")
            waiting = "; " + " and ".join(x for x in ("%d selectable rows" % rows if rows else "", "%d boxes with a field" % boxes if boxes else "") if x) + \
                      " wait for their owners%s" % ("" if release else " (named above)")
    listed = [f for f in findings if f[3] == "amber"]  # read by a person: whether amber is real news is not a machine's call
    findings = [f for f in findings if f[3] != "amber"]
    by_kind = {k: sum(1 for f in findings + listed if f[3] == k) for k in KINDS}
    said = ", ".join("%s %d" % (k, by_kind[k]) for k in KINDS if by_kind[k] and k != "amber")
    apps_hit = sorted({f[0] for f in findings})
    if release:
        if findings:
            print("family look: %d to put right (%s) in %d apps; scripts/check-family-look.py --list" % (len(findings), said, len(apps_hit)))
            return 1
        print("family look good: %d files read, %d excused with a reason%s" % (files, excused, waiting))
        return 0
    if listing:
        for app, rel, no, kind, was, should in sorted(findings + listed):
            print("%-12s %s:%d  %s  %s  ->  %s" % (app, rel, no, kind, was, should))
    print("%-13s" % "app" + "".join("%8s" % k for k in KINDS) + "%8s" % "all")
    for app, _ in APPS:
        row = [sum(1 for f in findings + listed if f[0] == app and f[3] == k) for k in KINDS]
        if want_apps and app not in want_apps:
            continue
        total = sum(n for n, k in zip(row, KINDS) if k != "amber")
        print("%-13s" % app + "".join("%8s" % (n or ".") for n in row) + "%8s" % (total or "."))
    print("%-13s" % "all" + "".join("%8s" % (by_kind[k] or ".") for k in KINDS) + "%8s" % (len(findings) or "."))
    if listed:
        print("(amber: %d places write the accent or the mark's colours as a literal; listed with --list --kind amber, never counted)" % len(listed))
    if findings:
        print("family look: %d to put right (%s) in %d apps; %d excused with a reason; %d files read" % (
            len(findings), said, len(apps_hit), excused, files))
        return 1
    print("family look good: %d files read, %d excused with a reason%s" % (files, excused, waiting))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
