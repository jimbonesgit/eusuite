import {ev,click,done,sleep} from './cdp.mjs';
const r=JSON.parse(await ev(`JSON.stringify(document.querySelector('.backstage-template-card').getBoundingClientRect())`));
await click(r.x+r.width/2,r.y+r.height/3); await sleep(500); done();
