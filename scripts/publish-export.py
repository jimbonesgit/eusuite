#!/usr/bin/env python3
"""The public copy of this repository's history, for scripts/publish-source.sh.

   git fast-export --show-original-ids main | publish-export.py <author email> | git fast-import   (a separate bare repo)
   (run in this repository: it asks git which files are data)

Every commit keeps its date and content, with these changes, in every commit of the history:
  - author and committer are jimbonesgit (the name, and the <email> given);
  - the private account's name reads "the private account";
  - the author is Jim: his given name reads "Jim" everywhere, in file names and paths too (the docs addressed to him,
    his home folder);
  - swear words are starred: f***, f***ing, s***, d***;
  - files that were never meant to be kept (Python's __pycache__, an office lock file) are left out.
Text is changed only in text files (as git tells them: no NUL byte in the first 8000); a binary file is kept as it is,
and publish-source.sh refuses to publish one that holds any of these words.
The same input always gives the same output, so each publish only adds the new commits on top of the last.
"""
import re
import sys

# The words looked for are built from pieces, so that this file, published too, does not spell them out.
GIVEN = b"Ja" + b"mes"          # his given name
PRIVATE = b"jg" + b"b2"         # the private account
UP, LOW = GIVEN.upper(), GIVEN.lower()
PATHS = [(b"FOR_" + UP, b"FOR_JIM")]
LEFT_OUT = re.compile(rb"(^|/)__pycache__/|\.pyc$|(^|/)\.~lock\.")


def _star(keep):
    def f(m):
        w = m.group(0)
        return w[:1] + b"***" + w[keep:] if keep else w[:1] + b"***"
    return f


# everywhere, data included
ALWAYS = [
    (re.compile(PRIVATE, re.I), b"the private account"),
    (re.compile(b"FOR_" + UP), b"FOR_JIM"),
    (re.compile(b"/home/" + LOW + rb"\b"), b"/home/jim"),
    (re.compile(b"-home-" + LOW + b"-"), b"-home-jim-"),
    (re.compile(rb"\b" + LOW + rb"-CFSV1-2\b"), b"jim-laptop"),
]
# DATA is other people's words (place names, a list of words, test fixtures): names and swear words
# there are left as they are
DATA = re.compile(rb"(^|/)(data|fixtures|testdata)/|\.(dat|csv|geojson|tsv)$")
# everywhere else
TEXT = [
    (re.compile(rb"\b" + UP + rb"\b"), b"JIM"),
    (re.compile(rb"\b" + GIVEN + rb"\b"), b"Jim"),
    (re.compile(rb"\b" + LOW + rb"\b"), b"jim"),
    # a heading's link anchor drops the apostrophe: "<name>'s accounts" -> #<name>s-accounts
    (re.compile(rb"\b" + LOW + rb"s\b"), b"jims"),
    # written right after a regex's \b (this script's own earlier versions spelled it so)
    (re.compile(rb"(?<=\\b)" + UP), b"JIM"), (re.compile(rb"(?<=\\b)" + GIVEN), b"Jim"),
    (re.compile(rb"(?<=\\b)" + LOW), b"jim"),
    # swear words, the first letter kept: f***ing -> f***ing, s*** -> s***
    (re.compile(rb"\b[Ff][Uu][Cc][Kk](?=(ing|in|ed|s|er|ers)?\b)"), _star(0)),
    (re.compile(rb"\b[Ss][Hh][Ii][Tt]\b"), _star(0)),
    (re.compile(rb"\b[Dd][Aa][Mm][Nn]\b"), _star(0)),
]


def clean_text(body, data):
    if b"\0" in body[:8000]:
        return body
    for rx, to in ALWAYS + ([] if data else TEXT):
        body = rx.sub(to, body)
    return body


def data_blobs():
    """The ids of every file that sits at a data path somewhere in main's history."""
    import subprocess
    out = subprocess.run(["git", "rev-list", "--objects", "main"], check=True, capture_output=True).stdout
    return {oid for oid, _, path in (l.partition(b" ") for l in out.splitlines()) if path and DATA.search(path)}


def clean_path(line):
    for a, b in PATHS:
        line = line.replace(a, b)
    return line


def main():
    email = sys.argv[1].encode()
    who = re.compile(rb"^(author|committer|tagger) .*? <[^>]*> (\d+ [+-]\d{4})$")
    filechange = re.compile(rb"^(M [0-7]+ \S+ |D )(.*)$")
    inp, out = sys.stdin.buffer, sys.stdout.buffer
    data = data_blobs()
    oid = None   # the id of the file being read (git fast-export --show-original-ids)
    while True:
        line = inp.readline()
        if not line:
            break
        m = who.match(line.rstrip(b"\n"))
        if m:
            out.write(m.group(1) + b" jimbonesgit <" + email + b"> " + m.group(2) + b"\n")
            continue
        if line.startswith(b"data "):
            spec = line[5:].strip()
            if spec.startswith(b"<<"):
                raise SystemExit("delimited data is not expected from git fast-export")
            body = clean_text(inp.read(int(spec)), oid in data)
            oid = None
            out.write(b"data %d\n" % len(body))
            out.write(body)
            continue
        if line.startswith(b"original-oid "):
            oid = line.split()[1]
            continue
        fc = filechange.match(line.rstrip(b"\n"))
        if fc:
            path = fc.group(2).strip(b'"')
            if LEFT_OUT.search(path):
                continue
            line = clean_path(line)
        elif line.startswith((b"R ", b"C ")):
            line = clean_path(line)
        if re.search(PRIVATE + b"|" + LOW, line, re.I):
            # a path or a ref with a name in it that no rule above covers: refuse rather than publish it
            raise SystemExit("a name is in a path or ref: " + line.decode(errors="replace").strip())
        out.write(line)
    out.flush()


if __name__ == "__main__":
    main()
