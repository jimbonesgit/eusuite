"""A plain GTK 4 window that reads the desktop's clipboard whenever it comes forward and writes what it holds to the
file named: {"backend": …, "types": [...], "data": {type: text}}. With GDK_BACKEND=x11 it is an X11 program, without it
a Wayland one. Run by clipboard.py inside the test's private desktop, never on a real session."""
import json, os, sys
import gi
gi.require_version("Gtk", "4.0"); gi.require_version("Gdk", "4.0")
from gi.repository import Gtk, Gdk, Gio, GLib

OUT = sys.argv[1]
WANT = ["text/plain;charset=utf-8", "UTF8_STRING", "text/uri-list", "x-special/gnome-copied-files"]


def read(display):
    clip = display.get_clipboard()
    types = list(clip.get_formats().get_mime_types() or [])
    seen = {"backend": type(display).__name__, "types": types, "data": {}}
    todo = [m for m in WANT if m in types]
    def write():
        with open(OUT + ".part", "w") as f: json.dump(seen, f)
        os.replace(OUT + ".part", OUT)
    def step():
        if not todo: write(); return
        m = todo.pop(0)
        def got(stream, res):
            try: seen["data"][m] = stream.read_bytes_finish(res).get_data().decode("utf-8", "replace")
            except Exception as e: seen["data"][m] = "ERROR " + str(e)  # noqa: BLE001
            step()
        def done(c, res):
            try: stream, _ = c.read_finish(res); stream.read_bytes_async(1 << 20, GLib.PRIORITY_DEFAULT, None, got)
            except Exception as e: seen["data"][m] = "ERROR " + str(e); step()  # noqa: BLE001
        clip.read_async([m], GLib.PRIORITY_DEFAULT, None, done)
    step()


def activate(app):
    w = Gtk.ApplicationWindow(application=app, title="eu clip window"); w.set_default_size(400, 300)
    w.set_child(Gtk.Label(label="reads the clipboard"))
    w.connect("notify::is-active", lambda *_: w.is_active() and GLib.timeout_add(300, lambda: read(w.get_display()) and False))
    w.present()


app = Gtk.Application(application_id="com.eumeter.test.ClipWindow", flags=Gio.ApplicationFlags.NON_UNIQUE)
app.connect("activate", activate); app.run([])
