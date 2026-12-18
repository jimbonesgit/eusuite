#!/usr/bin/env python3
"""The public copy of this repository's history, for scripts/publish-source.sh.

   git fast-export main | publish-export.py <author email> | git fast-import   (into a separate bare repository)

Every commit keeps its date, message and content, with two changes, so the private account never shows in public:
  - author and committer are jimbonesgit (the name, and the <email> given);
  - the private account's name, wherever it is written (files, messages), reads "the private account".
The same input always gives the same output, so each publish only adds the new commits on top of the last.
"""
import re
import sys

PRIVATE = re.compile(rb"the private account", re.IGNORECASE)
INSTEAD = b"the private account"


def main():
    email = sys.argv[1].encode()
    who = re.compile(rb"^(author|committer|tagger) .*? <[^>]*> (\d+ [+-]\d{4})$")
    inp, out = sys.stdin.buffer, sys.stdout.buffer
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
            body = inp.read(int(spec))
            body = PRIVATE.sub(INSTEAD, body)
            out.write(b"data %d\n" % len(body))
            out.write(body)
            continue
        if PRIVATE.search(line):
            # a path or a ref with the name in it: none today; refuse rather than publish it
            raise SystemExit("the private account's name is in a path or ref: " + line.decode(errors="replace").strip())
        out.write(line)
    out.flush()


if __name__ == "__main__":
    main()
