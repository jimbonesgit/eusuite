import math, os, sys
OR=(0xFD,0x5F,0x3A); AM=(0xFB,0xB8,0x2E)
def col(t):
    t=max(0,min(1,t)); return "#%02X%02X%02X"%tuple(round(OR[i]+(AM[i]-OR[i])*t) for i in range(3))
def circ(x,y,r): return f"M{x-r:.2f},{y:.2f} a{r},{r} 0 1,0 {2*r:.2f},0 a{r},{r} 0 1,0 {-2*r:.2f},0 Z"
def dot(x,y,r=2.4,x0=24,x1=84): return f'<path android:fillColor="{col((x-x0)/(x1-x0))}" android:pathData="{circ(x,y,r)}" />'
def grad(d,x0,x1,even=True,y=54):
    return f'''<path {'android:fillType="evenOdd" ' if even else ''}android:pathData="{d}"><aapt:attr name="android:fillColor"><gradient android:type="linear" android:startX="{x0}" android:startY="{y}" android:endX="{x1}" android:endY="{y}" android:startColor="#FD5F3A" android:endColor="#FBB82E" /></aapt:attr></path>'''
def wrap(body): return f'''<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
{body}
</vector>'''
def arcdots(cx,cy,r,a0,a1,n,rad=2.4):
    out=[]
    for i in range(n):
        a=math.radians(a0+(a1-a0)*i/(n-1)); out.append(dot(cx+r*math.cos(a),cy+r*math.sin(a),rad))
    return out
def almond(x0,x1,cy,b):  # outline almond via quads
    m=(x0+x1)/2; return f"M{x0},{cy} Q{m},{cy-b} {x1},{cy} Q{m},{cy+b} {x0},{cy} Z"
V={}
# A: draft — almond eye, ring+dot pupil cut out, dial dots arced over
V['A']=wrap(grad(almond(32,76,60,18)+" "+circ(54,60,8)+" "+circ(54,60,3.6),32,76)+"\n"+"\n".join(arcdots(54,60,29,205,335,9)))
# B: the dial's dots ARE the upper lid; a gradient lower lid; solid pupil
lower=f"M30,56 Q54,84 78,56 Q54,76 30,56 Z"
V['B']=wrap(grad(lower,30,78)+"\n"+grad(circ(54,58,7),47,61,even=False)+"\n"+"\n".join(arcdots(54,72,30,212,328,9)))
# C: eye outline (lids as a gradient ring), iris = a ring of the dial's dots (euhome's ring grammar), pupil dot
ring=almond(28,80,56,26)+" "+almond(33.5,74.5,56,19.5)
irisd=[]
for i in range(10):
    a=math.radians(i*36-90); irisd.append(dot(54+9.5*math.cos(a),56+9.5*math.sin(a),1.9))
V['C']=wrap(grad(ring,28,80)+"\n"+"\n".join(irisd)+"\n"+grad(circ(54,56,4),50,58,even=False))
# D: a page (folded corner) with an eye cut out of it, the dial's dots over the page
page="M38,40 L64,40 L74,50 L74,80 L38,80 Z"
fold="M64,40 L64,50 L74,50 Z"
eye=almond(42,70,62,11)+" "+circ(56,62,3.4)
V['D']=wrap(grad(page+" "+eye,38,74)+"\n"+'<path android:fillColor="#0D0A08" android:fillAlpha="0.45" android:pathData="'+fold+'" />'+"\n"+"\n".join(arcdots(56,58,30,222,318,7,2.2)))
for k,v in V.items(): open(f"mark-{k}.xml","w").write(v)
