#!/usr/bin/env python3
"""Checks the public copy made by publish-export.py before scripts/publish-source.sh pushes it.

   publish-check-copy.py <bare repository>

Every commit (author, committer, message) and every file of every commit is read. Nothing may hold the private
account's name, the author's given name or a swear word; a binary file is checked for the names too. Says what it
found, with the path; exits 1 if anything was found.
"""
import re
import subprocess
import sys

# built from pieces, so that this file, published too, does not spell them out
GIVEN, PRIVATE = b"ja" + b"mes", b"jg" + b"b2"
NAMES = re.compile(PRIVATE + b"|" + GIVEN, re.I)
# in data (other people's words: place names, word lists, fixtures) only what is never theirs is looked for
DATA = re.compile(rb"(^|/)(data|fixtures|testdata)/|\.(dat|csv|geojson|tsv)$")
DATA_NAMES = re.compile(PRIVATE + b"|/home/" + GIVEN + b"|-home-" + GIVEN + b"-|FOR_" + GIVEN + b"|" + GIVEN + b"-CFSV", re.I)
SWEARS = re.compile(rb"\b(f***\w*|s***|d***)\b", re.I)


def git(repo, *a, **kw):
    return subprocess.run(["git", "-C", repo, *a], check=True, capture_output=True, **kw).stdout


def main():
    repo = sys.argv[1]
    found = []
    log = git(repo, "log", "--format=%H%x00%an <%ae>%x00%cn <%ce>%x00%B%x01", "main")
    for entry in log.split(b"\x01"):
        if NAMES.search(entry) or SWEARS.search(entry):
            found.append("a commit: " + entry.strip().split(b"\0", 1)[0].decode()[:12])
    seen = {}
    for line in git(repo, "rev-list", "--objects", "main").splitlines():
        oid, _, path = line.partition(b" ")
        if path and oid not in seen:
            seen[oid] = path
    oids = list(seen)
    kinds = git(repo, "cat-file", "--batch-check=%(objecttype)", input=b"\n".join(oids) + b"\n").split()
    blobs = [o for o, k in zip(oids, kinds) if k == b"blob"]
    proc = subprocess.Popen(["git", "-C", repo, "cat-file", "--batch"], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    for o in blobs:
        proc.stdin.write(o + b"\n"); proc.stdin.flush()
        size = int(proc.stdout.readline().split()[2])
        body = proc.stdout.read(size); proc.stdout.read(1)
        binary = b"\0" in body[:8000]
        if DATA.search(seen[o]):
            if DATA_NAMES.search(body):
                found.append("a data file: " + seen[o].decode(errors="replace"))
        elif NAMES.search(body) or (not binary and SWEARS.search(body)):
            found.append(("a binary file: " if binary else "a file: ") + seen[o].decode(errors="replace"))
    proc.stdin.close(); proc.wait()
    for f in sorted(set(found)):
        print("  still named or sworn in " + f)
    print(f"read {len(log.split(b'\x01')) - 1} commits and {len(blobs)} files")
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
