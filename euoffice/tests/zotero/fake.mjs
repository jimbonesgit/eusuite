// A stand-in for the Zotero on this computer, with invented works: its gate and its answers as Zotero 10's own
// server.js and server_localAPI.js give them (no cross-site headers; what looks like a browser is dropped unless it
// says Zotero-Allowed-Request; "csljson" as text holding a list). Listens where Zotero does, so only run it in run.sh's closed network.
import http from 'node:http';
const lib = { type: 'user', id: 1234, name: 'test' };
const works = [
	{ key: 'ABCD2345', title: 'The slow archive', family: 'Tanaka', given: 'Hiro', year: 2018 },
	{ key: 'EFGH6789', title: 'Tidal memory in coastal towns', family: 'Okafor', given: 'Jane A.', year: 2019 },
];
const item = (w) => ({
	key: w.key, version: 1, library: lib, links: { self: { href: `http://localhost:23119/api/users/1234/items/${w.key}` }, alternate: { href: `https://www.zotero.org/test/items/${w.key}` } },
	data: { key: w.key, itemType: 'book', title: w.title, date: String(w.year), creators: [{ creatorType: 'author', firstName: w.given, lastName: w.family }] },
	citation: `<span>(${w.family}, ${w.year})</span>`,
	bib: `<div class="csl-bib-body"><div class="csl-entry">${w.family}, ${w.given[0]}. (${w.year}). <i>${w.title}</i>.</div></div>`,
	csljson: JSON.stringify([{ id: `http://zotero.org/users/1234/items/${w.key}`, type: 'book', title: w.title, author: [{ family: w.family, given: w.given }], issued: { 'date-parts': [[w.year]] } }]),
});
http.createServer((q, a) => {
	const u = new URL(q.url, 'http://localhost:23119'), h = q.headers;
	const passes = h['zotero-allowed-request'] || h['x-zotero-connector-api-version'];
	console.log(q.method, u.pathname + u.search, 'origin=' + h.origin, 'allowed=' + !!passes);
	if (q.method === 'OPTIONS') { a.writeHead(200, { 'Content-Length': 0 }); return a.end(); }
	if (((h['user-agent'] || '').startsWith('Mozilla/') || 'origin' in h) && !passes) return q.socket.destroy();
	const only = u.searchParams.get('itemKey')?.split(','), hits = works.filter((w) => !only || only.includes(w.key));
	if (u.searchParams.get('format') === 'bib') { a.writeHead(200, { 'Content-Type': 'text/html' }); return a.end('<div class="csl-bib-body">' + hits.map((w) => item(w).bib.slice(26, -6)).join('') + '</div>'); }
	const out = /\/items(\/top)?$/.test(u.pathname) ? hits.map(item) : [];
	a.writeHead(200, { 'Content-Type': 'application/json', 'Total-Results': out.length }); a.end(JSON.stringify(out));
}).listen(23119, '127.0.0.1');
