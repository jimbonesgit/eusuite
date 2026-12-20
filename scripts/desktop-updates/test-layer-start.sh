#!/usr/bin/env bash
# Which copy a person gets when a package and a copy from the source are both there: the newer one, at once. Made-up
# home, made-up apps; nothing installed is touched. (The 2026-12-20 fault: the menu went on starting the old eutube.)
set -euo pipefail
cd "$(dirname "$0")/../.."; t=$(mktemp -d); trap 'rm -rf "$t"' EXIT; bad=0
export HOME="$t/home" XDG_CACHE_HOME="$t/cache" EU_SUITE_DIR="$t/suite" DISPLAY= WAYLAND_DISPLAY=
# the start script as the package gets it
awk "/<<'SH'\$/{on=1;next} /^SH\$/{on=0} on" scripts/desktop-updates/make-layer-debs.sh > "$t/start"
package() { # <app> <version>
  mkdir -p "$EU_SUITE_DIR/$1/tree/$1/desktop"; echo "$2" > "$EU_SUITE_DIR/$1/version"
  sed "s/^app=@APP@$/app=$1/" "$t/start" > "$EU_SUITE_DIR/$1/start"; chmod +x "$EU_SUITE_DIR/$1/start"
  printf '#!/bin/sh\nmkdir -p "$HOME/.local/bin" "$HOME/.local/share/%s"\nprintf "#!/bin/sh\\necho from the package %s\\n" > "$HOME/.local/bin/%s"; chmod +x "$HOME/.local/bin/%s"; echo "source now" > "$HOME/.local/share/%s/.eusuite-package"\n' "$1" "$2" "$1" "$1" "$1" > "$EU_SUITE_DIR/$1/tree/$1/desktop/install.sh"; chmod +x "$EU_SUITE_DIR/$1/tree/$1/desktop/install.sh"; }
source_copy() { mkdir -p "$HOME/.local/bin" "$HOME/.local/share/$1"; printf '#!/bin/sh\necho from the source\n' > "$HOME/.local/bin/$1"; chmod +x "$HOME/.local/bin/$1"; touch -d "$2" "$HOME/.local/bin/$1"; rm -f "$HOME/.local/share/$1/.eusuite-package"; [ -z "${3:-}" ] || echo "$3" > "$HOME/.local/share/$1/.eusuite-package"; }
is() { if [ "$2" = "$3" ]; then echo "  ok    $1"; else echo "  FAIL  $1: $2"; bad=1; fi; }
for a in eubrowser eutube; do package $a 2026.12.20.0708; done
source_copy eubrowser "2026-12-19 16:05 UTC"
source_copy eutube "2026-12-19 16:05 UTC" source;               "$EU_SUITE_DIR/eutube/start" --refresh; is "an older copy from the source gives way, without a login" "$(~/.local/bin/eutube)" "from the package 2026.12.20.0708"
is "and eubrowser, whose engine it runs in, with it" "$(~/.local/bin/eubrowser)" "from the package 2026.12.20.0708"
source_copy eutube "2026-12-21 09:00 UTC" "source 2026.12.21.0900"; "$EU_SUITE_DIR/eutube/start" --refresh; is "a newer copy from the source stays" "$(~/.local/bin/eutube)" "from the source"
package eutube 2026.12.22.1000;                                  "$EU_SUITE_DIR/eutube/start" --refresh; is "until a package newer than it comes" "$(~/.local/bin/eutube)" "from the package 2026.12.22.1000"
package eutube 2026.12.23.1000;                                  is "a start takes a newer package first" "$("$EU_SUITE_DIR/eutube/start")" "from the package 2026.12.23.1000"
package eutube 2026.12.21.1000;                                  "$EU_SUITE_DIR/eutube/start" --refresh; is "never back to an older one" "$(~/.local/bin/eutube)" "from the package 2026.12.23.1000"
[ "$bad" = 0 ] && echo "all passed"; exit "$bad"
