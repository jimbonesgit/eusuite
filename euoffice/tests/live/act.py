# act.py: steps "m x y" move, "c x y" click, "k keysym" key, "s file" screenshot(with cursor), "w sec"
import time,sys
from sh import *
D='org.gnome.Mutter.RemoteDesktop'
s=call(D,'/org/gnome/Mutter/RemoteDesktop',D,'CreateSession')[0]; I=D+'.Session'; call(D,s,I,'Start')
def rel(x,y):call(D,s,I,'NotifyPointerMotionRelative',GLib.Variant('(dd)',(x,y)))
def btn(c,p):call(D,s,I,'NotifyPointerButton',GLib.Variant('(ib)',(c,p)))
def key(k,p):call(D,s,I,'NotifyKeyboardKeysym',GLib.Variant('(ub)',(k,p)))
def to(x,y): rel(-9000,-9000);time.sleep(.05);rel(x,y);time.sleep(.2)
def shot(f):call('org.gnome.Shell.Screenshot','/org/gnome/Shell/Screenshot','org.gnome.Shell.Screenshot','Screenshot',GLib.Variant('(bbs)',(True,False,f)))
a=sys.argv[1:]; i=0
while i<len(a):
    op=a[i]
    if op=='m': to(float(a[i+1]),float(a[i+2])); i+=3
    elif op=='c': to(float(a[i+1]),float(a[i+2])); btn(272,True);time.sleep(.05);btn(272,False);time.sleep(.4); i+=3
    elif op=='r': to(float(a[i+1]),float(a[i+2])); btn(273,True);time.sleep(.05);btn(273,False);time.sleep(.6); i+=3
    elif op=='k':
        ks=[int(x,16) for x in a[i+1].split('+')]
        for k in ks: key(k,True)
        for k in reversed(ks): key(k,False)
        time.sleep(.4); i+=2
    elif op=='s': shot(a[i+1]); i+=2
    elif op=='w': time.sleep(float(a[i+1])); i+=2
