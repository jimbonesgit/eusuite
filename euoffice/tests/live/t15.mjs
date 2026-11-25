import {ev,shot,done,sleep,send,key,click} from './cdp.mjs';
await send('Emulation.setDeviceMetricsOverride',{width:1440,height:850,deviceScaleFactor:2,mobile:false});
await ev(`app.map.setPart(7)`);await sleep(3500);
const st=()=>ev(`(()=>{let e=document.querySelector('#custom_animation_list');const o=[];while(e&&o.length<6){if(e.scrollHeight>e.clientHeight+2)o.push([e.id||e.className.slice(0,40),e.scrollTop,e.scrollHeight,e.clientHeight]);e=e.parentElement}return JSON.stringify(o)})()`);
console.log(await st());
await ev(`[...document.querySelectorAll('#custom_animation_list .ui-treeview-entry')].at(-3).scrollIntoView({block:'center'})`);await sleep(400);console.log('before',await st());
const r=JSON.parse(await ev(`JSON.stringify((()=>{const r=[...document.querySelectorAll('#custom_animation_list .ui-treeview-entry')].at(-3).getBoundingClientRect();return [r.x+80,r.y+r.height/2]})())`));
await click(...r);await sleep(150);console.log('150ms',await st());await sleep(2000);console.log('after',await st(),await ev(`[...document.querySelectorAll('#custom_animation_list .ui-treeview-entry')].findIndex(e=>e.classList.contains('selected'))`));
for(let i=0;i<3;i++){const t=Date.now();const b=JSON.parse(await ev(`JSON.stringify((()=>{const r=document.querySelector('#move_up').getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2]})())`));await click(...b);await sleep(900);console.log('up',await st(),await ev(`[...document.querySelectorAll('#custom_animation_list .ui-treeview-entry')].findIndex(e=>e.classList.contains('selected'))`))}
console.log(await ev(`document.querySelector('#custom_animation_list .ui-treeview-entry.selected')?.outerHTML.slice(0,600)`));
console.log(await ev(`document.querySelector('#add_effect').outerHTML.slice(0,500)+' || '+document.querySelector('#remove_effect').outerHTML.slice(0,400)`));
await shot('c1.png');
done();
