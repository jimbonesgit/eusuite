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

THE PHONE'S SOUND STAYS ON THE PHONE. A phone paired with a computer may use
it as a speaker and a hands-free set (the desktop's sound service offers
both), so its music and its calls went to the computer once the two were
paired for this link (Jim, 2026-12-23). The link needs neither. Unless the
person switched "Play the phone's sound and calls through this computer" on
(--phone-audio, or '#audio keep' written here; '#audio quiet' is the other),
this helper asks BlueZ to close those connections OF THIS ONE PHONE whenever
they are open (Device1.DisconnectProfile). Nothing is written anywhere, no
setting of the desktop or its sound service is changed, and no other device
is ever named: when this helper stops, nothing of it is left.

    link.py --list          the phones this computer is paired with, one JSON object per line
    link.py <address> [--phone-audio]      run the link with that phone
    link.py --help          these lines, and nothing else: BlueZ is not asked anything

NEVER RUN BY A TEST OR A HELPER AGAINST THIS COMPUTER'S REAL BLUETOOTH unless asked for by name (docs/TESTS.md):
every way of running it but --help asks the real BlueZ on the system bus. The tests load this file and drive
AudioGuard with a stand-in (eusync-desktop NearbyDeskTest).

Nothing here touches a network: Bluetooth, to a device the person paired.
"""
import json, os, socket, sys, threading, time
try:
    import dbus, dbus.service, dbus.mainloop.glib
    from gi.repository import GLib
    ProfileBase = dbus.service.Object
except ImportError:                                  # said in main(); the plain parts below still load (the tests)
    dbus = None
    ProfileBase = object


def _method(*a, **k):
    return dbus.service.method(*a, **k) if dbus is not None else (lambda f: f)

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


# What the PHONE is, in a connection that carries its sound to the computer (BlueZ names a connection by the far
# end's role). Nothing else: not the computer playing to the phone, not media keys, not this link's own service.
PHONE_AUDIO = (
    "0000110a-0000-1000-8000-00805f9b34fb",   # A2DP source: the phone's music and other sound
    "0000111f-0000-1000-8000-00805f9b34fb",   # hands-free audio gateway: the phone's calls
    "00001112-0000-1000-8000-00805f9b34fb",   # headset audio gateway: the same, the older way
)


class AudioGuard:
    """Closes the chosen phone's sound connections to this computer while they are not wanted.

    Plain of BlueZ, so it is tested with a stand-in: `close(uuid)` is how one connection of THE phone is closed
    (main() gives Device1.DisconnectProfile of that phone's own object, so no other device can be reached from here).
    """

    def __init__(self, device_path, close, keep=False):
        self.device_path = device_path
        self.close = close
        self.keep = keep
        self.connected = False

    def set_keep(self, keep):
        """The person's switch. Switched on: nothing more is closed (the phone connects again by itself, or from
        its Bluetooth settings). Switched off: closed at once."""
        self.keep = bool(keep)
        self.sweep()

    def device_changed(self, path, changed):
        """Device1's properties changed: only the chosen phone's own count."""
        if path != self.device_path or "Connected" not in changed:
            return
        self.connected = bool(changed["Connected"])
        self.sweep()

    def added(self, path, interfaces):
        """BlueZ made a new object: a sound stream of the chosen phone is the cue to close it now."""
        if "org.bluez.MediaTransport1" in interfaces and str(path).startswith(self.device_path + "/"):
            self.connected = True
            self.sweep()

    def sweep(self):
        """Closes each of the phone's sound connections; how many were asked for. Nothing while kept, or away."""
        if self.keep or not self.connected:
            return 0
        for uuid in PHONE_AUDIO:
            try:
                self.close(uuid)
            except Exception:                         # not open, or BlueZ gone: nothing to close
                pass
        return len(PHONE_AUDIO)


class Profile(ProfileBase):
    def __init__(self, bus, device_path):
        super().__init__(bus, PATH)
        self.device_path = device_path
        self.sock = None

    @_method("org.bluez.Profile1", in_signature="", out_signature="")
    def Release(self):
        pass

    @_method("org.bluez.Profile1", in_signature="oha{sv}", out_signature="")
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

    @_method("org.bluez.Profile1", in_signature="o", out_signature="")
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


USAGE = """nearby-link.py: eusync's Bluetooth end on the computer. Run by eusync, never by hand.
  nearby-link.py --list                       the devices this computer is paired with (asks BlueZ)
  nearby-link.py <address> [--phone-audio]    run the link with that phone (asks BlueZ, offers a service)
  nearby-link.py --help                       these lines; BlueZ is not asked anything
Not to be run against this computer's real Bluetooth by a test or a helper unless asked for by name (docs/TESTS.md)."""


def main():
    # said before anything is asked of BlueZ: no address is a mistake, not a reason to look at the real adapter
    args = sys.argv[1:]
    if not args or args[0] in ("--help", "-h") or (args[0].startswith("-") and args[0] != "--list"):
        say(USAGE)
        return 0 if args and args[0] in ("--help", "-h") else 2
    if dbus is None:
        say("#err This computer cannot run the Bluetooth helper (python3 with dbus and gi).")
        return 1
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
    keep_audio = "--phone-audio" in sys.argv[2:]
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

    # the phone's sound stays on the phone (see the top): this one phone's own object, and only its sound connections
    phone = bus.get_object("org.bluez", path)
    device = dbus.Interface(phone, "org.bluez.Device1")
    guard = AudioGuard(path, lambda uuid: device.DisconnectProfile(
        uuid, reply_handler=lambda *a: None, error_handler=lambda e: None), keep=keep_audio)
    try:
        guard.connected = bool(dbus.Interface(phone, "org.freedesktop.DBus.Properties").Get("org.bluez.Device1", "Connected"))
    except dbus.DBusException:
        pass
    bus.add_signal_receiver(
        lambda iface, changed, invalidated, at=None: guard.device_changed(str(at), changed) if iface == "org.bluez.Device1" else None,
        dbus_interface="org.freedesktop.DBus.Properties", signal_name="PropertiesChanged",
        bus_name="org.bluez", path=path, path_keyword="at")
    bus.add_signal_receiver(
        lambda at, interfaces: guard.added(str(at), interfaces),
        dbus_interface="org.freedesktop.DBus.ObjectManager", signal_name="InterfacesAdded", bus_name="org.bluez")
    # calls leave no object to hear of, so it also looks every few seconds while the phone is connected
    GLib.timeout_add_seconds(4, lambda: (guard.sweep(), True)[1])
    guard.sweep()

    def stdin():
        for line in sys.stdin:
            line = line.rstrip("\n")
            if line == "#drop":
                profile.drop(profile.sock)
                continue
            if line in ("#audio keep", "#audio quiet"):
                GLib.idle_add(guard.set_keep, line == "#audio keep")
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
