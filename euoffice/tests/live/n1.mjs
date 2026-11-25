import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));const m=await page('cool-qt.html');
await m.send('Emulation.setDeviceMetricsOverride',{width:1440,height:850,deviceScaleFactor:2,mobile:false});await sleep(800);
console.log('notes',await m.ev('app.map.notesPanel.isVisible()'));
const typ=async s=>{for(const c of s){await m.send('Input.dispatchKeyEvent',{type:'keyDown',key:c,text:c,unmodifiedText:c});await m.send('Input.dispatchKeyEvent',{type:'keyUp',key:c});await sleep(25)}};
const rc=async()=>JSON.parse(await m.ev(`JSON.stringify((()=>{const r=document.getElementById('document-canvas').getBoundingClientRect();return [r.x,r.y,r.width,r.height]})())`));
const click=async(x,y,n=1)=>{await m.send('Input.dispatchMouseEvent',{type:'mouseMoved',x,y});for(const t of ['mousePressed','mouseReleased'])await m.send('Input.dispatchMouseEvent',{type:t,x,y,button:'left',clickCount:n});await sleep(900)};
const st=async()=>console.log('  font',await m.ev(`['CharFontName','FontHeight','Color','Bold'].map(k=>app.map.stateChangeHandler.getItemValue('.uno:'+k)).join(' | ')`));
await m.ev('app.map.setPart(11)');await sleep(1800);await m.ev(`app.map.sendUnoCommand('.uno:InsertPage')`);await sleep(2500);let r=await rc();
await click(r[0]+r[2]*.35,r[1]+r[3]*.12,2);await sleep(800);await typ('New title');await st();
await click(r[0]+r[2]*.35,r[1]+r[3]*.45,2);await sleep(800);await typ('first bullet');await st();
await m.send('Input.dispatchKeyEvent',{type:'rawKeyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await sleep(300);await m.send('Input.dispatchKeyEvent',{type:'rawKeyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await sleep(400);
await m.ev(`app.map.sendUnoCommand('.uno:Text?CreateDirectly:bool=true')`);await sleep(1500);await typ('a text box');await st();
fs.writeFileSync('n1.png',await m.shot());
// rubber band
for(let i=0;i<3;i++){await m.send('Input.dispatchKeyEvent',{type:'rawKeyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await sleep(250)}
await m.send('Input.dispatchMouseEvent',{type:'mouseMoved',x:r[0]+60,y:r[1]+60});await m.send('Input.dispatchMouseEvent',{type:'mousePressed',x:r[0]+60,y:r[1]+60,button:'left',clickCount:1});for(let i=1;i<9;i++){await m.send('Input.dispatchMouseEvent',{type:'mouseMoved',x:r[0]+60+i*90,y:r[1]+60+i*42,button:'left',buttons:1});await sleep(50)}fs.writeFileSync('n2.png',await m.shot());await m.send('Input.dispatchMouseEvent',{type:'mouseReleased',x:r[0]+780,y:r[1]+396,button:'left',clickCount:1});await sleep(1200);fs.writeFileSync('n3.png',await m.shot());
await m.ev('app.map.setPart(15)');await sleep(2500);r=await rc();await click(r[0]+r[2]*.5,r[1]+r[3]*.35);await sleep(1500);console.log('video',await m.ev(`JSON.stringify([...document.querySelectorAll('video')].map(v=>[v.muted,v.controls]))`));fs.writeFileSync('n4.png',await m.shot());process.exit(0)
