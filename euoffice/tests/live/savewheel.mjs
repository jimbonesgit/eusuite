import {ev,sleep,done} from './cdp.mjs';
console.log(await ev(process.argv[2]));await sleep(+process.argv[3]||3000);
console.log(await ev(`JSON.stringify({cls:document.querySelector('[id^="save"].unotoolbutton').className.replace(/.*no-label/,''),dis:document.querySelector('[id^="save"].unotoolbutton').getAttribute('disabled'),mod:app.map.stateChangeHandler.getItemValue('.uno:ModifiedStatus'),eu:!!app.map._euSaving,pend:app.map._pendingNativeSave,doc:decodeURIComponent(app.map.options.doc).split('/').slice(-2).join('/')})`));
done();process.exit(0)
