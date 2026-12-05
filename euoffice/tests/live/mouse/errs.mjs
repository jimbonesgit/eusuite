import {send,events,sleep,done} from '../cdp.mjs';
await send('Runtime.enable'); await send('Log.enable');
await sleep(+process.argv[2]||6000);
for (const e of events) { if (e.method==='Runtime.exceptionThrown') console.log('EXC', JSON.stringify(e.params.exceptionDetails).slice(0,600)); else if (e.method==='Runtime.consoleAPICalled' && ['error','warning'].includes(e.params.type)) console.log(e.params.type, JSON.stringify(e.params.args.map(a=>a.value||a.description)).slice(0,300)); }
done();
