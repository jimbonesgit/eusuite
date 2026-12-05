#!/usr/bin/env python3
"""eusync's Bluetooth end on the computer: the device link (docs/DEVICE_LINK.md),
the successor of eumessages' own helper (eumessages-desktop/…/link.py), on the
same service, so an older eumessages on the phone still finds this computer.

Run by eusync (nearby/NearbyDesk.kt), never by hand. It asks the desktop's own Bluetooth service
(BlueZ) to offer one serial service, accepts a connection to it from the ONE
paired phone named on the command line, and passes lines both ways: what the
phone says goes to standard output, what eumessages writes to standard input
goes to the phone. Lines beginning '#' are this helper speaking about itself;
'#drop' written to it closes the phone's connection (the link asked).
While the phone is not connected it knocks on it every so often (opening the
phone's service directory for a moment), which is the phone's cue to connect.

    link.py --list          the phones this computer is paired with, one JSON object per line
    link.py <address>       run the link with that phone

Nothing here touches a network: Bluetooth, to a device the person paired.
"""
import json, os, socket, sys, threading, time
import dbus, dbus.service, dbus.mainloop.glib
from gi.repository import GLib

SERVICE = "9ae33b5c-bde3-405e-bcb5-b32ecbf2c245"   # eu-common LinkFrames.SERVICE_UUID
PATH = "/com/eumeter/eusync/link"


def say(line):
    sys.stdout.write(line + "\n")
    sys.stdout.flush()


def paired(bus):
    om = dbus.Interface(bus.get_object("org.bluez", "/"), "org.freedesktop.DBus.ObjectManager")
    for path, ifaces in om.GetManagedObjects().items():
        d = ifaces.get("org.bluez.Device1")
        if d and d.get("Paired"):
            yield str(path), str(d.get("Address")), str(d.get("Alias", d.get("Address")))


class Profile(dbus.service.Object):
    def __init__(self, bus, device_path):
        super().__init__(bus, PATH)
        self.device_path = device_path
        self.sock = None

    @dbus.service.method("org.bluez.Profile1", in_signature="", out_signature="")
    def Release(self):
        pass

    @dbus.service.method("org.bluez.Profile1", in_signature="oha{sv}", out_signature="")
    def NewConnection(self, path, fd, properties):
        fd = fd.take()
        if str(path) != self.device_path:          # not the phone the person chose: not answered
            os.close(fd)
            return
        s = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_STREAM, socket.BTPROTO_RFCOMM, fileno=fd)
        s.setblocking(True)
        old, self.sock = self.sock, s
        if old is not None:
            try: old.close()
            except OSError: pass
        say("#up")
        threading.Thread(target=self.read, args=(s,), daemon=True).start()

    @dbus.service.method("org.bluez.Profile1", in_signature="o", out_signature="")
    def RequestDisconnection(self, path):
        self.drop(self.sock)

    def read(self, s):
        buf = b""
        try:
            while True:
                chunk = s.recv(8192)
                if not chunk:
                    break
                buf += chunk
                while b"\n" in buf:
                    line, buf = buf.split(b"\n", 1)
                    say(line.decode("utf-8", "replace"))
        except OSError:
            pass
        self.drop(s)

    def drop(self, s):
        if s is None:
            return
        try: s.close()
        except OSError: pass
        if self.sock is s:
            self.sock = None
            say("#down")

    def write(self, line):
        s = self.sock
        if s is None:
            return
        try:
            s.sendall(line.encode("utf-8") + b"\n")
        except OSError:
            self.drop(s)


def knock(profile, address):
    """Open the phone's service directory for a moment: a Bluetooth link the phone notices."""
    def go():
        if profile.sock is not None:
            return
        try:
            k = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_SEQPACKET, socket.BTPROTO_L2CAP)
            k.settimeout(8)
            k.connect((address, 1))
            time.sleep(5)
            k.close()
        except OSError:
            pass
    threading.Thread(target=go, daemon=True).start()
    return True


def main():
    dbus.mainloop.glib.DBusGMainLoop(set_as_default=True)
    try:
        bus = dbus.SystemBus()
        known = list(paired(bus))
    except dbus.DBusException as e:
        say("#err This computer's Bluetooth service cannot be reached (" + e.get_dbus_name() + ").")
        return 1
    if len(sys.argv) > 1 and sys.argv[1] == "--list":
        for _, address, name in known:
            say(json.dumps({"addr": address, "name": name}))
        return 0
    address = sys.argv[1].upper() if len(sys.argv) > 1 else ""
    path = next((p for p, a, _ in known if a.upper() == address), None)
    if path is None:
        say("#err That phone is no longer paired with this computer.")
        return 1
    profile = Profile(bus, path)
    manager = dbus.Interface(bus.get_object("org.bluez", "/org/bluez"), "org.bluez.ProfileManager1")
    registered = False
    for channel in (22, 23, 24, 25):
        try:
            manager.RegisterProfile(PATH, SERVICE, dbus.Dictionary({
                "Name": "eusync", "Role": "server", "Channel": dbus.UInt16(channel),
                "RequireAuthentication": True, "RequireAuthorization": False,
            }, signature="sv"))
            registered = True
            break
        except dbus.DBusException as e:
            last = e.get_dbus_message() or e.get_dbus_name()
    if not registered:
        say("#err The Bluetooth service would not offer the link (" + last + ").")
        return 1
    say("#ready")

    def stdin():
        for line in sys.stdin:
            line = line.rstrip("\n")
            if line == "#drop":
                profile.drop(profile.sock)
                continue
            profile.write(line)
        os._exit(0)                                   # eusync closed: so does this
    threading.Thread(target=stdin, daemon=True).start()
    knock(profile, address)
    GLib.timeout_add_seconds(25, knock, profile, address)
    GLib.MainLoop().run()
    return 0


if __name__ == "__main__":
    sys.exit(main())
