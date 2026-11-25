import json
def w(): return json.loads(json.loads(ev(W)[1]))
def step(dx,dy,n=8):
    for _ in range(n): rel(dx/n,dy/n);time.sleep(.03)
btn(272,True);btn(272,False);time.sleep(.3)
for name,fx,fy,dx,dy in (('right',1,.5,-200,0),('bottom',.5,1,0,-100),('corner',1,1,-60,-60),('left',0,.5,80,0)):
    x,y,ww,h=w()[0][1:5]
    to(x+(ww-5 if fx==1 else 4 if fx==0 else ww*fx),y+(h-5 if fy==1 else h*fy));time.sleep(.3);btn(272,True);time.sleep(.2);step(dx,dy);time.sleep(.2);btn(272,False);time.sleep(1);print(name,w()[0][1:5])
