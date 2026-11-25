import {events,ev,shot,done,sleep,send,key,click} from './cdp.mjs';
await send('Emulation.setDeviceMetricsOverride',{width:1440,height:850,deviceScaleFactor:2,mobile:false});await send('Input.setInterceptDrags',{enabled:true});
await ev(`app.map.slideShowPresenter.endPresentation&&app.map.slideShowPresenter._checkAlreadyPresenting()&&app.map.slideShowPresenter.endPresentation(true)`);await sleep(1500);
await ev(`app.map.setPart(7)`);await sleep(2500);await ev(`if(!document.querySelector('#custom_animation_list'))app.map.sendUnoCommand('.uno:CustomAnimation')`);await sleep(2500);
const rows=async()=>JSON.parse(await ev(`JSON.stringify([...document.querySelectorAll('#custom_animation_list .ui-treeview-entry')].map(e=>(e.classList.contains('selected')?'*':'')+e.textContent))`));
const sel=s=>s.map((x,i)=>x[0]=='*'?i:-1).filter(i=>i>=0);
let a=await rows();console.log(a.length,a.slice(0,6));
const at=async(i,f=.5)=>JSON.parse(await ev(`JSON.stringify((()=>{const r=document.querySelectorAll('#custom_animation_list .ui-treeview-entry')[${i}].getBoundingClientRect();return [r.x+80,r.y+r.height*${f}]})())`));
const drag=async(i,j,f)=>{const p=await at(i),q=await at(j,f);const m=(t,x,y,b)=>send('Input.dispatchMouseEvent',{type:t,x,y,button:b||'left',buttons:1,clickCount:1});await m('mouseMoved',...p,'none');const n=events.length;await m('mousePressed',...p);await sleep(100);await m('mouseMoved',p[0]+6,p[1]+6);await sleep(80);await m('mouseMoved',p[0]+12,p[1]+14);await sleep(300);const d=events.slice(n).find(x=>x.method==='Input.dragIntercepted');if(!d){console.log('NO DRAG');await m('mouseReleased',...p);return}const D=(t,x,y)=>send('Input.dispatchDragEvent',{type:t,x,y,data:d.params.data});await D('dragEnter',...q);for(let k=0;k<3;k++)await D('dragOver',...q);await sleep(200);await D('dragOver',...q);await D('dragOver',...q);await D('drop',...q);await m('mouseReleased',...q);await sleep(2000)};
// multi
await click(...await at(3));await sleep(900);const p5=await at(5);await send('Input.dispatchMouseEvent',{type:'mousePressed',x:p5[0],y:p5[1],button:'left',clickCount:1,modifiers:2});await send('Input.dispatchMouseEvent',{type:'mouseReleased',x:p5[0],y:p5[1],button:'left',clickCount:1,modifiers:2});await sleep(900);let b=await rows();console.log("ctrl sel",sel(b));const two=sel(b).map(i=>b[i]);
await drag(5,0,.2);b=await rows();console.log('multi to top',b.slice(0,4),sel(b));
// add to row
await click(...await at(0));await sleep(1200);
console.log('add enabled',await ev(`!document.querySelector('#add_effect-button').disabled`));
const n0=(await rows()).length;const ab=JSON.parse(await ev(`JSON.stringify((()=>{const r=document.querySelector('#add_effect-button').getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2]})())`));await click(...ab);await sleep(500);await shot('menu.png');
console.log('menu',await ev(`[...document.querySelectorAll('.eu-add-menu button')].map(b=>b.textContent).join()`));
await ev(`[...document.querySelectorAll('.eu-add-menu button')].find(b=>b.textContent==='Disappear').click()`);await sleep(2500);
b=await rows();console.log('added',n0,'->',b.length,b.filter(x=>x[0]=='*'));await shot('added.png');
done();
