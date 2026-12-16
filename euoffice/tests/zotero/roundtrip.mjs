// A paper with Zotero's citations, opened in euoffice, cited into from the stand-in Zotero, saved, and read again as
// Zotero in Word would (docs/EUOFFICE.md §4.3). Run: ./run.sh "$PWD/roundtrip.mjs" ../../../docs/samples/eureferences-live-citations.docx
import { ev, done, sleep, shot, click, send, events } from '../live/cdp.mjs';
import { execFileSync } from 'node:child_process';
import { statSync } from 'node:fs';
const doc = process.env.EUZ_DOC;
const fields = () => execFileSync('python3', ['-I', '-c', `
import zipfile,re,html,sys,json
x=zipfile.ZipFile(sys.argv[1]).read('word/document.xml').decode()
runs=re.split(r'<w:fldChar[^>]*w:fldCharType="begin"[^>]*/?>',x)[1:]
for r in runs:
    code=''.join(html.unescape(t) for t in re.findall(r'<w:instrText[^>]*>([^<]*)</w:instrText>',r.split('fldCharType="end"')[0]))
    if 'ZOTERO' not in code: continue
    m=re.search(r'\\{.*\\}',code)
    j=json.loads(m.group(0)) if m else {}
    print(json.dumps({'code':code[:34],'works':[[c.get('uris'),(c.get('itemData') or {}).get('title') if isinstance(c.get('itemData'),dict) else 'NOT AN OBJECT'] for c in j.get('citationItems',[])]}))
`, doc], { encoding: 'utf8' }).trim();
await send('Runtime.enable');
console.log('before\n' + fields());
console.log('key', await ev('window.euofficeZoteroLocalKey()'), '| plugin', await ev('!!(app.map.zotero && app.map.zotero.enable)'), '| user', await ev('String(app.map.zotero && app.map.zotero.userID)'), '| style', await ev('app.map.zotero && app.map.zotero.settings.style'));
await ev(`app.map.sendUnoCommand('.uno:GoToStartOfDoc')`); await sleep(800);
// as a person does it: the welcome put away, Add Citation, the work ticked, OK
await ev(`[...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='Skip')?.click()`); await sleep(1000);
// the plugin's notice that some of the paper's citations are not in this library (a colleague's)
await ev(`[...document.querySelectorAll('button')].find(b=>b.textContent.trim()==='Close'&&b.offsetParent)?.click()`); await sleep(1000);
await ev(`(()=>{window.said=[];const s=app.socket.sendMessage.bind(app.socket);app.socket.sendMessage=(m)=>{if(/ZOTERO|zotero/.test(String(m)))window.said.push(String(m).slice(0,160));return s(m)}})()`);
await ev(`app.dispatcher.dispatch('zoteroaddeditcitation')`); await sleep(4000);
console.log('listed', await ev('JSON.stringify(app.map.zotero.items.map(i=>i.columns.map(c=>c.text||"").filter(Boolean).join(" | ")))'));
const at = async (what) => JSON.parse(await ev(`JSON.stringify((()=>{const e=${what};if(!e)return null;const r=e.getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2]})())`));
const tick = await at(`[...document.querySelectorAll('.ui-treeview-entry, [role=row]')].find(r=>r.textContent.includes('The slow archive'))?.querySelector('input')`);
console.log('tick at', tick); if (tick) await click(...tick); await sleep(700);
const ok = await at(`[...document.querySelectorAll('.lokdialog button, .ui-dialog button, button')].find(b=>b.textContent.trim()==='OK'&&!b.disabled)`);
console.log('OK at', ok); if (ok) await click(...ok); await sleep(1500);
if (process.env.EUZ_SHOT) await shot(process.env.EUZ_SHOT);
await sleep(4000);
console.log('said', await ev('JSON.stringify(window.said)'));
for (const e of events) if (e.method==='Runtime.exceptionThrown') console.log('THROWN', JSON.stringify(e.params.exceptionDetails.exception?.description || e.params.exceptionDetails.text).slice(0,900)); else if (e.method==='Runtime.consoleAPICalled' && ['error','warning'].includes(e.params.type)) console.log('CONSOLE', JSON.stringify(e.params.args.map(a=>a.value||a.description)).slice(0,400));
const was = statSync(doc).mtimeMs;
await ev(`app.map.save ? app.map.save(true,false) : app.map.sendUnoCommand('.uno:Save')`);
for (let i = 0; i < 20 && statSync(doc).mtimeMs === was; i++) await sleep(500);
await sleep(1500);
console.log(statSync(doc).mtimeMs === was ? 'NOT SAVED' : 'saved');
const after = fields(); console.log('after\n' + after);
const rows = after.split('\n').map((l) => JSON.parse(l));
const ours = rows.filter((r) => r.works.some(([u, t]) => u?.[0] === 'http://zotero.org/users/1234/items/ABCD2345' && t === 'The slow archive'));
console.log(rows.every((r) => r.code.startsWith(' ADDIN ZOTERO_')) ? 'ok   Zotero in Word finds every field' : 'FAIL a field Zotero in Word would not find');
console.log(ours.length === 1 ? 'ok   the new citation carries its work and address' : 'FAIL the new citation');
done();
