import gi,sys,time,os
gi.require_version('Gio','2.0')
from gi.repository import Gio,GLib
b=Gio.DBusConnection.new_for_address_sync(open('dbus').read().strip(),Gio.DBusConnectionFlags.AUTHENTICATION_CLIENT|Gio.DBusConnectionFlags.MESSAGE_BUS_CONNECTION,None,None)
def call(dest,path,iface,m,a=None):return b.call_sync(dest,path,iface,m,a,None,0,5000,None)
D='org.gnome.Mutter.RemoteDesktop'
s=call(D,'/org/gnome/Mutter/RemoteDesktop',D,'CreateSession')[0]
I=D+'.Session'
call(D,s,I,'Start')
def rel(x,y):call(D,s,I,'NotifyPointerMotionRelative',GLib.Variant('(dd)',(x,y)))
def btn(c,p):call(D,s,I,'NotifyPointerButton',GLib.Variant('(ib)',(c,p)))
def to(x,y):
    rel(-9000,-9000);time.sleep(.05);rel(x,y);time.sleep(.15);rel(1,0);time.sleep(.1)
def ev(js):return call('org.gnome.Shell','/org/gnome/Shell','org.gnome.Shell','Eval',GLib.Variant('(s)',(js,)))
W="JSON.stringify(global.get_window_actors().map(a=>{let w=a.meta_window,r=w.get_frame_rect();return [w.get_title(),r.x,r.y,r.width,r.height,w.is_maximized?w.is_maximized():w.get_maximized()]}))"
exec(open(sys.argv[1]).read())
