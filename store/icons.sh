#!/usr/bin/env bash
# Each app's own icon for the store, drawn by the family's one standard (scripts/family_icons.py) from the app's mark as
# it stands. Nothing is designed here. Run it again when a mark changes, which only its maker decides.
#   store/icons.sh
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; mkdir -p store/icons
for a in $(python3 -c 'import sys; sys.path.insert(0, "store"); import build; print(*build.APPS)'); do
  m=$a; [ "$a" = eutube ] && m=eutube/art/mark-T7.xml
  [ "$a" = eukeyboard ] && m=eukeyboard/art/mark-Q1.xml   # Q1 stands in until Jim picks
  python3 scripts/family_icons.py sizes "$m" "$T" --name "$a" --sizes 192 >/dev/null
  python3 - "$T/$a-192.png" "store/icons/$a.webp" <<'PY'
import sys
from PIL import Image
Image.open(sys.argv[1]).convert("RGBA").save(sys.argv[2], "WEBP", lossless=True)
PY
done
rm -rf store/__pycache__; ls store/icons | wc -l
