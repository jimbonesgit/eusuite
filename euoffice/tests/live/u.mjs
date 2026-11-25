import {ev,shot,sleep,send,click,key} from './cdp.mjs';
const m=async(type,x,y,o={})=>send('Input.dispatchMouseEvent',{type,x,y,...o});
const cl=async(x,y,mod=0,n=1,b='left')=>{await m('mouseMoved',x,y,{modifiers:mod});await sleep(80);await m('mousePressed',x,y,{button:b,clickCount:n,modifiers:mod,buttons:b=='left'?1:2});await m('mouseReleased',x,y,{button:b,clickCount:n,modifiers:mod})};
const esc=async()=>{await key('Escape','Escape',27);await sleep(400)};
await ev(`[...document.querySelectorAll('button')].filter(b=>/^\\s*(Skip|Later)\\s*$/.test(b.textContent)).forEach(x=>x.click())`);await sleep(800);
await ev('app.map.setPart(5)');await sleep(2500);await shot('a0.png');
await cl(530,400);await sleep(900);await cl(720,390,2);await sleep(1000);await cl(900,410,2);await sleep(1000);await shot('a1.png');
await esc();await esc();
await cl(300,300,0,1,'right');await sleep(900);await shot('a2.png');await esc();
await cl(1100,650,0,1);await sleep(300);
// empty spot on slide 4 (part 4): below title right
await ev('app.map.setPart(4)');await sleep(2500);
await cl(1000,190);await cl(1000,190,0,2);await sleep(2000);await shot('a3.png');console.log('tb',await ev('app.file.textCursor.visible'));await send('Input.insertText',{text:'typed here'});await sleep(800);await esc();await esc();await shot('a4.png');
await cl(560,320);await sleep(1800);await shot('a5.png');
const l=await ev(`(()=>{const r=document.getElementById('File-tab-label').getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2].join()})()`);const [fx,fy]=l.split(',').map(Number);await cl(fx,fy);await sleep(1200);await shot('a6.png');
process.exit(0)
