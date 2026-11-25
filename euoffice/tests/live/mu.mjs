import {ev,sleep,send,key,shot} from './cdp.mjs';
const m=async(type,x,y,o={})=>send('Input.dispatchMouseEvent',{type,x,y,...o});const cl=async(x,y)=>{await m('mouseMoved',x,y);await sleep(80);await m('mousePressed',x,y,{button:'left',clickCount:1,buttons:1});await m('mouseReleased',x,y,{button:'left',clickCount:1})};
await ev(`[...document.querySelectorAll('button')].filter(b=>/^\\s*(Skip|Later)\\s*$/.test(b.textContent)).forEach(x=>x.click())`);await sleep(500);
for(const p of process.argv[2]=='mute'?[4]:[2,3,4]){await ev(`app.map.setPart(${p})`);await sleep(2800);
const r=await ev(`(()=>{const c=document.querySelector('#document-canvas').getBoundingClientRect();return [c.x+c.width*.46,c.y+c.height*.5].join()})()`);const [x,y]=r.split(',').map(Number);await cl(x,y);await sleep(2500);
console.log(p,'ctx',await ev('app.map.context.context'),'muted',await ev('document.querySelector("video")?.muted'));
if(process.argv[2]=='mute'){await ev("euMedia('mute')");await sleep(1500)}await key('Escape','Escape',27);await sleep(700)}
if(process.argv[2]=='mute'){await ev('app.map.save(false,false)');await sleep(9000)}
process.exit(0)
