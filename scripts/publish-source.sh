#!/usr/bin/env bash
# Publishes this repository's source, with its history, to the PUBLIC account: github.com/jimbonesgit/eusuite.
# Never to the private account (the private account this repo lives in).
#
#   scripts/publish-source.sh          checks only: says what would be published and whether anything stops it
#   scripts/publish-source.sh --go     checks, then creates the public repository if it is missing and pushes main
#
# What is pushed is a COPY of main's history made by scripts/publish-export.py: every commit as jimbonesgit, and the
# private account's name, wherever it is written, as "the private account". The same history always makes the same
# copy, so running this again after later work only adds the new commits. It never force-pushes. Everything it checks
# is local; only --go talks to GitHub, as the account gh has active.
set -u
cd "$(dirname "$0")/.."
OWNER=jimbonesgit
REPO=eusuite
GO=0; [ "${1:-}" = "--go" ] && GO=1
bad=0
say() { printf '%s\n' "$*"; }
stop() { say "STOPS IT: $*"; bad=1; }

say "== What would be published"
branch=$(git rev-parse --abbrev-ref HEAD)
say "branch $branch, $(git rev-list --count main) commits on main, $(git ls-files | wc -l) files, the newest: $(git log -1 --format='%h %s' main)"
[ "$branch" = main ] || stop "not on main (on $branch)"
dirty=$(git status --porcelain --untracked-files=no | wc -l)
[ "$dirty" -eq 0 ] || say "note: $dirty changed file(s) not committed; only what is committed is published"

say "== Files that must never be public"
before=$bad; bad=0
# secrets the repo keeps out by .gitignore: never tracked, never in any commit
SECRET_GLOBS=('*.jks' '*.keystore' 'keystore.properties' 'local.properties' 'google-services.json' '*drive-client.properties'
              '*drive-picker.properties' '*.dev.vars' '*.env' '*keys.env' '*.hprof' '.claude/*' '*settings.local.json')
for g in "${SECRET_GLOBS[@]}"; do
  now=$(git ls-files -- "$g" ":(glob)**/$g" | grep -v -E '^eumaps/bake/feeds/keys\.env\.example$' || true)
  [ -z "$now" ] || stop "tracked now: $now"
  ever=$(git log --all --format=%h --diff-filter=A -- "$g" ":(glob)**/$g" | head -1)
  [ -z "$ever" ] || stop "was committed once ($g, commit $ever): the history would publish it"
done
# key shapes in tracked files. The eusafe import fixtures carry made-up keys on purpose (they say so): allowed.
FAKE='^(eusafe-core/src/test/|eusafe-desktop/src/test/|scripts/publish-source\.sh$)'   # (and this script's own patterns)
hits=$(git grep -l -E 'AIza[0-9A-Za-z_-]{30}|sk-ant-[A-Za-z0-9_-]{20}|ghp_[A-Za-z0-9]{30}|github_pat_[A-Za-z0-9_]{30}|xox[baprs]-[0-9A-Za-z-]{10}|-----BEGIN ([A-Z]+ )?PRIVATE KEY-----|"private_key_id"' | grep -v -E "$FAKE" || true)
[ -z "$hits" ] || stop "something shaped like a key in: $hits"
# filled-in sign-in files: client ids of installed apps are public by nature, a client SECRET is not
sec=$(git grep -n -i -E '^\s*[a-z_.]*client_secret\s*=\s*\S' || true)
[ -z "$sec" ] || stop "a client secret is filled in: $sec"
[ "$bad" = 0 ] && say "none found"; [ "$before" = 1 ] && bad=1

say "== Who the public copy says wrote it"
say "every commit as jimbonesgit (its GitHub noreply address); the private account's name, wherever written, reads"
say "\"the private account\" (scripts/publish-export.py). Dates, messages and contents otherwise as they are."

