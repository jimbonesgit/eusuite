import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));const m=await page('cool-qt.html');
await m.send('Emulation.setDeviceMetricsOverride',{width:1440,height:850,deviceScaleFactor:2,mobile:false});await sleep(800);
let part=-1;for(let i=0;i<14;i++){await m.ev(`app.map.setPart(${i})`);await sleep(900);if(i==0){await m.ev(`if(!document.querySelector('#CustomAnimationsPanel'))app.map.sendUnoCommand('.uno:CustomAnimation')`);await sleep(2500)}if(await m.ev(`document.querySelectorAll('#custom_animation_list .ui-treeview-entry').length`)>20){part=i;break}}
await sleep(1500);console.log('slide',part+1);
const rows=async()=>JSON.parse(await m.ev(`JSON.stringify([...document.querySelectorAll('#custom_animation_list .ui-treeview-entry')].map(e=>(e.classList.contains('selected')?'*':'')+e.textContent))`));
const sel=s=>s.map((x,i)=>x[0]=='*'?i:-1).filter(i=>i>=0);
const at=async i=>JSON.parse(await m.ev(`JSON.stringify((()=>{const r=document.querySelectorAll('#custom_animation_list .ui-treeview-entry')[${i}].getBoundingClientRect();return [r.x+80,r.y+r.height*.5]})())`));
const click=async(i,mod=0,button='left')=>{const [x,y]=await at(i);await m.send('Input.dispatchMouseEvent',{type:'mouseMoved',x,y});for(const t of ['mousePressed','mouseReleased'])await m.send('Input.dispatchMouseEvent',{type:t,x,y,button,clickCount:1,modifiers:mod});await sleep(1300)};
const key=async(k,vk,mod=0)=>{await m.send('Input.dispatchKeyEvent',{type:'rawKeyDown',key:k,code:k,windowsVirtualKeyCode:vk,modifiers:mod});await m.send('Input.dispatchKeyEvent',{type:'keyUp',key:k,code:k,windowsVirtualKeyCode:vk,modifiers:mod});await sleep(1500)};
let a=await rows();console.log('n',a.length);
await click(1);console.log('click',sel(await rows()));await click(4,2);console.log('ctrl',sel(await rows()));await click(6,2);console.log('ctrl',sel(await rows()));await click(4,2);console.log('ctrl off',sel(await rows()));await click(2);await click(5,8);console.log('shift',sel(await rows()));
fs.writeFileSync('a1.png',await m.shot());
await key('Delete',46);let b=await rows();console.log('delete 4:',a.length,'->',b.length);await m.ev(`app.map.sendUnoCommand('.uno:Undo')`);await sleep(2500);console.log('undo',(await rows()).length);
await click(0);await key('a',65,2);console.log('ctrl+A',sel(await rows()).length);
await click(3);await click(3,0,'right');fs.writeFileSync('a2.png',await m.shot());console.log('menu',await m.ev(`[...document.querySelectorAll('.eu-add-menu button')].map(b=>b.textContent).join(' | ')`));
const before=(await rows())[3];await m.ev(`[...document.querySelectorAll('.eu-add-menu button')].find(b=>b.textContent.includes('after')).click()`);await sleep(2500);console.log('start after:',before,'=>',(await rows())[3]);
await click(1);await click(2,2);await click(3,2);await click(2,0,'right');await m.ev(`[...document.querySelectorAll('.eu-add-menu button')].find(b=>b.textContent.includes('Remove')).click()`);await sleep(2500);console.log('menu remove 3 ->',(await rows()).length);
// bullets
const sl=await m.ev(`(()=>{const p=app.impress.partList;return p.length})()`);
for(const t of [3,38,39]){await m.ev(`app.map.setPart(${t-1})`);await sleep(2500);const r=JSON.parse(await m.ev(`JSON.stringify((()=>{const r=document.getElementById('document-canvas').getBoundingClientRect();return [r.x,r.y,r.width,r.height]})())`));
 await m.ev(`app.map.sendUnoCommand('.uno:SelectAll')`);await sleep(800);for(let i=0;i<2;i++){await key('Escape',27)}
 for(const fy of [.32,.38,.44]){for(const t2 of ['mousePressed','mouseReleased'])await m.send('Input.dispatchMouseEvent',{type:t2,x:r[0]+r[2]*.38,y:r[1]+r[3]*fy,button:'left',clickCount:1});await sleep(900);if(await m.ev(`GraphicSelection.hasActiveSelection()`))break}
 const n0=(await rows()).length;const ok=await m.ev(`!document.querySelector('#add_effect-button')?.disabled`);await m.ev(`document.querySelector('#add_effect-button').click()`);await sleep(500);await m.ev(`[...document.querySelectorAll('.eu-add-menu button')].find(b=>b.textContent==='Appear')?.click()`);await sleep(2500);const y=await rows();console.log('slide',t,'add enabled',ok,n0,'->',y.length,y.slice(n0).map(x=>x.slice(0,48)));}
fs.writeFileSync('a3.png',await m.shot());process.exit(0)
