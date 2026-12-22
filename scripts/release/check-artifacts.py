#!/usr/bin/env python3
"""Reads every file about to be RELEASED (phone apps, computer packages, the list, the store's pages) and says which
hold the author's given name as OUR words would write it, the private account's name, or his home folder.

   check-artifacts.py <release folder>      exits 1 and names the files when anything is found

The public SOURCE is cleaned and checked by publish-export.py / publish-check-copy.py; a built package never passed
through them (2026-12-21: the layer packages carried the name in their comments). Other people's files in a package
say the same given name too (the GPL's sample "written by ... Hacker", Java's licences, word lists), so only the ways
our own text writes it are looked for: the name before a comma, colon, bracket or 's, after a bracket, in FOR_…, in a
home path; and the private account anywhere. Packages are opened as far as needed: a .deb's files, an .apk's or a
.jar's entries (one level of jars inside a .deb).
"""
import io
import os
import re
import subprocess
import sys
import tarfile
import zipfile

# built from pieces, so that this file, published too, does not spell them out
G = b"Ja" + b"mes"
g = G.lower()
OURS = re.compile(
    rb"\b" + G + rb"(?:,\s|:\s|'s\b|\s\(|\)| \d{4}\b)|\(" + G + rb"\b|FOR_" + G.upper() + rb"|/home/" + g + rb"\b|-home-" + g + rb"-|\b" + g
    + rb"-CFSV|" + b"jg" + b"b2|" + g + b"ger" + b"ard", re.I)
OURS_CASED = re.compile(rb"\b" + G + rb"(?:,\s|:\s|'s\b|\s\(|\)| \d{4}\b)|\(" + G + rb"\b")
OTHERS = re.compile(G + rb"(?:'s)? (?:Hacker|Clark|Gosling|Yu)\b|King " + G + rb"|Saint " + G + rb"|St\.? ?" + G)


def hit(body):
    for m in OURS.finditer(body):
        s = body[max(0, m.start() - 12):m.end() + 12]
        if OTHERS.search(s):
            continue
        # the name-with-punctuation forms must be capitalised as a name is; the path forms count in any case
        if g in m.group(0).lower() and not (OURS_CASED.search(m.group(0)) or b"/" in m.group(0) or b"-" in m.group(0) or b"_" in m.group(0)):
            continue
        return s.decode(errors="replace").replace("\n", " ")
    return None


def zip_entries(data, depth=0):
    try:
        z = zipfile.ZipFile(io.BytesIO(data))
    except zipfile.BadZipFile:
        return
    for n in z.namelist():
        try:
            b = z.read(n)
        except Exception:
            continue
        yield n, b
        if depth == 0 and n.endswith((".jar", ".zip", ".xpi", ".ja")):
            for n2, b2 in zip_entries(b, 1):
                yield n + "!" + n2, b2


def deb_entries(path):
    p = subprocess.Popen(["dpkg-deb", "--fsys-tarfile", path], stdout=subprocess.PIPE)
    with tarfile.open(fileobj=p.stdout, mode="r|") as t:
        for m in t:
            if not m.isfile():
                continue
            b = t.extractfile(m).read()
            yield m.name, b
            if m.name.endswith((".jar", ".zip", ".xpi", ".ja")):
                for n2, b2 in zip_entries(b, 1):
                    yield m.name + "!" + n2, b2
    p.wait()


def main():
    root = sys.argv[1]
    bad = {}
    for name in sorted(os.listdir(root)):
        path = os.path.join(root, name)
        if not os.path.isfile(path):
            continue
        if name.endswith(".deb"):
            entries = deb_entries(path)
        elif name.endswith(".apk"):
            entries = zip_entries(open(path, "rb").read())
        else:
            entries = [("", open(path, "rb").read())]
        for inner, body in entries:
            # a signature's own files are digests in base64: any four letters turn up there by chance
            if re.search(r"(^|/)META-INF/[^/]+\.(SF|MF|RSA|DSA|EC)$", inner): continue
            # other people's legal texts and word lists inside a package
            if re.search(r"(^|/)(legal|licenses?|LICENSE|NOTICE|hyphen|dict|dictionaries|autocorr|wordbook|thesaurus)(/|$|[.\-_])", inner, re.I):
                continue
            h = hit(body)
            if h:
                bad.setdefault(name, []).append((inner, h))
    for name, hits in bad.items():
        print(f"{name}: {len(hits)} file(s) hold a name, e.g. " + "; ".join(f"{i or 'itself'} [{h}]" for i, h in hits[:4]))
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
