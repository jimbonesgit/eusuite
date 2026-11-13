"""eufiles mark, round 5 (2026-11-13). Jim: in I2 the dots' semicircle
should be FLIPPED so it follows the circular orientation of the fanned
cards; K2/K3 too busy small but the idea (kinds coming out of a folder) is
worth simplifying; I2 and J both solid — find the best of both."""
import math, os, importlib.util, contextlib, io
here=os.path.dirname(os.path.abspath(__file__))
def load(n):
    spec=importlib.util.spec_from_file_location(n, os.path.join(here,n+".py")); m=importlib.util.module_from_spec(spec)
    with contextlib.redirect_stdout(io.StringIO()): spec.loader.exec_module(m)
    return m
c3=load("candidates3"); c4=load("candidates4")
Card,solid,grad,wrap,dot,takeoff,circ=c3.Card,c3.solid,c3.grad,c3.wrap,c3.dot,c3.takeoff,c3.circ
def on_circle(cx,cy,r,a0,a1,n,r0=2.3,r1=None):
    """Dots on a circle about the fan's own pivot; r1 makes them grow (a takeoff)."""
    out=[]
    for i in range(n):
        a=math.radians(a0+(a1-a0)*i/(n-1)); rad=r0 if r1 is None else r0+(r1-r0)*i/(n-1)
        out.append(dot(cx+r*math.cos(a), cy+r*math.sin(a), rad))
    return out
# bold, single-idea glyphs that survive launcher size
def photo(s): w,h=s.w,s.h; return s.body()+" "+s.tri((w*0.14,h*0.80),(w*0.42,h*0.42),(w*0.70,h*0.80))+" "+s.hole(w*0.68,h*0.30,w*0.11)
def doc(s):   w,h=s.w,s.h; return s.body()+" "+" ".join(s.bar(w*0.2,h*f,w*0.6,h*0.085) for f in (0.26,0.44,0.62))
def play(s):  w,h=s.w,s.h; return s.body()+" "+s.tri((w*0.34,h*0.30),(w*0.34,h*0.70),(w*0.72,h*0.50))
PX,PY=54,94           # the fan's pivot: every card turns about it (a hand of cards), so the dots can share its circle
def fan(spread=15, top=38, w=23, h=31):
    return tuple(Card(PX-w/2,top,w,h,rot=r,px=PX,py=PY) for r in (-spread,0,spread))
V={}
# I3 — I2 with the arc FLIPPED: the dots run on a circle about the fan's pivot, just under the cards.
# I2's cards, which Jim liked (spaced so each kind shows), unchanged:
def fanI2(dy=0):
    return (Card(28,34+dy,26,34,rot=-20,px=54,py=76+dy), Card(41,30+dy,26,34,rot=0,px=54,py=76+dy), Card(54,34+dy,26,34,rot=20,px=54,py=76+dy))
a,b,c=fanI2(-4)
# flipped: the arc bows UP like the fan's own curve, centred far below so it runs parallel under the cards
V['I3']=wrap(solid(photo(a),"#B9452A")+"\n"+solid(doc(b),"#E26F31")+"\n"+grad(play(c),52,84)+"\n"+"\n".join(on_circle(54,118,42,244,296,5,2.3)))
# I4 — I3 with FEWER, LARGER dots (Jim: more visible at icon size): four, a third bigger, same upward bow.
V['I4']=wrap(solid(photo(a),"#B9452A")+"\n"+solid(doc(b),"#E26F31")+"\n"+grad(play(c),52,84)+"\n"+"\n".join(on_circle(54,120,44,246,294,4,3.1)))
# I5 — three dots, larger still.
V['I5']=wrap(solid(photo(a),"#B9452A")+"\n"+solid(doc(b),"#E26F31")+"\n"+grad(play(c),52,84)+"\n"+"\n".join(on_circle(54,120,44,250,290,3,3.5)))
a,b,c=fan()
V['I3x']=wrap(solid(photo(a),"#B9452A")+"\n"+solid(doc(b),"#E26F31")+"\n"+grad(play(c),52,84)+"\n"+"\n".join(on_circle(PX,PY,19,232,308,5,2.2)))
# M — I3 + J: the same circle, but the dots run ON past the fan's right card, rising and growing — a takeoff on the fan's own arc.
a,b,c=fanI2(2)
# the takeoff leaves along the right card's own axis — out of the fan, the way the cards point
ang=math.radians(-90+20); cx0,cy0=c.P(13,0); trail=[(cx0+r*math.cos(ang), cy0+r*math.sin(ang)) for r in (6,12,18)]
V['M']=wrap(solid(photo(a),"#B9452A")+"\n"+solid(doc(b),"#E26F31")+"\n"+grad(play(c),52,84)+"\n"+"\n".join(takeoff(trail,1.7,2.6)))
# N — J's folder, K's idea at its quietest: three card TOPS standing in the folder as plain tabs (no glyphs), the takeoff out of it.
backN="M28,50 Q28,46 32,46 L44,46 L48,51 L72,51 Q76,51 76,55 L76,64 L28,64 Z"
tabs=[Card(33,40,17,22,rot=-10,r=3), Card(46,36,17,24,rot=0,r=3), Card(59,40,17,22,rot=10,r=3)]
frontN="M32,60 Q32,57 35,57 L79,57 Q82,57 81,60 L76,79 Q75,82 72,82 L30,82 Q27,82 28,79 Z"
V['N']=wrap(solid(backN,"#7A3420")+"\n"+solid(tabs[0].body(),"#B9452A")+"\n"+solid(tabs[2].body(),"#E89A2C")+"\n"+solid(tabs[1].body(),"#E26F31")+"\n"+grad(frontN,27,82)
    +"\n"+"\n".join(takeoff(c3.bez((60,32),(62,22),(74,18),4,0.0,1.0),1.6,2.6)))
# K4 — K simplified the other way: no folder back, the fan of three bold kinds sitting IN a plain folder front,
#      the dots on the fan's circle below the folder lip (I3's orientation, no takeoff).
a,b,c=fan(spread=15, top=30, w=22, h=30)
frontK="M28,62 Q28,58 32,58 L76,58 Q80,58 80,62 L80,80 Q80,84 76,84 L32,84 Q28,84 28,80 Z"
V['K4']=wrap(solid(photo(a),"#B9452A")+"\n"+solid(play(c),"#E89A2C")+"\n"+solid(doc(b),"#E26F31")+"\n"+grad(frontK,28,80))
for k,v in V.items():
    xml=v; cen=c4._centre(xml); r=c4._reach(xml,cen); xml=c4._scale(xml, min(1.0,31.5/r), cen)
    open(os.path.join(here,f"mark-{k}.xml"),"w").write(xml); print(k,"reach",round(r,1))
