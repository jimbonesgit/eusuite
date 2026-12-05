import {ev,done} from './cdp.mjs';
const r=await ev(`window.postMobileCall('GETRECENTDOCS').then(x=>JSON.parse(x).map(d=>decodeURIComponent(d.uri).split('/').slice(-2).join('/')).join(' | '))`);
console.log('GETRECENTDOCS:',r);
done();
