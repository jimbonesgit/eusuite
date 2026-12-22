"""A plain GTK 4 window (a Wayland program of its own, as GNOME's apps are) that takes whatever is dropped on it and
writes what it was offered and what it got to the file named: {"enter": [types], "drops": [{"types": [...], "action":
"copy", "uris": [...]}]}; where words and no file are offered, "text" in place of "uris". Run by drag_out_test.sh inside its private desktop; nothing here reads a file's contents."""
import json, sys
import gi
gi.require_version("Gtk", "4.0"); gi.require_version("Gdk", "4.0")
from gi.repository import Gtk, Gdk, Gio, GLib

OUT = sys.argv[1]
seen = {"enter": [], "drops": [], "backend": ""}
ACTIONS = {Gdk.DragAction.COPY: "copy", Gdk.DragAction.MOVE: "move", Gdk.DragAction.LINK: "link", Gdk.DragAction.ASK: "ask"}


def write():
    with open(OUT + ".part", "w") as f: json.dump(seen, f)
    GLib.rename(OUT + ".part", OUT) if hasattr(GLib, "rename") else __import__("os").replace(OUT + ".part", OUT)


def names(actions): return [n for a, n in ACTIONS.items() if actions & a]


def on_enter(target, drop, x, y):
    seen["enter"] = list(drop.get_formats().get_mime_types() or []); seen["offered"] = names(drop.get_actions()); write()
    return Gdk.DragAction.COPY


def on_drop(target, drop, x, y):
    types = list(drop.get_formats().get_mime_types() or [])
    got = {"types": types, "offered": names(drop.get_actions()), "uris": None}
    seen["drops"].append(got); write()
    buf = []
    words = [] if "text/uri-list" in types else [t for t in ("text/plain;charset=utf-8", "text/plain") if t in types]
    def end(error=None):
        data = b"".join(buf).decode("utf-8", "replace")
        if words: got["text"] = data
        else:
            got["raw_crlf"] = "\r\n" in data
            got["uris"] = [l for l in data.replace("\r", "").split("\n") if l and not l.startswith("#")]
        if error: got["error"] = error
        drop.finish(0 if error else Gdk.DragAction.COPY); write()
    def more(stream, res):
        # (never a read that waits in the window's own loop: a source that sends nothing must not hang the window)
        try:
            b = stream.read_bytes_finish(res).get_data()
            if b: buf.append(b); stream.read_bytes_async(65536, GLib.PRIORITY_DEFAULT, None, more)
            else: end()
        except Exception as e:  # noqa: BLE001 - whatever went wrong is what the test wants to read
            end(str(e))
    def done(d, res):
        try:
            stream, mime = d.read_finish(res); got["mime"] = mime; got["state"] = "reading"; write()
            stream.read_bytes_async(65536, GLib.PRIORITY_DEFAULT, None, more)
        except Exception as e:  # noqa: BLE001
            end(str(e))
    if "text/uri-list" in types: got["state"] = "asked"; write(); drop.read_async(["text/uri-list"], GLib.PRIORITY_DEFAULT, None, done)
    # (words dragged out of a family window, where no file is offered: what a document or a message box would take)
    elif words: got["state"] = "asked"; write(); drop.read_async(words[:1], GLib.PRIORITY_DEFAULT, None, done)
    else: end("no text/uri-list offered")
    return True


def activate(app):
    w = Gtk.ApplicationWindow(application=app, title="eu drop window"); w.set_default_size(600, 600)
    label = Gtk.Label(label="drop here"); w.set_child(label)
    t = Gtk.DropTargetAsync.new(None, Gdk.DragAction.COPY | Gdk.DragAction.MOVE | Gdk.DragAction.LINK)
    t.connect("drag-enter", on_enter); t.connect("drop", on_drop); label.add_controller(t)
    w.present()
    seen["backend"] = type(Gdk.Display.get_default()).__name__; write()


app = Gtk.Application(application_id="com.eumeter.test.DropWindow", flags=Gio.ApplicationFlags.NON_UNIQUE)
app.connect("activate", activate); app.run([])
