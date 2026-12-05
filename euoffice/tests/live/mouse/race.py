# race.py x1 y1 x2 y2 dwell: rest on point 1 for dwell s, jump to 2 at once (the engine's late answer for 1 races)
import sys,time,os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); os.chdir(os.path.dirname(os.path.abspath(__file__)) + '/..')
from sh import *
D='org.gnome.Mutter.RemoteDesktop'
s=call(D,'/org/gnome/Mutter/RemoteDesktop',D,'CreateSession')[0]; I=D+'.Session'; call(D,s,I,'Start')
def rel(x,y):call(D,s,I,'NotifyPointerMotionRelative',GLib.Variant('(dd)',(x,y)))
x1,y1,x2,y2,dw=map(float,sys.argv[1:6])
rel(-9000,-9000); rel(x1-2,y1); time.sleep(0.05); rel(2,0); time.sleep(dw); rel(x2-x1,y2-y1); time.sleep(0.8)
