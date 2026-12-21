#!/usr/bin/env python3
"""Cleans a folder of our own files that is about to be SHIPPED in a package, the way scripts/publish-export.py
cleans the public source: the author's given name reads "Jim", the private account's name and his home folder are
gone, swear words are starred. Text files only; a path with a name in it is renamed.

   clean-tree.py <folder>

A package made from main (the layer packages: our files go out as they are, comments and all) never passed through
publish-export.py, so the name went out in comments. Exits 1 if anything is still found after cleaning.
"""
import importlib.util
import os
import re
import sys

here = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("publish_export", os.path.join(here, "..", "publish-export.py"))
px = importlib.util.module_from_spec(spec)
spec.loader.exec_module(px)
LEFT = re.compile(px.PRIVATE + b"|" + px.GIVEN, re.I)


def main():
    root = os.path.abspath(sys.argv[1])
    left = []
    for folder, dirs, files in os.walk(root, topdown=False):
        for name in files:
            path = os.path.join(folder, name)
            if os.path.islink(path):
                continue
            rel = os.path.relpath(path, root).encode()
            with open(path, "rb") as f:
                body = f.read()
            clean = px.clean_text(body, bool(px.DATA.search(rel)))
            if clean != body:
                mode = os.stat(path).st_mode
                with open(path, "wb") as f:
                    f.write(clean)
                os.chmod(path, mode)
            if b"\0" not in clean[:8000] and not px.DATA.search(rel) and LEFT.search(clean):
                left.append(rel.decode(errors="replace"))
        for name in files + dirs:
            new = px.clean_path(name.encode()).decode()
            if new != name:
                os.rename(os.path.join(folder, name), os.path.join(folder, new))
            elif LEFT.search(name.encode()):
                left.append(os.path.relpath(os.path.join(folder, name), root))
    if left:
        print("still holds a name after cleaning: " + ", ".join(sorted(set(left))[:20]), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
