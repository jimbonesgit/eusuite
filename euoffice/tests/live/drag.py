# p12drag.py x1 y1 x2 y2 out : press at 1, move to 2 in steps, screenshot (with pointer) while held, release
import time,sys
from sh import *
D='org.gnome.Mutter.RemoteDesktop'
s=call(D,'/org/gnome/Mutter/RemoteDesktop',D,'CreateSession')[0]; I=D+'.Session'; call(D,s,I,'Start')
def rel(x,y):call(D,s,I,'NotifyPointerMotionRelative',GLib.Variant('(dd)',(x,y)))
def btn(c,p):call(D,s,I,'NotifyPointerButton',GLib.Variant('(ib)',(c,p)))
def shot(f,c=True):call('org.gnome.Shell.Screenshot','/org/gnome/Shell/Screenshot','org.gnome.Shell.Screenshot','Screenshot',GLib.Variant('(bbs)',(c,False,f)))
x1,y1,x2,y2=map(float,sys.argv[1:5]); out=sys.argv[5]
rel(-9000,-9000);time.sleep(.05);rel(x1,y1);time.sleep(.3)
btn(272,True);time.sleep(.15)
n=12
for i in range(n): rel((x2-x1)/n,(y2-y1)/n); time.sleep(.05)
time.sleep(.6); shot(out)
btn(272,False); time.sleep(.5)
shot(out.replace('.png','_up.png'))
