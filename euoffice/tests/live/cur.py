# cur.py name x y : pointer at (x,y) logical; prints the drawn pointer's size in device pixels (diff with/without cursor)
import time,sys
from sh import *
from PIL import Image, ImageChops
D='org.gnome.Mutter.RemoteDesktop'
s=call(D,'/org/gnome/Mutter/RemoteDesktop',D,'CreateSession')[0]; I=D+'.Session'; call(D,s,I,'Start')
def rel(x,y):call(D,s,I,'NotifyPointerMotionRelative',GLib.Variant('(dd)',(x,y)))
def shot(f,c):call('org.gnome.Shell.Screenshot','/org/gnome/Shell/Screenshot','org.gnome.Shell.Screenshot','Screenshot',GLib.Variant('(bbs)',(c,False,f)))
name=sys.argv[1]; x,y=float(sys.argv[2]),float(sys.argv[3])
rel(-9000,-9000);time.sleep(.05);rel(x,y);time.sleep(.3);rel(1,0);time.sleep(.8)
import os; d=os.getcwd()
shot(d+'/cur_a.png',True); shot(d+'/cur_b.png',False)
a=Image.open('cur_a.png').convert('RGB'); b=Image.open('cur_b.png').convert('RGB')
X,Y=int(x*4/3),int(y*4/3)
box=(X-60,Y-60,X+60,Y+60)
a=a.crop(box);b=b.crop(box)
bb=ImageChops.difference(a,b).point(lambda v:255 if v>24 else 0).getbbox()
print(name,'pointer px',bb and (bb[2]-bb[0],bb[3]-bb[1]),bb)
if bb:
  cx,cy=(bb[0]+bb[2])//2,(bb[1]+bb[3])//2
  a.crop((max(0,cx-40),max(0,cy-40),cx+40,cy+40)).resize((240,240),0).save('ptr_'+name+'.png')
