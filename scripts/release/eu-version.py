#!/usr/bin/env python3
"""The family's version number (gradle/eu-version.properties): read it, or move it on for a release.

  scripts/release/eu-version.py            prints "<code> <name>" as it stands
  scripts/release/eu-version.py code       prints the code alone (name: the name alone)
  scripts/release/eu-version.py next       moves it on to today's next number, writes the file, prints "<code> <name>"
  scripts/release/eu-version.py next --day 2026-12-22   the same for a given day (the tests)

The code is YYYYMMDDNN: the day and that day's count from 01. It never goes down: a clock set back gives the next
number after the last. A file given with --file is used in place of the repository's (the tests).

ONE NUMBER, HOWEVER MANY BRANCHES (2026-12-26). An early build is made from main and a public release may be made from
a branch beside it, each with its own copy of the file: "next" on the branch would then have given the very number the
early build already carries, and a phone on that early build would have refused the release. So "next" goes above the
highest number anywhere: this file, the same file on every branch this repository knows, and the last number given out
from any of its worktrees, which is kept beside the repository's own files (<.git>/eu-version-last), committed or not.
--repo <folder> names another repository for that (the tests); with --file alone only the file counts.
"""
import datetime, os, re, subprocess, sys

CEILING = 2_100_000_000   # Android's own
FLOOR = 2026122100        # the number this began with: above everything shipped before it


def read(path):
    text = open(path, encoding="utf-8").read()
    code = re.search(r"^code=(\d+)$", text, re.M); name = re.search(r"^name=(\S+)$", text, re.M)
    if not code or not name:
        sys.exit(f"{path}: no code= and name= lines")
    return int(code.group(1)), name.group(1), text


def after(code, day):
    """The number after [code] on [day] (a date), and its name."""
    today = int(day.strftime("%Y%m%d")) * 100
    new = max(today + 1, code + 1, FLOOR + 1)
    if new % 100 == 0 or new // 100 != max(today, code) // 100:
        sys.exit(f"no number left after {code} for that day (a hundred in one day)")
    if new >= CEILING:
        sys.exit(f"{new} is past Android's ceiling")
    d = str(new // 100); n = new % 100
    return new, f"{d[:4]}-{d[4:6]}-{d[6:]}" + ("" if n == 1 else f".{n}")


def git(repo, *args):
    r = subprocess.run(["git", "-C", repo, *args], capture_output=True, text=True)
    return r.stdout if r.returncode == 0 else ""


def last_file(repo):
    """Where the last number given out is kept: one place for all of a repository's worktrees; None outside git."""
    common = git(repo, "rev-parse", "--git-common-dir").strip()
    return os.path.join(os.path.join(repo, common), "eu-version-last") if common else None


def highest(repo):
    """The highest number known: on any branch, or given out before from any worktree. 0: none."""
    found = [0]
    for ref in git(repo, "for-each-ref", "--format=%(refname)", "refs/heads", "refs/remotes").split():
        m = re.search(r"^code=(\d+)$", git(repo, "show", f"{ref}:gradle/eu-version.properties"), re.M)
        if m: found.append(int(m.group(1)))
    kept = last_file(repo)
    if kept and os.path.exists(kept):
        m = re.match(r"\d+", open(kept, encoding="utf-8").read())
        if m: found.append(int(m.group(0)))
    return max(found)


def main(argv):
    repo = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
    path = os.path.join(repo, "gradle", "eu-version.properties")
    if "--file" in argv:
        i = argv.index("--file"); path = argv[i + 1]; repo = None; del argv[i:i + 2]
    if "--repo" in argv:
        i = argv.index("--repo"); repo = argv[i + 1]; del argv[i:i + 2]
    day = datetime.date.today()
    if "--day" in argv:
        i = argv.index("--day"); day = datetime.date.fromisoformat(argv[i + 1]); del argv[i:i + 2]
    code, name, text = read(path)
    what = argv[0] if argv else ""
    if what == "next":
        code, name = after(max(code, highest(repo) if repo else 0), day)
        text = re.sub(r"^code=\d+$", f"code={code}", text, flags=re.M)
        text = re.sub(r"^name=\S+$", f"name={name}", text, flags=re.M)
        tmp = path + ".tmp"
        open(tmp, "w", encoding="utf-8").write(text); os.replace(tmp, path)
        kept = last_file(repo) if repo else None
        if kept:
            open(kept + ".tmp", "w", encoding="utf-8").write(f"{code}\n"); os.replace(kept + ".tmp", kept)
        print(code, name)
    elif what == "code": print(code)
    elif what == "name": print(name)
    elif what == "": print(code, name)
    else: sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
