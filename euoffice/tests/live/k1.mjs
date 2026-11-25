import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));const m=await page('cool-qt.html');
const key=async(k,vk,mod=0)=>{await m.send('Input.dispatchKeyEvent',{type:'rawKeyDown',key:k,code:k,windowsVirtualKeyCode:vk,modifiers:mod});await m.send('Input.dispatchKeyEvent',{type:'keyUp',key:k,code:k,windowsVirtualKeyCode:vk,modifiers:mod});await sleep(900)};const n=()=>m.ev('app.map.getCurrentPartNumber()+1');
const K={D:['ArrowDown',40],R:['ArrowRight',39],U:['ArrowUp',38],L:['ArrowLeft',37]};
console.log('start',await n(),'focus',await m.ev('document.activeElement.id||document.activeElement.tagName'));
for(const k of 'DRUL')  {await key(...K[k]);console.log(k,await n())}
await m.ev('app.map.focus()');await sleep(400);for(const k of 'RRRL') {await key(...K[k]);console.log('doc focus',k,await n())}
// click empty area
const r=JSON.parse(await m.ev(`JSON.stringify((()=>{const r=document.getElementById('document-canvas').getBoundingClientRect();return [r.x,r.y,r.width,r.height]})())`));
const click=async(x,y)=>{for(const t of ['mousePressed','mouseReleased'])await m.send('Input.dispatchMouseEvent',{type:t,x,y,button:'left',clickCount:1});await sleep(900)};
await click(r[0]+8,r[1]+r[3]*.5);await key(...K.D);console.log('after empty click D',await n());
// selected object: arrow must move the object, not the slide
const b=await n();await m.ev(`app.map.sendUnoCommand('.uno:SelectAll')`);await sleep(1200);await key(...K.R);console.log('object selected R: slide',b,'->',await n(),'modified',await m.ev(`app.map.stateChangeHandler.getItemValue('.uno:ModifiedStatus')`));await m.ev(`app.map.sendUnoCommand('.uno:Undo')`);await key('Escape',27);await sleep(800);
// zoomed: scrolls first
await m.ev('app.map.setZoom(app.map.getZoom()+3)');await sleep(2500);const z=await n();await key(...K.D);console.log('zoomed D: slide',z,'->',await n());let c=1;while(await n()==z&&c<60){await key(...K.D);c++}console.log('moved on after',c,'presses to',await n());
await m.ev('app.map.setZoom(app.map.getZoom()-3)');
// exit
await m.ev('app.map.setPart(9)');await sleep(1500);await m.ev(`app.dispatcher.dispatch('presentation-currentslide')`);await sleep(4000);await m.ev('app.map.slideShowPresenter._slideShowNavigator.switchSlide(1,true)');await sleep(2500);await m.ev('app.map.slideShowPresenter._slideShowNavigator.switchSlide(1,true)');await sleep(2500);const p=await page('coda-presentation');await p.send('Input.dispatchKeyEvent',{type:'rawKeyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await p.send('Input.dispatchKeyEvent',{type:'keyUp',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await sleep(2500);console.log('show 10 -> 12, Esc: editor on',await n());
fs.writeFileSync('e.png',await m.shot());process.exit(0)
