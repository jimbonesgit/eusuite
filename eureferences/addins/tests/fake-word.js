/* A stand-in for Word and Office.js, for the add-ons' tests only (panes.mjs): a document of paragraphs of letters,
 * each letter with its italics, raising and the field it belongs to, and as much of Word's JavaScript API as
 * word-host.js uses, carried out at once (sync only resolves). window.fakeWord is the document, to set up and look at. */
(function () {
	'use strict';
	var D = window.fakeWord = { paras: [], fields: {}, nextField: 1, selection: null, sets: { '1.3': true, '1.4': true, '1.5': true }, allowFields: true, log: [] };
	function cells(t, extra) { return Array.from(t).map(function (c) { return Object.assign({ c: c, i: false, sup: false, f: 0 }, extra || {}); }); }
	D.load = function (paras) { D.paras = paras.map(function (p) { return typeof p === 'string' ? cells(p) : p; }); D.fields = {}; D.selection = null; D.notes = []; };
	D.cells = cells;
	D.text = function (k) { return D.paras[k].map(function (x) { return x.c; }).join(''); };
	D.all = function () { return D.paras.map(function (_, k) { return D.text(k); }).join('\n'); };
	/* a field around new letters: [code], its shown text [t], placed at paragraph [p], letter [at] */
	D.addField = function (p, at, code, t) { var id = D.nextField++; D.fields[id] = { code: code }; D.paras[p].splice.apply(D.paras[p], [at, 0].concat(cells(t, { f: id }))); return id; };
	/* footnotes: each a paragraph of its own under a name ("n1"), in the order they stand */
	D.notes = [];
	D.everywhere = function () { return D.paras.concat(D.notes.map(function (n) { return D.paras[n]; })); };
	D.fieldText = function (id) { var out = ''; D.everywhere().forEach(function (p) { p.forEach(function (x) { if (x.f === id) out += x.c; }); }); return out; };

	function Range(p, s, e, f) { this.p = p; this.s = s; this.e = e; this.f = f || 0; var self = this; this.font = {}; ['italic', 'superscript'].forEach(function (k) { Object.defineProperty(self.font, k, { set: function (v) { for (var i = self.s; i < self.e; i++) D.paras[self.p][i][k === 'italic' ? 'i' : 'sup'] = !!v; } }); }); }
	Range.prototype.load = function () { return this; };
	Object.defineProperty(Range.prototype, 'text', { get: function () { return D.paras[this.p].slice(this.s, this.e).map(function (x) { return x.c; }).join(''); } });
	Range.prototype.select = function (where) { D.selection = where === 'End' ? new Range(this.p, this.e, this.e) : new Range(this.p, this.s, this.e); D.log.push('select'); };
	Range.prototype.expandTo = function (o) { return new Range(this.p, Math.min(this.s, o.s), Math.max(this.e, o.e), this.f); };
	/* text in at [loc]; a "\n" begins a new paragraph; the new letters take the field of what they replace */
	Range.prototype.insertText = function (t, loc) {
		var at = loc === 'After' || loc === 'End' ? this.e : this.s;
		var f = this.f || (D.paras[this.p][this.s] || {}).f || 0;
		if (loc === 'Replace') { D.paras[this.p].splice(this.s, this.e - this.s); }
		var lines = String(t).split('\n'), p = this.p, start = at;
		lines.forEach(function (line, k) {
			if (k > 0) { var rest = D.paras[p].splice(at); D.paras.splice(p + 1, 0, rest); p++; at = 0; }
			D.paras[p].splice.apply(D.paras[p], [at, 0].concat(cells(line, { f: f })));
			at += line.length;
		});
		D.log.push('insertText:' + t);
		return lines.length === 1 ? new Range(p, start, at, f) : new Range(p, 0, at, f);
	};
	Range.prototype.insertHtml = function (html, loc) {
		var text = html.replace(/<\/p>\s*<p>/g, '\n').replace(/<\/?p>/g, '');
		var runs = [], re = /<(i|sup)>(.*?)<\/\1>|([^<]+)/g, m;
		while ((m = re.exec(text))) runs.push({ t: (m[2] || m[3] || '').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&'), i: m[1] === 'i', sup: m[1] === 'sup' });
		var cur = null, self = this;
		runs.forEach(function (r, k) { cur = k === 0 ? self.insertText(r.t, loc) : cur.insertText(r.t, 'After'); cur.font.italic = r.i; cur.font.superscript = r.sup; });
		return cur || this;
	};
	Range.prototype.insertField = function (loc, type, code) {
		if (!D.allowFields) throw new Error('GeneralException: fields cannot be inserted here');
		if (loc === 'Replace') D.paras[this.p].splice(this.s, this.e - this.s);
		var id = D.nextField++; D.fields[id] = { code: (type === 'Addin' ? 'ADDIN ' : '') + code };
		return new Field(id, new Range(this.p, this.s, this.s, id));
	};
	Range.prototype.insertFootnote = function (t) { var n = 'n' + (D.notes.length + 1); D.notes.push(n); D.paras[n] = cells(t); return noteItem(n); };
	function noteItem(n) { return { load: function () { return this; }, body: { getRange: function () { return new Range(n, D.paras[n].length, D.paras[n].length); }, get fields() { return fieldsIn([D.paras[n]]); } } }; }
	function fieldsIn(paras) { var ids = []; paras.forEach(function (p) { p.forEach(function (x) { if (x.f && ids.indexOf(x.f) < 0) ids.push(x.f); }); }); return { items: ids.map(function (id) { return new Field(id, resultOf(id)); }), load: function () { return this; } }; }
	Range.prototype.search = function (t, opts) { return search(t, this); };

	function Field(id, result) { this.id = id; this.result = result; }
	Object.defineProperty(Field.prototype, 'code', { get: function () { return D.fields[this.id] ? D.fields[this.id].code : ''; }, set: function (v) { D.fields[this.id].code = v; } });
	Field.prototype.load = function () { return this; };
	Field.prototype.delete = function () { var id = this.id; D.everywhere().forEach(function (p) { for (var i = p.length - 1; i >= 0; i--) if (p[i].f === id) p.splice(i, 1); }); delete D.fields[id]; };

	function resultOf(id) {
		var all = Object.keys(D.paras); for (var k = 0; k < all.length; k++) { var p = /^n/.test(all[k]) ? all[k] : +all[k], s = -1, e = -1; D.paras[p].forEach(function (x, i) { if (x.f === id) { if (s < 0) s = i; e = i + 1; } }); if (s >= 0) return new Range(p, s, e, id); }
		return new Range(0, 0, 0, id);
	}
	function search(t, within) {
		if (t.length > 255) throw new Error('SearchStringInvalidOrTooLong');
		var needle = t.replace(/\^\^/g, '^'), items = [];
		D.paras.forEach(function (_, p) {
			if (within && p !== within.p) return;
			var text = D.text(p), i = text.indexOf(needle, within ? within.s : 0);
			while (i >= 0 && (!within || i + needle.length <= within.e)) { items.push(new Range(p, i, i + needle.length)); i = text.indexOf(needle, i + needle.length); }
		});
		D.log.push('search:' + t);
		return { items: items, load: function () { return this; } };
	}

	var body = {
		get paragraphs() { return { items: D.paras.map(function (_, k) { return { text: D.text(k) }; }), load: function () { return this; } }; },
		get fields() {
			var ids = []; D.paras.forEach(function (p) { p.forEach(function (x) { if (x.f && ids.indexOf(x.f) < 0) ids.push(x.f); }); });
			Object.keys(D.fields).map(Number).forEach(function (id) { if (ids.indexOf(id) < 0 && !D.notes.some(function (n) { return D.paras[n].some(function (x) { return x.f === id; }); })) ids.push(id); });
			return { items: ids.map(function (id) { return new Field(id, resultOf(id)); }), load: function () { return this; } };
		},
		get footnotes() { return { items: D.notes.map(noteItem), load: function () { return this; } }; },
		search: function (t) { return search(t, null); }
	};
	window.Word = {
		FieldType: { addin: 'Addin' },
		run: function (fn) {
			var ctx = { document: { body: body, getSelection: function () { return D.selection || new Range(0, 0, 0); } }, sync: function () { return Promise.resolve(); } };
			return Promise.resolve().then(function () { return fn(ctx); });
		}
	};
	window.Office = {
		onReady: function (cb) { setTimeout(function () { cb({ host: 'Word' }); }, 0); },
		context: { displayLanguage: 'en-US', requirements: { isSetSupported: function (name, v) { return name === 'WordApi' && !!D.sets[v]; } } }
	};
})();
