import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));const m=await page('cool-qt.html');
await m.send('Emulation.setDeviceMetricsOverride',{width:1440,height:850,deviceScaleFactor:2,mobile:false});await sleep(800);
const r=JSON.parse(await m.ev(`JSON.stringify((()=>{const r=document.getElementById('document-canvas').getBoundingClientRect();return [r.x,r.y,r.width,r.height]})())`));
const click=async(x,y,n=1)=>{await m.send('Input.dispatchMouseEvent',{type:'mouseMoved',x,y});for(const t of ['mousePressed','mouseReleased'])await m.send('Input.dispatchMouseEvent',{type:t,x,y,button:'left',clickCount:n});};
for(const [n,fx,fy] of [[3,.3,.235],[4,.2,.2],[7,.25,.38],[13,.15,.31],[10,.35,.36],[25,.4,.4],[38,.3,.4],[39,.3,.4],[14,.2,.3]]){
await m.ev(`app.map.setPart(${n-1})`);await sleep(2500);fs.writeFileSync(`x${n}a.png`,await m.shot());
await click(r[0]+r[2]*fx,r[1]+r[3]*fy);await sleep(900);await click(r[0]+r[2]*fx,r[1]+r[3]*fy,2);await sleep(1800);const vis=await m.ev('app.file.textCursor.visible');fs.writeFileSync(`x${n}b.png`,await m.shot());
console.log(n,vis,await m.ev(`app.map.stateChangeHandler.getItemValue('.uno:ModifiedStatus')`));
for(let i=0;i<3;i++){await m.send('Input.dispatchKeyEvent',{type:'rawKeyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await m.send('Input.dispatchKeyEvent',{type:'keyUp',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await sleep(300)}}
process.exit(0)
