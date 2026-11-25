import fs from 'fs';import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));const m=await page('cool-qt.html');
await m.send('Emulation.setDeviceMetricsOverride',{width:1440,height:850,deviceScaleFactor:2,mobile:false});await sleep(500);
// find slides with a video
const n=await m.ev('app.map._docLayer._parts');let vids=[];for(let i=0;i<n;i++){}
await m.ev(`window.__pi=null;const o=app.map.slideShowPresenter.onSlideShowInfo.bind(app.map.slideShowPresenter);app.map.on('presentationinfo',e=>{});const r=app.socket._onMessage.bind(app.socket);app.socket._onMessage=function(e){const t=e.textMsg||'';if(t.startsWith('presentationinfo:'))window.__pi=JSON.parse(t.slice(17));return r(e)};app.socket.sendMessage('getpresentationinfo')`);await sleep(2500);
console.log(await m.ev(`JSON.stringify(__pi.slides.map((s,i)=>[i+1,(s.videos||[]).map(v=>v.muted)]).filter(x=>x[1].length))`));
const first=await m.ev(`__pi.slides.findIndex(s=>(s.videos||[]).length)`);await m.ev(`app.map.setPart(${first})`);await sleep(2500);
const r=JSON.parse(await m.ev(`JSON.stringify((()=>{const r=document.getElementById('document-canvas').getBoundingClientRect();return [r.x,r.y,r.width,r.height]})())`));
for(const t of ['mousePressed','mouseReleased'])await m.send('Input.dispatchMouseEvent',{type:t,x:r[0]+r[2]*.5,y:r[1]+r[3]*.35,button:'left',clickCount:1});await sleep(2500);
console.log('player',await m.ev(`JSON.stringify([...document.querySelectorAll('video')].map(v=>[v.muted,v.controls]))`));
await m.ev(`(()=>{const v=document.querySelector('video');if(v)v.muted=false})()`);await sleep(1500);await m.ev(`app.socket.sendMessage('getpresentationinfo')`);await sleep(2000);console.log('after unmuting',await m.ev(`JSON.stringify(__pi.slides[${first}].videos.map(v=>v.muted))`),'modified',await m.ev(`app.map.stateChangeHandler.getItemValue('.uno:ModifiedStatus')`));
await m.ev(`(()=>{const v=document.querySelector('video');if(v)v.muted=true})()`);await sleep(1500);await m.ev(`app.socket.sendMessage('getpresentationinfo')`);await sleep(2000);console.log('after muting',await m.ev(`JSON.stringify(__pi.slides[${first}].videos.map(v=>v.muted))`));fs.writeFileSync('v.png',await m.shot());
// close while saving
await m.ev(`app.map.save(false,false);setTimeout(()=>app.map._saveAndClose(),150)`);await sleep(1200);console.log('while saving: prompt?',await m.ev(`!!document.querySelector('#euaskclose')`),'waits',await m.ev('!!app.map._euCloseAfterSave'));process.exit(0)
