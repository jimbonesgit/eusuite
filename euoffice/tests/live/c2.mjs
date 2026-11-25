import {page} from './cdp2.mjs';const sleep=ms=>new Promise(r=>setTimeout(r,ms));const U=f=>`window.postMobileMessage('opendoc file='+encodeURIComponent('file:///home/jim/Documents/GitHub/euoffice-collabora/perf/${f}'))`;
let m=await page('deck.pptx');await m.ev(U('deckB.pptx'));await sleep(22000);const b=await page('deckB.pptx');m=await page('deck.pptx');await b.ev(U('deck.pptx'));await sleep(3000);
const ti=p=>p.ev('app.map.getCurrentPartNumber()+1');
await m.ev('app.map.setPart(4)');await sleep(3000);console.log('A on',await ti(m),'visible',await m.ev('document.visibilityState'));
const pos=await m.ev(`(()=>{const e=document.querySelectorAll('.preview-img')[7];return 1})()`);await m.ev(`app.map.selectPart(7,2,false)`);await sleep(1200);console.log('selected',await m.ev('app.impress.getSelectedSlidesCount()'));
await m.ev(`app.map._docLayer._preview._euCopySlides()`);await sleep(4000);await m.ev(U('deckB.pptx'));await sleep(3000);
await b.ev('app.map.setPart(1)');await sleep(3000);await b.ev(`app.map._docLayer._preview._euPasteSlidesKey({preventDefault(){},stopPropagation(){}})`);await sleep(7000);console.log('B',await b.ev('app.map._docLayer._parts'));
await b.ev('app.map.save(false,false)');await sleep(9000);process.exit(0)
