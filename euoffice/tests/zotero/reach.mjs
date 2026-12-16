// Can the page read the Zotero on this computer? Plainly, and with Zotero's own word for a program let in.
import { ev, done } from '../live/cdp.mjs';
const ask = (init) => ev(`fetch('http://localhost:23119/api/users/0/items/top?limit=1&v=3'${init}).then(r=>r.json()).then(j=>'read '+j.length+' works').catch(e=>String(e))`);
console.log('page', await ev('location.protocol + " " + window.origin'));
console.log('plain  ', await ask(''));
console.log('allowed', await ask(", {headers:{'Zotero-Allowed-Request':'1'}}"));
console.log('local key', JSON.stringify(await ev('window.euofficeZoteroLocalKey && window.euofficeZoteroLocalKey()')));
done();
