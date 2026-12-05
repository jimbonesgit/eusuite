import {ev,done} from './cdp.mjs';
console.log(await ev(`(()=>{function lum(r,g,b){function c(v){v/=255;return v<=0.04045?v/12.92:Math.pow((v+0.055)/1.055,2.4)}return 0.2126*c(r)+0.7152*c(g)+0.0722*c(b)}
function con(a,b){return (Math.max(a,b)+0.05)/(Math.min(a,b)+0.05)}
const caret=document.querySelector('.cursor-overlay .leaflet-cursor.blinking-cursor'),canvas=document.getElementById('document-canvas');
const c=caret.getBoundingClientRect(),k=canvas.getBoundingClientRect();const sx=canvas.width/k.width,sy=canvas.height/k.height;
const x0=Math.floor((c.left-12-k.left)*sx),x1=Math.ceil((c.right+12-k.left)*sx),y0=Math.floor((c.top-k.top)*sy),y1=Math.ceil((c.bottom-k.top)*sy);
const d=canvas.getContext('2d').getImageData(x0,y0,x1-x0,y1-y0).data;const ls=[];for(let i=0;i<d.length;i+=4)ls.push(lum(d[i],d[i+1],d[i+2]));ls.sort((a,b)=>a-b);
const med=ls[ls.length>>1];const mine=med>0.18?0:1;const poor=ls.filter(l=>con(l,mine)<2).length/ls.length;const p3=ls.filter(l=>con(l,mine)<3).length/ls.length;
return JSON.stringify({med:med.toFixed(3),poor2:poor.toFixed(2),poor3:p3.toFixed(2),p10:ls[ls.length/10|0].toFixed(3),p90:ls[ls.length*9/10|0].toFixed(3)})})()`));
done();
