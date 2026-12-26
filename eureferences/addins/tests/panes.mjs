// The two panes in a headless Chrome (started by run.sh, every address but this machine refused): the real pane.js,
// word-host.js and the built Sidebar.html with Code.gs, against stand-ins for Word (fake-word.js) and for Google
// Docs (fake-docs.js). Checks: the library file picked, kept and forgotten; citations and list read; findings; Go to
// selects; Accept replaces exactly (italics too); cite inserts (a live field in Word, text where it cannot be);
// restyle; a live list.
//   node panes.mjs <page folder> <library.json>
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const [DIR, LIBFILE] = process.argv.slice(2);
const PORT = process.env.CDP_PORT || 9393;
const sleep = ms => new Promise(r => setTimeout(r, ms));
let passed = 0, failed = 0;
function check(name, ok, detail) { if (ok) passed++; else { failed++; console.log('FAIL ' + name + (detail !== undefined ? '\n  ' + String(detail).slice(0, 600) : '')); } }

async function connect() {
  let list;
  for (let i = 0; i < 100; i++) { try { list = await (await fetch(`http://127.0.0.1:${PORT}/json`)).json(); if (list.find(p => p.type === 'page')) break; } catch { } await sleep(100); }
  const t = list.find(p => p.type === 'page');
  const ws = new WebSocket(t.webSocketDebuggerUrl); await new Promise(r => ws.onopen = r);
  let id = 0; const w = new Map(); const events = [];
  ws.onmessage = m => { const d = JSON.parse(m.data); if (d.id) { w.get(d.id)(d); w.delete(d.id); } else events.push(d); };
  const send = (method, params = {}) => new Promise(r => { w.set(++id, r); ws.send(JSON.stringify({ id, method, params })); });
  const ev = async e => { const r = await send('Runtime.evaluate', { expression: e, returnByValue: true, awaitPromise: true }); if (r.result?.exceptionDetails) throw new Error('in the page: ' + (r.result.exceptionDetails.exception?.description || JSON.stringify(r.result.exceptionDetails))); return r.result?.result?.value; };
  return { send, ev, events, close: () => ws.close() };
}
const c = await connect();
const { ev, send } = c;
await send('Runtime.enable'); await send('Page.enable'); await send('Network.enable');

async function open(page) {
  await send('Page.navigate', { url: 'file://' + join(DIR, page) });
  for (let i = 0; i < 100; i++) { await sleep(100); try { if (await ev('!!document.querySelector(".eu-tab")')) return; } catch { } }
  throw new Error(page + ' did not start');
}
async function until(expr, what, ms = 8000) {
  for (let t = 0; t < ms; t += 50) { if (await ev(expr)) return true; await sleep(50); }
  check('waited for ' + what, false, expr); return false;
}
const q = s => JSON.stringify(s);
// the button whose words are [text], in the item holding [within] if given
const press = (text, within) => ev(`(() => { const bs = [...document.querySelectorAll('#eu-pane button')].filter(b => b.textContent === ${q(text)} && (!${q(within || '')} || b.closest('.eu-item')?.textContent.includes(${q(within || '')})));
  if (!bs.length) throw new Error('no button ' + ${q(text)} + ' ' + ${q(within || '')}); bs[0].click(); return bs.length; })()`);
const paneText = () => ev(`document.getElementById('eu-pane').innerText`);
async function pickLibrary() {
  const doc = await send('DOM.getDocument');
  const n = await send('DOM.querySelector', { nodeId: doc.result.root.nodeId, selector: '.eu-file' });
  await send('DOM.setFileInputFiles', { nodeId: n.result.nodeId, files: [LIBFILE] });
  return until(`document.querySelector('.eu-libname')?.textContent.includes('library.json')`, 'the library to be read');
}
async function type(selector, text) { await ev(`(() => { const i = document.querySelector(${q(selector)}); i.value = ${q(text)}; i.dispatchEvent(new Event('input')); })()`); }

