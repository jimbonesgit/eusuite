// A paper longer than the editor hands over at once (60,000 letters): the check reads it from its file as last saved,
// through the door, which reads only a document open in this editor. Run: EUR_LONG=1 ./run.sh "$PWD/long.mjs"
import { ev, done, sleep, send } from '../live/cdp.mjs';
let failed = 0;
const want = (what, cond, more = '') => { console.log((cond ? 'ok   ' : 'FAIL ') + what + (cond || !more ? '' : ': ' + more)); if (!cond) failed++; };
await send('Runtime.enable');
await ev(`[...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='Skip')?.click()`); await sleep(800);
await ev(`new Promise(r=>{const s=document.createElement('script');s.src='branding-references.js';s.onload=r;document.head.appendChild(s)})`);
await ev(`window.euReferencesOpen()`); await sleep(1000);
const t = JSON.parse(await ev(`window.euReferencesTest.readDocument().then(t=>JSON.stringify({truncated:t.truncated,len:(t.text||'').length}))`));
want('the editor says the body is too long to hand over', t.truncated === true, JSON.stringify(t));
await ev(`[...document.querySelectorAll('.eu-ref button')].find(b=>b.textContent.trim()==='Check the document').click()`);
for (let i = 0; i < 40 && !(await ev(`!!document.querySelector('.eu-ref h3')`)); i++) await sleep(500);
const notes = await ev(`[...document.querySelectorAll('.eu-ref-body .eu-ref-note')].map(e=>e.textContent).join(' | ')`);
console.log('notes:', notes.slice(0, 400));
want('it is checked as last saved, and says so', notes.includes('checked as last saved'));
const kinds = await ev(`JSON.stringify([...document.querySelectorAll('.eu-ref-kind')].map(e=>e.textContent))`);
want('and the findings come from the file', kinds.includes('Year differs') && kinds.includes('Cited, not in the list'), kinds);
console.log(failed ? `${failed} FAILED` : 'long paper: ok');
done(); process.exit(failed ? 1 : 0);
