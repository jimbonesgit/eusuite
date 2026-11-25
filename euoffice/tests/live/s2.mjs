import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const m=await page('cool-qt.html');fs.mkdirSync('steps',{recursive:true});
const run=async(n,tag,rapid)=>{await m.ev(`app.map.setPart(${n-1})`);await sleep(2500);await m.ev(`app.dispatcher.dispatch('presentation-currentslide')`);
 const p=await page('coda-presentation');if(rapid){for(let i=0;i<60;i++){if(await m.ev(`app.map.slideShowPresenter._slideShowNavigator.isSlideLoading===false&&app.map.slideShowPresenter._slideShowNavigator.currentSlide===${n-1}`))break;await sleep(20)}await m.ev(`app.map.slideShowPresenter._slideShowNavigator.dispatchEffect()`);await sleep(4000)}
 else{await sleep(4500);fs.writeFileSync(`steps/${n}-${tag}-0.png`,await p.shot());await m.ev(`app.map.slideShowPresenter._slideShowNavigator.dispatchEffect()`);await sleep(1800)}
 for(let s=1;s<=6;s++){fs.writeFileSync(`steps/${n}-${tag}-${s}.png`,await p.shot());await m.ev(`app.map.slideShowPresenter._slideShowNavigator.dispatchEffect()`);await sleep(1600)}
 console.log(n,tag,'slide now',await m.ev('app.map.slideShowPresenter._slideShowNavigator.currentSlide+1'));p.close();await m.ev(`app.map.slideShowPresenter.endPresentation(true)`);await sleep(2500)};
for(const n of [8,6,2]){await run(n,'early',true);
 // reference: everything there before the slide is shown
 await m.ev(`(()=>{const l=app.map.slideShowPresenter._slideCompositor?.layerDrawing;window.__ref=1;Object.getPrototypeOf(l).__old=Object.getPrototypeOf(l).euShowEarly;Object.getPrototypeOf(l).euShowEarly=function(){}})()`);
 await run(n,'full',false);await m.ev(`(()=>{const P=Object.getPrototypeOf(app.map.slideShowPresenter._slideCompositor.layerDrawing);P.euShowEarly=P.__old})()`);}
process.exit(0);
