#!/usr/bin/env python3
"""No path of the machine that built it stays in a package's files (Jim, 2026-12-21: the public thing is anonymous).

  neutral-tree.py <folder>

The same rule as neutral-apk.py, for a folder that is about to be packed (a .deb's stage): in every regular
file, "/home/<user>/" becomes a path of the SAME LENGTH ("/home/build/", the word repeated or cut to fit), so
nothing in a program or a library moves. Modes and times are kept; links are left alone. Exit 1 when the home
is still found afterwards.
"""
import os, sys

HOME = os.path.expanduser("~").rstrip("/").encode() + b"/"
user = HOME.split(b"/")[-2]
NEUTRAL = HOME[: -len(user) - 1] + (b"build" * len(user))[: len(user)] + b"/"
assert len(NEUTRAL) == len(HOME)

root, changed, left = sys.argv[1], 0, []
for d, _, files in os.walk(root):
    for f in files:
        p = os.path.join(d, f)
        if os.path.islink(p) or not os.path.isfile(p):
            continue
        with open(p, "rb") as h:
            data = h.read()
        if HOME not in data:
            continue
        st = os.stat(p)
        os.chmod(p, st.st_mode | 0o200)
        with open(p, "wb") as h:
            h.write(data.replace(HOME, NEUTRAL))
        os.chmod(p, st.st_mode)
        os.utime(p, ns=(st.st_atime_ns, st.st_mtime_ns))
        changed += 1
        with open(p, "rb") as h:
            if HOME in h.read():
                left.append(p)
if left:
    print("neutral-tree: the home is still in " + ", ".join(left[:5]), file=sys.stderr)
    sys.exit(1)
print(f"neutral-tree: {changed} files had a path of this machine; none has now")
