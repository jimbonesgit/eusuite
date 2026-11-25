import {ev,shot,done,sleep,send,key,profile} from './cdp.mjs';
await ev(`window.__log=[];if(!window.__h4){window.__h4=1;const o=app.socket._onMessage.bind(app.socket);const s=app.socket.sendMessage.bind(app.socket);app.socket._onMessage=function(e){const t=e.textMsg||'';__log.push([performance.now(),'<',t.slice(0,80),t.length]);return o(e)};app.socket.sendMessage=function(m){__log.push([performance.now(),'>',String(m).slice(0,110),0]);return s(m)}}`);
for(const n of (process.argv[2]||'0,3').split(',')){
await ev(`app.map.setPart(${n})`);await sleep(2500);
await profile(async()=>{await ev('__log.length=0;__t0=performance.now()');await ev("app.dispatcher.dispatch('presentation-currentslide')");await sleep(8000)});
const l=JSON.parse(await ev('JSON.stringify(__log.map(x=>[Math.round(x[0]-__t0),x[1],x[2],x[3]]))'));l.filter(x=>!/^(tile|applic|jsdialog|statech|delta)/.test(x[2])).forEach(x=>console.log(...x));console.log('total msgs',l.length,'last',l.at(-1));
await ev(`(()=>{const p=app.map.slideShowPresenter;const w=p._slideShowWindowProxy;if(w&&!w.closed)w.close();p.endPresentation&&p.endPresentation(true)})()`);await sleep(2500);}
done();
