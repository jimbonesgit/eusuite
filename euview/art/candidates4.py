"""eufiles mark, round 4 (2026-11-13). Jim: J carries the idea (dots
coming OUT of the folder, eusync's takeoff); I and L show the diversity of
kinds; in I the dots would look better BELOW; K is appealing if simplified
to work small. Same family parts; built on candidates3's helpers."""
import math, os, importlib.util
here=os.path.dirname(os.path.abspath(__file__))
spec=importlib.util.spec_from_file_location("c3", os.path.join(here,"candidates3.py")); c3=importlib.util.module_from_spec(spec); spec.loader.exec_module(c3)
Card,solid,grad,wrap,arcdots,takeoff,bez,circ=c3.Card,c3.solid,c3.grad,c3.wrap,c3.arcdots,c3.takeoff,c3.bez,c3.circ
V={}
# I2 — the fan of kinds, the dial's dots in an arc UNDER it (a smile the fan stands on).
a=Card(28,34,26,34,rot=-20,px=54,py=76); b=Card(41,30,26,34,rot=0,px=54,py=76); c=Card(54,34,26,34,rot=20,px=54,py=76)
V['I2']=wrap(solid(a.photo(),"#B9452A")+"\n"+solid(b.doc(),"#E26F31")+"\n"+grad(c.media(),52,82)+"\n"+"\n".join(arcdots(54,48,32,62,118,5,2.3)))
# K2 — simplified K: three big card tops standing out of a plain folder front, one bold glyph each;
#      a short takeoff from the right-hand card. No back flap, no small detail.
p=Card(31,34,20,26,rot=-10,r=3.5); d=Card(44,30,20,26,rot=0,r=3.5); m=Card(57,34,20,26,rot=10,r=3.5)
def big_photo(s): w,h=s.w,s.h; return s.body()+" "+s.tri((w*0.14,h*0.62),(w*0.40,h*0.30),(w*0.66,h*0.62))+" "+s.hole(w*0.70,h*0.24,w*0.11)
def big_doc(s): w,h=s.w,s.h; return s.body()+" "+" ".join(s.bar(w*0.2,h*f,w*0.6,h*0.09) for f in (0.2,0.38))
def big_play(s): w,h=s.w,s.h; return s.body()+" "+s.tri((w*0.34,h*0.16),(w*0.34,h*0.56),(w*0.72,h*0.36))
front="M27,56 Q27,52 31,52 L77,52 Q81,52 81,56 L81,78 Q81,82 77,82 L31,82 Q27,82 27,78 Z"
V['K2']=wrap(solid(big_photo(p),"#B9452A")+"\n"+solid(big_play(m),"#E89A2C")+"\n"+solid(big_doc(d),"#E26F31")+"\n"+grad(front,27,81)
    +"\n"+"\n".join(takeoff(bez((76,30),(80,22),(88,20),3,0.0,1.0),1.8,2.6)))
# K3 — the fan rising OUT of an open folder, the takeoff continuing from it (J's idea + the kinds).
a3=Card(33,30,22,28,rot=-18,px=54,py=70,r=3.5); b3=Card(43,26,22,28,rot=0,px=54,py=70,r=3.5); c3c=Card(53,30,22,28,rot=18,px=54,py=70,r=3.5)
frontK3="M28,58 Q28,55 31,55 L80,55 Q83,55 82,58 L77,79 Q76,82 73,82 L31,82 Q28,82 28,79 Z"
backK3="M26,50 Q26,46 30,46 L42,46 L46,50 L76,50 Q80,50 80,54 L80,62 L26,62 Z"
V['K3']=wrap(solid(backK3,"#7A3420")+"\n"+solid(big_photo(a3),"#B9452A")+"\n"+solid(big_doc(b3),"#E26F31")+"\n"+solid(big_play(c3c),"#E89A2C")+"\n"+grad(frontK3,28,83)
    +"\n"+"\n".join(takeoff(bez((72,26),(76,18),(86,16),3,0.0,1.0),1.8,2.6)))
for k,v in V.items(): open(os.path.join(here,f"mark-{k}.xml"),"w").write(v)

# ── keep every mark inside the adaptive safe zone (radius 33 about 54,54) ──
import re
def _pts(xml):
    pts=[]
    for d in re.findall(r'pathData="([^"]*)"', xml):
        toks=re.findall(r'[A-Za-z]|-?\d*\.?\d+', d); i=0; cmd=None; cx=cy=0
        while i < len(toks):
            t=toks[i]
            if t.isalpha(): cmd=t; i+=1; continue
            if cmd in "MLQ":
                x,y=float(toks[i]),float(toks[i+1]); pts.append((x,y)); cx,cy=x,y; i+=2
            elif cmd=="a":
                r=float(toks[i]); dx,dy=float(toks[i+5]),float(toks[i+6])
                pts.append((cx+dx/2,cy-r)); pts.append((cx+dx/2,cy+r)); pts.append((cx+dx,cy)); i+=7
            else: i+=1
    return pts
def _reach(xml, c=(54,54)):
    return max(math.hypot(x-c[0],y-c[1]) for x,y in _pts(xml))
def _centre(xml):
    pts=_pts(xml); xs=[p[0] for p in pts]; ys=[p[1] for p in pts]
    # the centre of the smallest circle round the mark, approximated by a few refinements
    cx,cy=(min(xs)+max(xs))/2,(min(ys)+max(ys))/2
    for _ in range(200):
        fx,fy=max(pts,key=lambda p:math.hypot(p[0]-cx,p[1]-cy)); cx+= (fx-cx)*0.02; cy+=(fy-cy)*0.02
    return cx,cy
def _scale(xml,k,c=(54,54)):
    def one(d):
        toks=re.findall(r'[A-Za-z]|-?\d*\.?\d+', d); out=[]; i=0; cmd=None
        while i < len(toks):
            t=toks[i]
            if t.isalpha(): cmd=t; out.append(t); i+=1; continue
            if cmd in "MLQ":
                out.append(f"{54+(float(toks[i])-c[0])*k:.2f},{54+(float(toks[i+1])-c[1])*k:.2f}"); i+=2
            elif cmd=="a":
                r=[float(x) for x in toks[i:i+7]]
                out.append(f"{r[0]*k:.2f},{r[1]*k:.2f} {r[2]:g} {int(r[3])},{int(r[4])} {r[5]*k:.2f},{r[6]*k:.2f}"); i+=7
            else: out.append(t); i+=1
        return " ".join(out)
    xml=re.sub(r'pathData="([^"]*)"', lambda m: f'pathData="{one(m.group(1))}"', xml)
    for a in ("startX","startY","endX","endY"):
        xml=re.sub(rf'android:{a}="([\d.]+)"', lambda m: f'android:{a}="{54+(float(m.group(1))-(c[0] if a.endswith("X") else c[1]))*k:.2f}"', xml)
    return xml
# J comes from round 3 unchanged; fit it here too so every candidate is judged inside the mask.
V['J']=open(os.path.join(here,'mark-J.xml')).read()
for k in list(V):
    path=os.path.join(here,f"mark-{k}.xml"); xml=open(path).read()
    c=_centre(xml); r=_reach(xml,c)
    xml=_scale(xml, min(1.0, 31.5/r), c); open(path,"w").write(xml)
    print(k, "reach", round(r,1), "->", round(_reach(xml),1))
