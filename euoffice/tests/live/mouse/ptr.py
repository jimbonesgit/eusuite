# ptr.py: real pointer and keys through Mutter's RemoteDesktop. Steps (logical screen px):
#  m x y | c x y | dc x y (double) | r x y (right) | k keysym[+keysym] | down KEYSYM | up KEYSYM
#  d x1 y1 x2 y2 [shot] : press at 1, move in 12 steps to 2 (screenshot while held), release | w sec | s file
import time,sys,os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
os.chdir(os.path.dirname(os.path.abspath(__file__)) + '/..')
from sh import *
D='org.gnome.Mutter.RemoteDesktop'
s=call(D,'/org/gnome/Mutter/RemoteDesktop',D,'CreateSession')[0]; I=D+'.Session'; call(D,s,I,'Start')
def rel(x,y):call(D,s,I,'NotifyPointerMotionRelative',GLib.Variant('(dd)',(x,y)))
def btn(c,p):call(D,s,I,'NotifyPointerButton',GLib.Variant('(ib)',(c,p)))
def key(k,p):call(D,s,I,'NotifyKeyboardKeysym',GLib.Variant('(ub)',(k,p)))
pos=[0,0]
def to(x,y): rel(-9000,-9000);time.sleep(.03);rel(x,y);pos[0],pos[1]=x,y;time.sleep(.15)
def shot(f):call('org.gnome.Shell.Screenshot','/org/gnome/Shell/Screenshot','org.gnome.Shell.Screenshot','Screenshot',GLib.Variant('(bbs)',(True,False,f)))
a=sys.argv[1:]; i=0
while i<len(a):
    op=a[i]
    if op=='m': to(float(a[i+1]),float(a[i+2])); i+=3
    elif op=='c': to(float(a[i+1]),float(a[i+2])); btn(272,True);time.sleep(.05);btn(272,False);time.sleep(.35); i+=3
    elif op=='dc':
        to(float(a[i+1]),float(a[i+2]))
        for _ in range(2): btn(272,True);time.sleep(.04);btn(272,False);time.sleep(.08)
        time.sleep(.4); i+=3
    elif op=='r': to(float(a[i+1]),float(a[i+2])); btn(273,True);time.sleep(.05);btn(273,False);time.sleep(.6); i+=3
    elif op=='k':
        ks=[int(x,16) for x in a[i+1].split('+')]
        for k in ks: key(k,True)
        time.sleep(.03)
        for k in reversed(ks): key(k,False)
        time.sleep(.3); i+=2
    elif op=='down': key(int(a[i+1],16),True); time.sleep(.1); i+=2
    elif op=='up': key(int(a[i+1],16),False); time.sleep(.1); i+=2
    elif op=='d':
        x1,y1,x2,y2=map(float,a[i+1:i+5]); out=a[i+5] if i+5<len(a) and a[i+5].endswith('.png') else None
        to(x1,y1); btn(272,True); time.sleep(.15)
        for j in range(12): rel((x2-x1)/12,(y2-y1)/12); time.sleep(.05)
        time.sleep(.5)
        if out: shot(out)
        btn(272,False); time.sleep(.6); i+= 6 if out else 5
    elif op=='w': time.sleep(float(a[i+1])); i+=2
    elif op=='s': shot(os.path.abspath(a[i+1]) if not a[i+1].startswith('/') else a[i+1]); time.sleep(.2); i+=2
