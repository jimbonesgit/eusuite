"""eufiles mark, round 2 (2026-11-13): not an eye — the app is for FILES and
MEDIA of every kind, opened now and edited later. Family parts only: the
brand gradient (LogoOrange → LogoAmber), the dial's dots, flat, inside the
adaptive safe zone (radius 33 about 54,54)."""
import math, os
OR=(0xFD,0x5F,0x3A); AM=(0xFB,0xB8,0x2E)
def col(t):
    t=max(0,min(1,t)); return "#%02X%02X%02X"%tuple(round(OR[i]+(AM[i]-OR[i])*t) for i in range(3))
def circ(x,y,r): return f"M{x-r:.2f},{y:.2f} a{r},{r} 0 1,0 {2*r:.2f},0 a{r},{r} 0 1,0 {-2*r:.2f},0 Z"
def dot(x,y,r=2.4,x0=24,x1=84): return f'<path android:fillColor="{col((x-x0)/(x1-x0))}" android:pathData="{circ(x,y,r)}" />'
def solid(d,c,alpha=1): return f'<path android:fillType="evenOdd" android:fillColor="{c}" android:fillAlpha="{alpha}" android:pathData="{d}" />'
def grad(d,x0,x1,y=54):
    return f'<path android:fillType="evenOdd" android:pathData="{d}"><aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="{x0}" android:startY="{y}" android:endX="{x1}" android:endY="{y}" android:startColor="#FD5F3A" android:endColor="#FBB82E" /></aapt:attr></path>'
def wrap(body): return ('<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" '
    'android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'+body+'\n</vector>')
def arcdots(cx,cy,r,a0,a1,n,rad=2.4):
    out=[]
    for i in range(n):
        a=math.radians(a0+(a1-a0)*i/(n-1)); out.append(dot(cx+r*math.cos(a),cy+r*math.sin(a),rad))
    return out
def rrect(x,y,w,h,r,rot=0,cx=None,cy=None):
    """Rounded rectangle as a path (quadratic corners), rotated rot° about (cx,cy)."""
    cx = x+w/2 if cx is None else cx; cy = y+h/2 if cy is None else cy
    a=math.radians(rot)
    def P(px,py):
        dx,dy=px-cx,py-cy; return (cx+dx*math.cos(a)-dy*math.sin(a), cy+dx*math.sin(a)+dy*math.cos(a))
    pts=[("M",P(x+r,y)),("L",P(x+w-r,y)),("Q",P(x+w,y),P(x+w,y+r)),("L",P(x+w,y+h-r)),("Q",P(x+w,y+h),P(x+w-r,y+h)),
         ("L",P(x+r,y+h)),("Q",P(x,y+h),P(x,y+h-r)),("L",P(x,y+r)),("Q",P(x,y),P(x+r,y))]
    out=""
    for p in pts:
        out+=p[0]+" ".join(f"{q[0]:.2f},{q[1]:.2f}" for q in p[1:])+" "
    return out+"Z"
V={}
# E — an OPEN FOLDER, the dial's dots rising out of it as an arc: things come out to be used.
back="M30,46 Q30,42 34,42 L46,42 L50,47 L74,47 Q78,47 78,51 L78,76 Q78,80 74,80 L34,80 Q30,80 30,76 Z"
front="M34,56 Q34,53 37,53 L81,53 Q84,53 83,56 L78,77 Q77,80 74,80 L32,80 Q29,80 30,77 Z"
V['E']=wrap(solid(back,"#C9502F",0.55)+"\n"+grad(front,29,84)+"\n"+"\n".join(arcdots(56,52,22,205,335,7,2.2)))
# F — a FAN OF FILES (three kinds: lines = document, circle = image, triangle = media), the dial's dots over them.
c1=rrect(36,40,26,34,4,rot=-14,cx=54,cy=78); c2=rrect(41,38,26,34,4,rot=0,cx=54,cy=78); c3=rrect(46,40,26,34,4,rot=14,cx=54,cy=78)
tri="M52.5,51 L52.5,61 L61,56 Z"
V['F']=wrap(solid(c1,"#FD5F3A",0.55)+"\n"+solid(c2,"#FC8C34",0.75)+"\n"+grad(c3+" "+rrect(52,46,14,2.6,1.3,rot=14,cx=54,cy=78)+" "+rrect(52,52,10,2.6,1.3,rot=14,cx=54,cy=78),46,72)
    +"\n"+solid(circ(48,47,3.2),"#0D0A08",0.0)+"\n"+"\n".join(arcdots(54,72,40,240,300,5,2.2)))
# G — a PAGE whose content is the dial's dots (rows of dots = any content), corner folded.
page="M36,32 L62,32 L74,44 L74,80 Q74,82 72,82 L38,82 Q36,82 36,80 Z"
fold="M62,32 L62,44 L74,44 Z"
rows=[]
for r,(y,n) in enumerate([(52,5),(60,5),(68,4)]):
    for i in range(n): rows.append(circ(43+i*6,y,1.9))
V['G']=wrap(grad(page+" "+" ".join(rows),36,74)+"\n"+solid(fold,"#0D0A08",0.45))
# H — two STACKED TILES (a file and a media frame) with the dial's dots tracing their corner.
t1=rrect(30,34,34,34,6); t2=rrect(44,46,34,34,6)
play="M57,56 L57,70 L68,63 Z"
V['H']=wrap(solid(t1,"#FD5F3A",0.5)+"\n"+grad(t2+" "+play,44,78)+"\n"+"\n".join(arcdots(64,70,32,198,252,4,2.2)))
here=os.path.dirname(os.path.abspath(__file__))
for k,v in V.items(): open(os.path.join(here,f"mark-{k}.xml"),"w").write(v)
