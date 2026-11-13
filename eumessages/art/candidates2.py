"""eumessages mark, round 2 (2026-11-13). Jim: a standard text bubble,
EMPTY inside, with the dial's dots in the family colours as the dots being
typed — the dots and colours come in as text here, as they come in
differently in each app."""
import os, importlib.util, contextlib, io
here=os.path.dirname(os.path.abspath(__file__))
def load(n,d=here):
    spec=importlib.util.spec_from_file_location(n, os.path.join(d,n+".py")); m=importlib.util.module_from_spec(spec)
    with contextlib.redirect_stdout(io.StringIO()): spec.loader.exec_module(m)
    return m
c1=load("candidates"); c3,c4,bubble,solid,grad,wrap,dot=c1.c3,c1.c4,c1.bubble,c1.solid,c1.grad,c1.wrap,c1.dot
X0,Y0,X1,Y1=28,32,80,68; TAIL=(48,31,82,35)
def outline(t,r=11,hollow_tail=False,box=(X0,Y0,X1,Y1),tail=TAIL):
    x0,y0,x1,y1=box
    inner=bubble(x0+t,y0+t,x1-t,y1-t,max(r-t,1),(tail[0]-t*0.75,tail[1]+t*1.05,tail[2]-t*1.75,tail[3]+t*1.2) if hollow_tail else None)
    return grad(bubble(x0,y0,x1,y1,r,tail)+" "+inner,x0,x1)
def typed(cy=50,gap=13,rs=(3.7,3.7,3.7),cx=54):
    xs=[cx-gap,cx,cx+gap]; return "\n".join(dot(x,cy,r,x0=xs[0],x1=xs[2]) for x,r in zip(xs,rs))
V={}
V['G']=wrap(outline(3.2)+"\n"+typed())                                   # fine outline, solid tail, three equal dots
V['H']=wrap(outline(4.6)+"\n"+typed(rs=(3.5,3.5,3.5),gap=12))            # heavier outline
V['I']=wrap(outline(3.2)+"\n"+typed(rs=(2.7,3.6,4.5),gap=12.5,cx=53))    # dots growing as they are typed (eusync's takeoff)
V['J']=wrap(outline(3.2,hollow_tail=True)+"\n"+typed())                  # the tail open too: one continuous line
V['K']=wrap(solid(bubble(X0,Y0,X1,Y1,11,TAIL),"#2A2019")+"\n"+typed(rs=(4,4,4)))   # no outline: a quiet dark bubble, the dots carry all the colour
V['L']=wrap(outline(3.2,r=18)+"\n"+typed(gap=12))                        # rounder bubble
for k,v in V.items():
    xml=v; cen=c4._centre(xml); r=c4._reach(xml,cen); xml=c4._scale(xml, min(1.0,31.5/r), cen)
    open(os.path.join(here,f"mark-{k}.xml"),"w").write(xml); print(k,"reach",round(r,1))
