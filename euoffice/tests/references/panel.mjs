// The References panel driven as a person would, in the built program (run.sh). Prints ok/FAIL lines.
import { ev, done, sleep, shot, click, send, events } from '../live/cdp.mjs';
import { execFileSync } from 'node:child_process';
import { statSync } from 'node:fs';
const doc = process.env.EUR_DOC;
let failed = 0;
const want = (what, cond, more = '') => { console.log((cond ? 'ok   ' : 'FAIL ') + what + (cond || !more ? '' : ': ' + more)); if (!cond) failed++; };
await send('Runtime.enable');
const at = async (what) => JSON.parse(await ev(`JSON.stringify((()=>{const e=${what};if(!e||!e.offsetParent)return null;const sb=e.closest(".eu-ref-body");if(sb){sb.scrollTop+=e.getBoundingClientRect().top-sb.getBoundingClientRect().top-120}const r=e.getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2]})())`));
const press = async (what) => { const p = await at(what); if (!p) { console.log('  (not on the screen: ' + what.slice(0, 90) + ')'); return false; } const top = await ev(`(()=>{const e=document.elementFromPoint(${p[0]},${p[1]});return e?(e.tagName+'.'+e.className+' '+(e.textContent||'').slice(0,30)):'none'})()`); if (!/BUTTON/.test(top) && !/eu-ref/.test(top)) console.log('  (covered by ' + top + ')'); await click(...p); return true; };
const btn = (text, scope = 'document') => `[...${scope}.querySelectorAll('button')].find(b=>b.textContent.trim()===${JSON.stringify(text)}&&b.offsetParent&&!b.disabled)`;
const selected = () => ev(`new Promise(r=>{const f=e=>{app.map.off('textselectioncontent',f);r(String(e.plainText||e.msg||'').replace(/^textselectioncontent: /,'').slice(0,300))};app.map.on('textselectioncontent',f);app.socket.sendMessage('gettextselection mimetype=text/plain;charset=utf-8');setTimeout(()=>r('(no answer)'),4000)})`);
const body = async () => (await ev(`window.euReferencesTest.readDocument().then(t=>t.text)`)).replace(/\\(.)/g, '$1').replace(/\*/g, '');

await press(btn('Skip')); await sleep(800);
for (let i = 0; i < 30 && !(await ev(`!!document.querySelector('.integrator-shortcut, #eureferences, [id*=eureferences]')`)); i++) await sleep(500);
want('the References button is in the bar', await ev(`!!document.querySelector('.integrator-shortcut, [id*=eureferences]')`), await ev(`JSON.stringify(app.map.uiManager.customButtons)`));
const where = await at(`document.querySelector('[id*=eureferences] button, [id*=eureferences], .integrator-shortcut')`);
if (where) await click(...where); await sleep(1500);
if (!(await ev(`!!document.querySelector('.eu-ref')`))) { console.log('(the button press did not open it: opening by hand)'); await ev(`window.euReferencesOpen && window.euReferencesOpen()`); await sleep(1500); }
want('the panel opens', await ev(`!!document.querySelector('.eu-ref')`));

// Check
// (the first question starts the rules' own Java. On a busy computer that took longer than the 20 seconds this waited for, and then
// every check after it failed though nothing was wrong: 2026-12-26. The door gives up after 90 seconds and says so; so long is waited)
const asked = Date.now(); await press(btn('Check the document'));
for (let i = 0; i < 200 && !(await ev(`!!document.querySelector('.eu-ref h3, .eu-ref-note.bad')`)); i++) await sleep(500);
console.log('the first answer took', ((Date.now() - asked) / 1000).toFixed(1), 's;', execFileSync('sh', ['-c', 'cat "$EUR/helper.log" 2>/dev/null || true'], { encoding: 'utf8' }).trim().replace(/\n/g, ' | '));
want('the first question is answered', await ev(`!!document.querySelector('.eu-ref h3')`), await ev(`document.querySelector('.eu-ref-body')?.innerText.slice(0,300)||''`));
const summary = await ev(`[...document.querySelectorAll('.eu-ref-body .eu-ref-note')].map(e=>e.textContent).join(' | ')`);
console.log('summary:', summary);
const kinds = await ev(`JSON.stringify([...document.querySelectorAll('.eu-ref-kind')].map(e=>e.textContent))`);
console.log('found:', kinds);
want('the year that differs is found', kinds.includes('Year differs'));
want('the citation missing from the list is found', kinds.includes('Cited, not in the list'));
const fixes = await ev(`JSON.stringify([...document.querySelectorAll('.eu-ref-item')].filter(i=>i.querySelector('.eu-ref-entry')&&!i.querySelector('.eu-ref-kind')).map(i=>i.textContent.slice(0,160)))`);
console.log('fixes:', fixes);

// Go to: the Novak citation is selected in the text
console.log('geometry', await ev(`JSON.stringify({w:innerWidth,h:innerHeight,panel:document.querySelector('.eu-ref').getBoundingClientRect(),body:document.querySelector('.eu-ref-body').getBoundingClientRect(),sh:document.querySelector('.eu-ref-body').scrollHeight,dc:document.getElementById('document-container')?.getBoundingClientRect()})`));
if (process.env.EUR_SHOT) await shot(process.env.EUR_SHOT.replace('.png','-check.png'));
const novakGo = `[...document.querySelectorAll('.eu-ref-item')].find(i=>i.textContent.includes('Novak 2016'))?.querySelector('button')`;
await press(novakGo); await sleep(2500);
const sel1 = await selected();
want('Go to selects the citation in the text', sel1.includes('Novak, 2016'), sel1);

