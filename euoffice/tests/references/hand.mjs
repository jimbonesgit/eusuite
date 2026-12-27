// Words a person typed into a live citation in Word are theirs: written in another style, every other citation changes, that one stays
// and is named (run.sh with EUR_HAND=1). Prints ok/FAIL lines.
import { ev, done, sleep, click } from '../live/cdp.mjs';
let failed = 0;
const want = (what, cond, more = '') => { console.log((cond ? 'ok   ' : 'FAIL ') + what + (cond || !more ? '' : ': ' + more)); if (!cond) failed++; };
const press = async (what) => { const p = JSON.parse(await ev(`JSON.stringify((()=>{const e=${what};if(!e||!e.offsetParent)return null;const r=e.getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2]})())`)); if (!p) { console.log('  (not on the screen: ' + what.slice(0, 90) + ')'); return false; } await click(...p); await sleep(300); return true; };
const btn = (t) => `[...document.querySelectorAll('button')].find(b=>b.textContent.trim()===${JSON.stringify(t)}&&b.offsetParent&&!b.disabled)`;
const body = async () => (await ev(`window.euReferencesTest.readDocument().then(t=>t.text)`)).replace(/\\(.)/g, '$1').replace(/\*/g, '');
const said = () => ev(`document.querySelector('.eu-ref-body').innerText`);
await press(btn('Skip')); await sleep(800);
for (let i = 0; i < 30 && !(await ev(`!!document.querySelector('.integrator-shortcut, [id*=eureferences]')`)); i++) await sleep(500);
await press(`document.querySelector('[id*=eureferences] button, [id*=eureferences], .integrator-shortcut')`); await sleep(1500);
if (!(await ev(`!!document.querySelector('.eu-ref')`))) { await ev(`window.euReferencesOpen && window.euReferencesOpen()`); await sleep(1500); }
let text = await body();
want('the document stands as Word left it', text.includes('counted [1]') && text.includes('kept [2, my own words]'), text.slice(0, 500));
want('both are live', JSON.parse(await ev(`window.euReferencesTest.liveCodes().then(c=>JSON.stringify(c))`)).length === 2);
await press(`[...document.querySelectorAll('.eu-ref-tab')].find(b=>b.textContent==='Style')`); await sleep(800);
for (const [style, one] of [['APA7', '(Novak, 2016)'], ['IEEE', '[1]']]) {
	await ev(`(()=>{const s=document.querySelector('.eu-ref-style');s.value='${style}';s.dispatchEvent(new Event('change',{bubbles:true}))})()`);
	await press(btn('Write the live citations in this style'));
	for (let i = 0; i < 200 && !(await ev(`!!${btn('Write the live citations in this style')}`)); i++) await sleep(500);   // (the first answer starts the rules' own Java)
	await sleep(2500); text = await body();
	want(style + ': the other is written', text.includes('counted ' + one), text.slice(0, 500));
	want(style + ': the words typed in Word stay', text.includes('kept [2, my own words]'), text.slice(0, 500));
	want(style + ': what is typed beside them stays', text.includes('Typed by hand here: [1] and [2].'), text.slice(0, 500));
	// the lines after "left as they are" name them: exactly this one
	const after = await said(), named = after.split('\n').filter((l) => l.includes('my own words'));
	want(style + ': and exactly that one is named as left', named.length === 1 && !/^\s*\[1\]/m.test(after), after);
}
// Where only the whole text can be read (a file that is not a .docx, or one the door does not know), what stands in that citation
// cannot be told, and the editor cannot pass over one: nothing is written, and that is said.
await ev(`window.euReferencesTest.textOnly = true`);
await ev(`(()=>{const s=document.querySelector('.eu-ref-style');s.value='APA7';s.dispatchEvent(new Event('change',{bubbles:true}))})()`);
await press(btn('Write the live citations in this style'));
for (let i = 0; i < 200 && !(await ev(`!!${btn('Write the live citations in this style')}`)); i++) await sleep(500);
await sleep(2500); text = await body();
want('text alone: the words typed in Word stay', text.includes('kept [2, my own words]'), text.slice(0, 500));
want('text alone: nothing else is written either', text.includes('counted [1]'), text.slice(0, 500));
want('text alone: and that is said', (await said()).includes('Nothing was written'), await said());
console.log(failed ? `${failed} FAILED` : 'Hand words: ok');
done();
process.exit(failed ? 1 : 0);
