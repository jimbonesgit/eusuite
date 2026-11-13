"""eufiles mark, round 3 (2026-11-13). Jim: F's logic is best (files),
H's idea that there are DISTINCT KINDS of thing to see is good — a hybrid
showing documents, photos and media; and E's dots COMING OUT of the folder
— the way eusync's dots are a takeoff and eumaps' a path to a place — is
worth pursuing. Takeoff grammar from eusync: dots on one smooth path,
GROWING toward where the motion goes (1.8 → 2.6)."""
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
    return [dot(cx+r*math.cos(math.radians(a0+(a1-a0)*i/(n-1))), cy+r*math.sin(math.radians(a0+(a1-a0)*i/(n-1))), rad) for i in range(n)]
def takeoff(pts, r0=1.7, r1=2.7):
    """eusync's grammar: dots along a path, growing toward the end."""
    n=len(pts); return [dot(x,y,r0+(r1-r0)*i/(n-1)) for i,(x,y) in enumerate(pts)]
def bez(p0,p1,p2,n,t0=0.0,t1=1.0):
    out=[]
    for i in range(n):
        t=t0+(t1-t0)*i/(n-1)
        out.append(((1-t)**2*p0[0]+2*(1-t)*t*p1[0]+t*t*p2[0], (1-t)**2*p0[1]+2*(1-t)*t*p1[1]+t*t*p2[1]))
    return out

class Card:
    """A card in local coords (0..w, 0..h), rotated rot° about pivot (px,py) and placed."""
    def __init__(s,x,y,w,h,rot=0,px=None,py=None,r=4):
        s.x,s.y,s.w,s.h,s.r=x,y,w,h,r; s.a=math.radians(rot)
        s.px = x+w/2 if px is None else px; s.py = y+h/2 if py is None else py
    def P(s,u,v):
        X,Y=s.x+u-s.px, s.y+v-s.py
        return (s.px+X*math.cos(s.a)-Y*math.sin(s.a), s.py+X*math.sin(s.a)+Y*math.cos(s.a))
    def f(s,u,v): x,y=s.P(u,v); return f"{x:.2f},{y:.2f}"
    def body(s):
        w,h,r=s.w,s.h,s.r
        return (f"M{s.f(r,0)} L{s.f(w-r,0)} Q{s.f(w,0)} {s.f(w,r)} L{s.f(w,h-r)} Q{s.f(w,h)} {s.f(w-r,h)} "
                f"L{s.f(r,h)} Q{s.f(0,h)} {s.f(0,h-r)} L{s.f(0,r)} Q{s.f(0,0)} {s.f(r,0)} Z")
    def bar(s,u,v,w,h):
        return f"M{s.f(u,v)} L{s.f(u+w,v)} L{s.f(u+w,v+h)} L{s.f(u,v+h)} Z"
    def tri(s,*uv): return "M"+" L".join(s.f(u,v) for u,v in uv)+" Z"
    def hole(s,u,v,r): x,y=s.P(u,v); return circ(x,y,r)
    # the three kinds, cut out of the card
    # (the photo's glyph sits in the card's LEFT half, which the fan leaves showing)
    def photo(s): w,h=s.w,s.h; return s.body()+" "+s.tri((w*0.10,h*0.84),(w*0.30,h*0.52),(w*0.44,h*0.70),(w*0.52,h*0.62),(w*0.60,h*0.84))+" "+s.hole(w*0.26,h*0.26,w*0.10)
    def doc(s): w,h=s.w,s.h; return s.body()+" "+" ".join(s.bar(w*0.14,h*f,w*l,h*0.075) for f,l in ((0.18,0.46),(0.32,0.46),(0.46,0.46),(0.60,0.30)))
    def media(s): w,h=s.w,s.h; return s.body()+" "+s.tri((w*0.36,h*0.32),(w*0.36,h*0.68),(w*0.70,h*0.50))

V={}
# I — F + H: a fan of three kinds (photo · document · media), the dial's dots over them.
a=Card(28,40,26,34,rot=-20,px=54,py=82); b=Card(41,36,26,34,rot=0,px=54,py=82); c=Card(54,40,26,34,rot=20,px=54,py=82)
V['I']=wrap(solid(a.photo(),"#B9452A")+"\n"+solid(b.doc(),"#E26F31")+"\n"+grad(c.media(),52,82)+"\n"+"\n".join(arcdots(54,76,42,238,302,5,2.2)))
# J — E evolved: an open folder, a TAKEOFF of dots rising out of its mouth (eusync's grammar).
back="M28,50 Q28,46 32,46 L44,46 L48,51 L72,51 Q76,51 76,55 L76,78 Q76,82 72,82 L32,82 Q28,82 28,78 Z"
front="M32,60 Q32,57 35,57 L79,57 Q82,57 81,60 L76,79 Q75,82 72,82 L30,82 Q27,82 28,79 Z"
trail=bez((50,50),(52,34),(72,27),5,0.0,1.0)
V['J']=wrap(solid(back,"#C9502F",0.55)+"\n"+grad(front,27,82)+"\n"+"\n".join(takeoff(trail,1.6,2.8)))
# K — the hybrid: the three kinds standing up out of an open folder, dots taking off from the tallest.
p=Card(34,38,18,24,rot=-12,r=3); d=Card(45,32,18,26,rot=0,r=3); m=Card(56,38,18,24,rot=12,r=3)
frontK="M30,60 Q30,57 33,57 L77,57 Q80,57 79,60 L75,79 Q74,82 71,82 L33,82 Q30,82 30,79 Z"
backK="M30,52 Q30,48 34,48 L44,48 L47,52 L74,52 Q78,52 78,56 L78,70 L30,70 Z"
trailK=bez((57,30),(62,20),(76,20),4,0.15,1.0)
V['K']=wrap(solid(backK,"#7A3420")+"\n"+solid(p.photo(),"#B9452A")+"\n"+solid(m.media(),"#E89A2C")+"\n"+solid(d.doc(),"#E26F31")+"\n"+grad(frontK,30,80)+"\n"+"\n".join(takeoff(trailK,1.6,2.5)))
# L — the fan of kinds (I) with the takeoff rising from it instead of the arc.
a2=Card(25,44,26,34,rot=-20,px=50,py=86); b2=Card(37,40,26,34,rot=0,px=50,py=86); c2=Card(49,44,26,34,rot=20,px=50,py=86)
trailL=bez((66,40),(70,28),(82,26),4,0.1,1.0)
V['L']=wrap(solid(a2.photo(),"#B9452A")+"\n"+solid(b2.doc(),"#E26F31")+"\n"+grad(c2.media(),46,76)+"\n"+"\n".join(takeoff(trailL,1.6,2.6)))
here=os.path.dirname(os.path.abspath(__file__))
for k,v in V.items(): open(os.path.join(here,f"mark-{k}.xml"),"w").write(v)