// Accept the year's correction
const yearFix = `[...document.querySelectorAll('.eu-ref-item')].find(i=>i.querySelector('.eu-ref-old')&&i.querySelector('.eu-ref-old').textContent.includes('2017'))`;
console.log('year fix:', await ev(`${yearFix}?.textContent.slice(0,200)`));
await press(`${yearFix}?.querySelector('.eu-ref-btn.main')`); await sleep(3000);
let text = await body();
want('the accepted correction is in the document', /Tanaka \(2018\)/.test(text), text.slice(0, 300));
want('the rest of the paragraph is as it was', text.includes('calls this a slow archive.') && text.includes('(Okafor et al., 2019)'), text.slice(0, 300));

// Cite at the cursor
await ev(`window.euReferencesTest.find({pre:'Here a new citation ',text:'goes in',post:': '})`); await sleep(1500);
await ev(`app.socket.sendMessage('uno .uno:GoToEndOfPara')`); await sleep(500);
await press(`[...document.querySelectorAll('.eu-ref-tab')].find(b=>b.textContent==='Cite')`); await sleep(1500);
await ev(`(()=>{const q=document.querySelector('.eu-ref-q');q.value='counting northern';q.dispatchEvent(new Event('input',{bubbles:true}))})()`); await sleep(2000);
const rows = await ev(`JSON.stringify([...document.querySelectorAll('.eu-ref-body .eu-ref-entry')].map(e=>e.textContent))`);
console.log('search:', rows);
want('search finds the work as you type', rows.includes('Counting the northern rivers'));
await press(btn('Cite at the cursor')); await sleep(4000);
let codes = JSON.parse(await ev(`window.euReferencesTest.liveCodes().then(c=>JSON.stringify(c))`));
want('the citation is a live Zotero field', codes.length === 1 && codes[0].startsWith('ADDIN ZOTERO_ITEM CSL_CITATION {'), JSON.stringify(codes).slice(0, 300));
text = await body();
want('it reads as APA in the text', text.includes('goes in: (Novak, 2016)'), text.slice(0, 500));

// Style: IEEE for the live citations
await press(`[...document.querySelectorAll('.eu-ref-tab')].find(b=>b.textContent==='Style')`); await sleep(800);
await ev(`(()=>{const s=document.querySelector('.eu-ref-style');s.value='IEEE';s.dispatchEvent(new Event('change',{bubbles:true}))})()`);
await press(btn('Write the live citations in this style')); await sleep(4000);

text = await body();
want('the live citation is rewritten in IEEE', text.includes('goes in: [1]'), text.slice(0, 500));
// a live list at the end
await ev(`app.socket.sendMessage('uno .uno:GoToEndOfDoc')`); await ev(`app.socket.sendMessage('uno .uno:InsertPara')`); await sleep(500);
await press(btn('Put a live reference list at the cursor')); await sleep(3500);
text = await body();
want('the live list is in the document', /\[1\] P\. Novak/.test(text), text.slice(-400));
if (process.env.EUR_SHOT) await shot(process.env.EUR_SHOT);

for (const e of events) if (e.method === 'Runtime.exceptionThrown') console.log('THROWN', JSON.stringify(e.params.exceptionDetails.exception?.description || e.params.exceptionDetails.text).slice(0, 600));

// Saved, and read as Zotero in Word reads it
const was = statSync(doc).mtimeMs;
await ev(`app.map.save ? app.map.save(true,false) : app.map.sendUnoCommand('.uno:Save')`);
for (let i = 0; i < 20 && statSync(doc).mtimeMs === was; i++) await sleep(500);
await sleep(1500);
want('saved', statSync(doc).mtimeMs !== was);
const fields = execFileSync('python3', ['-I', '-c', `
import zipfile,re,html,sys,json
x=zipfile.ZipFile(sys.argv[1]).read('word/document.xml').decode()
for r in re.split(r'<w:fldChar[^>]*w:fldCharType="begin"[^>]*/?>',x)[1:]:
    code=''.join(html.unescape(t) for t in re.findall(r'<w:instrText[^>]*>([^<]*)</w:instrText>',r.split('fldCharType="end"')[0]))
    if 'ZOTERO' in code: print(json.dumps(code[:60]))
`, doc], { encoding: 'utf8' }).trim().split('\n').filter(Boolean);
console.log('fields in the file:', fields);
want('the file holds the citation and the list as Zotero fields Word finds', fields.length === 2 && fields.every((f) => f.startsWith('" ADDIN ZOTERO_')), fields.join(' '));

// Words a person types in a citation are theirs: a restyle leaves it, and says so (eureferences' sixth walk, 9)
await ev(`window.euReferencesTest.find({pre:'goes in: [',text:'1',post:']'})`); await sleep(1500);
await ev(`app.socket.sendMessage('uno .uno:InsertText ' + JSON.stringify({Text:{type:'string',value:'1, my own words'}}))`); await sleep(1500);
text = await body();
if (want('words typed inside the citation stand in it', text.includes('1, my own words'), text.slice(0, 500)) !== false) {
	await press(`[...document.querySelectorAll('.eu-ref-tab')].find(b=>b.textContent==='Style')`); await sleep(800);
	await ev(`(()=>{const s=document.querySelector('.eu-ref-style');s.value='APA7';s.dispatchEvent(new Event('change',{bubbles:true}))})()`);
	await press(btn('Write the live citations in this style')); await sleep(4000);
	text = await body();
	want('the restyle left them', text.includes('1, my own words') && !text.includes('goes in: (Novak, 2016)'), text.slice(0, 500));
	want('and says so', (await ev(`document.querySelector('.eu-ref-body').innerText`)).includes('changed by hand'));
}
console.log(failed ? `${failed} FAILED` : 'References panel: ok');
done();
process.exit(failed ? 1 : 0);
