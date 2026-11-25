import json
def w(): return json.loads(json.loads(ev(W)[1]))
def click(): btn(272,True);time.sleep(.05);btn(272,False);time.sleep(.05)
def step(dx,dy,n=8):
    for _ in range(n): rel(dx/n,dy/n);time.sleep(.03)
print('start',w())
to(1300,240);btn(272,True);time.sleep(.15);step(150,80);time.sleep(.2);btn(272,False);time.sleep(.8);print('drag +150,+80',w())
x,y=w()[0][1:3]
to(x+1084,y+44);click();click();time.sleep(1.5);print('dbl -> max',w())
to(1300,70);click();click();time.sleep(1.5);print('dbl -> back',w())
x,y,ww,h=w()[0][1:5]
to(x+ww-1,y+h/2);btn(272,True);time.sleep(.2);step(-200,0);time.sleep(.2);btn(272,False);time.sleep(1);print('right edge -200',w())
x,y,ww,h=w()[0][1:5]
to(x+ww-110,y+45);click();time.sleep(1.5);print('max button',w())
x,y,ww,h=w()[0][1:5]
to(x+ww-110,y+40);click();time.sleep(1.5);print('max button again',w())
x,y,ww,h=w()[0][1:5]
to(x+800,y+46);btn(273,True);time.sleep(.05);btn(273,False);time.sleep(1);call('org.gnome.Shell.Screenshot','/org/gnome/Shell/Screenshot','org.gnome.Shell.Screenshot','Screenshot',GLib.Variant('(bbs)',(True,False,os.getcwd()+'/full.png')))
