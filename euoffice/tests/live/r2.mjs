import {page} from './cdp2.mjs';import fs from 'fs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));
let m=await page('cool-qt.html');await sleep(1500);console.log(await m.ev(`document.querySelector('.eu-recover')?.innerText`));fs.writeFileSync('rec.png',await m.shot());
await m.ev(`document.querySelector('.eu-recover-row button')?.click()`);await sleep(22000);
console.log((await (await fetch('http://localhost:9333/json')).json()).filter(p=>p.type=='page').map(p=>p.title).join(' | '));
const D=process.env.HOME+'/Documents/GitHub/euoffice-collabora/perf/';console.log(fs.readdirSync(D).filter(x=>x.includes('recovered')),'left',fs.readdirSync(D+'home/.local/share/euoffice/recovery'));process.exit(0)
