import {ev,sleep} from './cdp.mjs';
await ev(`[...document.querySelectorAll('button')].filter(b=>/^\\s*(Skip|Later)\\s*$/.test(b.textContent)).forEach(x=>x.click())`);
await ev('app.map.setPart(2)');await sleep(2500);await ev("app.map.sendUnoCommand('.uno:SelectAll')");await sleep(800);
await ev(`window.__t=performance.now();window.__r=null;const o=app.socket._onMessage.bind(app.socket);app.socket._onMessage=function(e){const t=e.textMsg||'';if(t.startsWith('unocommandresult')&&t.includes('Save'))__r=[Math.round(performance.now()-__t),t.slice(0,160)];return o(e)};app.map.save(false,false)`);
for(let i=0;i<40;i++){await sleep(1000);const r=await ev('JSON.stringify(__r)');if(r!='null'){console.log(r);break}}process.exit(0)
