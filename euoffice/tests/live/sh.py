import gi,sys
gi.require_version('Gio','2.0')
from gi.repository import Gio,GLib
b=Gio.DBusConnection.new_for_address_sync(open('dbus').read().strip(),Gio.DBusConnectionFlags.AUTHENTICATION_CLIENT|Gio.DBusConnectionFlags.MESSAGE_BUS_CONNECTION,None,None)
def call(dest,path,iface,m,a=None):return b.call_sync(dest,path,iface,m,a,None,0,15000,None)
def ev(js):return call('org.gnome.Shell','/org/gnome/Shell','org.gnome.Shell','Eval',GLib.Variant('(s)',(js,)))
if __name__=='__main__': print(ev(sys.argv[1]))
