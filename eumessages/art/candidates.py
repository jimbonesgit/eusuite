"""eumessages mark, round 1 (2026-11-13). Messages from many sources in one
place. Family parts only: the dial's dots, LogoOrange -> LogoAmber, flat on
the deep ground, fitted inside the adaptive safe zone. Render beside the
family with euview/art/family_sheet.py."""
import math, os, importlib.util, contextlib, io
here=os.path.dirname(os.path.abspath(__file__)); ev=os.path.join(here,"..","..","euview","art")
def load(n):
    spec=importlib.util.spec_from_file_location(n, os.path.join(ev,n+".py")); m=importlib.util.module_from_spec(spec)
    with contextlib.redirect_stdout(io.StringIO()): spec.loader.exec_module(m)
    return m
c3=load("candidates3"); c4=load("candidates4")
solid,grad,wrap,dot,takeoff,circ,arcdots,bez=c3.solid,c3.grad,c3.wrap,c3.dot,c3.takeoff,c3.circ,c3.arcdots,c3.bez
GROUND="#0D0A08"
def bubble(x0,y0,x1,y1,r,tail=None):
    """Rounded bubble; tail=(right_x, tip_x, tip_y, left_x) on the bottom edge."""
    d=f"M{x0+r},{y0} L{x1-r},{y0} Q{x1},{y0} {x1},{y0+r} L{x1},{y1-r} Q{x1},{y1} {x1-r},{y1} "
    if tail: d+=f"L{tail[0]},{y1} L{tail[1]},{tail[2]} L{tail[3]},{y1} "
    return d+f"L{x0+r},{y1} Q{x0},{y1} {x0},{y1-r} L{x0},{y0+r} Q{x0},{y0} {x0+r},{y0} Z"
def holes(cx,cy,gap,r,n=3): return " ".join(circ(cx+(i-(n-1)/2)*gap,cy,r) for i in range(n))
V={}
# A — the bubble's tail IS a trail of the dial's dots arriving (eufiles' takeoff, mirrored); typing dots cut out.
V['A']=wrap(grad(bubble(29,30,79,62,10)+" "+holes(54,46,12.5,3.5),29,79)+"\n"+"\n".join(takeoff(bez((30,81),(31,74),(37,68),3),2.0,3.1)))
# B — plain bubble with a solid tail under the dial's arc (euhome's first grammar).
V['B']=wrap("\n".join(arcdots(54,62,29,205,335,7,2.4))+"\n"+grad(bubble(34,44,74,70,8,(50,38,80,41))+" "+holes(54,57,10.5,2.9),34,74))
# C — two bubbles, one behind the other (several voices), dots bowing up beneath as in euview.
V['C']=wrap(solid(bubble(26,28,64,54,8,(40,29,63,32)),"#B9452A")+"\n"+solid(bubble(40,38,84,68,10),GROUND)+"\n"
    +grad(bubble(42,40,82,66,8,(76,79,75,67))+" "+holes(62,53,10.5,2.9),42,82)+"\n"+"\n".join(c3.dot(x,y,2.6) for x,y in ((36,76),(46,79.5),(56,80.5),(66,79.5))))
# D — three trails of dots from three directions arriving at one bubble: many sources, one place.
tr=[bez((30,35),(38,36),(45,45),3),bez((25,54),(34,54),(43.5,54),3),bez((30,73),(38,72),(45,63),3)]
V['D']=wrap("\n".join("\n".join(takeoff(t,1.9,3.0)) for t in tr)+"\n"+grad(bubble(50,39,84,69,9)+" "+holes(67,54,9,2.7),50,84))
# E — an envelope behind, a bubble in front: mail and chat together.
env="M26,36 Q26,32 30,32 L66,32 Q70,32 70,36 L70,60 Q70,64 66,64 L30,64 Q26,64 26,60 Z M30,37 L48,52 L66,37 L66,39.6 L48,54.8 L30,39.6 Z"
V['E']=wrap(solid(env,"#B9452A")+"\n"+solid(bubble(44,46,86,76,10),GROUND)+"\n"+grad(bubble(46,48,84,74,8,(78,81,83,69))+" "+holes(65,61,10,2.8),46,84))
# F — all dots: the bubble drawn as a ring of the dial's dots (euhome's ring), its tail one more dot, three larger inside.
ring=[dot(54+27*math.cos(math.radians(a)),50+21*math.sin(math.radians(a)),2.5) for a in range(0,360,20) if a!=120]
V['F']=wrap("\n".join(ring)+"\n"+dot(36.5,75,2.2)+"\n"+dot(32,81,1.8)+"\n"+"\n".join(dot(54+(i-1)*12.5,50,4.4) for i in range(3)))
for k,v in V.items():
    xml=v; cen=c4._centre(xml); r=c4._reach(xml,cen); xml=c4._scale(xml, min(1.0,31.5/r), cen)
    open(os.path.join(here,f"mark-{k}.xml"),"w").write(xml); print(k,"reach",round(r,1))
