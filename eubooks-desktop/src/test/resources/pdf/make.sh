#!/usr/bin/env bash
# Makes the made-up PDFs: gen.py's sources through LibreOffice, in a home of its own. Run under scripts/eu-run.
#   make.sh <out folder>
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; out="$1"; mkdir -p "$out"
home="$(mktemp -d "$out/.lo-home.XXXXXX")"; trap 'rm -rf "$home"' EXIT
lo() { HOME="$home" soffice -env:UserInstallation="file://$home/profile" --headless --norestore --convert-to "$1" --outdir "$2" "${@:3}" >/dev/null 2>&1; }
python3 "$here/gen.py" "$out"
# first pass: where each heading falls; second: the contents pages say so
lo pdf "$out" "$out/novel.fodt" "$out/nonfiction.fodt"
for n in novel nonfiction; do pdftotext "$out/$n.pdf" "$out/$n.txt"; done
python3 "$here/gen.py" "$out" pages
lo pdf "$out" "$out"/novel.fodt "$out"/nonfiction.fodt "$out"/paper.fodt "$out"/french.fodt
# the same novel with no outline in it
mkdir -p "$out/plain"; cp "$out/novel.fodt" "$out/plain/novel-no-outline.fodt"
lo 'pdf:writer_pdf_Export:{"ExportBookmarks":{"type":"boolean","value":"false"}}' "$out" "$out/plain/novel-no-outline.fodt"
rm -rf "$out/plain" "$out"/*.txt
ls -la "$out"
