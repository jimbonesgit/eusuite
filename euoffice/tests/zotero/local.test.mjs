// The person's own Zotero, as the plugin meets it through branding.js (docs/EUOFFICE.md §4).
//   node euoffice/tests/zotero/local.test.mjs      no network, no Zotero: the answers are made up, in the shape Zotero 10 gives
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import assert from 'node:assert/strict';

const source = readFileSync(new URL('../../branding/branding.js', import.meta.url), 'utf8');
const from = source.indexOf("(function () {\n\tvar WEB = ");
const part = source.slice(from, source.indexOf('\n})();', from) + 6);
assert.ok(from > 0);

const work = { id: 'http://zotero.org/users/1234/items/ABCD2345', type: 'book', title: 'The slow archive' };
const asked = [];
const answers = (url) => {
	if (url.includes('/items/top?limit=1&')) return [{ library: { type: 'user', id: 1234 } }];
	if (url.includes('broken')) return [{ key: 'X', csljson: '{not json' }];
	if (url.includes('object')) return [{ key: 'X', csljson: work }];
	return [{ key: 'ABCD2345', library: { type: 'user', id: 1234 }, data: { itemType: 'book' }, csljson: JSON.stringify([work]) },
		{ key: 'NOTE2345', data: { itemType: 'note' }, csljson: '[]' }];
};
const waiting = [];
const window = {
	fetch: async (url) => { asked.push(url); return new Response(JSON.stringify(answers(url)), { headers: { 'Total-Results': '2' } }); }
};
vm.runInNewContext(part, { window, document: { getElementById: () => ({ value: 'QT' }) }, URL, Response, Promise, JSON, Array, String, setTimeout: (f) => waiting.push(f) });
await new Promise((r) => setTimeout(r, 20));

// Nothing saved in Options: upstream never starts the plugin then, so branding.js does, once the document is there
assert.equal(waiting.length, 1);
const shown = [], made = [];
const map = { _docLoaded: true, _docLayer: { isWriter: () => true }, uiManager: { notebookbar: { showItem: (id) => shown.push(id) } }, addControl: (c) => made.push(c) };
Object.assign(window, { zoteroEnabled: true, app: { map }, mode: { isSmallScreenDevice: () => false }, L: { control: { zotero: () => ({ updateUserID() { this.asked = true; } }) } } });
waiting.pop()();
assert.ok(made.length === 1 && map.zotero === made[0] && map.zotero.apiKey === 'euoffice-local' && map.zotero.asked && shown.includes('zoterocontaineradd'));

const q = '?v=3&key=secret&include=data,citation,csljson&style=apa';
const r = await window.fetch('https://api.zotero.org/users/99/items/top' + q);
const items = await r.json();
assert.equal(r.headers.get('Total-Results'), '2');
assert.deepEqual(items[0].csljson, work);
assert.deepEqual(items[1].csljson, {});
const last = asked.at(-1);
assert.ok(last.startsWith('http://localhost:23129/api/users/0/items/top?') && !last.includes('secret'), last);
assert.deepEqual((await (await window.fetch('https://api.zotero.org/users/99/object' + q)).json())[0].csljson, work);
// what cannot be read is handed on as it came, never swallowed
assert.equal((await (await window.fetch('https://api.zotero.org/users/99/broken' + q)).json())[0].csljson, '{not json');
assert.equal((await (await window.fetch('https://api.zotero.org/keys/euoffice-local')).json()).userID, '1234');
// an address out of Zotero's own answers goes through the door too
await window.fetch('http://localhost:23119/api/groups/7/items/top' + q);
assert.ok(asked.at(-1).startsWith('http://localhost:23129/api/groups/7/items/top?'), asked.at(-1));
assert.ok(asked.every((u) => u.startsWith('http://localhost:23129/')));
console.log('local Zotero: ok');
