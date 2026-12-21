#!/usr/bin/env python3
"""No path of the machine that built it stays in an APK (Jim, 2026-12-21: the public thing is anonymous).

  neutral-apk.py <in.apk> <out.apk>

A build writes the folder it ran in into what it makes: Firefox's about:buildconfig page, a
generated file's first line, the file names inside a native library. That folder is under the
builder's home, and the home carries a user name. Every entry of the APK, and of an archive
inside it (Firefox's omni.ja), has "/home/<user>/" replaced by a path of the SAME LENGTH
("/home/build/", the word repeated or cut to fit), so nothing in a native library moves.
Entries keep their order, their names and whether they are compressed. Run before zipalign
and signing. Exit 1 when the home is still found afterwards.
"""
import io, os, sys, zipfile

HOME = os.path.expanduser("~").rstrip("/").encode() + b"/"
user = HOME.split(b"/")[-2]
fill = (b"build" * len(user))[: len(user)]
NEUTRAL = HOME[: -len(user) - 1] + fill + b"/"
assert len(NEUTRAL) == len(HOME)
NESTED = (".ja", ".jar", ".zip")


def clean(data, name, depth=0):
    if depth < 2 and name.lower().endswith(NESTED) and data[:2] == b"PK":
        # an archive inside is written again only when the home is in it: every other one stays byte for byte
        return rewrite(io.BytesIO(data), depth) if holds(data, name, depth) else data
    return data.replace(HOME, NEUTRAL) if HOME in data else data


def rewrite(src, depth=0):
    out = io.BytesIO()
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(out, "w") as zout:
        for i in zin.infolist():
            data = clean(zin.read(i), i.filename, depth + 1)
            n = zipfile.ZipInfo(i.filename, i.date_time)
            n.compress_type, n.external_attr, n.create_system = i.compress_type, i.external_attr, i.create_system
            zout.writestr(n, data, compresslevel=9 if i.compress_type == zipfile.ZIP_DEFLATED else None)
    return out.getvalue()


def holds(data, name, depth=0):
    if HOME in data:
        return [name]
    if depth < 2 and name.lower().endswith(NESTED) and data[:2] == b"PK":
        try:
            with zipfile.ZipFile(io.BytesIO(data)) as z:
                return [name + "!" + h for i in z.infolist() for h in holds(z.read(i), i.filename, depth + 1)]
        except zipfile.BadZipFile:
            pass
    return []


if __name__ == "__main__":
    a, b = sys.argv[1:3]
    made = rewrite(a)
    with zipfile.ZipFile(io.BytesIO(made)) as z:
        bad = z.testzip()
        left = [h for i in z.infolist() for h in holds(z.read(i), i.filename)]
    if bad or left:
        print("neutral-apk: NOT MADE: " + (f"{bad} is broken" if bad else "the home is still in " + ", ".join(left[:5])), file=sys.stderr)
        sys.exit(1)
    with open(b, "wb") as f:
        f.write(made)
    print(f"neutral-apk: {os.path.basename(b)}: no path of this machine inside")
