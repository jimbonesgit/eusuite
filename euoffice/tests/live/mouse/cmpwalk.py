import sys,os
from PIL import Image, ImageChops
a,b=sys.argv[1],sys.argv[2]
fa=sorted(os.listdir(a)); fb=sorted(os.listdir(b)); same=0; diff=[]
for f in sorted(set(fa)&set(fb)):
    d=ImageChops.difference(Image.open(os.path.join(a,f)).convert('L'),Image.open(os.path.join(b,f)).convert('L'))
    h=d.histogram(); big=sum(h[24:]); 
    (same:=same+1) if big < 0.002*sum(h) else diff.append((f,big))
print(a,len(fa),b,len(fb),'common',len(set(fa)&set(fb)),'equal',same,'differ',diff[:8])
