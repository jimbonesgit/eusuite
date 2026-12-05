import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));const m=await page(process.env.PAGE);const out=process.argv[2],a=+process.argv[3],b=+process.argv[4];fs.mkdirSync(out,{recursive:true});
await m.ev(`[...document.querySelectorAll('button')].filter(b=>/^\\s*(Skip|Later)\\s*$/.test(b.textContent)).forEach(x=>x.click())`);await sleep(1000);
await m.ev(`app.map.setPart(${a-1})`);await sleep(2500);await m.ev(`app.dispatcher.dispatch("presentation-currentslide")`);await sleep(2500);const p=await page('coda-presentation');await sleep(4000);
const cur=()=>m.ev('app.map.slideShowPresenter._slideShowNavigator?.currentSlide+1');let last=0,k=0,n=0;
for(let i=0;i<220;i++){const c=await cur();if(!(c<=b))break;if(c!==last){last=c;k=0;await sleep(1500)}
const d=(await p.send('Page.captureScreenshot',{format:'jpeg',quality:60})).result?.data;if(!d)break;fs.writeFileSync(`${out}/${String(c).padStart(2,'0')}-${String(k++).padStart(2,'0')}.jpg`,Buffer.from(d,'base64'));n++;
await m.ev('app.map.slideShowPresenter._slideShowNavigator.dispatchEffect()');await sleep(800)}
console.log(out,'steps',n,'last',last);await m.ev(`app.map.slideShowPresenter.endPresentation(true)`);process.exit(0)
