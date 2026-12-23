// The add-ons' rules (out/rules/eureferences.js, eureferences-core compiled to JavaScript) against the JVM's: the
// same made-up library and documents the core's own tests use, every question asked of both, the answers compared
// whole. Run by run.sh; needs `scripts/gb :eureferences-core:jar` and `build.sh` first. Nothing is fetched.
//   node rules.test.mjs <repo>
import { readFileSync, readdirSync, mkdtempSync, writeFileSync, rmSync } from 'node:fs';
import { execFileSync, spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import { tmpdir, homedir } from 'node:os';
import { join } from 'node:path';

const REPO = process.argv[2];
const require = createRequire(import.meta.url);
const R = require(join(REPO, 'eureferences/addins/out/rules/eureferences.js'));
globalThis.eureferences = R;
require(join(REPO, 'eureferences/addins/out/styles.js'));
const JAVA = process.env.EU_JAVA || '/home/jim/Downloads/android-studio-panda4-patch1-linux/android-studio/jbr/bin/java';
const JAR = join(REPO, 'eureferences-core/build/libs/eureferences-core.jar');
const STDDIR = join(homedir(), '.gradle/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.0.21');
const STD = readdirSync(STDDIR).map(d => join(STDDIR, d, 'kotlin-stdlib-2.0.21.jar')).find(p => { try { readFileSync(p); return true; } catch { return false; } });
const CP = JAR + ':' + STD;

let failed = 0, passed = 0;
function check(name, ok, detail) { if (ok) passed++; else { failed++; console.log('FAIL ' + name + (detail ? '\n  ' + detail : '')); } }

// ── the fixtures: the core's tests' own raw strings ──
const TESTS = join(REPO, 'eureferences-core/src/test/kotlin/com/eumeter/eureferences');
const samples = readFileSync(join(TESTS, 'Samples.kt'), 'utf8');
const BIB = samples.match(/const val BIB = """([\s\S]*?)"""/)[1];
const editorMd = readFileSync(join(TESTS, 'EditorTest.kt'), 'utf8').match(/private val md = """([\s\S]*?)"""\.replace/)[1].replaceAll('\\.', '.');
const texts = [];
for (const f of readdirSync(TESTS).filter(f => f.endsWith('.kt'))) {
  for (const m of readFileSync(join(TESTS, f), 'utf8').matchAll(/"""([\s\S]*?)"""/g)) {
    const t = m[1];
    if (t.includes('$') || t.length < 60 || !/\(|\[/.test(t) || t.trimStart().startsWith('@') || t.trimStart().startsWith('[') || t.trimStart().startsWith('{') || t.trimStart().startsWith('<') || /^TY  -/m.test(t)) continue;
    if (!texts.includes(t)) texts.push(t);
  }
  // and the one-line documents the tests write in plain quotes
  for (const m of readFileSync(join(TESTS, f), 'utf8').matchAll(/(?<!")"((?:[^"\\$\n]|\\[^$])*)"(?!")/g)) {
    const t = m[1].replace(/\\u([0-9a-fA-F]{4})/g, (_, h) => String.fromCharCode(parseInt(h, 16))).replace(/\\(.)/g, (_, c) => ({ n: '\n', t: '\t', r: '\r' })[c] ?? c);
    if (t.length < 40 || !/(1[5-9]|20)\d\d|\[\d/.test(t) || t.trimStart().startsWith('{') || t.trimStart().startsWith('@')) continue;
    if (!texts.includes(t)) texts.push(t);
  }
}
check('fixture texts found', texts.length >= 10, 'only ' + texts.length);

// ── the JVM's side: the library as CSL-JSON, the addresses, and the helper euoffice asks ──
const made = execFileSync(JAVA, ['-cp', CP, join(REPO, 'eureferences/addins/tests/MakeCsl.java')], { input: BIB, encoding: 'utf8' });
const [CSL, madeIds] = made.split('\u0000');
const dir = mkdtempSync(join(tmpdir(), 'euref-addins-'));
writeFileSync(join(dir, 'library.json'), CSL);
const jvm = spawn(JAVA, ['-Deureferences.data=' + dir, '-cp', CP, 'com.eumeter.eureferences.EditorHelperKt'], { stdio: ['pipe', 'pipe', 'inherit'] });
let buf = '', waiting = [];
jvm.stdout.setEncoding('utf8');
jvm.stdout.on('data', d => { buf += d; let i; while ((i = buf.indexOf('\n')) >= 0) { const line = buf.slice(0, i); buf = buf.slice(i + 1); waiting.shift()(line); } });
const askJvm = req => new Promise(r => { waiting.push(line => r(JSON.parse(line))); jvm.stdin.write(JSON.stringify(req) + '\n'); });
const askJs = req => JSON.parse(R.ask(JSON.stringify(req)));

// what is random by design: a citation's id and a reference mark's tail
const steady = a => JSON.parse(JSON.stringify(a).replace(/\\"citationID\\":\\"\w+\\"/g, '\\"citationID\\":\\"*\\"').replace(/RND\w+/g, 'RND*').replace(/"session":"\w+"/g, '"session":"*"'));
async function same(name, req) {
  const [a, b] = [await askJvm(req), askJs(req)];
  if (req.op === 'hello') delete b.library;   // the add-ons also name the file in use
  const x = JSON.stringify(steady(a)), y = JSON.stringify(steady(b));
  if (x !== y) {
    let i = 0; while (i < x.length && x[i] === y[i]) i++;
    check(name, false, 'JVM: …' + x.slice(Math.max(0, i - 120), i + 160) + '\n  JS:  …' + y.slice(Math.max(0, i - 120), i + 160));
  } else check(name, true);
  return a;
}

try {
  // the eight-letter addresses: the JavaScript SHA-256 against the JVM's
  const bibLib = JSON.parse(R.useLibrary('samples.bib', BIB));
  check('BibTeX read in JavaScript', bibLib.ok && bibLib.works === madeIds.trim().split('\n').length, JSON.stringify(bibLib));
  const ids = askJs({ op: 'search', q: '', max: 200 }).works.map(w => w.id).sort();
  check('addresses (SHA-256) the same as the JVM\'s', JSON.stringify(ids) === JSON.stringify(madeIds.trim().split('\n').sort()), ids + ' vs ' + madeIds);

  const lib = JSON.parse(R.useLibrary('library.json', CSL));
  check('CSL-JSON read in JavaScript', lib.ok && lib.works === bibLib.works, JSON.stringify(lib));
  await same('hello', { op: 'hello' });
  await same('styles', { op: 'styles' });

  const STYLES = ['', 'APA7', 'HARVARD', 'CHICAGO', 'MLA', 'VANCOUVER', 'IEEE'];
  await same('check: the editor test\'s Markdown', { op: 'check', md: editorMd });
  for (const s of STYLES) await same('check: the editor test\'s Markdown in ' + (s || 'its own style'), { op: 'check', md: editorMd, style: s });
  let n = 0;
  for (const t of texts) {
    n++;
    for (const s of ['', 'APA7', 'IEEE', 'MLA']) await same(`check: fixture text ${n} in ${s || 'its own style'}`, { op: 'check', text: t, style: s });
  }
  await same('check: numbers round', { op: 'check', text: texts[0], style: 'VANCOUVER', numbers: 'round' });
  await same('check: numbers raised', { op: 'check', text: texts[0], style: 'IEEE', numbers: 'superscript' });
  await same('check: with the text of live citations kept by the host', { op: 'check', text: 'Rain (Okafor et al., 2019) and sun (Tanaka, 2017).\nReferences\nTanaka, H. (2018). The slow archive. Harbour Lane Press.', shown: ['(Okafor et al., 2019)'] });
  for (const q of ['', 'slow archive', 'okafor', 'Tanaka 2018', 'nothing like this', 'van der Berg']) for (const s of ['APA7', 'IEEE']) await same(`search "${q}" in ${s}`, { op: 'search', q, style: s });

  // citing, then restyling the codes that came back (the JVM's, handed to both)
  const works = (await askJvm({ op: 'search', q: '', max: 200 })).works;
  const codes = [];
  for (const [i, w] of works.entries()) {
    const a = await same('cite ' + w.id, { op: 'cite', ids: [w.id], style: 'APA7', place: i % 2 ? 'p. 14' : '', codes });
    codes.push(a.code);
  }
  await same('cite two at once', { op: 'cite', ids: works.slice(0, 2).map(w => w.id), style: 'IEEE', codes });
  await same('cite: a work that is not there', { op: 'cite', ids: ['nope'], style: 'APA7' });
  for (const s of STYLES.slice(1)) await same('restyle in ' + s, { op: 'restyle', codes: codes.concat(['ADDIN EN.CITE <x/>']), style: s });
  // every CSL style the add-ons carry, in several languages: cited with places, words around and names left out, and restyled
  const csl = (await same('styles, all', { op: 'styles', csl: true, max: 500 })).styles;
  check('every shipped style is there', csl.length === 15, csl.length);
  await same('styles found by words', { op: 'styles', csl: true, q: 'history', recent: ['apa'] });
  const cites = [{ id: works[0].id, place: '14-16', label: 'page', prefix: 'see' }, { id: works[1].id, place: '3', label: 'chapter', suffix: 'and after' }, { id: works[2].id, suppress: true }];
  for (const s of csl) for (const lang of ['', 'de-DE', 'ja-JP']) {
    const a = await same(`cite three in ${s.id} ${lang}`, { op: 'cite', csl: true, cites, style: s.id, lang, codes, note: 3 });
    await same(`restyle in ${s.id} ${lang}`, { op: 'restyle', csl: true, codes: codes.concat(a.code ? [a.code, codes[0]] : []), style: s.id, lang, at: s.kind === 'In footnotes' ? codes.map((_, i) => i + 1).concat(a.code ? [90, 91] : []) : [] });
    await same(`search in ${s.id} ${lang}`, { op: 'search', csl: true, q: '', style: s.id, lang });
  }
  for (const s of csl) await same(`check in ${s.id}`, { op: 'check', csl: true, text: texts[0], style: s.id });
  await same('restyle raised numbers', { op: 'restyle', codes, style: 'IEEE', numbers: 'superscript' });
  await same('publish: no preprint cited', { op: 'publish', codes, style: 'APA7' });
  await same('check with live citations', { op: 'check', text: 'As found ' + works.map(w => w.cite).join(' and ') + '.', codes });

  // the library: a broken file is said and the one in use kept
  const bad = JSON.parse(R.useLibrary('broken.json', '[{not json'));
  check('a broken library is said in words', !bad.ok && /broken\.json/.test(bad.error), JSON.stringify(bad));
  check('the library in use is kept', askJs({ op: 'hello' }).works === lib.works);
  const ris = JSON.parse(R.useLibrary('lib.ris', 'TY  - JOUR\nAU  - Okafor, Jane A.\nTI  - Tidal memory in estuarine sediments\nPY  - 2019\nER  - \n'));
  check('RIS read', ris.ok && ris.works === 1, JSON.stringify(ris));
  // eureferences' own file brings its folders and tags, and a search can stay in one of them
  const arranged = [{ id: 'a', type: 'book', title: 'Mud', custom: { eureferences: { library: { folders: [{ id: 'f1', name: 'Thesis' }, { id: 'f2', name: 'Chapter 1', in: 'f1' }] }, folders: ['f2'], tags: ['sediment'] } } }, { id: 'b', type: 'book', title: 'Herons' }];
  check('a file with folders read', JSON.parse(R.useLibrary('mine.json', JSON.stringify(arranged))).ok);
  const places = askJs({ op: 'places' });
  check('its folders and tags', JSON.stringify(places.folders.map(f => [f.name, f.depth])) === '[["Thesis",0],["Chapter 1",1]]' && places.tags[0] === 'sediment', JSON.stringify(places));
  check('a search in a folder, with what is inside it', askJs({ op: 'search', q: '', folder: 'f1' }).works.map(w => w.id).join() === 'a');
  check('a search by tag', askJs({ op: 'search', q: 'herons', tag: 'sediment' }).works.length === 0);
  R.forgetLibrary();
  check('forgotten', askJs({ op: 'hello' }).works === 0);
  check('a bad request is said', askJs({}).ok === false && JSON.parse(R.ask('not json')).ok === false);
} finally {
  jvm.stdin.end();
  rmSync(dir, { recursive: true, force: true });
}
console.log(`rules: ${passed} passed, ${failed} failed`);
process.exit(failed ? 1 : 0);
