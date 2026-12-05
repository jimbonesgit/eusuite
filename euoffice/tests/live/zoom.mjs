import {ev,send,done,sleep} from './cdp.mjs';
const rd=async()=>JSON.parse(await ev(`JSON.stringify({zoom:app.map.getZoom(),pct:Math.round(100*Math.pow(1.2,app.map.getZoom()-10)),shown:(document.querySelector('#zoomlevel, #zoompercent, [id^="zoom"] .unolabel, .zoomlevel')||{}).textContent||null,info:window.euZoomInfo?window.euZoomInfo():null})`));
const what=process.argv[2]||'read';
if(what==='out'||what==='in'){
  const c=JSON.parse(await ev(`(()=>{const r=document.getElementById('document-canvas').getBoundingClientRect();return JSON.stringify([r.x+r.width/2,r.y+r.height/2])})()`));
  for(let i=0;i<(+process.argv[3]||2);i++){await send('Input.dispatchMouseEvent',{type:'mouseWheel',x:c[0],y:c[1],deltaX:0,deltaY:what==='out'?120:-120,modifiers:2});await sleep(700);}
  await sleep(1500);
}
if(what==='stress'){
  const b=await rd(); console.log('before',JSON.stringify(b));
  // what upstream does by itself after load: refits on resize/panels/comments, and a late zoom (viewposition)
  await ev(`app.map._docLayer._fitWidthZoom(null,null,false)`);await sleep(800);
  await ev(`app.map._docLayer._fitWidthZoom(null,null,true)`);await sleep(800);
  await ev(`app.map.fire('resize')`);await sleep(800);
  await ev(`app.map.setZoom(app.map.getZoom()+2)`);await sleep(1500);
  await ev(`app.map._docLayer._viewState&&app.map._docLayer._viewState.onViewPositionMsg('viewposition: zoompercent=150')`);await sleep(1500);
}
console.log(what,JSON.stringify(await rd()));
done();
