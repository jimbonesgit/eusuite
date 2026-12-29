#!/usr/bin/env python3
"""Holds files on the clipboard as eureferences' "Copy the PDF" does: text/uri-list and x-special/gnome-copied-files, no
words (drop_test.sh). clip_holder.py <file>…"""
import pathlib, sys, gi
gi.require_version("Gtk", "3.0"); gi.require_version("Gdk", "3.0")
from gi.repository import Gdk, GLib, Gtk
uris = [pathlib.Path(p).as_uri() for p in sys.argv[1:]]
win = Gtk.Window(title="clip holder"); win.show_all()   # Wayland gives the clipboard only to a window in front
KINDS = {"text/uri-list": "".join(u + "\r\n" for u in uris), "x-special/gnome-copied-files": "\n".join(["copy", *uris])}


def take(w):
    got = Gtk.selection_owner_set(w, Gdk.SELECTION_CLIPBOARD, Gdk.CURRENT_TIME)
    print("held" if got else "not held", flush=True)


for k in KINDS: Gtk.selection_add_target(win, Gdk.SELECTION_CLIPBOARD, Gdk.Atom.intern(k, False), 0)
win.connect("selection-get", lambda w, data, info, t: data.set(data.get_target(), 8, KINDS[data.get_target().name()].encode()))
GLib.timeout_add(1500, lambda: take(win))
Gtk.main()
