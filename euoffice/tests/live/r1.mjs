import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const m=await page('cool-qt.html');
const save=()=>m.ev(`new Promise(r=>{const o=app.socket._onMessage.bind(app.socket);app.socket._onMessage=function(e){if((e.textMsg||'').includes('uno:Save'))r(performance.now()-t0);return o(e)};const t0=performance.now();app.map.save(false,false)})`);
for(let k=0;k<3;k++){await m.ev(`app.map.setPart(${24+k})`);await sleep(1500);await m.ev(`app.map.sendUnoCommand('.uno:SelectAll')`);await sleep(800);await m.ev(`app.map.sendUnoCommand('.uno:Bold')`);await sleep(800);await m.ev(`app.map.sendUnoCommand('.uno:DuplicatePage')`);await sleep(1500);console.log('save ms',Math.round(await save()));await sleep(2500)}
// edit again, leave it
await m.ev(`app.map.sendUnoCommand('.uno:DuplicatePage')`);await sleep(1500);console.log('modified',await m.ev(`app.map.stateChangeHandler.getItemValue('.uno:ModifiedStatus')`));
await m.ev(`window.dispatchEvent(new PointerEvent('pointerdown'))`);const t=Date.now();
const D=process.env.HOME+'/Documents/GitHub/euoffice-collabora/perf/home/.local/share/euoffice/recovery';let f=[];for(let i=0;i<30;i++){await sleep(2000);try{f=fs.readdirSync(D)}catch{};if(f.some(x=>x.endsWith('.pptx')))break}
console.log('recovery after',Math.round((Date.now()-t)/1000),'s',f,'still modified',await m.ev(`app.map.stateChangeHandler.getItemValue('.uno:ModifiedStatus')`),'doc',await m.ev('app.map.options.doc.slice(-12)'));process.exit(0);
