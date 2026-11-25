import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));const m=await page('cool-qt.html');
await m.send('Emulation.setDeviceMetricsOverride',{width:1440,height:850,deviceScaleFactor:2,mobile:false});await sleep(800);
const n=()=>m.ev('app.map.getCurrentPartNumber()+1');const cur=()=>m.ev('app.map.slideShowPresenter._slideShowNavigator.currentSlide+1');
const wait=async t=>{for(let i=0;i<t/50;i++){if(await m.ev('app.map.slideShowPresenter._slideShowNavigator.isSlideLoading===false&&!app.map.slideShowPresenter._canvasLoader'))return i*50;await sleep(50)}return 'STUCK'};
const bar=()=>m.ev(`(()=>{const p=app.map.slideShowPresenter;const c=p._progressBarContainer;return [!!p._canvasLoader,c&&c.style.display].join()})()`);
// start / leave / start, many times, also leaving at once
let bad=[];for(const [k,s] of [[1,8],[2,24],[3,8],[4,6],[5,3],[6,9],[7,8],[8,2],[9,30],[10,6]]){await m.ev(`app.map.setPart(${s-1})`);await sleep(600);await m.ev(`app.dispatcher.dispatch('presentation-currentslide')`);
 if(k%2){await sleep(250+k*90);await m.ev('app.map.slideShowPresenter.endPresentation(true)');await sleep(300);await m.ev(`app.map.setPart(${s-1})`);await sleep(250);await m.ev(`app.dispatcher.dispatch('presentation-currentslide')`)}
 await sleep(300);const w=await wait(9000);const c=await cur();await m.ev('app.map.slideShowPresenter._slideShowNavigator.switchSlide(1,true)');await sleep(400);const w2=await wait(9000);await sleep(1500);const c2=await cur();const b=await bar();await m.ev('app.map.slideShowPresenter.endPresentation(true)');await sleep(1200);const e=await n();
 const ok=c===s&&c2===s+1&&e===s+1&&w!=='STUCK'&&w2!=='STUCK'&&!b.includes('block')&&!b.startsWith('true');console.log(k,'asked',s,'started',c,'next',c2,'editor after',e,'waits',w,w2,'wheel',b,ok?'OK':'BAD')}
process.exit(0)
