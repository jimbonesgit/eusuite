#!/usr/bin/env bash
# eureferences/addins/build.sh [BASE_URL] — the Word add-in and the Google Docs add-on, built for sideloading
# (docs/EUREFERENCES.md "The add-ons", docs/DEVELOPER_STEPS.md step 14).
#
#   1. eureferences' rules (eureferences-core's EditorRules and everything it stands on) compiled to ONE JavaScript
#      file by Kotlin/JS: out/rules/eureferences.js. Not a second copy of the rules: the very same Kotlin files the
#      desktop and euoffice run, with kotlin/Platform.kt in place of the core's JVM Platform.kt.
#   2. out/word-site/   the task pane, ready for GitHub Pages or serve-local.sh, and
#      out/manifest.xml the add-in's manifest pointing at BASE_URL
#      (default https://jimbonesgit.github.io/eureferences/; serve-local.sh builds for https://localhost:3000/).
#   3. out/gdocs/       Code.gs, Sidebar.html (the rules and the pane inlined: Apps Script pages load no local
#      files) and appsscript.json, ready to paste into script.google.com.
#
# The compiler is the Kotlin compiler Android Studio carries (kotlinc-js and its JavaScript standard library, all
# on this machine: nothing is downloaded). EU_KOTLINC names another kotlinc folder. It runs once at a time through
# scripts/eu-run, like every build here, and leaves nothing running.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
BASE="${1:-https://jimbonesgit.github.io/eureferences/}"
case "$BASE" in https://*) ;; *) echo "build.sh: the base address must be https:// (Word loads add-in pages only over https)" >&2; exit 2 ;; esac
case "$BASE" in */) ;; *) BASE="$BASE/" ;; esac
OUT="$HERE/out"
STUDIO="${EU_STUDIO:-/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio}"
KOTLINC="${EU_KOTLINC:-$STUDIO/plugins/Kotlin/kotlinc}"
export JAVA_HOME="${EU_JBR:-$STUDIO/jbr}"
if [ ! -x "$KOTLINC/bin/kotlinc-js" ] || [ ! -f "$KOTLINC/lib/kotlin-stdlib-js.klib" ]; then
  echo "build.sh: no Kotlin/JS compiler at $KOTLINC (bin/kotlinc-js and lib/kotlin-stdlib-js.klib); set EU_KOTLINC to a kotlinc folder" >&2
  exit 1
fi

# The rules, by name: eureferences-core's files that run anywhere. Left out, being the JVM's: Platform.kt (ours is
# kotlin/Platform.kt), LibraryFiles.kt, Crossref.kt, Zotero.kt, Shelf.kt, WordFile.kt, Check.kt, Editor.kt,
# EditorHelper.kt, StyleFolder.kt, and Marks.kt and PdfCarry.kt (what the rules name of them is kotlin/Marks.kt). A new
# core file the rules need goes here.
CORE="$REPO/eureferences-core/src/main/kotlin/com/eumeter/eureferences"
RULES=(Arrangement Capitals Corrections CslDate CslEngine CslItem CslLocale CslStyle CslText EditorRules Exchange Fields Format Gathered Hand InText Json Library LiveCitations LiveStyle Lookup Matcher Model Names Preprints RefList Resolver Same StyleEdit Styles XmlTree ZoteroRdf)
SRC=()
for f in "${RULES[@]}"; do SRC+=("$CORE/$f.kt"); done
SRC+=("$HERE/kotlin/Platform.kt" "$HERE/kotlin/Marks.kt" "$HERE/kotlin/Api.kt")

stamp() { cat "${SRC[@]}" | sha256sum | cut -c1-16; }
RULESJS="$OUT/rules/eureferences.js"
NOW="$(stamp)"
if [ -f "$RULESJS" ] && [ "$(cat "$OUT/rules/stamp" 2>/dev/null)" = "$NOW" ]; then
  echo "rules: unchanged ($RULESJS)"
else
  echo "rules: compiling eureferences-core to JavaScript…"
  rm -rf "$OUT/rules" && mkdir -p "$OUT/rules"
  KC="$KOTLINC/bin/kotlinc-js"; STD="$KOTLINC/lib/kotlin-stdlib-js.klib"
  "$REPO/scripts/eu-run" --heavy --mem 4G euref-addins -- bash -c '
    set -e
    log="$2/compile.log"
    "$0" -Xir-produce-klib-dir -ir-output-dir "$2/klib" -ir-output-name eureferences -libraries "$1" -nowarn "${@:3}" >"$log" 2>&1 || { cat "$log"; exit 1; }
    "$0" -Xir-produce-js -Xinclude="$2/klib" -ir-output-dir "$2" -ir-output-name eureferences -module-kind umd -Xir-dce -libraries "$1" -nowarn >>"$log" 2>&1 || { cat "$log"; exit 1; }
  ' "$KC" "$STD" "$OUT/rules" "${SRC[@]}"
  rm -rf "$OUT/rules/klib" "$OUT/rules/compile.log"
  [ -s "$RULESJS" ] || { echo "build.sh: the compiler wrote no $RULESJS" >&2; exit 1; }
  echo "$NOW" > "$OUT/rules/stamp"
