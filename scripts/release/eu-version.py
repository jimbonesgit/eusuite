#!/usr/bin/env python3
"""The family's version number (gradle/eu-version.properties): read it, or move it on for a release.

  scripts/release/eu-version.py            prints "<code> <name>" as it stands
  scripts/release/eu-version.py code       prints the code alone (name: the name alone)
  scripts/release/eu-version.py next       moves it on to today's next number, writes the file, prints "<code> <name>"
  scripts/release/eu-version.py next --day 2026-12-22   the same for a given day (the tests)

The code is YYYYMMDDNN: the day and that day's count from 01. It never goes down: a clock set back gives the next
number after the last. A file given with --file is used in place of the repository's (the tests).
"""
import datetime, os, re, sys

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


def main(argv):
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "gradle", "eu-version.properties")
    if "--file" in argv:
        i = argv.index("--file"); path = argv[i + 1]; del argv[i:i + 2]
    day = datetime.date.today()
    if "--day" in argv:
        i = argv.index("--day"); day = datetime.date.fromisoformat(argv[i + 1]); del argv[i:i + 2]
    code, name, text = read(path)
    what = argv[0] if argv else ""
    if what == "next":
        code, name = after(code, day)
        text = re.sub(r"^code=\d+$", f"code={code}", text, flags=re.M)
        text = re.sub(r"^name=\S+$", f"name={name}", text, flags=re.M)
        tmp = path + ".tmp"
        open(tmp, "w", encoding="utf-8").write(text); os.replace(tmp, path)
        print(code, name)
    elif what == "code": print(code)
    elif what == "name": print(name)
    elif what == "": print(code, name)
    else: sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
