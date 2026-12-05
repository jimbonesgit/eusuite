#!/usr/bin/env python3
# eubrowser's line to the desktop's notifications, for a family app that lives only as a tab here (docs/SHARED_TABS.md §19).
#
# Started by EubrowserTabs.sys.mjs (Firefox's Subprocess), one per run; ends with eubrowser (its stdin closes).
# Why not Firefox's own notifications: on Linux they go to the desktop portal or to libnotify depending on Firefox's
# settings and the session, and where neither answers they silently become nothing. This posts on ONE session-bus
# connection kept for the run, so GNOME keeps the notification (it drops an app's notifications when the connection that
# posted them leaves the bus) and the click comes back here.
#
#   stdin  {"op":"post", "key", "app", "title", "body", "icon"}   (the same key again replaces the one shown)
#          {"op":"close", "key"}
#   stdout {"clicked": key}
import json
import sys

import gi

gi.require_version("Gio", "2.0")
from gi.repository import Gio, GLib  # noqa: E402

NAME = PATH_IFACE = "org.freedesktop.Notifications"
PATH = "/org/freedesktop/Notifications"
bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
ids = {}    # key -> desktop id
keys = {}   # desktop id -> key


def said(o):
    sys.stdout.write(json.dumps(o) + "\n")
    sys.stdout.flush()


def signal(_conn, _sender, _path, _iface, name, params):
    nid = params.unpack()[0]
    key = keys.get(nid)
    if key is None:
        return
    if name == "ActionInvoked":
        said({"clicked": key})
    elif name == "NotificationClosed":
        keys.pop(nid, None)
        if ids.get(key) == nid:
            ids.pop(key, None)


bus.signal_subscribe(NAME, PATH_IFACE, None, PATH, None, Gio.DBusSignalFlags.NONE, signal)


def text(v, n):
    return "".join(" " if (ord(c) < 32 and c != "\n") or c == "\x7f" else c for c in str(v or ""))[:n]


def one(line):
    o = json.loads(line)
    key = text(o.get("key"), 200)
    if o.get("op") == "close":
        nid = ids.pop(key, None)
        if nid:
            bus.call_sync(NAME, PATH, PATH_IFACE, "CloseNotification", GLib.Variant("(u)", (nid,)), None, Gio.DBusCallFlags.NONE, 3000, None)
        return
    app = text(o.get("app"), 40) or "eubrowser"
    body = text(o.get("body"), 2000).replace("&", "&amp;").replace("<", "&lt;")
    r = bus.call_sync(NAME, PATH, PATH_IFACE, "Notify",
                      GLib.Variant("(susssasa{sv}i)", (app, ids.get(key, 0), text(o.get("icon"), 1000), text(o.get("title"), 200), body,
                                                       ["default", "Open"], {"desktop-entry": GLib.Variant("s", app)}, -1)),
                      GLib.VariantType("(u)"), Gio.DBusCallFlags.NONE, 5000, None)
    nid = r.unpack()[0]
    ids[key] = nid
    keys[nid] = key


def incoming(ch, cond):
    if cond & (GLib.IO_HUP | GLib.IO_ERR):
        loop.quit()
        return False
    line = sys.stdin.readline()
    if not line:
        loop.quit()
        return False
    try:
        one(line)
    except Exception as e:  # one bad ask never ends the line
        sys.stderr.write(f"eu-notify: {e}\n")
    return True


GLib.io_add_watch(GLib.IOChannel.unix_new(sys.stdin.fileno()), GLib.PRIORITY_DEFAULT, GLib.IO_IN | GLib.IO_HUP | GLib.IO_ERR, incoming)
loop = GLib.MainLoop()
loop.run()
