"""The test desktop's one screen at a scale (2: a laptop's dense screen, as Jim's), asked of the compositor as Settings
does. Run inside the private desktop only: it speaks to whatever session bus it is given."""
import sys
from gi.repository import Gio, GLib
scale = float(sys.argv[1])
bus = Gio.bus_get_sync(Gio.BusType.SESSION, None)
p = Gio.DBusProxy.new_sync(bus, 0, None, "org.gnome.Mutter.DisplayConfig", "/org/gnome/Mutter/DisplayConfig", "org.gnome.Mutter.DisplayConfig", None)
serial, monitors, logical, props = p.call_sync("GetCurrentState", None, 0, -1, None).unpack()
(connector, *_), modes, _ = monitors[0]
mode = next((m for m in modes if m[6].get("is-current")), modes[0])
print("scales this mode takes:", mode[5], flush=True)
cfg = GLib.Variant("(uua(iiduba(ssa{sv}))a{sv})", (serial, 1, [(0, 0, scale, 0, True, [(connector, mode[0], {})])], {}))
p.call_sync("ApplyMonitorsConfig", cfg, 0, -1, None)
serial, monitors, logical, props = p.call_sync("GetCurrentState", None, 0, -1, None).unpack()
print("now:", [(l[0], l[1], l[2]) for l in logical], flush=True)