const DOC = [
  'Estuaries remember',
  'Sediment keeps a record of the tides (Okafor et al., 2019). Tanaka (2017, p. 14) calls this a slow archive, and see the report (Novak, 2016).',
  'References',
  'Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67.',
  'Tanaka, H. (2018). The slow archive. Harbour Lane Press.'
];
const SHORT = ['Rain (Okafor et al., 2019) and sun (Tanaka, 2018).', 'References', 'Okafor, J. A., Lindqvist, B., & Marchetti, C. (2019). Tidal memory in estuarine sediments. Journal of Coastal Studies, 12(3), 45–67. https://doi.org/10.5555/jcs.2019.0345'];
const corrections = () => ev(`window.euPane.state.results.corrections`);
const findings = () => ev(`window.euPane.state.results.findings`);
const swap = (doc, old, neu) => { const i = doc.indexOf(old); return i < 0 ? null : doc.slice(0, i) + neu + doc.slice(i + old.length); };

try {
  // ───────────────────────────── Word ─────────────────────────────
  await open('word.html');
  await ev(`localStorage.clear()`);
  await open('word.html');
  check('Word: no library at first, said plainly', (await paneText()).includes('No library chosen'));
  check('Word: Office.js is not fetched', !c.events.some(e => e.method === 'Network.requestWillBeSent' && /^https?:/.test(e.params.request.url)), c.events.filter(e => e.method === 'Network.requestWillBeSent').map(e => e.params.request.url).join(' '));
  await pickLibrary();
  check('Word: the library kept in the pane\'s storage', await ev(`JSON.parse(localStorage.getItem('eureferences.addin.library')).name === 'library.json'`));
  await open('word.html');
  check('Word: the library read again after the pane is opened again', await ev(`document.querySelector('.eu-libname')?.textContent || ''`).then(t => t.includes('library.json') && t.includes('7 works')));

  await ev(`fakeWord.load(${q(DOC)})`);
  await press('Check the document');
  await until(`!!window.euPane.state.results`, 'the check');
  const wf = await findings();
  check('Word: the check reads the citations and the list', await ev(`window.euPane.state.results.citations === 3 && window.euPane.state.results.listFound`), JSON.stringify(await ev('window.euPane.state.results')));
  check('Word: findings', wf.some(f => f.kind === 'YEAR_MISMATCH') && wf.some(f => f.kind === 'CITED_NOT_LISTED'), JSON.stringify(wf));
  check('Word: findings shown', (await paneText()).includes('Cited, not in the list'));
  await press('Go to', 'Novak 2016');
  await until(`!!fakeWord.selection`, 'the Word selection');
  check('Word: Go to selects the place', await ev(`(() => { const s = fakeWord.selection; return s && fakeWord.text(s.p).slice(s.s, s.e); })()`) === 'Novak, 2016', await ev(`JSON.stringify(fakeWord.selection)`));

  const wc = await corrections();
  const year = wc.find(x => x.old === 'Tanaka (2017, p. 14)');
  check('Word: the year correction proposed', !!year, JSON.stringify(wc));
  let before = await ev(`fakeWord.all()`);
  await press('Accept', 'Tanaka (2017, p. 14)');
  await until(`fakeWord.all() !== ${q(before)}`, 'the year accepted');
  check('Word: Accept replaces exactly that', await ev(`fakeWord.all()`) === swap(before, 'Tanaka (2017, p. 14)', 'Tanaka (2018, p. 14)'), await ev(`fakeWord.all()`));
  const titled = wc.find(x => x.runs.some(r => r.i) && x.whole);
  if (titled) {
    before = await ev(`fakeWord.all()`);
    await press('Accept', titled.reason.slice(0, 30));
    await until(`fakeWord.all() !== ${q(before)}`, 'the entry accepted');
    check('Word: Accept writes the entry', await ev(`fakeWord.all()`) === swap(before, titled.old, titled.new), await ev(`fakeWord.all()`));
    const it = titled.runs.filter(r => r.i).map(r => r.t).join('');
    check('Word: italics as the rules mark them', await ev(`fakeWord.paras.map(p => p.filter(x => x.i).map(x => x.c).join('')).join('')`) === it, it);
  } else check('Word: a correction with italics proposed', false, JSON.stringify(wc));
  check('Word: an accepted correction shows Done', (await paneText()).includes('Done'));

  // a stretch longer than Word searches for at once: its head and its tail
  const long = 'A long stretch ' + 'of words that never repeat themselves exactly, number '.repeat(3) + Array.from({ length: 30 }, (_, i) => 'w' + i).join(' ') + ' (Okafor et al., 2019).';
  await ev(`fakeWord.load(${q(['Head', long, 'Tail'])})`);
  const sel = await ev(`(async () => { const s = window.euPane.spot(${q('Head\n' + long + '\nTail')}, { pre: '', text: ${q(long)}, post: '' }); const ok = await euHost.select(s); const r = fakeWord.selection; return [ok, s.parts.length, fakeWord.text(r.p).slice(r.s, r.e)]; })()`);
  check('Word: a long stretch is found by its head and tail', sel[0] && sel[1] === 2 && sel[2] === long, JSON.stringify(sel));

  // cite: a live field of Zotero's
  await ev(`fakeWord.load(${q(DOC)}); fakeWord.selection = null`);
  await ev(`(async () => { await Word.run(async ctx => { const r = ctx.document.body.search('report'); r.items[0].select('End'); }); })()`);
  await press('Cite');
  await type('.eu-q', 'slow archive');
  await until(`document.querySelectorAll('.eu-list .eu-item').length === 1`, 'one work found');
  await press('Cite at the cursor');
  await until(`Object.keys(fakeWord.fields).length === 1`, 'the field');
  const f1 = await ev(`(() => { const id = Object.keys(fakeWord.fields)[0]; return [fakeWord.fields[id].code, fakeWord.fieldText(+id)]; })()`);
  check('Word: cite puts in Zotero\'s own field', f1[0].startsWith('ADDIN ZOTERO_ITEM CSL_CITATION {') && f1[1] === '(Tanaka, 2018)', JSON.stringify(f1));
  check('Word: the field where the cursor was', (await ev(`fakeWord.text(1)`)).includes('the report(Tanaka, 2018) (Novak'), await ev(`fakeWord.text(1)`));

  // where Word lets no field be made: the text, said plainly
  await ev(`fakeWord.allowFields = false`);
  await ev(`(async () => { await Word.run(async ctx => { ctx.document.body.search('tides').items[0].select('End'); }); })()`);
  await type('.eu-q', 'okafor');
  await until(`document.querySelectorAll('.eu-list .eu-item').length === 1 && document.querySelector('.eu-list').textContent.startsWith('Okafor')`, 'Okafor found');
  await press('Cite at the cursor');
  await until(`fakeWord.text(1).includes('tides(Okafor')`, 'the text citation');
  check('Word: without fields, the citation as text', Object.keys(await ev(`fakeWord.fields`)).length === 1);
  check('Word: and the pane says it is not live', (await paneText()).includes('not as a live Zotero citation'));
  await ev(`fakeWord.allowFields = true`);

  // restyle the live citations, then a live list
  await ev(`document.querySelector('.eu-style').click()`);
  check('Word: the styles open by kind, what was used lately first', (await paneText()).includes('In footnotes') && (await paneText()).includes('By number'));
  await type('.eu-sq', 'ieee');
  await until(`document.querySelectorAll('.eu-pick').length === 1`, 'one style found');
  await ev(`document.querySelector('.eu-pick').click()`);
  check('Word: the style chosen', (await ev(`document.querySelector('.eu-style').textContent`)).includes('IEEE'));
  await press('Style');
  await press('Write the live citations in this style');
  await until(`fakeWord.fieldText(+Object.keys(fakeWord.fields)[0]) === '[1]'`, 'the field restyled');
  check('Word: restyle writes the field in IEEE', (await ev(`fakeWord.fieldText(+Object.keys(fakeWord.fields)[0])`)) === '[1]');
  check('Word: restyle says what it did', (await paneText()).includes('Live citations written in IEEE'));
  await ev(`(async () => { await Word.run(async ctx => { ctx.document.body.search('References').items[0].select('End'); }); })()`);
  await press('Put a live reference list at the cursor');
  await until(`Object.values(fakeWord.fields).some(f => f.code.startsWith('ADDIN ZOTERO_BIBL'))`, 'the live list');
  const bib = await ev(`(() => { const id = Object.keys(fakeWord.fields).find(k => fakeWord.fields[k].code.startsWith('ADDIN ZOTERO_BIBL')); return fakeWord.fieldText(+id); })()`);
  check('Word: the live list written', bib.startsWith('[1] H. Tanaka'), bib);

  // several works in one citation, with places and words, in a style of footnotes
  await ev(`fakeWord.load(${q(DOC)}); window.euPane.choose('chicago-notes-bibliography')`);
  await ev(`(async () => { await Word.run(async ctx => { ctx.document.body.search('tides').items[0].select('End'); }); })()`);
  await press('Cite');
  await type('.eu-q', 'slow archive'); await until(`document.querySelectorAll('.eu-list .eu-item').length === 1 && document.querySelector('.eu-list').textContent.includes('Tanaka')`, 'the work for the note');
  await press('Together with others…'); await type('.eu-picked .eu-p-place', '14'); await type('.eu-picked .eu-p-prefix', 'see');
  await type('.eu-q', 'okafor'); await until(`document.querySelector('.eu-list').textContent.includes('Okafor') && document.querySelectorAll('.eu-list .eu-item').length === 1`, 'the second work');
  await press('Together with others…');
  check('Word: two works gathered', await ev(`document.querySelectorAll('.eu-picked').length`) === 2);
  await ev(`document.querySelector('.eu-together').click()`);
  await until(`fakeWord.notes.length === 1 && Object.keys(fakeWord.fields).length === 1`, 'the footnote');
  const note = await ev(`fakeWord.paras.n1.map(x => x.c).join('')`);
  check('Word: one footnote with both, their places and words, as a field of Zotero\'s', note.startsWith('see Hiro Tanaka, The Slow Archive') && note.includes(', 14; Jane A. Okafor'), note);
  check('Word: the note\'s titles in italics', (await ev(`fakeWord.paras.n1.filter(x => x.i).map(x => x.c).join('')`)).includes('The Slow Archive'));
  check('Word: the text itself as it was', (await ev(`fakeWord.all()`)) === DOC.join('\n'));
  await ev(`window.euPane.choose('apa')`); await press('Style'); await press('Write the live citations in this style');
  await until(`document.getElementById('eu-pane').innerText.includes('An add-in cannot move them')`, 'the words about moving notes');
  // a style from a .csl file, kept; a broken one said with its line
  const csl = '<?xml version="1.0"?><style xmlns="http://purl.org/net/xbiblio/csl" class="in-text" version="1.0"><info><title>Braces</title><id>http://example.org/styles/braces</id><updated>2026-01-01T00:00:00+00:00</updated></info><citation><layout prefix="{" suffix="}"><names variable="author"><name form="short"/></names></layout></citation></style>';
  await ev(`document.querySelector('.eu-style').click()`);
  const give = (name, text) => ev(`(() => { const d = new DataTransfer(); d.items.add(new File([${q('')} + ${q(text)}], ${q(name)})); const i = document.querySelector('.eu-cslfile'); i.files = d.files; i.dispatchEvent(new Event('change')); })()`);
  await give('bad.csl', '<style>\n<oops'); await until(`document.getElementById('eu-pane').innerText.includes('bad.csl')`, 'a broken style said');
  await give('braces.csl', csl); await until(`document.querySelector('.eu-style').textContent === 'Braces'`, 'the style added');
  await open('word.html');
  check('Word: the added style still there after the pane is opened again', await ev(`document.querySelector('.eu-style').textContent`) === 'Braces');
  await ev(`window.euPane.choose('')`);

  // a preprint cited live, and a library that knows what it became: said in the check, and changed only by the press
  {
    const who = [{ family: 'Ferreira', given: 'Ana' }];
    const pre = { id: 'pre', type: 'article', title: 'Salt marsh breathing at night', author: who, issued: { 'date-parts': [[2023, 4]] }, publisher: 'bioRxiv', DOI: '10.1101/2023.04.01.535000', genre: 'Preprint', note: 'Published as: 10.5555/jcm.2024.0345' };
    const pub = { id: 'pub', type: 'article-journal', title: 'Salt marsh breathing at night', author: who, issued: { 'date-parts': [[2024, 6]] }, 'container-title': 'Journal of Coastal Methods', volume: '12', page: '45-67', DOI: '10.5555/jcm.2024.0345' };
    // first the library as it was before the article came out: the preprint alone, cited
    await ev(`window.euPane.useLibrary('before.json', ${q(JSON.stringify([pre]))}, false); fakeWord.load(${q(['Marshes breathe at night.'])}); window.euPane.choose('apa')`);
    await ev(`(async () => { await Word.run(async ctx => { ctx.document.body.search('night').items[0].select('End'); }); })()`);
    await press('Cite'); await type('.eu-q', 'salt marsh');
    await until(`document.querySelectorAll('.eu-list .eu-item').length === 1`, 'the preprint found');
    await press('Cite at the cursor');
    await until(`Object.keys(fakeWord.fields).length === 1`, 'the preprint cited');
    const was = await ev(`fakeWord.fieldText(+Object.keys(fakeWord.fields)[0])`);
    check('Word: the preprint cited live', was === '(Ferreira, 2023)', was);
    // then the library with the article in it
    await ev(`window.euPane.useLibrary('after.json', ${q(JSON.stringify([pre, pub]))}, false); window.euPane.choose('apa')`);
    await press('Check'); await press('Check the document');
    await until(`!!window.euPane.state.results`, 'the check with a preprint');
    check('Word: the check counts the live citation of a published preprint', await ev(`window.euPane.state.results.preprintCitations`) === 1, JSON.stringify(await ev(`window.euPane.state.results`)).slice(0, 400));
    check('Word: and names it among the findings', (await findings()).some(f => f.kind === 'PREPRINT_CITED_LIVE'), JSON.stringify(await findings()));
    check('Word: nothing changed by the check alone', await ev(`fakeWord.fieldText(+Object.keys(fakeWord.fields)[0])`) === was);
    await press('Cite the published versions');
    await until(`document.getElementById('eu-pane').innerText.includes('the published version.')`, 'the publish button to say what it did');
    const f = await ev(`(() => { const id = Object.keys(fakeWord.fields)[0]; return [fakeWord.fields[id].code, fakeWord.fieldText(+id), Object.keys(fakeWord.fields).length]; })()`);
    check('Word: the press points the live citation at the published version', f[1] === '(Ferreira, 2024)' && f[0].includes('10.5555/jcm.2024.0345') && !f[0].includes('10.1101/2023.04.01.535000') && f[2] === 1, JSON.stringify(f));
    check('Word: the words around it as they were', (await ev(`fakeWord.all()`)).startsWith('Marshes breathe at night'), await ev(`fakeWord.all()`));
    check('Word: and the pane says how many', (await paneText()).includes('1 citation of 1 preprint now cites the published version.'), await paneText());
  }

  // two chapters by two people under their book's DOI, cited one after the other: each stays its own (the sixth walk, 1)
  for (const [ids, how] of [[['http://zotero.org/users/1/items/AAAA2222', 'http://zotero.org/users/1/items/BBBB2222'], 'from Zotero'], [['berg', 'moreau'], 'from a file']]) {
    const chapter = (id, title, family, given) => ({ id, type: 'chapter', title, author: [{ family, given }], issued: { 'date-parts': [[2019]] }, 'container-title': 'The made-up shore', publisher: 'Quay', DOI: '10.5555/shore' });
    await ev(`window.euPane.useLibrary('two.json', ${q(JSON.stringify([chapter(ids[0], 'Mud and its keepers', 'Berg', 'Ada'), chapter(ids[1], 'Rivers in maps', 'Moreau', 'Ines')]))}, false); fakeWord.load(${q(['Mud stays. Maps lie.'])}); window.euPane.choose('apa')`);
    for (const [word, find, n] of [['stays', 'Mud and its keepers', 1], ['lie', 'Rivers in maps', 2]]) {
      await ev(`(async () => { await Word.run(async ctx => { ctx.document.body.search(${q(word)}).items[0].select('End'); }); })()`);
      await press('Cite'); await type('.eu-q', find);
      await until(`document.querySelectorAll('.eu-list .eu-item').length === 1 && document.querySelector('.eu-list').textContent.includes(${q(find)})`, 'the chapter found');
      await press('Cite at the cursor'); await until(`Object.keys(fakeWord.fields).length === ${n}`, 'the chapter cited');
    }
    await press('Style'); await press('Write the live citations in this style');
    await until(`document.getElementById('eu-pane').innerText.includes('Live citations written in')`, 'written again');
    const shown = await ev(`Object.keys(fakeWord.fields).map(id => fakeWord.fieldText(+id)).sort()`);
    check('Word: two chapters under one DOI keep their own names, ' + how, JSON.stringify(shown) === '["(Berg, 2019)","(Moreau, 2019)"]', JSON.stringify(shown));
  }

  // words typed by hand in a citation stay when another citation changes it (the sixth walk, 9)
  {
    const paper = (id, title) => ({ id, type: 'article-journal', title, author: [{ family: 'Berg', given: 'Ada' }], issued: { 'date-parts': [[2021]] }, 'container-title': 'Made-up Mud' });
    await ev(`window.euPane.useLibrary('hand.json', ${q(JSON.stringify([paper('a', 'Mud and memory'), paper('b', 'Another shore'), paper('c', 'The third tide')]))}, false); fakeWord.load(${q(['Mud stays. Maps lie. Tides turn.'])}); window.euPane.choose('apa')`);
    const put = async (word, title, n) => {
      await ev(`(async () => { await Word.run(async ctx => { ctx.document.body.search(${q(word)}).items[0].select('End'); }); })()`);
      await press('Cite'); await type('.eu-q', title); await until(`document.querySelectorAll('.eu-list .eu-item').length === 1 && document.querySelector('.eu-list').textContent.includes(${q(title)})`, 'found');
      await press('Cite at the cursor'); await until(`Object.keys(fakeWord.fields).length === ${n}`, 'cited');
    };
    await put('stays', 'Mud and memory', 1); await put('turn', 'The third tide', 2);
    await until(`Object.keys(fakeWord.fields).some(id => fakeWord.fieldText(+id) === '(Berg, 2021b)')`, 'letters');
    // the person writes in the first
    await ev(`(async () => { await Word.run(async ctx => { const f = ctx.document.body.fields.items.find(f => f.code.includes('Mud and memory')); f.result.insertText('(Berg, 2021a, my own words)', 'Replace'); }); })()`);
    await put('lie', 'Another shore', 3);
    await until(`Object.keys(fakeWord.fields).some(id => fakeWord.fieldText(+id) === '(Berg, 2021c)')`, 'the others follow');
    const all = await ev(`Object.keys(fakeWord.fields).map(id => fakeWord.fieldText(+id)).sort()`);
    check('Word: words typed by hand in a citation are kept through the next one', all.includes('(Berg, 2021a, my own words)'), JSON.stringify(all));
    await press('Style'); await press('Write the live citations in this style');
    await until(`document.getElementById('eu-pane').innerText.includes('my own words')`, 'and named as left');
  }

  // forgetting the library
  await ev(`window.scrollTo(0, 0)`);
  await press('Forget');
  check('Word: Forget empties the pane\'s storage', await ev(`localStorage.getItem('eureferences.addin.library') === null`));

  // ───────────────────────────── Google Docs ─────────────────────────────
  await open('docs.html');
  await ev(`localStorage.clear()`);
  await open('docs.html');
  await pickLibrary();
  const zot = 'https://www.zotero.org/google-docs/?abc123';
  const p1 = DOC[1], at = p1.indexOf('(Okafor et al., 2019)');
  await ev(`fakeDocs.load([${q(DOC[0])}, fakeDocs.para(${q(p1)}, [{ s: ${at}, e: ${at + 21}, url: ${q(zot)} }]), ${DOC.slice(2).map(q).join(',')}])`);
  const read = await ev(`(async () => euRead())()`);
  check('Docs: Code.gs reads the text, one paragraph a line', read.text === DOC.join('\n'), read.text);
  check('Docs: Zotero\'s links read as live citations', JSON.stringify(read.shown) === q(['(Okafor et al., 2019)']), JSON.stringify(read.shown));
  await press('Check the document');
  await until(`!!window.euPane.state.results`, 'the Docs check');
  const df = await findings();
  check('Docs: findings', df.some(f => f.kind === 'YEAR_MISMATCH'), JSON.stringify(df));
  check('Docs: no correction rewrites Zotero\'s citation', !(await corrections()).some(x => x.old.includes('(Okafor et al., 2019)')), JSON.stringify(await corrections()));
  await press('Go to', 'Novak 2016');
  await until(`fakeDocs.selected() !== null`, 'the Docs selection');
  check('Docs: Go to selects the place', await ev(`fakeDocs.selected()`) === 'Novak, 2016', await ev(`fakeDocs.selected()`));
  before = await ev(`fakeDocs.all()`);
  await press('Accept', 'Tanaka (2017, p. 14)');
  await until(`fakeDocs.all() !== ${q(before)}`, 'the Docs year accepted');
  check('Docs: Accept replaces exactly that', await ev(`fakeDocs.all()`) === swap(before, 'Tanaka (2017, p. 14)', 'Tanaka (2018, p. 14)'), await ev(`fakeDocs.all()`));
  check('Docs: the link of Zotero\'s citation kept', await ev(`fakeDocs.body.paras[1].cells.filter(x => x.link).map(x => x.c).join('')`) === '(Okafor et al., 2019)');

  // a correction that adds an entry on a new line, italics and all
  await ev(`fakeDocs.load(${q(SHORT)})`);
  await ev(`window.euPane.choose('apa')`);
  await ev(`document.querySelector('.eu-style').click()`);
  check('Docs: no footnote styles offered, for Docs lets an add-on make no footnote', !(await paneText()).includes('In footnotes') && (await paneText()).includes('By number'));
  await ev(`document.querySelector('.eu-style').click()`);
  await press('Check the document');
  await until(`window.euPane.state.results && window.euPane.state.results.corrections.some(c => c.reason.startsWith('entry added'))`, 'the entry added');
  const add = (await corrections()).find(x => x.reason.startsWith('entry added'));
  before = await ev(`fakeDocs.all()`);
  await press('Accept', 'entry added');
  await until(`fakeDocs.all() !== ${q(before)}`, 'the entry accepted in Docs');
  check('Docs: the entry goes in as its own paragraph', await ev(`fakeDocs.all()`) === swap(before, add.old, add.new), await ev(`fakeDocs.all()`) + '\n  expected ' + swap(before, add.old, add.new));
  check('Docs: its italics', (await ev(`fakeDocs.body.paras.map((_, k) => fakeDocs.italics(k)).join('')`)) === add.runs.filter(r => r.i).map(r => r.t).join(''));

  // cite: text at the cursor, said plainly; and no cursor, said plainly
  await ev(`fakeDocs.cursorAt(0, 4)`);
  await press('Cite');
  await type('.eu-q', 'slow archive');
  await until(`document.querySelectorAll('.eu-list .eu-item').length === 1`, 'the Docs search');
  await press('Cite at the cursor');
  await until(`fakeDocs.all().startsWith('Rain(Tanaka, 2018)')`, 'the Docs citation');
  check('Docs: cite puts the citation in as text at the cursor', (await ev(`fakeDocs.all()`)).startsWith('Rain(Tanaka, 2018) (Okafor'));
  check('Docs: and says it is not live', (await paneText()).includes('Google Docs keeps no fields'));
  await ev(`fakeDocs.cursor = null`);
  await type('.eu-q', 'okafor');
  await until(`document.querySelectorAll('.eu-list .eu-item').length === 1 && document.querySelector('.eu-list').textContent.startsWith('Okafor')`, 'Okafor in Docs');
  await press('Cite at the cursor');
  await until(`document.getElementById('eu-pane').innerText.includes('Click where the citation goes')`, 'the no-cursor message');
  await press('Style');
  check('Docs: no live restyle offered, the check in the style instead', !(await paneText()).includes('Write the live citations') && (await paneText()).includes('Check in this style'));
  check('Docs: every call went through google.script.run', (await ev(`fakeDocs.calls`)).every(n => ['euRead', 'euSelect', 'euReplace', 'euCite'].includes(n)));
  check('nothing fetched from anywhere', !c.events.some(e => e.method === 'Network.requestWillBeSent' && /^https?:/.test(e.params.request.url)));
} catch (e) {
  check('the panes ran to the end', false, e.stack);
} finally {
  c.close();
}
console.log(`panes: ${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