say "== Size"
big=$(git ls-files -z | xargs -0 -r du -k 2>/dev/null | awk '$1 > 51200 {print $2" ("int($1/1024)" MB)"}')
[ -z "$big" ] || stop "files over 50 MB (GitHub refuses over 100 MB, warns over 50): $big"
say "the history: $(du -sh .git | cut -f1)"

say "== Licence"
[ -f LICENSE ] && say "$(head -2 LICENSE | tr -s ' ' | head -1 | sed 's/^ *//') at the top; the layer apps' upstreams keep theirs (README.md)" || stop "no LICENSE"

if [ "$bad" = 1 ]; then say; say "NOT PUBLISHED: fix what is named above, then run this again."; exit 1; fi

# make_copy <email> <bare repo>: the public copy of main's history, checked to hold no trace of the private account
make_copy() {
  rm -rf "$2"; git init -q --bare "$2"
  git fast-export --signed-tags=strip --signed-commits=strip --reencode=yes main \
    | python3 -I scripts/publish-export.py "$1" | git -C "$2" fast-import --quiet || return 1
  git -C "$2" symbolic-ref HEAD refs/heads/main
  local left
  left=$(git -C "$2" log --format='%an %ae %cn %ce%n%B' main | grep -i -c the private account)
  [ "$left" -eq 0 ] || { say "the copy's commits still name the private account ($left lines)"; return 1; }
  left=$(git -C "$2" rev-list --objects main | git -C "$2" cat-file --batch-check='%(objecttype) %(objectname)' \
    | awk '$1=="blob"{print $2}' | git -C "$2" cat-file --batch | grep -a -i -c the private account || true)
  [ "$left" -eq 0 ] || { say "the copy's files still name the private account ($left lines)"; return 1; }
  [ "$(git -C "$2" rev-list --count main)" = "$(git rev-list --count main)" ] || { say "the copy lost commits"; return 1; }
}

if [ "$GO" = 0 ]; then
  say "== Making the public copy (on this computer only)"
  T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
  if make_copy "0+jimbonesgit@users.noreply.github.com" "$T/copy.git"; then
    say "made and checked: $(git -C "$T/copy.git" rev-list --count main) commits, no trace of the private account"
  else say; say "NOT PUBLISHED: the public copy could not be made clean (above)."; exit 1; fi
  say; say "Nothing stops it. Nothing was published (this was the check). To publish: scripts/publish-source.sh --go"; exit 0
fi

say "== Publishing to github.com/$OWNER/$REPO"
who=$(gh api user -q .login 2>/dev/null || true)
if [ "$who" != "$OWNER" ]; then
  say "NOT PUBLISHED: gh is signed in as '${who:-nobody}', not $OWNER. Run: gh auth login (as $OWNER), or gh auth switch -u $OWNER"; exit 1
fi
id=$(gh api user -q .id)
COPY="${XDG_CACHE_HOME:-$HOME/.cache}/eusuite-public.git"
make_copy "$id+$OWNER@users.noreply.github.com" "$COPY" || { say "NOT PUBLISHED: the public copy could not be made clean (above)."; exit 1; }
gh auth setup-git >/dev/null 2>&1 || true
if ! gh repo view "$OWNER/$REPO" >/dev/null 2>&1; then
  gh repo create "$OWNER/$REPO" --public \
    --description "eusuite: everyday apps that keep your data yours (phone and Linux desktop). Open source, no accounts of ours." \
    || { say "NOT PUBLISHED: the repository could not be created (above)."; exit 1; }
  say "created github.com/$OWNER/$REPO (public)"
fi
if git -C "$COPY" push "https://github.com/$OWNER/$REPO.git" main:main; then
  say; say "PUBLISHED: github.com/$OWNER/$REPO now has main as of $(git log -1 --format='%h %ad' --date=short main) (here)."
else
  say; say "NOT PUBLISHED: the push failed (above). If it says the histories differ, the public repository was changed"
  say "elsewhere; tell me before anything is forced."; exit 1
fi