fi

# The styles and languages (the CSL project's, resources/csl with its NOTICE): all of them for Word; for Google Docs,
# whose sidebar is one page and which has no footnotes of its own for an add-on, the styles that write in the text and
# the larger languages.
python3 - "$REPO/eureferences-core/src/main/resources/csl" "$OUT/styles.js" "$OUT/styles-docs.js" <<'PY'
import sys, re, json
from pathlib import Path
src, word, docs = Path(sys.argv[1]), sys.argv[2], sys.argv[3]
# only the blanks that indent the files are left out; what a term says stays
def read(p): return re.sub(r">[ \t]*\n\s*<", "><", p.read_text(encoding="utf-8"))
styles = {p.stem: read(p) for p in sorted((src / "styles").glob("*.csl"))}
locales = {p.stem[len("locales-"):]: read(p) for p in sorted((src / "locales").glob("locales-*.xml"))}
some = "en-US en-GB de-DE es-ES fr-FR it-IT ja-JP ko-KR nl-NL pl-PL pt-BR pt-PT ru-RU sv-SE zh-CN".split()
head = "/* The citation styles and languages are the Citation Style Language project's (citationstyles.org) and their contributors', named in each, under Creative Commons Attribution-ShareAlike 3.0. */\n"
def write(to, s, l): Path(to).write_text(head + "eureferences.useStyles(" + json.dumps(json.dumps({"styles": s, "locales": l}, ensure_ascii=False), ensure_ascii=False).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029").replace("</", "<\\/").replace("<!--", "<\\!--") + ");\n", encoding="utf-8")
write(word, styles, locales)
write(docs, {k: v for k, v in styles.items() if 'class="note"' not in v[:v.index("<info>")]}, {k: locales[k] for k in some})
PY

# The mark: R14 as the family's tiles, never redrawn here (scripts/family_icons.py sizes).
ICONS="$OUT/icons"
if [ ! -f "$ICONS/eureferences-80.png" ]; then
  python3 "$REPO/scripts/family_icons.py" sizes eureferences "$ICONS" --sizes 16,32,64,80,128 >/dev/null
fi

# Word: the site and its manifest.
SITE="$OUT/word-site"
rm -rf "$SITE" && mkdir -p "$SITE/assets"
cp "$HERE/word/taskpane.html" "$HERE/word/word-host.js" "$HERE/pane/pane.js" "$HERE/pane/pane.css" "$RULESJS" "$OUT/styles.js" "$SITE/"
cp "$REPO/eureferences-core/src/main/resources/csl/NOTICE.txt" "$SITE/STYLES-NOTICE.txt"
cp "$HERE/word/index.html" "$SITE/index.html"
for n in 16 32 64 80 128; do cp "$ICONS/eureferences-$n.png" "$SITE/assets/icon-$n.png"; done
python3 - "$HERE/word/manifest.template.xml" "$OUT/manifest.xml" "$BASE" <<'PY'
import sys, html
src, dst, base = sys.argv[1:]
text = open(src, encoding="utf-8").read().replace("{{BASE}}", html.escape(base, quote=True))
assert "{{" not in text
open(dst, "w", encoding="utf-8").write(text)
PY
cp "$OUT/manifest.xml" "$SITE/manifest.xml"

# Google Docs: three files to paste.
GD="$OUT/gdocs"
rm -rf "$GD" && mkdir -p "$GD"
cp "$HERE/gdocs/Code.gs" "$HERE/gdocs/appsscript.json" "$GD/"
python3 - "$HERE/gdocs/Sidebar.template.html" "$GD/Sidebar.html" "$RULESJS" "$OUT/styles-docs.js" "$HERE/pane/pane.js" "$HERE/gdocs/docs-host.js" "$HERE/pane/pane.css" <<'PY'
import sys
tpl, dst, rules, styles, pane, host, css = sys.argv[1:]
def body(p):
    t = open(p, encoding="utf-8").read()
    # nothing in a script may close the script element it is inlined in
    assert "<script" not in t.lower(), p + " would end its script element early"
    # the rules name XML's comment mark in their strings: "<\\!--" is the same string, and opens nothing in HTML
    return t.replace("</script", "<\\/script").replace("<!--", "<\\!--")
page = open(tpl, encoding="utf-8").read()
for key, p in (("{{RULES}}", rules), ("{{STYLES}}", styles), ("{{PANE}}", pane), ("{{HOST}}", host)):
    assert page.count(key) == 1, key
    page = page.replace(key, body(p))
assert page.count("{{CSS}}") == 1
page = page.replace("{{CSS}}", open(css, encoding="utf-8").read())
open(dst, "w", encoding="utf-8").write(page)
PY

echo "built:"
echo "  Word site      $SITE  (for $BASE)"
echo "  Word manifest  $OUT/manifest.xml"
echo "  Google Docs    $GD  (Code.gs, Sidebar.html, appsscript.json)"
