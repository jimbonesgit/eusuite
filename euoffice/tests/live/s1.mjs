import {ev,shot,done,sleep,send,key,click} from './cdp.mjs';
await ev(`window.__e=[];if(!window.__h5){window.__h5=1;const c=app.map.slideShowPresenter;const o=app.socket._onMessage.bind(app.socket);app.socket._onMessage=function(e){const t=e.textMsg||'';if(/slidelayer|sliderendering/.test(t))__e.push([Math.round(performance.now()-__t0),t.slice(0,20),(t.match(/"index": ?(\\d+)/)||[])[1],(t.match(/initVisible": ?(\\w+)/)||[])[1]]);return o(e)}}`);
for(const n of process.argv[2].split(',').map(Number)){
await ev(`app.map.setPart(${n-1})`);await sleep(2500);
await ev(`__e.length=0;__t0=performance.now();app.dispatcher.dispatch('presentation-currentslide')`);
let shown=null;const t0=Date.now();for(let i=0;i<200;i++){await sleep(25);const s=await ev(`app.map.slideShowPresenter._slideShowNavigator.isSlideLoading===false&&app.map.slideShowPresenter._slideShowNavigator.currentSlide===${n-1}?1:0`);if(s){shown=Date.now()-t0;break}}
await sleep(5000);const e=JSON.parse(await ev('JSON.stringify(__e)'));
const f=e.find(x=>x[1].includes('slidelayer')),lastc=e.find(x=>x[1].includes('rendering'));console.log('slide',n,'SHOWN',shown,'first layer',f?.[0],'all',lastc?.[0],'visible layers',e.slice(0,e.indexOf(lastc)).filter(x=>x[3]!=='false').length,'later',e.slice(0,e.indexOf(lastc)).filter(x=>x[3]==='false').length);
await ev(`app.map.slideShowPresenter.endPresentation(true)`);await sleep(2500);}
done();
