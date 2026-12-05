import {ev,done} from '../cdp.mjs';
console.log(await ev(process.argv[2]));
done();
